package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin GIF87a / GIF89a decoder with full LZW decompression, disposal modes 0..3,
 * transparency, 4-pass interlacing, variable frame-delay timeline sampling, and
 * memory-safe downscaling for Xiaomi Smart Band 9 Active (172x320) GIF watchfaces.
 *
 * Core decoding (`decode`) uses zero Android framework types so it is 100% JVM unit-testable.
 */
object GifFrameExtractor {

    const val MAX_INPUT_BYTES = 24 * 1024 * 1024 // 24 MB safety cap
    const val MAX_BAND_GIF_FRAMES = 12
    const val DEFAULT_BAND_GIF_FRAMES = 8
    const val MIN_PERIOD_MS = 60
    const val MAX_PERIOD_MS = 500
    const val STAGE_Y = 12
    const val STAGE_W = 172
    const val STAGE_H = 184

    /** Tight bounding rectangle on the 172x320 Band 9 Active LCD occupied by animated GIF frames. */
    data class GifViewport(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
    ) {
        val isFullScreen: Boolean get() = x == 0 && y == 0 && width == 172 && height == 320
    }

    /** Pure-JVM viewport calculation for FILL (172x320), STAGE (172x184), or FIT (exact centered rect). */
    fun computeViewport(
        srcW: Int,
        srcH: Int,
        fitMode: PhotoLayoutConfig.FitMode,
        dstW: Int = 172,
        dstH: Int = 320,
    ): GifViewport = when (fitMode) {
        PhotoLayoutConfig.FitMode.FILL -> GifViewport(0, 0, dstW, dstH)
        PhotoLayoutConfig.FitMode.STAGE -> GifViewport(0, STAGE_Y, min(STAGE_W, dstW), min(STAGE_H, dstH - STAGE_Y))
        PhotoLayoutConfig.FitMode.FIT -> {
            val safeW = srcW.coerceAtLeast(1)
            val safeH = srcH.coerceAtLeast(1)
            val srcRatio = safeW.toFloat() / safeH.toFloat()
            val dstRatio = dstW.toFloat() / dstH.toFloat()
            val drawW: Int
            val drawH: Int
            if (srcRatio > dstRatio) {
                drawW = dstW
                drawH = (dstW / srcRatio).roundToInt().coerceIn(8, dstH)
            } else {
                drawH = dstH
                drawW = (dstH * srcRatio).roundToInt().coerceIn(8, dstW)
            }
            val dx = ((dstW - drawW) / 2).coerceIn(0, dstW - drawW)
            val dy = ((dstH - drawH) / 2).coerceIn(0, dstH - drawH)
            GifViewport(dx, dy, drawW, drawH)
        }
    }

    data class RawFrame(
        val width: Int,
        val height: Int,
        val argb: IntArray,
        val delayMs: Int,
    )

    data class DecodedGif(
        val sourceWidth: Int,
        val sourceHeight: Int,
        val sourceFrameCount: Int,
        val totalDurationMs: Int,
        val frames: List<RawFrame>,
    ) {
        val isAnimated: Boolean get() = frames.size > 1

        /** Samples `targetCount` frames evenly across the cached timeline. */
        fun sampleFrames(targetCount: Int): List<RawFrame> {
            if (frames.isEmpty()) return emptyList()
            val clamped = targetCount.coerceIn(1, min(MAX_BAND_GIF_FRAMES, frames.size))
            if (clamped == frames.size) return frames
            if (clamped == 1) return listOf(frames.first())
            val result = ArrayList<RawFrame>(clamped)
            for (i in 0 until clamped) {
                val idx = ((i.toLong() * frames.size) / clamped).toInt().coerceIn(0, frames.lastIndex)
                result.add(frames[idx])
            }
            return result
        }

        /** Suggested per-frame period (ms) to match the original GIF's real playback speed. */
        fun suggestedPeriodMs(targetCount: Int): Int {
            val n = targetCount.coerceIn(2, min(MAX_BAND_GIF_FRAMES, max(2, frames.size)))
            val raw = if (totalDurationMs > 0) totalDurationMs / n else 180
            return ((raw + 10) / 20 * 20).coerceIn(MIN_PERIOD_MS, MAX_PERIOD_MS)
        }
    }

