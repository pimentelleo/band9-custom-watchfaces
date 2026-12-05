package com.pimentel.band9uploader

import com.pimentel.band9uploader.n69.Dial15LiveHook
import com.pimentel.band9uploader.n69.N69CleanRoomBuilder
import com.pimentel.band9uploader.n69.N69ElfFace
import com.pimentel.band9uploader.n69.N69Watchface
import com.pimentel.band9uploader.n69.WatchfaceThemes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class N69CleanRoomBuilderTest {

    private fun loadEngineAsset(): ByteArray {
        val candidates = listOf(
            File("src/main/assets/${N69CleanRoomBuilder.ENGINE_ASSET_NAME}"),
            File("app/src/main/assets/${N69CleanRoomBuilder.ENGINE_ASSET_NAME}"),
        )
        val f = candidates.firstOrNull { it.exists() }
            ?: error("Asset ${N69CleanRoomBuilder.ENGINE_ASSET_NAME} not found from ${File(".").absolutePath}")
        return f.readBytes()
    }

    private fun makeEncodedSprites(): List<N69CleanRoomBuilder.EncodedSprite> =
        N69CleanRoomBuilder.SPRITE_SPECS.mapIndexed { idx, spec ->
            val pixels = IntArray(spec.width * spec.height) { p ->
                if ((p + idx) % 5 == 0) 0 else (0xFF000000.toInt() or ((idx * 37) and 0xFF shl 16) or ((p * 13) and 0xFF shl 8) or 0xAA)
            }
            val blob = N69ElfFace.encodeIndexedCf25(pixels, maxColors = minOf(spec.maxColors, 16), padTo = 2)
            N69CleanRoomBuilder.EncodedSprite(spec.engineName, spec.width, spec.height, blob)
        }

    @Test
    fun cleanRoomContainerAndBothElfsMeetExactBand9HardwareAbi() {
        val engineTemplate = loadEngineAsset()
        val sprites = makeEncodedSprites()
        val customRects = listOf(
            Dial15LiveHook.AnimRect(10, 20, 8, 6, false),
            Dial15LiveHook.AnimRect(30, 40, 10, 8, true),
            Dial15LiveHook.AnimRect(50, 60, 12, 10, false),
            Dial15LiveHook.AnimRect(70, 80, 14, 12, true),
            Dial15LiveHook.AnimRect(90, 100, 16, 14, false),
        )

        val bin = N69CleanRoomBuilder.buildFromEncodedSprites(
            engineTemplate = engineTemplate,
            sprites = sprites,
            faceId = 87,
            displayTitle = "Chrono Clean",
            inkArgb = 0xFFFF0000.toInt(),
            animArgb = 0xFF00FF00.toInt(),
            layout = WatchfaceThemes.LayoutMode.STACKED_BIG,
            enableLiveChrono = true,
            animMode = 2,
            customAnimRects = customRects,
            dateDmy = true,
            versionStamp = "ver-2026/04/16 12:00:00",
        )

        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)

        // 1. Container header & footer
        assertEquals(0x1234ABCD, bb.getInt(0x00))
        assertEquals(0x1000, bb.getInt(0x04))
        assertEquals(0x80, bb.getInt(0x08))
        assertEquals(2, bb.getInt(0x70))
        assertEquals(87, bb.getInt(0x74))

        val appCrc = bb.getInt(0x100)
        val appOff = bb.getInt(0x104)
        val appSz = bb.getInt(0x108)
        val resCrc = bb.getInt(0x14C)
        val resOff = bb.getInt(0x150)
        val resSz = bb.getInt(0x154)

        assertEquals(0x1000, appOff)
        assertEquals(appOff + appSz, resOff)
        assertEquals(appSz + resSz, bb.getInt(0x6C))
        assertEquals(0x1000 + appSz + resSz + 0x80, bin.size)

        val appSo = bin.copyOfRange(appOff, appOff + appSz)
        val resSo = bin.copyOfRange(resOff, resOff + resSz)
        assertEquals(Dial15LiveHook.crc16Xmodem(appSo), appCrc)
        assertEquals(Dial15LiveHook.crc16Xmodem(resSo), resCrc)

        // Trailing 128-byte A5 A5 A5 A5 version footer
        val footOff = resOff + resSz
        assertArrayEquals(
            byteArrayOf(0xA5.toByte(), 0xA5.toByte(), 0xA5.toByte(), 0xA5.toByte()),
            bin.copyOfRange(footOff, footOff + 4),
        )
        assertTrue(String(bin, footOff + 4, 23, Charsets.US_ASCII).startsWith("ver-2026/04/16"))

        // 2. Verify app.so ELF32 header, PHDR alignments, patched WFB9 & IDB9 blocks
        verifyElf32Abi(appSo, expectedPhdrCount = 3)
        val appBb = ByteBuffer.wrap(appSo).order(ByteOrder.LITTLE_ENDIAN)
        val cfgOff = findU32(appSo, 0x39424657)
        assertTrue("WFB9 config block must exist", cfgOff >= 0)
        assertEquals("dial_87", readCString(appSo, cfgOff + 0x08))
        assertEquals("Chrono Clean", readCString(appSo, cfgOff + 0x18))
        assertEquals(0xF800.toShort(), appBb.getShort(cfgOff + 0x38))
        assertEquals(0x07E0.toShort(), appBb.getShort(cfgOff + 0x3A))
        assertEquals(2, appSo[cfgOff + 0x56].toInt() and 0xFF)
        // STACKED_BIG has showColon=false -> bit0=0, liveChrono bit1=1, dateDmy bit3=1 -> 0x0A
        assertEquals(0x0A, appSo[cfgOff + 0x55].toInt() and 0xFF)

        val idbOff = findU32(appSo, 0x39424449)
        assertTrue("IDB9 table must exist", idbOff >= 0)
        assertEquals(45, appBb.getInt(idbOff + 4))
        for (i in sprites.indices) {
            assertEquals(sprites[i].cf25Blob.size, appBb.getInt(idbOff + 8 + i * 12 + 4))
        }

        // 3. Verify resource.so ELF32 header, PHDRs, and SysV DT_HASH lookup for ALL 90 symbols
        verifyElf32Abi(resSo, expectedPhdrCount = 3)
        verifyResourceSysVHash(resSo, sprites)

        // 4. Verify standard N69Watchface parser recognizes the clean-room .bin cleanly
        val parsedMeta = N69Watchface.parse("clean.bin", bin)
        assertEquals(N69Watchface.Format.N69_CDAB3412, parsedMeta.format)
        assertEquals(87L, parsedMeta.faceId)
        assertTrue(parsedMeta.embeddedName.startsWith("N69_id_87_0057_"))

        System.getenv("BAND9_DUMP_BIN")?.takeIf { it.isNotBlank() }?.let { dumpPath ->
            File(dumpPath).writeBytes(bin)
        }
    }

    @Test
    fun staticModeDisablesChronoAndAnimFlagsFor1000msTimer() {
        val engineTemplate = loadEngineAsset()
        val sprites = makeEncodedSprites()
        val bin = N69CleanRoomBuilder.buildFromEncodedSprites(
            engineTemplate = engineTemplate,
            sprites = sprites,
            faceId = 91,
            displayTitle = "Minimal Static",
            inkArgb = 0xFFFFFFFF.toInt(),
            enableLiveChrono = false,
            animMode = 0,
            dateDmy = false,
        )
        val bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val appSo = bin.copyOfRange(bb.getInt(0x104), bb.getInt(0x104) + bb.getInt(0x108))
        val cfgOff = findU32(appSo, 0x39424657)
        assertEquals(0, appSo[cfgOff + 0x55].toInt() and 0xFF) // colon=0, chrono=0, dmy=0
        assertEquals(0, appSo[cfgOff + 0x56].toInt() and 0xFF) // anim_mode=0
    }

    private fun verifyElf32Abi(elf: ByteArray, expectedPhdrCount: Int) {
        val bb = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x7F.toByte(), elf[0])
        assertEquals('E'.code.toByte(), elf[1])
        assertEquals('L'.code.toByte(), elf[2])
        assertEquals('F'.code.toByte(), elf[3])
        assertEquals(3.toShort(), bb.getShort(16))         // ET_DYN
        assertEquals(40.toShort(), bb.getShort(18))        // EM_ARM
        assertEquals(0x05000400, bb.getInt(36))            // EABI5 + HardFP
        val phoff = bb.getInt(28)
        val phnum = bb.getShort(44).toInt()
        assertEquals(expectedPhdrCount, phnum)
        for (i in 0 until phnum) {
            val align = bb.getInt(phoff + i * 32 + 28)
            assertEquals("PT[$i] must have p_align=4 for Cortex-M33 SRAM", 4, align)
        }
    }

    private fun verifyResourceSysVHash(resSo: ByteArray, sprites: List<N69CleanRoomBuilder.EncodedSprite>) {
        val bb = ByteBuffer.wrap(resSo).order(ByteOrder.LITTLE_ENDIAN)
        val hashOff = 0x94
        val nbucket = bb.getInt(hashOff)
        val nchain = bb.getInt(hashOff + 4)
        assertEquals(1 + 2 * sprites.size, nchain)

        val dynsymOff = hashOff + (2 + nbucket + nchain) * 4
        val dynstrOff = dynsymOff + nchain * 16

        fun lookup(target: String): Int {
            var h = 0
            for (ch in target) {
                h = (h shl 4) + (ch.code and 0xFF)
                val g = h and 0xF0000000.toInt()
                if (g != 0) h = h xor (g ushr 24)
                h = h and g.inv()
            }
            val b = ((h.toLong() and 0xFFFFFFFFL) % nbucket.toLong()).toInt()
            var symIdx = bb.getInt(hashOff + 8 + b * 4)
            while (symIdx != 0) {
                val stName = bb.getInt(dynsymOff + symIdx * 16)
                if (readCString(resSo, dynstrOff + stName) == target) return symIdx
                symIdx = bb.getInt(hashOff + 8 + (nbucket + symIdx) * 4)
            }
            return 0
        }

        for (sp in sprites) {
            assertNotEquals("Missing ${sp.name}_map in SysV hash", 0, lookup("${sp.name}_map"))
            assertNotEquals("Missing ${sp.name} in SysV hash", 0, lookup(sp.name))
        }
    }

    private fun findU32(buf: ByteArray, value: Int): Int {
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        var off = 0
        while (off + 4 <= buf.size) {
            if (bb.getInt(off) == value) return off
            off += 4
        }
        return -1
    }

    private fun readCString(buf: ByteArray, start: Int): String {
        var end = start
        while (end < buf.size && buf[end] != 0.toByte()) end++
        return String(buf, start, end - start, Charsets.US_ASCII)
    }
}
