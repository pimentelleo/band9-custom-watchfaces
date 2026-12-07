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

    /** Pure-JVM destination transform for free zoom (`0.5f..2.5f`) and free pan (`-100..+100` %) inside a clipped region. */
    data class MediaTransform(
        val clipLeft: Int,
        val clipTop: Int,
        val clipRight: Int,
        val clipBottom: Int,
        val drawLeft: Int,
        val drawTop: Int,
        val drawRight: Int,
        val drawBottom: Int,
        val visibleViewport: GifViewport,
    ) {
        val drawWidth: Int get() = drawRight - drawLeft
        val drawHeight: Int get() = drawBottom - drawTop
    }

    fun computeMediaTransform(
        srcW: Int,
        srcH: Int,
        fitMode: PhotoLayoutConfig.FitMode,
        zoom: Float = 1.0f,
        panX: Int = 0,
        panY: Int = 0,
        dstW: Int = 172,
        dstH: Int = 320,
    ): MediaTransform {
        val sw = srcW.coerceAtLeast(1)
        val sh = srcH.coerceAtLeast(1)
        val safeZoom = zoom.coerceIn(0.5f, 2.5f)

        val regX = 0
        val regY = if (fitMode == PhotoLayoutConfig.FitMode.STAGE) STAGE_Y else 0
        val regW = if (fitMode == PhotoLayoutConfig.FitMode.STAGE) min(STAGE_W, dstW) else dstW
        val regH = if (fitMode == PhotoLayoutConfig.FitMode.STAGE) min(STAGE_H, dstH - STAGE_Y) else dstH

        val baseScale = when (fitMode) {
            PhotoLayoutConfig.FitMode.FILL, PhotoLayoutConfig.FitMode.STAGE ->
                max(regW.toFloat() / sw.toFloat(), regH.toFloat() / sh.toFloat())
            PhotoLayoutConfig.FitMode.FIT ->
                min(regW.toFloat() / sw.toFloat(), regH.toFloat() / sh.toFloat())
        }

        val drawW = (sw * baseScale * safeZoom).roundToInt().coerceAtLeast(8)
        val drawH = (sh * baseScale * safeZoom).roundToInt().coerceAtLeast(8)

        val centerX = regX + (regW - drawW) / 2f
        val centerY = regY + (regH - drawH) / 2f
        // Always guarantee responsive pan in BOTH axes (even at zoom 1.0x!) while keeping >= 50% visible
        val travelX = max(kotlin.math.abs(drawW - regW) / 2f, min(drawW, regW) * 0.5f)
        val travelY = max(kotlin.math.abs(drawH - regH) / 2f, min(drawH, regH) * 0.5f)

        val dx = (centerX + travelX * (panX.coerceIn(-100, 100) / 100f)).roundToInt()
        val dy = (centerY + travelY * (panY.coerceIn(-100, 100) / 100f)).roundToInt()

        val clipR = regX + regW
        val clipB = regY + regH
        val vx0 = max(regX, dx).coerceIn(0, dstW - 4)
        val vy0 = max(regY, dy).coerceIn(0, dstH - 4)
        val vx1 = min(clipR, dx + drawW).coerceIn(vx0 + 4, dstW)
        val vy1 = min(clipB, dy + drawH).coerceIn(vy0 + 4, dstH)

        return MediaTransform(
            clipLeft = regX,
            clipTop = regY,
            clipRight = clipR,
            clipBottom = clipB,
            drawLeft = dx,
            drawTop = dy,
            drawRight = dx + drawW,
            drawBottom = dy + drawH,
            visibleViewport = GifViewport(vx0, vy0, vx1 - vx0, vy1 - vy0),
        )
    }

    /** Pure-JVM tight animated viewport calculation for FILL, STAGE, or FIT with zoom & pan. */
    fun computeViewport(
        srcW: Int,
        srcH: Int,
        fitMode: PhotoLayoutConfig.FitMode,
        dstW: Int = 172,
        dstH: Int = 320,
        zoom: Float = 1.0f,
        panX: Int = 0,
        panY: Int = 0,
    ): GifViewport = computeMediaTransform(srcW, srcH, fitMode, zoom, panX, panY, dstW, dstH).visibleViewport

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

    /**
     * Pure-JVM border color detector:
     * - If a solid background color dominates >= 35% of the perimeter (e.g. `#000000` black-bg GIFs
     *   or solid-color artwork), returns that EXACT color so there is zero visible seam!
     * - Otherwise (natural photo), returns a darkened ambient average backdrop.
     */
    fun detectBorderBackdropArgb(argb: IntArray, w: Int, h: Int): Int {
        if (w <= 0 || h <= 0 || argb.size < w * h) return 0xFF000000.toInt()
        val buckets = HashMap<Int, IntArray>() // quantized key -> [count, rSum, gSum, bSum]
        var total = 0
        var transparentCount = 0
        var rAll = 0L
        var gAll = 0L
        var bAll = 0L

        fun samplePixel(x: Int, y: Int) {
            val px = argb[y * w + x]
            if (((px ushr 24) and 0xFF) < 128) {
                transparentCount++
                return
            }
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val key = ((r ushr 3) shl 10) or ((g ushr 3) shl 5) or (b ushr 3)
            val acc = buckets.getOrPut(key) { IntArray(4) }
            acc[0]++
            acc[1] += r
            acc[2] += g
            acc[3] += b
            rAll += r
            gAll += g
            bAll += b
            total++
        }

        val stepX = max(1, w / 16)
        val stepY = max(1, h / 16)
        for (x in 0 until w step stepX) {
            samplePixel(x, 0)
            if (h > 1) samplePixel(x, h - 1)
        }
        for (y in 0 until h step stepY) {
            samplePixel(0, y)
            if (w > 1) samplePixel(w - 1, y)
        }
        val perimeter = total + transparentCount
        // Transparent sticker / cutout GIF -> default AUTO backdrop to pure OLED/LCD black
        if (total == 0 || (perimeter > 0 && transparentCount * 100 >= perimeter * 35)) {
            return 0xFF000000.toInt()
        }

        var bestAcc: IntArray? = null
        for (acc in buckets.values) {
            if (bestAcc == null || acc[0] > bestAcc[0]) bestAcc = acc
        }
        if (bestAcc != null && bestAcc[0] * 100 >= total * 35) {
            val c = bestAcc[0]
            val r = (bestAcc[1] / c).coerceIn(0, 255)
            val g = (bestAcc[2] / c).coerceIn(0, 255)
            val b = (bestAcc[3] / c).coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val r = ((rAll / total) * 35 / 100).toInt().coerceIn(0, 64)
        val g = ((gAll / total) * 35 / 100).toInt().coerceIn(0, 64)
        val b = ((bAll / total) * 35 / 100).toInt().coerceIn(0, 68)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Converts sampled [DecodedGif] frames into crisp 172x320 Android [Bitmap]s using
     * [fitMode] (FILL / STAGE / FIT), free [zoom] (`0.5..2.5`), free [panX]/[panY] (`-100..+100`),
     * and a consistent [backdropArgb] (or exact auto-detected border color from frame 0).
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
        backdropArgb: Int? = null,
    ): List<Bitmap> {
        val sampled = gif.sampleFrames(targetFrames)
        if (sampled.isEmpty()) return emptyList()
        val resolvedBackdrop = backdropArgb
            ?: detectBorderBackdropArgb(sampled.first().argb, sampled.first().width, sampled.first().height)
        val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        return sampled.map { rf ->
            val srcBmp = Bitmap.createBitmap(rf.argb, rf.width, rf.height, Bitmap.Config.ARGB_8888)
            val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            renderFramedBitmap(canvas, srcBmp, targetW, targetH, fitMode, filterPaint, zoom, panX, panY, resolvedBackdrop)
            srcBmp.recycle()
            out
        }
    }

    /** Draws any Bitmap into a target WxH canvas using FILL, STAGE, or FIT with free zoom, free pan, and solid backdrop. */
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
        backdropArgb: Int? = null,
    ) {
        val srcW = src.width.coerceAtLeast(1)
        val srcH = src.height.coerceAtLeast(1)
        val bg = backdropArgb ?: sampleAmbientBackdrop(src)
        val tr = computeMediaTransform(srcW, srcH, fitMode, zoom, panX, panY, dstW, dstH)

        canvas.drawColor(bg or 0xFF000000.toInt())
        canvas.save()
        canvas.clipRect(tr.clipLeft, tr.clipTop, tr.clipRight, tr.clipBottom)
        canvas.drawBitmap(
            src,
            Rect(0, 0, srcW, srcH),
            Rect(tr.drawLeft, tr.drawTop, tr.drawRight, tr.drawBottom),
            paint,
        )
        canvas.restore()
    }

    private fun sampleAmbientBackdrop(bmp: Bitmap): Int {
        val w = bmp.width.coerceAtLeast(1)
        val h = bmp.height.coerceAtLeast(1)
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        return detectBorderBackdropArgb(px, w, h)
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

    internal fun downsampleCanvas(src: IntArray, sw: Int, sh: Int, dw: Int, dh: Int): IntArray {
        if (sw == dw && sh == dh) {
            val out = IntArray(src.size)
            for (i in src.indices) {
                val p = src[i]
                // Preserve full alpha transparency so transparent GIFs blend seamlessly over any backdrop color
                out[i] = if (((p ushr 24) and 0xFF) == 0) 0x00000000 else (p or 0xFF000000.toInt())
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
                var opaqueCnt = 0
                var totalCnt = 0
                for (sy in sy0 until sy1) {
                    val rowOff = sy * sw
                    for (sx in sx0 until sx1) {
                        val p = src[rowOff + sx]
                        if (((p ushr 24) and 0xFF) != 0) {
                            rSum += (p ushr 16) and 0xFF
                            gSum += (p ushr 8) and 0xFF
                            bSum += p and 0xFF
                            opaqueCnt++
                        }
                        totalCnt++
                    }
                }
                // Divide RGB by opaqueCnt (straight alpha) to avoid dark edge halos on light backdrops
                out[y * dw + x] = if (opaqueCnt > 0 && totalCnt > 0) {
                    val alpha = ((opaqueCnt * 255 + totalCnt / 2) / totalCnt).coerceIn(1, 255)
                    (alpha shl 24) or ((rSum / opaqueCnt) shl 16) or ((gSum / opaqueCnt) shl 8) or (bSum / opaqueCnt)
                } else {
                    0x00000000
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