    /** Returns true if the byte stream begins with the GIF87a or GIF89a signature. */
    fun isGif(data: ByteArray): Boolean {
        if (data.size < 14) return false
        val g = data[0] == 'G'.code.toByte()
        val i = data[1] == 'I'.code.toByte()
        val f = data[2] == 'F'.code.toByte()
        val eight = data[3] == '8'.code.toByte()
        val ver = data[4] == '7'.code.toByte() || data[4] == '9'.code.toByte()
        val a = data[5] == 'a'.code.toByte()
        return g && i && f && eight && ver && a
    }

    /**
     * Decodes a GIF87a/89a byte array into up to [maxCapturedFrames] evenly timed ARGB frames,
     * downscaled so the longest edge never exceeds [maxEdgePx].
     */
    fun decode(
        data: ByteArray,
        maxCapturedFrames: Int = 24,
        maxEdgePx: Int = 344,
    ): DecodedGif {
        require(isGif(data)) { "Arquivo não é um GIF válido (assinatura GIF87a/GIF89a ausente)." }
        require(data.size <= MAX_INPUT_BYTES) { "GIF muito grande (limite de 24 MB)." }

        val w = u16(data, 6)
        val h = u16(data, 8)
        require(w in 1..4096 && h in 1..4096) { "Dimensões de GIF inválidas: ${w}x${h}" }
        require(w.toLong() * h.toLong() <= 8_000_000L) {
            "Resolução do GIF muito alta (${w}x${h}). Use um GIF de até ~2800px."
        }

        // Pass 1: fast structural scan (no LZW decode) to measure total frames & timeline delays
        val frameDelays = scanFrameDelays(data)
        require(frameDelays.isNotEmpty()) { "Nenhum quadro encontrado no arquivo GIF." }
        val totalDurationMs = frameDelays.sum().coerceAtLeast(frameDelays.size * 100)
        val captureIndices = selectTimeSampledIndices(frameDelays, maxCapturedFrames.coerceIn(1, 48))

        // Pass 2: full LZW + disposal compositing, capturing only the selected indices
        var pos = 13
        val packed = data[10].toInt() and 0xFF
        val hasGct = (packed and 0x80) != 0
        val gctSize = if (hasGct) 1 shl ((packed and 0x07) + 1) else 0
        val bgIndex = data[11].toInt() and 0xFF
        val gct = if (hasGct) {
            val tbl = readColorTable(data, pos, gctSize)
            pos += gctSize * 3
            tbl
        } else {
            IntArray(256) { 0xFF000000.toInt() }
        }

        val pixelCount = w * h
        val canvas = IntArray(pixelCount)
        var prevCanvas: IntArray? = null
        val captured = ArrayList<RawFrame>(captureIndices.size)

        var disposal = 0
        var hasTrans = false
        var transIdx = -1
        var delayMs = 100
        var frameIdx = 0

        val (outW, outH) = computeScaledSize(w, h, maxEdgePx.coerceAtLeast(64))

        while (pos < data.size) {
            val block = data[pos++].toInt() and 0xFF
            when (block) {
                0x3B -> break // GIF Trailer
                0x21 -> {     // Extension
                    if (pos >= data.size) break
                    val label = data[pos++].toInt() and 0xFF
                    if (label == 0xF9 && pos + 5 <= data.size) {
                        val sz = data[pos++].toInt() and 0xFF
                        if (sz >= 4 && pos + sz <= data.size) {
                            val gceFlags = data[pos].toInt() and 0xFF
                            disposal = (gceFlags ushr 2) and 0x07
                            hasTrans = (gceFlags and 0x01) != 0
                            val delayCs = u16(data, pos + 1)
                            delayMs = if (delayCs <= 1) 100 else delayCs * 10
                            transIdx = data[pos + 3].toInt() and 0xFF
                        }
                        pos += sz
                        pos = skipSubBlocks(data, pos)
                    } else {
                        pos = skipSubBlocks(data, pos)
                    }
                }
                0x2C -> { // Image Descriptor
                    if (pos + 9 > data.size) break
                    val left = u16(data, pos)
                    val top = u16(data, pos + 2)
                    val iw = u16(data, pos + 4)
                    val ih = u16(data, pos + 6)
                    val imgFlags = data[pos + 8].toInt() and 0xFF
                    pos += 9

                    val hasLct = (imgFlags and 0x80) != 0
                    val interlaced = (imgFlags and 0x40) != 0
                    val lctSize = if (hasLct) 1 shl ((imgFlags and 0x07) + 1) else 0
                    val colorTable = if (hasLct) {
                        val tbl = readColorTable(data, pos, lctSize)
                        pos += lctSize * 3
                        tbl
                    } else {
                        gct
                    }

                    if (pos >= data.size) break
                    val minCodeSize = data[pos++].toInt() and 0xFF
                    val (lzwData, nextPos) = readSubBlocks(data, pos)
                    pos = nextPos

                    // Save previous canvas if disposal == 3 (Restore to Previous)
                    if (disposal == 3) {
                        if (prevCanvas == null) prevCanvas = IntArray(pixelCount)
                        System.arraycopy(canvas, 0, prevCanvas, 0, pixelCount)
                    }

                    val expectedPixels = iw * ih
                    if (expectedPixels > 0 && minCodeSize in 2..11) {
                        val indices = decodeLzw(lzwData, minCodeSize, expectedPixels)
                        blitFrame(
                            canvas = canvas,
                            canvasW = w,
                            canvasH = h,
                            indices = indices,
                            left = left,
                            top = top,
                            iw = iw,
                            ih = ih,
                            interlaced = interlaced,
                            colorTable = colorTable,
                            hasTrans = hasTrans,
                            transIdx = transIdx,
                        )
                    }

                    if (frameIdx in captureIndices) {
                        val snap = downsampleCanvas(canvas, w, h, outW, outH)
                        captured.add(RawFrame(outW, outH, snap, delayMs))
                    }

                    // Apply post-frame disposal
                    when (disposal) {
                        2 -> { // Restore sub-rect to background / transparent
                            val fill = if (hasTrans) 0x00000000 else {
                                if (bgIndex in gct.indices) gct[bgIndex] else 0xFF000000.toInt()
                            }
                            val yEnd = min(h, top + ih)
                            val xEnd = min(w, left + iw)
                            for (yy in max(0, top) until yEnd) {
                                val rowOff = yy * w
                                for (xx in max(0, left) until xEnd) {
                                    canvas[rowOff + xx] = fill
                                }
                            }
                        }
                        3 -> { // Restore to previous
                            if (prevCanvas != null) {
                                System.arraycopy(prevCanvas, 0, canvas, 0, pixelCount)
                            }
                        }
                    }

                    // Reset GCE for next frame
                    disposal = 0
                    hasTrans = false
                    transIdx = -1
                    delayMs = 100
                    frameIdx++
                }
                0x00 -> Unit // Padding byte
                else -> break
            }
        }

        require(captured.isNotEmpty()) { "Falha ao decodificar os quadros do GIF." }
        return DecodedGif(
            sourceWidth = w,
            sourceHeight = h,
            sourceFrameCount = max(frameIdx, captured.size),
            totalDurationMs = totalDurationMs,
            frames = captured,
        )
    }

