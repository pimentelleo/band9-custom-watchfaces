package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin ELF32 + LVGL (cf=25 / cf=5) N69 watchface parser and binary builder.
 * Ported from bernardmotoni/n69face-editor (MIT license).
 * Never modifies app.so instructions (Normal mode) — replaces image maps in resource.so safely.
 */
class N69ElfFace private constructor(
    val data: ByteArray,
    val name: String,
    val faceId: Long,
    val images: Map<String, ImageInfo>,
) {
    data class ImageInfo(
        val name: String,
        val w: Int,
        val h: Int,
        val cf: Int,
        val mapOff: Int,
        val mapSize: Int,
        val ncolors: Int,
    )

    private data class ElfSection(
        val name: String,
        val type: Int,
        val addr: Long,
        val off: Int,
        val size: Int,
    )

    private data class ElfSymbol(
        val name: String,
        val value: Long,
        val size: Int,
        val shndx: Int,
    )

    fun hasDial15Layout(): Boolean =
        images.containsKey("dl15_bg") && images.containsKey("dl15_time_0") && images.containsKey("dl15_steps_0")

    /**
     * Builds a new valid N69 .bin replacing any provided image frames, optionally applying our
     * verified ARMv8-M live-widget hook (`Dial15LiveHook`), patching Face ID / name, and
     * recalculating both container CRC-16/XMODEM checksums (0x0100 & 0x014c).
     */
    fun build(
        replacements: Map<String, Bitmap>,
        newFaceId: Long? = null,
        newName: String? = null,
        enableLiveArmHook: Boolean = false,
        liveInkArgb: Int = 0xFF181F16.toInt(),
        layoutMode: WatchfaceThemes.LayoutMode = WatchfaceThemes.LayoutMode.CLASSIC_SPLIT,
        animArgb: Int = liveInkArgb,
        animMode: Int = 0,
        customAnimRects: List<Dial15LiveHook.AnimRect>? = null,
    ): ByteArray {
        val out = data.copyOf()

        for ((imgName, rawBmp) in replacements) {
            val info = images[imgName] ?: continue
            val bmp = if (rawBmp.width == info.w && rawBmp.height == info.h) {
                rawBmp
            } else {
                Bitmap.createScaledBitmap(rawBmp, info.w, info.h, imgName == "dl15_preview")
            }
            val pixels = IntArray(info.w * info.h)
            bmp.getPixels(pixels, 0, info.w, 0, 0, info.w, info.h)

            val blob = if (info.cf == 5) {
                encodeTrueAlpha(pixels)
            } else {
                encodeIndexedCf25(pixels, maxColors = info.ncolors, padTo = info.ncolors)
            }

            require(blob.size == info.mapSize) {
                "Tamanho incompatível em $imgName: esperado ${info.mapSize}, gerado ${blob.size}"
            }
            System.arraycopy(blob, 0, out, info.mapOff, blob.size)
        }

        // Keep container ID, N69 filename, and app.so internal AMS name ("dial_XX") 100% in sync
        // so the Band 9 Active on-watch carousel activates the face instead of falling back to #0!
        val syncedIdentity = if (newFaceId != null && newFaceId in 10L..99L) {
            Dial15LiveHook.patchDial15IdentityInPlace(
                bin = out,
                faceId = newFaceId.toInt(),
                displayTitle = newName ?: name,
            )
        } else {
            false
        }

        if (!syncedIdentity) {
            if (newFaceId != null) {
                ByteBuffer.wrap(out, N69Watchface.ID_OFFSET, 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt((newFaceId and 0xFFFFFFFFL).toInt())
            }
            if (!newName.isNullOrBlank()) {
                out.fill(0, N69Watchface.NAME_OFFSET, N69Watchface.NAME_END)
                val nb = newName.toByteArray(Charsets.UTF_8)
                val len = minOf(nb.size, N69Watchface.NAME_END - N69Watchface.NAME_OFFSET - 1)
                System.arraycopy(nb, 0, out, N69Watchface.NAME_OFFSET, len)
            }
        }

        // Always run our v2 ARM layout hook when a non-classic layout, live chrono, OR animation is active
        val needsArmHook = enableLiveArmHook || layoutMode != WatchfaceThemes.LayoutMode.CLASSIC_SPLIT || animMode != 0
        if (needsArmHook) {
            Dial15LiveHook.applyInPlace(
                bin = out,
                inkArgb = liveInkArgb,
                layout = layoutMode,
                animArgb = animArgb,
                enableLiveChrono = enableLiveArmHook,
                animMode = animMode,
                customAnimRects = customAnimRects,
            )
        } else {
            Dial15LiveHook.updateContainerChecksums(out)
        }

        return out
    }

    companion object {
        private val MAGIC_N69 = byteArrayOf(0xCD.toByte(), 0xAB.toByte(), 0x34, 0x12)
        private val MAGIC_ELF = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())

        fun parse(bytes: ByteArray): N69ElfFace {
            require(bytes.size >= 0x80 && bytes.copyOfRange(0, 4).contentEquals(MAGIC_N69)) {
                "Arquivo não é uma watchface Band 9 Active (magic CD AB 34 12 ausente)."
            }
            val wf = N69Watchface.parse("base.bin", bytes)
            val elfOffsets = findElfs(bytes)
            require(elfOffsets.size >= 2) {
                "Este arquivo não contém módulos ELF editáveis (provavelmente é uma watchface de foto oficial)."
            }

            for (off in elfOffsets.take(2)) {
                val elfSize = elfSizeAt(bytes, off)
                if (off + elfSize > bytes.size) continue
                val elfBytes = bytes.copyOfRange(off, off + elfSize)
                val sections = parseSections(elfBytes)
                val symbols = parseDynamicSymbols(elfBytes, sections)
                val hasMaps = symbols.any { it.name.endsWith("_map") && it.shndx != 0 }
                if (!hasMaps) continue

                val symByName = symbols.filter { it.shndx != 0 }.associateBy { it.name }
                val images = LinkedHashMap<String, ImageInfo>()
                for ((symName, sym) in symByName) {
                    if (!symName.startsWith("img_") || symName.endsWith("_map")) continue
                    val mapSym = symByName["${symName}_map"] ?: continue
                    val descOff = off + v2o(sections, sym.value)
                    val mapOff = off + v2o(sections, mapSym.value)
                    val hdr = readU32LE(bytes, descOff)
                    val ncolors = readU32LE(bytes, mapOff)
                    val cf = hdr and 0x1F
                    val w = (hdr ushr 10) and 0x7FF
                    val h = (hdr ushr 21) and 0x7FF
                    val cleanName = symName.removePrefix("img_")
                    images[cleanName] = ImageInfo(
                        name = cleanName,
                        w = w,
                        h = h,
                        cf = cf,
                        mapOff = mapOff,
                        mapSize = mapSym.size,
                        ncolors = ncolors,
                    )
                }
                if (images.isNotEmpty()) {
                    return N69ElfFace(bytes, wf.embeddedName, wf.faceId, images)
                }
            }
            error("Módulo resource.so com imagens LVGL não encontrado no arquivo.")
        }

        /** Pure ARGB int array -> LVGL cf=5 (RGB565 LE + alpha, 3 bytes/pixel). */
        fun encodeTrueAlpha(argbPixels: IntArray): ByteArray {
            val out = ByteArray(argbPixels.size * 3)
            var p = 0
            for (c in argbPixels) {
                val a = (c ushr 24) and 0xFF
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                val rgb565 = ((r ushr 3) shl 11) or ((g ushr 2) shl 5) or (b ushr 3)
                out[p++] = (rgb565 and 0xFF).toByte()
                out[p++] = ((rgb565 ushr 8) and 0xFF).toByte()
                out[p++] = a.toByte()
            }
            return out
        }

        /**
         * Pure ARGB int array -> LVGL cf=25 indexed format:
         * u32(paletteLen) + paletteLen * (B, G, R, A) + 1 byte/pixel index (index 0 = transparent).
         * Uses Median-Cut quantization when distinct colors exceed maxColors - 1.
         */
        fun encodeIndexedCf25(argbPixels: IntArray, maxColors: Int, padTo: Int = maxColors): ByteArray {
            val normalized = IntArray(argbPixels.size) { i ->
                val c = argbPixels[i]
                if (((c ushr 24) and 0xFF) < 8) 0 else c
            }

            // Collect distinct opaque/translucent colors
            val distinctMap = LinkedHashMap<Int, Int>()
            for (c in normalized) {
                if (c != 0) distinctMap[c] = (distinctMap[c] ?: 0) + 1
            }

            val maxOpaque = maxOf(1, maxColors - 1)
            val palette = ArrayList<Int>(maxOf(padTo, maxColors))
            palette.add(0) // index 0 = transparent

            val indices = ByteArray(normalized.size)
            if (distinctMap.size <= maxOpaque) {
                val lut = HashMap<Int, Int>(distinctMap.size + 2)
                lut[0] = 0
                for (col in distinctMap.keys) {
                    lut[col] = palette.size
                    palette.add(col)
                }
                for (i in normalized.indices) {
                    indices[i] = (lut[normalized[i]] ?: 0).toByte()
                }
            } else {
                // Median-cut color quantization for photos/gradients
                val quantizedPalette = medianCutPalette(distinctMap, maxOpaque)
                palette.addAll(quantizedPalette)
                val cache = HashMap<Int, Int>(minOf(distinctMap.size, 4096))
                cache[0] = 0
                for (i in normalized.indices) {
                    val c = normalized[i]
                    val idx = cache.getOrPut(c) { nearestColorIndex(c, quantizedPalette) + 1 }
                    indices[i] = idx.toByte()
                }
            }

            // Pad unused palette slots with distinct BGRA entries matching official files
            val usedColors = HashSet(palette)
            var k = 1
            while (palette.size < padTo) {
                val cand = (k and 0xFF) shl 16 // alpha=0, R=k, G=0, B=0
                if (usedColors.add(cand)) palette.add(cand)
                k++
            }

            val out = ByteArrayOutputStream(4 + palette.size * 4 + indices.size)
            val hdr = ByteBuffer.allocate(4 + palette.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            hdr.putInt(palette.size)
            for (c in palette) {
                val a = (c ushr 24) and 0xFF
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                hdr.put(b.toByte())
                hdr.put(g.toByte())
                hdr.put(r.toByte())
                hdr.put(a.toByte())
            }
            out.write(hdr.array())
            out.write(indices)
            return out.toByteArray()
        }

        private data class ColorCount(val argb: Int, val count: Int) {
            val r: Int get() = (argb ushr 16) and 0xFF
            val g: Int get() = (argb ushr 8) and 0xFF
            val b: Int get() = argb and 0xFF
        }

        private fun medianCutPalette(freq: Map<Int, Int>, targetCount: Int): List<Int> {
            val boxes = mutableListOf(freq.entries.map { ColorCount(it.key, it.value) })
            while (boxes.size < targetCount) {
                var bestIdx = -1
                var bestRange = -1
                var bestChannel = 0
                for (i in boxes.indices) {
                    val box = boxes[i]
                    if (box.size < 2) continue
                    var rMin = 255; var rMax = 0
                    var gMin = 255; var gMax = 0
                    var bMin = 255; var bMax = 0
                    for (cc in box) {
                        if (cc.r < rMin) rMin = cc.r; if (cc.r > rMax) rMax = cc.r
                        if (cc.g < gMin) gMin = cc.g; if (cc.g > gMax) gMax = cc.g
                        if (cc.b < bMin) bMin = cc.b; if (cc.b > bMax) bMax = cc.b
                    }
                    val rr = rMax - rMin; val gr = gMax - gMin; val br = bMax - bMin
                    val maxR = maxOf(rr, maxOf(gr, br))
                    if (maxR > bestRange) {
                        bestRange = maxR
                        bestIdx = i
                        bestChannel = when (maxR) {
                            rr -> 0
                            gr -> 1
                            else -> 2
                        }
                    }
                }
                if (bestIdx < 0 || bestRange == 0) break
                val box = boxes.removeAt(bestIdx).sortedBy {
                    when (bestChannel) {
                        0 -> it.r
                        1 -> it.g
                        else -> it.b
                    }
                }
                val totalWeight = box.sumOf { it.count.toLong() }
                var acc = 0L
                var split = 1
                for (j in 0 until box.size - 1) {
                    acc += box[j].count
                    split = j + 1
                    if (acc * 2 >= totalWeight) break
                }
                boxes.add(box.subList(0, split))
                boxes.add(box.subList(split, box.size))
            }

            return boxes.map { box ->
                var wSum = 0L; var rSum = 0L; var gSum = 0L; var bSum = 0L; var aSum = 0L
                for (cc in box) {
                    val w = cc.count.toLong()
                    wSum += w
                    aSum += ((cc.argb ushr 24) and 0xFF) * w
                    rSum += cc.r * w
                    gSum += cc.g * w
                    bSum += cc.b * w
                }
                val a = (aSum / wSum).toInt().coerceIn(8, 255)
                val r = (rSum / wSum).toInt().coerceIn(0, 255)
                val g = (gSum / wSum).toInt().coerceIn(0, 255)
                val b = (bSum / wSum).toInt().coerceIn(0, 255)
                (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        private fun nearestColorIndex(argb: Int, palette: List<Int>): Int {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            var bestIdx = 0
            var bestDist = Int.MAX_VALUE
            for (i in palette.indices) {
                val p = palette[i]
                val dr = r - ((p ushr 16) and 0xFF)
                val dg = g - ((p ushr 8) and 0xFF)
                val db = b - (p and 0xFF)
                val d = dr * dr * 2 + dg * dg * 4 + db * db
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = i
                }
            }
            return bestIdx
        }

        private fun findElfs(data: ByteArray): List<Int> {
            val out = mutableListOf<Int>()
            var i = 0
            while (i <= data.size - 4) {
                if (data[i] == MAGIC_ELF[0] && data[i + 1] == MAGIC_ELF[1] && data[i + 2] == MAGIC_ELF[2] && data[i + 3] == MAGIC_ELF[3]) {
                    out.add(i)
                    i += 4
                } else {
                    i++
                }
            }
            return out
        }

        private fun elfSizeAt(data: ByteArray, off: Int): Int {
            val shoff = readU32LE(data, off + 0x20)
            val shentsize = readU16LE(data, off + 0x2E)
            val shnum = readU16LE(data, off + 0x30)
            return shoff + shentsize * shnum
        }

        private fun parseSections(elf: ByteArray): Map<String, ElfSection> {
            val shoff = readU32LE(elf, 0x20)
            val shentsize = readU16LE(elf, 0x2E)
            val shnum = readU16LE(elf, 0x30)
            val shstrndx = readU16LE(elf, 0x32)
            val strtabOff = readU32LE(elf, shoff + shstrndx * shentsize + 16)

            val map = LinkedHashMap<String, ElfSection>()
            for (i in 0 until shnum) {
                val base = shoff + i * shentsize
                val nameOff = readU32LE(elf, base)
                val type = readU32LE(elf, base + 4)
                val addr = readU32LE(elf, base + 12).toLong() and 0xFFFFFFFFL
                val off = readU32LE(elf, base + 16)
                val size = readU32LE(elf, base + 20)
                val name = readCString(elf, strtabOff + nameOff)
                map[name] = ElfSection(name, type, addr, off, size)
            }
            return map
        }

        private fun parseDynamicSymbols(elf: ByteArray, sections: Map<String, ElfSection>): List<ElfSymbol> {
            val ds = sections[".dynsym"] ?: return emptyList()
            val dstr = sections[".dynstr"] ?: return emptyList()
            val count = ds.size / 16
            val out = ArrayList<ElfSymbol>(count)
            for (i in 0 until count) {
                val base = ds.off + i * 16
                val nameOff = readU32LE(elf, base)
                val value = readU32LE(elf, base + 4).toLong() and 0xFFFFFFFFL
                val size = readU32LE(elf, base + 8)
                val shndx = readU16LE(elf, base + 14)
                out.add(ElfSymbol(readCString(elf, dstr.off + nameOff), value, size, shndx))
            }
            return out
        }

        private fun v2o(sections: Map<String, ElfSection>, addr: Long): Int {
            for (s in sections.values) {
                if (s.addr != 0L && s.type != 8 && addr >= s.addr && addr < s.addr + s.size) {
                    return s.off + (addr - s.addr).toInt()
                }
            }
            error("Endereço virtual fora das seções ELF: 0x${addr.toString(16)}")
        }

        private fun readU16LE(b: ByteArray, off: Int): Int =
            (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

        private fun readU32LE(b: ByteArray, off: Int): Int =
            (b[off].toInt() and 0xFF) or
                ((b[off + 1].toInt() and 0xFF) shl 8) or
                ((b[off + 2].toInt() and 0xFF) shl 16) or
                ((b[off + 3].toInt() and 0xFF) shl 24)

        private fun readCString(b: ByteArray, off: Int): String {
            var end = off
            while (end < b.size && b[end] != 0.toByte()) end++
            return String(b, off, end - off, Charsets.UTF_8)
        }
    }
}