    /** Pure-JVM source crop window for zoom (`1.0f..2.5f`) and pan (`-100..+100` %). */
    data class CropBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    fun computeSourceCropBox(
        srcW: Int,
        srcH: Int,
        dstRatio: Float,
        zoom: Float = 1.0f,
        panX: Int = 0,
        panY: Int = 0,
    ): CropBox {
        val sw = srcW.coerceAtLeast(1)
        val sh = srcH.coerceAtLeast(1)
        val srcRatio = sw.toFloat() / sh.toFloat()
        val safeZoom = zoom.coerceIn(1.0f, 2.5f)
        val baseW: Float
        val baseH: Float
        if (srcRatio > dstRatio) {
            baseH = sh.toFloat()
            baseW = sh * dstRatio
        } else {
            baseW = sw.toFloat()
            baseH = sw / dstRatio
        }
        val cropW = (baseW / safeZoom).roundToInt().coerceIn(1, sw)
        val cropH = (baseH / safeZoom).roundToInt().coerceIn(1, sh)
        val maxOffX = (sw - cropW).coerceAtLeast(0)
        val maxOffY = (sh - cropH).coerceAtLeast(0)
        val fx = (panX.coerceIn(-100, 100) + 100) / 200f
        val fy = (panY.coerceIn(-100, 100) + 100) / 200f
        val x0 = (maxOffX * fx).roundToInt().coerceIn(0, maxOffX)
        val y0 = (maxOffY * fy).roundToInt().coerceIn(0, maxOffY)
        return CropBox(x0, y0, x0 + cropW, y0 + cropH)
    }

    /**
     * Converts sampled [DecodedGif] frames into crisp 172x320 Android [Bitmap]s using
     * [fitMode] (FILL / STAGE / FIT) plus optional [zoom] (`1.0..2.5`) and [panX]/[panY] (`-100..+100`).
     */
    fun renderBandFrames(
        gif: DecodedGif,
        targetFrames: Int,
        fitMode: PhotoLayoutConfig.FitMode = PhotoLayoutConfig.FitMode.FILL,
        targetW: Int = 172,
        targetH: Int = 320,
        zoom: Float = 1.0f,
        panX: Int = 0,
        panY: Int = 0,
    ): List<Bitmap> {
        val sampled = gif.sampleFrames(targetFrames)
        val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        return sampled.map { rf ->
            val srcBmp = Bitmap.createBitmap(rf.argb, rf.width, rf.height, Bitmap.Config.ARGB_8888)
            val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            renderFramedBitmap(canvas, srcBmp, targetW, targetH, fitMode, filterPaint, zoom, panX, panY)
            srcBmp.recycle()
            out
        }
    }

    /** Draws any Bitmap into a target WxH canvas using FILL (full-screen), STAGE (172x184), or FIT (letterboxed), with zoom & pan. */
    fun renderFramedBitmap(
        canvas: Canvas,
        src: Bitmap,
        dstW: Int,
        dstH: Int,
        fitMode: PhotoLayoutConfig.FitMode,
        paint: Paint = Paint(Paint.FILTER_BITMAP_FLAG),
        zoom: Float = 1.0f,
        panX: Int = 0,
        panY: Int = 0,
    ) {
        val srcW = src.width.coerceAtLeast(1)
        val srcH = src.height.coerceAtLeast(1)

        when (fitMode) {
            PhotoLayoutConfig.FitMode.FILL -> {
                val box = computeSourceCropBox(srcW, srcH, dstW.toFloat() / dstH.toFloat(), zoom, panX, panY)
                canvas.drawColor(0xFF000000.toInt())
                canvas.drawBitmap(src, Rect(box.left, box.top, box.right, box.bottom), Rect(0, 0, dstW, dstH), paint)
            }
            PhotoLayoutConfig.FitMode.STAGE -> {
                val vp = computeViewport(srcW, srcH, fitMode, dstW, dstH)
                canvas.drawColor(sampleAmbientBackdrop(src))
                val box = computeSourceCropBox(srcW, srcH, vp.width.toFloat() / vp.height.toFloat(), zoom, panX, panY)
                canvas.drawBitmap(src, Rect(box.left, box.top, box.right, box.bottom), Rect(vp.x, vp.y, vp.x + vp.width, vp.y + vp.height), paint)
            }
            PhotoLayoutConfig.FitMode.FIT -> {
                val vp = computeViewport(srcW, srcH, fitMode, dstW, dstH)
                canvas.drawColor(sampleAmbientBackdrop(src))
                val safeZoom = zoom.coerceIn(1.0f, 2.5f)
                val box = if (safeZoom > 1.01f) {
                    computeSourceCropBox(srcW, srcH, srcW.toFloat() / srcH.toFloat(), safeZoom, panX, panY)
                } else {
                    CropBox(0, 0, srcW, srcH)
                }
                canvas.drawBitmap(src, Rect(box.left, box.top, box.right, box.bottom), Rect(vp.x, vp.y, vp.x + vp.width, vp.y + vp.height), paint)
            }
        }
    }

    private fun sampleAmbientBackdrop(bmp: Bitmap): Int {
        val w = bmp.width.coerceAtLeast(1)
        val h = bmp.height.coerceAtLeast(1)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        val stepX = max(1, w / 8)
        val stepY = max(1, h / 8)
        for (x in 0 until w step stepX) {
            for (y in intArrayOf(0, h - 1)) {
                val px = bmp.getPixel(x, y)
                if (((px ushr 24) and 0xFF) >= 128) {
                    rSum += (px ushr 16) and 0xFF
                    gSum += (px ushr 8) and 0xFF
                    bSum += px and 0xFF
                    count++
                }
            }
        }
        for (y in 0 until h step stepY) {
            for (x in intArrayOf(0, w - 1)) {
                val px = bmp.getPixel(x, y)
                if (((px ushr 24) and 0xFF) >= 128) {
                    rSum += (px ushr 16) and 0xFF
                    gSum += (px ushr 8) and 0xFF
                    bSum += px and 0xFF
                    count++
                }
            }
        }
        if (count == 0L) return 0xFF0A0D12.toInt()
        val r = ((rSum / count) * 30 / 100).toInt().coerceIn(4, 52)
        val g = ((gSum / count) * 30 / 100).toInt().coerceIn(4, 52)
        val b = ((bSum / count) * 30 / 100).toInt().coerceIn(4, 56)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun scanFrameDelays(data: ByteArray): List<Int> {
        val delays = ArrayList<Int>()
        var pos = 13
        val packed = data[10].toInt() and 0xFF
        if ((packed and 0x80) != 0) {
            pos += (1 shl ((packed and 0x07) + 1)) * 3
        }
        var curDelay = 100
        while (pos < data.size) {
            val block = data[pos++].toInt() and 0xFF
            when (block) {
                0x3B -> break
                0x21 -> {
                    if (pos >= data.size) break
                    val label = data[pos++].toInt() and 0xFF
                    if (label == 0xF9 && pos + 5 <= data.size) {
                        val sz = data[pos++].toInt() and 0xFF
                        if (sz >= 4 && pos + sz <= data.size) {
                            val cs = u16(data, pos + 1)
                            curDelay = if (cs <= 1) 100 else cs * 10
                        }
                        pos += sz
                        pos = skipSubBlocks(data, pos)
                    } else {
                        pos = skipSubBlocks(data, pos)
                    }
                }
                0x2C -> {
                    if (pos + 9 > data.size) break
                    val flags = data[pos + 8].toInt() and 0xFF
                    pos += 9
                    if ((flags and 0x80) != 0) {
                        pos += (1 shl ((flags and 0x07) + 1)) * 3
                    }
                    if (pos >= data.size) break
                    pos++ // LZW minimum code size
                    pos = skipSubBlocks(data, pos)
                    delays.add(curDelay)
                    curDelay = 100
                }
                0x00 -> Unit
                else -> break
            }
        }
        return delays
    }

    internal fun selectTimeSampledIndices(delaysMs: List<Int>, maxCaptured: Int): Set<Int> {
        val n = delaysMs.size
        if (n <= maxCaptured) return (0 until n).toSet()
        val total = delaysMs.sum().coerceAtLeast(n)
        val out = LinkedHashSet<Int>(maxCaptured)
        var cum = 0
        val starts = IntArray(n)
        for (i in 0 until n) {
            starts[i] = cum
            cum += delaysMs[i].coerceAtLeast(1)
        }
        for (k in 0 until maxCaptured) {
            val targetTime = (k.toLong() * total) / maxCaptured
            var lo = 0
            var hi = n - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (starts[mid] <= targetTime) lo = mid else hi = mid - 1
            }
            out.add(lo)
        }
        return out
    }

    private fun computeScaledSize(w: Int, h: Int, maxEdge: Int): Pair<Int, Int> {
        val longest = max(w, h)
        if (longest <= maxEdge) return w to h
        val scale = maxEdge.toFloat() / longest.toFloat()
        return max(1, (w * scale).roundToInt()) to max(1, (h * scale).roundToInt())
    }

    private fun downsampleCanvas(src: IntArray, sw: Int, sh: Int, dw: Int, dh: Int): IntArray {
        if (sw == dw && sh == dh) {
            val out = IntArray(src.size)
            for (i in src.indices) {
                val p = src[i]
                // Ensure opaque pixels (composite transparent over black)
                out[i] = if (((p ushr 24) and 0xFF) == 0) 0xFF000000.toInt() else (p or 0xFF000000.toInt())
            }
            return out
        }
        val out = IntArray(dw * dh)
        val xRatio = sw.toFloat() / dw.toFloat()
        val yRatio = sh.toFloat() / dh.toFloat()
        for (y in 0 until dh) {
            val sy0 = (y * yRatio).toInt().coerceIn(0, sh - 1)
            val sy1 = max(sy0 + 1, ((y + 1) * yRatio).toInt()).coerceAtMost(sh)
            for (x in 0 until dw) {
                val sx0 = (x * xRatio).toInt().coerceIn(0, sw - 1)
                val sx1 = max(sx0 + 1, ((x + 1) * xRatio).toInt()).coerceAtMost(sw)
                var rSum = 0
                var gSum = 0
                var bSum = 0
                var cnt = 0
                for (sy in sy0 until sy1) {
                    val rowOff = sy * sw
                    for (sx in sx0 until sx1) {
                        val p = src[rowOff + sx]
                        if (((p ushr 24) and 0xFF) != 0) {
                            rSum += (p ushr 16) and 0xFF
                            gSum += (p ushr 8) and 0xFF
                            bSum += p and 0xFF
                        }
                        cnt++
                    }
                }
                out[y * dw + x] = if (cnt > 0) {
                    (0xFF shl 24) or ((rSum / cnt) shl 16) or ((gSum / cnt) shl 8) or (bSum / cnt)
                } else {
                    0xFF000000.toInt()
                }
            }
        }
        return out
    }

    private fun blitFrame(
        canvas: IntArray,
        canvasW: Int,
        canvasH: Int,
        indices: ByteArray,
        left: Int,
        top: Int,
        iw: Int,
        ih: Int,
        interlaced: Boolean,
        colorTable: IntArray,
        hasTrans: Boolean,
        transIdx: Int,
    ) {
        val passStarts = if (interlaced) intArrayOf(0, 4, 2, 1) else intArrayOf(0)
        val passSteps = if (interlaced) intArrayOf(8, 8, 4, 2) else intArrayOf(1)
        var srcRow = 0
        for (pass in passStarts.indices) {
            var y = passStarts[pass]
            val step = passSteps[pass]
            while (y < ih) {
                val dstY = top + y
                if (dstY in 0 until canvasH) {
                    val dstRowOff = dstY * canvasW
                    val srcRowOff = srcRow * iw
                    for (x in 0 until iw) {
                        val dstX = left + x
                        if (dstX !in 0 until canvasW) continue
                        val ci = indices[srcRowOff + x].toInt() and 0xFF
                        if (hasTrans && ci == transIdx) continue
                        if (ci < colorTable.size) {
                            canvas[dstRowOff + dstX] = colorTable[ci]
                        }
                    }
                }
                srcRow++
                y += step
            }
        }
    }

    private fun decodeLzw(encoded: ByteArray, minCodeSize: Int, pixelCount: Int): ByteArray {
        val out = ByteArray(pixelCount)
        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        val maxStack = 4096

        val prefix = IntArray(maxStack)
        val suffix = ByteArray(maxStack)
        val stack = ByteArray(maxStack + 1)

        var codeSize = minCodeSize + 1
        var codeMask = (1 shl codeSize) - 1
        var available = clearCode + 2
        var oldCode = -1
        var first = 0

        for (i in 0 until clearCode) {
            prefix[i] = 0
            suffix[i] = i.toByte()
        }

        var bitBuf = 0
        var bitsInBuf = 0
        var bytePos = 0
        var outPos = 0
        var stackTop = 0

        while (outPos < pixelCount) {
            if (stackTop == 0) {
                while (bitsInBuf < codeSize && bytePos < encoded.size) {
                    bitBuf = bitBuf or ((encoded[bytePos++].toInt() and 0xFF) shl bitsInBuf)
                    bitsInBuf += 8
                }
                if (bitsInBuf < codeSize) break
                val code = bitBuf and codeMask
                bitBuf = bitBuf ushr codeSize
                bitsInBuf -= codeSize

                if (code == clearCode) {
                    codeSize = minCodeSize + 1
                    codeMask = (1 shl codeSize) - 1
                    available = clearCode + 2
                    oldCode = -1
                    continue
                }
                if (code == eoiCode) break
                if (oldCode == -1) {
                    if (code >= clearCode) break
                    out[outPos++] = suffix[code]
                    oldCode = code
                    first = code
                    continue
                }

                val inCode = code
                var cur = code
                if (cur >= available) {
                    if (cur > available || stackTop >= maxStack) break
                    stack[stackTop++] = first.toByte()
                    cur = oldCode
                }
                while (cur >= clearCode && stackTop < maxStack) {
                    stack[stackTop++] = suffix[cur]
                    cur = prefix[cur]
                }
                first = suffix[cur].toInt() and 0xFF
                if (stackTop < maxStack) {
                    stack[stackTop++] = first.toByte()
                }
                if (available < maxStack) {
                    prefix[available] = oldCode
                    suffix[available] = first.toByte()
                    available++
                    if ((available and codeMask) == 0 && available < maxStack) {
                        codeSize++
                        codeMask += available
                    }
                }
                oldCode = inCode
            }
            if (stackTop > 0) {
                out[outPos++] = stack[--stackTop]
            }
        }
        return out
    }

    private fun readColorTable(data: ByteArray, offset: Int, count: Int): IntArray {
        val tbl = IntArray(count)
        var p = offset
        for (i in 0 until count) {
            if (p + 2 >= data.size) break
            val r = data[p].toInt() and 0xFF
            val g = data[p + 1].toInt() and 0xFF
            val b = data[p + 2].toInt() and 0xFF
            tbl[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            p += 3
        }
        return tbl
    }

    private fun readSubBlocks(data: ByteArray, start: Int): Pair<ByteArray, Int> {
        var pos = start
        // Measure total payload bytes first for single allocation
        var scan = start
        var total = 0
        while (scan < data.size) {
            val len = data[scan++].toInt() and 0xFF
            if (len == 0) break
            val avail = min(len, data.size - scan)
            total += avail
            scan += avail
        }
        val out = ByteArray(total)
        var dst = 0
        while (pos < data.size) {
            val len = data[pos++].toInt() and 0xFF
            if (len == 0) break
            val avail = min(len, data.size - pos)
            System.arraycopy(data, pos, out, dst, avail)
            dst += avail
            pos += avail
        }
        return out to pos
    }

    private fun skipSubBlocks(data: ByteArray, start: Int): Int {
        var pos = start
        while (pos < data.size) {
            val len = data[pos++].toInt() and 0xFF
            if (len == 0) break
            pos = min(data.size, pos + len)
        }
        return pos
    }

    private fun u16(data: ByteArray, off: Int): Int =
        (data[off].toInt() and 0xFF) or ((data[off + 1].toInt() and 0xFF) shl 8)
}
