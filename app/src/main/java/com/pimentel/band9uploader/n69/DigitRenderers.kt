package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.pimentel.band9uploader.n69.WatchfaceThemes.DigitStyle

/**
 * Bespoke digit, label, and battery sprite renderers for all 10 Band 9 Active watchface themes.
 * Uses crisp pixel-aligned geometry (zero anti-aliasing smear) so LVGL cf=5/cf=25 textures stay razor sharp.
 */
object DigitRenderers {

    private val SEG_MAP = mapOf(
        0 to "ABCDEF",
        1 to "BC",
        2 to "ABDEG",
        3 to "ABCDG",
        4 to "BCFG",
        5 to "ACDFG",
        6 to "ACDEFG",
        7 to "ABC",
        8 to "ABCDEFG",
        9 to "ABCDFG",
    )

    // 5x7 crisp bitmap digit patterns for Dot-Matrix & 8-bit Pixel Arcade
    private val GRID_5X9_DIGITS = mapOf(
        0 to listOf("01110", "10001", "10001", "10011", "10101", "11001", "10001", "10001", "01110"),
        1 to listOf("00100", "01100", "10100", "00100", "00100", "00100", "00100", "00100", "11111"),
        2 to listOf("01110", "10001", "00001", "00001", "00110", "01000", "10000", "10000", "11111"),
        3 to listOf("01110", "10001", "00001", "00001", "00110", "00001", "00001", "10001", "01110"),
        4 to listOf("00010", "00110", "01010", "10010", "10010", "11111", "00010", "00010", "00010"),
        5 to listOf("11111", "10000", "10000", "11110", "00001", "00001", "00001", "10001", "01110"),
        6 to listOf("01110", "10001", "10000", "11110", "10001", "10001", "10001", "10001", "01110"),
        7 to listOf("11111", "00001", "00001", "00010", "00100", "00100", "01000", "01000", "01000"),
        8 to listOf("01110", "10001", "10001", "10001", "01110", "10001", "10001", "10001", "01110"),
        9 to listOf("01110", "10001", "10001", "10001", "01111", "00001", "00001", "10001", "01110"),
    )

    private val PIXEL_5X7_DIGITS = mapOf(
        0 to listOf("01110", "11011", "11011", "11011", "11011", "11011", "01110"),
        1 to listOf("00110", "01110", "00110", "00110", "00110", "00110", "01111"),
        2 to listOf("01110", "11011", "00011", "00110", "01100", "11000", "11111"),
        3 to listOf("11110", "00011", "00011", "01110", "00011", "00011", "11110"),
        4 to listOf("11011", "11011", "11011", "11111", "00011", "00011", "00011"),
        5 to listOf("11111", "11000", "11110", "00011", "00011", "11011", "01110"),
        6 to listOf("01110", "11000", "11110", "11011", "11011", "11011", "01110"),
        7 to listOf("11111", "00011", "00110", "00110", "01100", "01100", "01100"),
        8 to listOf("01110", "11011", "11011", "01110", "11011", "11011", "01110"),
        9 to listOf("01110", "11011", "11011", "01111", "00011", "00011", "01110"),
    )

    private val WEEKDAY_PTBR = arrayOf("DOM", "SEG", "TER", "QUA", "QUI", "SEX", "SAB")

    private val WDAY_FONT_5X7 = mapOf(
        'A' to listOf("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
        'B' to listOf("11110", "10001", "10001", "11110", "10001", "10001", "11110"),
        'D' to listOf("11110", "10001", "10001", "10001", "10001", "10001", "11110"),
        'E' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
        'G' to listOf("01110", "10001", "10000", "10111", "10001", "10001", "01110"),
        'I' to listOf("01110", "00100", "00100", "00100", "00100", "00100", "01110"),
        'M' to listOf("10001", "11011", "10101", "10101", "10001", "10001", "10001"),
        'O' to listOf("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
        'Q' to listOf("01110", "10001", "10001", "10001", "10101", "10010", "01101"),
        'R' to listOf("11110", "10001", "10001", "11110", "10100", "10010", "10001"),
        'S' to listOf("01111", "10000", "10000", "01110", "00001", "00001", "11110"),
        'T' to listOf("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
        'U' to listOf("10001", "10001", "10001", "10001", "10001", "10001", "01110"),
        'X' to listOf("10001", "10001", "01010", "00100", "01010", "10001", "10001"),
    )

    /**
     * Render a crisp 38x14 PT-BR weekday sprite ("DOM".."SÁB") tailored to the theme's DigitStyle.
     * Updated only once every 24 hours by Engine v3 (zero watch battery cost!).
     */
    fun renderWeekdaySprite(
        style: DigitStyle,
        dayIndex: Int,
        ink: Int,
        accent: Int,
        shadow: Int?,
        outline: Int? = null,
    ): Bitmap {
        val w = 38
        val h = 14
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; this.style = Paint.Style.FILL }
        val label = WEEKDAY_PTBR[dayIndex.coerceIn(0, 6)]
        val textCol = if (dayIndex == 0) accent else ink

        // Subtle themed framing/decoration
        when (style) {
            DigitStyle.DECO_DOUBLE -> {
                p.color = accent
                c.drawRect(2f, 1f, 36f, 2f, p)
                c.drawRect(2f, 12f, 36f, 13f, p)
            }
            DigitStyle.STENCIL_MIL, DigitStyle.CYBER_ANGULAR, DigitStyle.CRT_MONO -> {
                p.color = accent
                c.drawRect(1f, 2f, 3f, 12f, p); c.drawRect(3f, 2f, 5f, 3f, p); c.drawRect(3f, 11f, 5f, 12f, p)
                c.drawRect(35f, 2f, 37f, 12f, p); c.drawRect(33f, 2f, 35f, 3f, p); c.drawRect(33f, 11f, 35f, 12f, p)
            }
            DigitStyle.DOT_MATRIX -> {
                p.color = accent
                c.drawCircle(4f, 7f, 1.5f, p)
            }
            else -> {
                p.color = accent
                c.drawRect(2f, 4f, 4f, 10f, p)
            }
        }

        // 3 characters * 5px + 2 * 2px gaps = 19px wide, centered at x=10 (or 11 when left pip exists)
        val startX = if (style == DigitStyle.DECO_DOUBLE || style == DigitStyle.STENCIL_MIL ||
            style == DigitStyle.CYBER_ANGULAR || style == DigitStyle.CRT_MONO) 9 else 10
        val startY = 4

        for (ci in label.indices) {
            val glyph = WDAY_FONT_5X7[label[ci]] ?: continue
            val gx = startX + ci * 7
            // Crisp acute accent mark above 'A' in SÁB
            if (dayIndex == 6 && ci == 1) {
                if (shadow != null) {
                    p.color = shadow
                    c.drawRect((gx + 3).toFloat(), 2f, (gx + 5).toFloat(), 3f, p)
                }
                p.color = textCol
                c.drawRect((gx + 2).toFloat(), 1f, (gx + 4).toFloat(), 2f, p)
                c.drawRect((gx + 1).toFloat(), 2f, (gx + 3).toFloat(), 3f, p)
            }
            for (r in glyph.indices) {
                for (col in glyph[r].indices) {
                    if (glyph[r][col] != '1') continue
                    val px = gx + col
                    val py = startY + r
                    if (shadow != null && outline == null && px + 1 < w && py + 1 < h) {
                        bmp.setPixel(px + 1, py + 1, shadow)
                    }
                    bmp.setPixel(px, py, textCol)
                }
            }
        }
        return if (outline != null) applyCrispOutline(bmp, outline, radius = 1) else bmp
    }

    /**
     * Applies a pixel-crisp 8-neighbor solid outline around opaque glyph pixels.
     * Zero anti-alias smear so LVGL cf=25 sprites stay razor-sharp over photos & GIFs.
     */
    fun applyCrispOutline(src: Bitmap, outlineArgb: Int, radius: Int = 1): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val out = px.copyOf()
        val solidOutline = outlineArgb or 0xFF000000.toInt()
        val r = radius.coerceIn(1, 2)
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                if (((px[rowOff + x] ushr 24) and 0xFF) >= 8) continue
                var hit = false
                val yMin = maxOf(0, y - r)
                val yMax = minOf(h - 1, y + r)
                val xMin = maxOf(0, x - r)
                val xMax = minOf(w - 1, x + r)
                outer@ for (ny in yMin..yMax) {
                    val nRow = ny * w
                    for (nx in xMin..xMax) {
                        if (r == 2 && kotlin.math.abs(nx - x) == 2 && kotlin.math.abs(ny - y) == 2) continue
                        if (((px[nRow + nx] ushr 24) and 0xFF) >= 8) {
                            hit = true
                            break@outer
                        }
                    }
                }
                if (hit) out[rowOff + x] = solidOutline
            }
        }
        val res = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        res.setPixels(out, 0, w, 0, 0, w, h)
        return res
    }

    /**
     * Renders any digit (0..9) using a user-imported `.ttf`/`.otf` [Typeface] at 2x supersampling
     * with clean binary alpha thresholding so LVGL cf=25 sprites look crisp on Band 9 Active LCD.
     */
    fun renderCustomTypefaceDigit(
        typeface: Typeface,
        digit: Int,
        width: Int,
        height: Int,
        ink: Int,
        shadow: Int?,
        outline: Int?,
    ): Bitmap {
        val text = digit.coerceIn(0, 9).toString()
        val pad = if (outline != null) 2 else 1
        val targetW = (width - pad * 2 - 2).coerceAtLeast(4).toFloat()
        val targetH = (height - pad * 2 - 2).coerceAtLeast(6).toFloat()

        // Binary-search exact font size against "8" so all 10 digits share uniform visual height
        val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textAlign = Paint.Align.LEFT
        }
        val bounds = Rect()
        var lo = 6f
        var hi = height * 2.2f
        for (iter in 0 until 10) {
            val mid = (lo + hi) * 0.5f
            probe.textSize = mid
            probe.getTextBounds("8", 0, 1, bounds)
            val bw = bounds.width().coerceAtLeast(1).toFloat()
            val bh = bounds.height().coerceAtLeast(1).toFloat()
            if (bw <= targetW && bh <= targetH) lo = mid else hi = mid
        }
        // Also ensure this specific digit fits horizontally (e.g. wide "0" or "4")
        probe.textSize = lo
        probe.getTextBounds(text, 0, 1, bounds)
        if (bounds.width() > targetW && bounds.width() > 0) {
            lo *= (targetW / bounds.width().toFloat())
            probe.textSize = lo
            probe.getTextBounds(text, 0, 1, bounds)
        }

        // Render at 2x supersampling, then threshold alpha cleanly to remove fuzzy cf=25 fringes
        val ss = 2
        val hiBmp = Bitmap.createBitmap(width * ss, height * ss, Bitmap.Config.ARGB_8888)
        val hc = Canvas(hiBmp)
        probe.textSize = lo * ss
        probe.color = 0xFFFFFFFF.toInt()
        probe.getTextBounds(text, 0, 1, bounds)
        val drawX = (width * ss - bounds.width()) * 0.5f - bounds.left
        val drawY = (height * ss - bounds.height()) * 0.5f - bounds.top
        hc.drawText(text, drawX, drawY, probe)

        val hiPx = IntArray(width * ss * height * ss)
        hiBmp.getPixels(hiPx, 0, width * ss, 0, 0, width * ss, height * ss)
        hiBmp.recycle()

        val solidInk = ink or 0xFF000000.toInt()
        val mask = BooleanArray(width * height)
        for (y in 0 until height) {
            val sy = y * ss
            for (x in 0 until width) {
                val sx = x * ss
                var aSum = 0
                for (dy in 0 until ss) {
                    val row = (sy + dy) * (width * ss)
                    for (dx in 0 until ss) {
                        aSum += (hiPx[row + sx + dx] ushr 24) and 0xFF
                    }
                }
                if (aSum >= 115 * ss * ss) {
                    mask[y * width + x] = true
                }
            }
        }

        val out = IntArray(width * height)
        if (shadow != null && outline == null) {
            val solidShadow = shadow or 0xFF000000.toInt()
            val dOff = if (height >= 40) 2 else 1
            for (y in 0 until height - dOff) {
                for (x in 0 until width - dOff) {
                    if (mask[y * width + x]) out[(y + dOff) * width + (x + dOff)] = solidShadow
                }
            }
        }
        for (i in mask.indices) {
            if (mask[i]) out[i] = solidInk
        }

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, width, 0, 0, width, height)
        return if (outline != null) {
            applyCrispOutline(bmp, outline, radius = if (height >= 40) 2 else 1)
        } else {
            bmp
        }
    }

    /** Render main HH:MM time digit at native proportional dimensions (e.g. 48x82 XXL, 32x76 standard, 28x58 normal, 22x44 compact). */
    fun renderTimeDigit(
        style: DigitStyle,
        digit: Int,
        ink: Int,
        inkCore: Int,
        shadow: Int?,
        ghostAll: Boolean = false,
        width: Int = 32,
        height: Int = 76,
        outline: Int? = null,
        customTypeface: Typeface? = null,
    ): Bitmap {
        if (customTypeface != null && !ghostAll) {
            return renderCustomTypefaceDigit(customTypeface, digit, width, height, ink, shadow, outline)
        }
        val effectiveShadow = if (outline != null) null else shadow
        val bmp = when (style) {
            DigitStyle.CLASSIC_7SEG -> render7SegTime(digit, ink, effectiveShadow, ghostAll, thickness = 6f, slant = 0f, core = null, w = width, h = height)
            DigitStyle.DOT_MATRIX -> renderDotMatrixTime(digit, ink, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.CYBER_ANGULAR -> renderCyberTime(digit, ink, inkCore, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.CRT_MONO -> renderCrtTime(digit, ink, inkCore, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.BOLD_SPORT -> render7SegTime(digit, ink, effectiveShadow, ghostAll, thickness = 8f, slant = 0f, core = null, w = width, h = height)
            DigitStyle.NIXIE_TUBE -> renderNixieTime(digit, ink, inkCore, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.PIXEL_8BIT -> renderPixelArcadeTime(digit, ink, inkCore, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.COCKPIT_TECH -> renderCockpitTime(digit, ink, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.RACING_ITALIC -> render7SegTime(digit, ink, effectiveShadow, ghostAll, thickness = 6.5f, slant = 3.5f, core = inkCore, w = width, h = height)
            DigitStyle.BAUHAUS_SANS -> renderBauhausTime(digit, ink, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.POCKET_ROUND -> renderPocketRoundTime(digit, ink, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.PORTAL_NEON -> renderPortalNeonTime(digit, ink, inkCore, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.PET_PIXEL -> renderPetPixelTime(digit, ink, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.COMIC_BOLD -> renderComicBoldTime(digit, ink, inkCore, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.FLIP_CARD -> renderFlipCardTime(digit, ink, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.SYNTH_CHROME -> renderSynthChromeTime(digit, ink, inkCore, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.DECO_DOUBLE -> renderDecoDoubleTime(digit, ink, inkCore, effectiveShadow, ghostAll, w = width, h = height)
            DigitStyle.STENCIL_MIL -> renderStencilMilTime(digit, ink, effectiveShadow, ghostAll, w = width, h = height)
        }
        return if (outline != null && !ghostAll) {
            applyCrispOutline(bmp, outline, radius = if (height >= 54) 2 else 1)
        } else {
            bmp
        }
    }

    /** Render 12x28 STEPS/KCAL telemetry digit tailored to the theme style (uniform 22px height: y=2..23). */
    fun renderStepsDigit(
        style: DigitStyle,
        digit: Int,
        ink: Int,
        shadow: Int?,
        ghostAll: Boolean = false,
        outline: Int? = null,
        customTypeface: Typeface? = null,
    ): Bitmap {
        if (customTypeface != null && !ghostAll) {
            return renderCustomTypefaceDigit(customTypeface, digit, 12, 28, ink, shadow, outline)
        }
        val bmp = Bitmap.createBitmap(12, 28, Bitmap.Config.ARGB_8888)
        if (style == DigitStyle.DOT_MATRIX) {
            val c = Canvas(bmp)
            val p = Paint().apply { isAntiAlias = false; color = ink }
            val g = GRID_5X9_DIGITS[if (ghostAll) 8 else digit]!!
            // Uniform 10x22px optical box (x=1..10, y=2..23) matching all 7-seg styles
            for (r in 0 until 9) {
                val cy = 2f + r * (20.5f / 8f)
                for (col in 0 until 5) {
                    if (ghostAll || g[r][col] == '1') {
                        val cx = 1f + col * 2f
                        c.drawRect(cx, cy, cx + 1.6f, cy + 1.6f, p)
                    }
                }
            }
            return if (outline != null && !ghostAll) applyCrispOutline(bmp, outline, radius = 1) else bmp
        }
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[digit]!!
        val bold = style == DigitStyle.BOLD_SPORT || style == DigitStyle.PIXEL_8BIT ||
            style == DigitStyle.BAUHAUS_SANS || style == DigitStyle.COMIC_BOLD || style == DigitStyle.POCKET_ROUND ||
            style == DigitStyle.FLIP_CARD || style == DigitStyle.SYNTH_CHROME || style == DigitStyle.STENCIL_MIL
        val map = if (bold) {
            mapOf(
                'A' to ((1..9).map { it to 2 } + (1..9).map { it to 3 } + (2..8).map { it to 4 }),
                'D' to ((2..8).map { it to 21 } + (1..9).map { it to 22 } + (1..9).map { it to 23 }),
                'G' to ((2..8).map { it to 11 } + (1..9).map { it to 12 } + (2..8).map { it to 13 }),
                'F' to ((3..12).map { 1 to it } + (3..12).map { 2 to it }),
                'B' to ((3..12).map { 9 to it } + (3..12).map { 8 to it }),
                'E' to ((13..22).map { 1 to it } + (13..22).map { 2 to it }),
                'C' to ((13..22).map { 9 to it } + (13..22).map { 8 to it }),
            )
        } else {
            mapOf(
                'A' to ((2..8).map { it to 2 } + (3..7).map { it to 3 }),
                'D' to ((3..7).map { it to 22 } + (2..8).map { it to 23 }),
                'G' to ((3..7).map { it to 11 } + (2..8).map { it to 12 } + (3..7).map { it to 13 }),
                'F' to ((3..11).map { 1 to it } + (4..11).map { 2 to it }),
                'B' to ((3..11).map { 9 to it } + (4..11).map { 8 to it }),
                'E' to ((14..22).map { 1 to it } + (14..21).map { 2 to it }),
                'C' to ((14..22).map { 9 to it } + (14..21).map { 8 to it }),
            )
        }
        val coords = HashSet<Pair<Int, Int>>()
        for (ch in active) coords.addAll(map[ch]!!)
        if (shadow != null && outline == null) {
            for ((x, y) in coords) if (x + 1 < 12 && y + 1 < 28) bmp.setPixel(x + 1, y + 1, shadow)
        }
        for ((x, y) in coords) bmp.setPixel(x, y, ink)
        return if (outline != null && !ghostAll) applyCrispOutline(bmp, outline, radius = 1) else bmp
    }

    /** Render 10x14 small digit (used for MM/DD, Battery %, AND live ARM digital :SS seconds; uniform y=1..11). */
    fun renderDateDigit(
        style: DigitStyle,
        digit: Int,
        ink: Int,
        shadow: Int?,
        ghostAll: Boolean = false,
        outline: Int? = null,
        customTypeface: Typeface? = null,
    ): Bitmap {
        if (customTypeface != null && !ghostAll) {
            return renderCustomTypefaceDigit(customTypeface, digit, 10, 14, ink, shadow, outline)
        }
        val bmp = Bitmap.createBitmap(10, 14, Bitmap.Config.ARGB_8888)
        if (style == DigitStyle.DOT_MATRIX) {
            val g = PIXEL_5X7_DIGITS[if (ghostAll) 8 else digit]!!
            // Uniform 8x11px optical box (x=1..8, y=1..11) matching 7-seg date/sec digits
            val ys = intArrayOf(1, 3, 4, 6, 8, 9, 11)
            val xs = intArrayOf(1, 2, 4, 6, 7)
            for (r in 0 until 7) {
                for (col in 0 until 5) {
                    if (ghostAll || g[r][col] == '1') {
                        val px = xs[col]
                        val py = ys[r]
                        bmp.setPixel(px, py, ink)
                        if (px + 1 <= 8) bmp.setPixel(px + 1, py, ink)
                    }
                }
            }
            return if (outline != null && !ghostAll) applyCrispOutline(bmp, outline, radius = 1) else bmp
        }
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[digit]!!
        val map = mapOf(
            'A' to ((2..6).map { it to 1 } + (3..5).map { it to 2 }),
            'D' to ((2..6).map { it to 11 } + (3..5).map { it to 10 }),
            'G' to (2..6).map { it to 6 },
            'F' to ((2..5).map { 1 to it } + (3..5).map { 2 to it }),
            'B' to ((2..5).map { 7 to it } + (3..5).map { 6 to it }),
            'E' to ((7..10).map { 1 to it } + (7..9).map { 2 to it }),
            'C' to ((7..10).map { 7 to it } + (7..9).map { 6 to it }),
        )
        val coords = HashSet<Pair<Int, Int>>()
        for (ch in active) coords.addAll(map[ch]!!)
        if (shadow != null && outline == null) {
            for ((x, y) in coords) if (x + 1 < 10 && y + 1 < 14) bmp.setPixel(x + 1, y + 1, shadow)
        }
        for ((x, y) in coords) bmp.setPixel(x, y, ink)
        return if (outline != null && !ghostAll) applyCrispOutline(bmp, outline, radius = 1) else bmp
    }

    // =========================================================================
    // Dynamic Proportional Main Clock Optical Bounds (supports 48x82 XXL, 32x76, 28x58, 22x44!)
    // Reserves 2px left, 3px right & 5px bottom headroom for optional drop shadows/halos.
    // =========================================================================
    private fun boxL(): Float = 2f
    private fun boxR(w: Int): Float = (w - 3).toFloat()
    private fun boxT(): Float = 3f
    private fun boxB(h: Int): Float = (h - 5).toFloat()
    private fun strokeScale(w: Int, h: Int): Float = (minOf(w / 32f, h / 76f) * 0.65f + (w / 32f) * 0.35f).coerceIn(0.62f, 1.38f)

    private fun render7SegTime(
        d: Int,
        color: Int,
        shadow: Int?,
        ghostAll: Boolean,
        thickness: Float,
        slant: Float,
        core: Int?,
        w: Int,
        h: Int,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val tScaled = thickness * strokeScale(w, h)
        val segs = build7SegPolys(tScaled, slant * (w / 32f), w = w, h = h)
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[d]!!
        if (shadow != null) {
            paint.color = shadow
            for (ch in active) drawPoly(c, segs[ch]!!, 2f, 2f, paint)
        }
        paint.color = color
        for (ch in active) drawPoly(c, segs[ch]!!, 0f, 0f, paint)
        if (core != null && core != color && !ghostAll) {
            val inner = build7SegPolys((tScaled * 0.4f).coerceAtLeast(2f), slant * (w / 32f), inset = 1.5f, w = w, h = h)
            paint.color = core
            for (ch in active) drawPoly(c, inner[ch]!!, 0f, 0f, paint)
        }
        return bmp
    }

    private fun build7SegPolys(t: Float, slant: Float, inset: Float = 0f, w: Int = 32, h: Int = 76): Map<Char, List<Pair<Float, Float>>> {
        val x0 = boxL() + inset
        val x1 = boxR(w) - inset
        val y0 = boxT() + inset
        val y1 = boxB(h) - inset
        val ym = (y0 + y1) * 0.5f
        val half = t * 0.5f

        fun sk(x: Float, y: Float): Pair<Float, Float> {
            val factor = (ym - y) / (ym - y0)
            return (x + slant * factor).coerceIn(0f, (w - 1).toFloat()) to y
        }

        return mapOf(
            'A' to listOf(sk(x0 + 2, y0), sk(x1 - 2, y0), sk(x1 - t - 1, y0 + t), sk(x0 + t + 1, y0 + t)),
            'D' to listOf(sk(x0 + t + 1, y1 - t), sk(x1 - t - 1, y1 - t), sk(x1 - 2, y1), sk(x0 + 2, y1)),
            'G' to listOf(sk(x0 + half + 1, ym), sk(x0 + t + 1, ym - half), sk(x1 - t - 1, ym - half), sk(x1 - half - 1, ym), sk(x1 - t - 1, ym + half), sk(x0 + t + 1, ym + half)),
            'F' to listOf(sk(x0, y0 + 2), sk(x0 + t, y0 + t + 2), sk(x0 + t, ym - half - 2), sk(x0 + half - 1, ym - 1), sk(x0, ym - half)),
            'B' to listOf(sk(x1, y0 + 2), sk(x1, ym - half), sk(x1 - half + 1, ym - 1), sk(x1 - t, ym - half - 2), sk(x1 - t, y0 + t + 2)),
            'E' to listOf(sk(x0, ym + half), sk(x0 + half - 1, ym + 1), sk(x0 + t, ym + half + 2), sk(x0 + t, y1 - t - 2), sk(x0, y1 - 2)),
            'C' to listOf(sk(x1, ym + half), sk(x1, y1 - 2), sk(x1 - t, y1 - t - 2), sk(x1 - t, ym + half + 2), sk(x1 - half + 1, ym + 1)),
        )
    }

    /** Nothing OS / Teenage Engineering circular 5x9 dot-matrix LED digits (true circular dots at any w x h!). */
    private fun renderDotMatrixTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = GRID_5X9_DIGITS[if (ghostAll) 8 else d]!!
        val l = boxL(); val r = boxR(w); val t = boxT(); val b = boxB(h)
        val dotR = (minOf((r - l) / 5f, (b - t) / 9f) * 0.44f).coerceIn(2.0f, 4.0f)
        val xStep = ((r - dotR) - (l + dotR)) / 4f
        val yStep = ((b - dotR) - (t + dotR)) / 8f
        for (row in 0 until 9) {
            val cy = t + dotR + row * yStep
            for (col in 0 until 5) {
                val cx = l + dotR + col * xStep
                if (ghostAll || grid[row][col] == '1') {
                    p.color = ink
                    c.drawCircle(cx, cy, dotR, p)
                } else if (shadow != null && shadow != 0xFF000000.toInt()) {
                    p.color = shadow
                    c.drawCircle(cx, cy, (dotR * 0.5f).coerceAtLeast(1.2f), p)
                }
            }
        }
        return bmp
    }

    /** Cyberpunk sharp angular HUD digits with cut corners and bright neon core. */
    private fun renderCyberTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[d]!!
        val l = boxL(); val rBox = boxR(w); val t = boxT(); val b = boxB(h)
        val ym = (t + b) * 0.5f
        val st = 6f * strokeScale(w, h)

        fun drawRectSeg(ch: Char, pad: Float, dx: Float, dy: Float) {
            val rect = when (ch) {
                'A' -> RectF(l + 2f + pad, t + pad, rBox - 2f - pad, t + st - pad)
                'D' -> RectF(l + 2f + pad, b - st + pad, rBox - 2f - pad, b - pad)
                'G' -> RectF(l + 4f + pad, ym - st * 0.5f + pad, rBox - 4f - pad, ym + st * 0.5f - pad)
                'F' -> RectF(l + pad, t + 4f + pad, l + st - pad, ym - 2f - pad)
                'B' -> RectF(rBox - st + pad, t + 4f + pad, rBox - pad, ym - 2f - pad)
                'E' -> RectF(l + pad, ym + 2f + pad, l + st - pad, b - 4f - pad)
                'C' -> RectF(rBox - st + pad, ym + 2f + pad, rBox - pad, b - 4f - pad)
                else -> return
            }
            rect.offset(dx, dy)
            c.drawRect(rect, p)
        }

        if (shadow != null && !ghostAll) {
            p.color = shadow
            for (ch in active) drawRectSeg(ch, -0.5f, 1.5f, 1.5f)
        }
        p.color = ink
        for (ch in active) drawRectSeg(ch, 0f, 0f, 0f)
        if (!ghostAll) {
            p.color = core
            for (ch in active) drawRectSeg(ch, 2f, 0f, 0f)
        }
        return bmp
    }

    /** CRT Terminal blocky monospace digits with horizontal scanline cuts + phosphor core. */
    private fun renderCrtTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = GRID_5X9_DIGITS[if (ghostAll) 8 else d]!!
        val l = boxL(); val rBox = boxR(w); val t = boxT(); val b = boxB(h)
        val spanW = rBox - l
        val spanH = b - t
        val colW = (spanW - 4f) / 5f
        val colStep = (spanW - colW) / 4f
        val rowH = (spanH - 8f) / 9f
        val rowStep = (spanH - rowH) / 8f

        for (r in 0 until 9) {
            val y = t + r * rowStep
            for (col in 0 until 5) {
                if (grid[r][col] == '1') {
                    val x = l + col * colStep
                    if (shadow != null && !ghostAll) {
                        p.color = shadow
                        c.drawRect(x - 0.5f, y - 0.5f, x + colW + 1f, y + rowH + 1f, p)
                    }
                    p.color = ink
                    c.drawRect(x, y, x + colW, y + rowH, p)
                    if (!ghostAll) {
                        p.color = core
                        c.drawRect(x + 1f, y + 1.5f, x + colW - 1f, y + rowH - 1.5f, p)
                    }
                }
            }
        }
        return bmp
    }

    /** Glowing Nixie / VFD vintage rounded filament tube digits with white-hot core. */
    private fun renderNixieTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sc = strokeScale(w, h)
        val sw = 5.5f * sc
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(
            num = if (ghostAll) 8 else d,
            strokeWidth = sw,
            cap = Paint.Cap.ROUND,
            roundness = 1.0f,
            serifOne = true,
            w = w, h = h,
        )
        if (ghostAll) {
            p.color = ink; p.strokeWidth = 3f * sc; c.drawPath(path, p)
            return bmp
        }
        if (shadow != null) {
            p.color = shadow; p.strokeWidth = 8.5f * sc; c.drawPath(path, p)
        }
        p.color = ink; p.strokeWidth = sw; c.drawPath(path, p)
        p.color = core; p.strokeWidth = 2f * sc; c.drawPath(path, p)
        return bmp
    }

    /** Crisp 8-bit Pixel Arcade digits with 2px retro drop shadow & top bevel highlight. */
    private fun renderPixelArcadeTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = PIXEL_5X7_DIGITS[if (ghostAll) 8 else d]!!
        val l = boxL(); val rBox = boxR(w); val t = boxT(); val b = boxB(h)
        val xs = FloatArray(6) { i -> kotlin.math.round(l + (rBox - l) * i / 5f) }
        val ys = FloatArray(8) { i -> kotlin.math.round(t + (b - t) * i / 7f) }
        if (shadow != null && !ghostAll) {
            p.color = shadow
            for (r in 0 until 7) {
                for (col in 0 until 5) {
                    if (grid[r][col] == '1') {
                        c.drawRect(xs[col] + 2f, ys[r] + 2f, xs[col + 1] + 2f, ys[r + 1] + 2f, p)
                    }
                }
            }
        }
        for (r in 0 until 7) {
            for (col in 0 until 5) {
                if (grid[r][col] == '1') {
                    p.color = ink
                    c.drawRect(xs[col], ys[r], xs[col + 1], ys[r + 1], p)
                    if (!ghostAll && r < 2 && core != ink) {
                        p.color = core
                        c.drawRect(xs[col], ys[r], xs[col + 1], ys[r] + 3f, p)
                    }
                }
            }
        }
        return bmp
    }

    /** Aviation MFD / Cockpit ISO-3098 technical rounded-rect instrument digits. */
    private fun renderCockpitTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 5f * strokeScale(w, h)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.BEVEL
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.SQUARE, roundness = 0.5f, serifOne = true, w = w, h = h)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        return bmp
    }

    /** Clean Swiss/Bauhaus high-contrast thick sans-serif digits (true uniform stroke at 48x82 XXL!). */
    private fun renderBauhausTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 6.6f * strokeScale(w, h)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.BUTT
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.BUTT, roundness = 0.85f, serifOne = false, w = w, h = h)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        return bmp
    }

    /** Chunky friendly rounded toy-console digits for Pocket Bot. */
    private fun renderPocketRoundTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 6.8f * strokeScale(w, h)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.ROUND, roundness = 1.0f, serifOne = true, w = w, h = h)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        return bmp
    }

    /** Glowing sci-fi dimensional lab neon digits with double-layer bright plasma core. */
    private fun renderPortalNeonTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sc = strokeScale(w, h)
        val sw = 6f * sc
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.ROUND, roundness = 0.85f, serifOne = true, w = w, h = h)
        if (ghostAll) {
            p.color = ink; p.strokeWidth = 3f * sc; c.drawPath(path, p)
            return bmp
        }
        if (shadow != null) {
            p.color = shadow; p.strokeWidth = 9f * sc; c.drawPath(path, p)
        }
        p.color = ink; p.strokeWidth = sw; c.drawPath(path, p)
        p.color = core; p.strokeWidth = 2.4f * sc; c.drawPath(path, p)
        return bmp
    }

    /** 90s Virtual Pet crisp separated square-LCD pixel grid digits. */
    private fun renderPetPixelTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = GRID_5X9_DIGITS[if (ghostAll) 8 else d]!!
        val l = boxL(); val rBox = boxR(w); val t = boxT(); val b = boxB(h)
        val spanW = rBox - l; val spanH = b - t
        val cellW = (spanW - 6f) / 5f
        val colStep = (spanW - cellW) / 4f
        val cellH = (spanH - 12f) / 9f
        val rowStep = (spanH - cellH) / 8f
        for (r in 0 until 9) {
            val y = t + r * rowStep
            for (col in 0 until 5) {
                if (grid[r][col] == '1') {
                    val x = l + col * colStep
                    if (shadow != null && !ghostAll) {
                        p.color = shadow
                        c.drawRect(x + 1f, y + 1f, x + cellW + 1f, y + cellH + 1f, p)
                    }
                    p.color = ink
                    c.drawRect(x, y, x + cellW, y + cellH, p)
                }
            }
        }
        return bmp
    }

    /** Bold graphic-novel / comic pop-art digits with punchy hard offset color shadow. */
    private fun renderComicBoldTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sc = strokeScale(w, h)
        val sw = 7f * sc
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.BEVEL
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.SQUARE, roundness = 0.55f, serifOne = true, w = w, h = h)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2.5f, 2.5f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        if (!ghostAll && core != ink) {
            p.color = core
            p.strokeWidth = 2.4f * sc
            c.drawPath(path, p)
        }
        return bmp
    }

    /** Airport / Braun mechanical split-flap card digits with crisp horizontal center fold seam. */
    private fun renderFlipCardTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 7.2f * strokeScale(w, h)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.BUTT
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.BUTT, roundness = 0.72f, serifOne = false, w = w, h = h)
        p.color = ink
        c.drawPath(path, p)
        if (!ghostAll) {
            val midY = (boxT() + boxB(h)) * 0.5f
            val seam = Paint().apply {
                isAntiAlias = false
                style = Paint.Style.FILL
                color = shadow ?: 0xFF0A0A0A.toInt()
            }
            c.drawRect(0f, midY - 1.5f, w.toFloat(), midY + 1.5f, seam)
        }
        return bmp
    }

    /** 1980s Synthwave chrome-highlight neon digits with top metallic sheen & vibrant offset shadow. */
    private fun renderSynthChromeTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sc = strokeScale(w, h)
        val sw = 6.6f * sc
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.ROUND, roundness = 0.65f, serifOne = true, w = w, h = h)
        if (ghostAll) {
            p.color = ink; p.strokeWidth = 3f * sc; c.drawPath(path, p)
            return bmp
        }
        if (shadow != null) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        if (core != ink) {
            c.save()
            c.clipRect(0f, 0f, w.toFloat(), h * 0.48f)
            p.color = core
            p.strokeWidth = 2.6f * sc
            c.drawPath(path, p)
            c.restore()
        }
        return bmp
    }

    /** 1925 Art Déco Gatsby double-line engraved geometric numerals. */
    private fun renderDecoDoubleTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sc = strokeScale(w, h)
        val sw = 6.6f * sc
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.BEVEL
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.SQUARE, roundness = 0.62f, serifOne = true, w = w, h = h)
        p.color = ink
        c.drawPath(path, p)
        if (!ghostAll) {
            p.color = shadow ?: 0xFF0E1114.toInt()
            p.strokeWidth = 2.2f * sc
            c.drawPath(path, p)
            if (core != ink) {
                val dot = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL; color = core }
                val cx = w * 0.5f; val cy = (boxT() + boxB(h)) * 0.5f
                c.drawRect(cx - 1.5f, cy - 1.5f, cx + 1.5f, cy + 1.5f, dot)
            }
        }
        return bmp
    }

    /** Military tactical stencil numerals with authentic cut stencil bridges. */
    private fun renderStencilMilTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 7.2f * strokeScale(w, h)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.BUTT
            strokeJoin = Paint.Join.BEVEL
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.BUTT, roundness = 0.48f, serifOne = true, w = w, h = h)
        p.color = ink
        c.drawPath(path, p)
        if (!ghostAll) {
            val cut = Paint().apply {
                isAntiAlias = false
                style = Paint.Style.FILL
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            }
            val cx = w * 0.5f
            val midY = (boxT() + boxB(h)) * 0.5f
            c.drawRect(cx - 1.5f, 1f, cx + 1.5f, boxT() + sw + 2f, cut)
            c.drawRect(cx - 1.5f, boxB(h) - sw - 2f, cx + 1.5f, (h - 1).toFloat(), cut)
            c.drawRect(1f, midY - 1f, cx - 3f, midY + 1f, cut)
        }
        return bmp
    }

    /**
     * Exact arc-based stroked digit geometry (0..9) parameterized to ANY (w x h) bitmap,
     * keeping uniform optical stroke thickness and crisp outer tangents on all sides.
     */
    private fun buildExactArcDigitPath(
        num: Int,
        strokeWidth: Float,
        cap: Paint.Cap,
        roundness: Float,
        serifOne: Boolean,
        w: Int = 32,
        h: Int = 76,
    ): Path {
        val half = strokeWidth * 0.5f
        val l = boxL() + half
        val r = boxR(w) - half
        val t = boxT() + half
        val b = boxB(h) - half
        val m = (t + b) * 0.5f
        val spanW = r - l
        val spanH = b - t
        val cx = (l + r) * 0.5f
        val rad = (spanW * 0.5f * roundness).coerceIn(3f, minOf(spanW * 0.5f, spanH * 0.24f))
        val buttExt = if (cap == Paint.Cap.BUTT) half else 0f

        val path = Path()
        when (num) {
            0 -> path.addRoundRect(RectF(l, t, r, b), rad, rad * 1.15f, Path.Direction.CW)

            1 -> {
                val stemX = if (serifOne) cx + 0.5f else cx + 1.5f
                path.moveTo(stemX, t - buttExt)
                path.lineTo(stemX, b + buttExt)
                path.moveTo(l + spanW * 0.14f, t + spanH * 0.16f)
                path.lineTo(stemX, t + 1f)
                if (serifOne) {
                    path.moveTo(l + 1.5f, b)
                    path.lineTo(r - 1.5f, b)
                }
            }

            2 -> {
                val archH = spanH * 0.43f
                path.arcTo(RectF(l, t, r, t + archH), 195f, 185f, true)
                path.lineTo(l, b - 4f)
                path.lineTo(l, b)
                path.lineTo(r + buttExt, b)
            }

            3 -> {
                path.arcTo(RectF(l, t, r, m), 200f, 250f, true)
                path.lineTo(cx - 2f, m)
                path.moveTo(cx, m)
                path.arcTo(RectF(l, m, r, b), 270f, 250f, false)
            }

            4 -> {
                val stemX = r - spanW * 0.18f
                path.moveTo(stemX, t - buttExt)
                path.lineTo(stemX, b + buttExt)
                path.moveTo(stemX - 0.5f, t + 1f)
                path.lineTo(l, m + spanH * 0.16f)
                path.lineTo(r + buttExt, m + spanH * 0.16f)
            }

            5 -> {
                val waist = m - spanH * 0.06f
                path.moveTo(r + buttExt, t)
                path.lineTo(l, t)
                path.lineTo(l, waist)
                path.lineTo(cx, waist)
                path.arcTo(RectF(l, waist, r, b), 270f, 245f, false)
            }

            6 -> {
                path.arcTo(RectF(l, t, r, t + spanH * 0.48f), 335f, -155f, true)
                path.lineTo(l, b - rad)
                path.addRoundRect(RectF(l, m - spanH * 0.05f, r, b), rad, rad * 1.1f, Path.Direction.CW)
            }

            7 -> {
                path.moveTo(l - buttExt, t)
                path.lineTo(r, t)
                path.lineTo(cx - spanW * 0.17f, b + buttExt)
            }

            8 -> {
                path.addRoundRect(RectF(l + 0.8f, t, r - 0.8f, m), rad * 0.85f, rad * 0.9f, Path.Direction.CW)
                path.addRoundRect(RectF(l, m, r, b), rad * 0.9f, rad * 0.95f, Path.Direction.CW)
            }

            9 -> {
                path.addRoundRect(RectF(l, t, r, m + spanH * 0.05f), rad, rad * 1.1f, Path.Direction.CW)
                path.moveTo(r, t + rad)
                path.lineTo(r, b - spanH * 0.24f)
                path.arcTo(RectF(l, b - spanH * 0.48f, r, b), 0f, 155f, false)
            }
        }
        return path
    }

    private fun drawPoly(canvas: Canvas, pts: List<Pair<Float, Float>>, dx: Float, dy: Float, paint: Paint) {
        val path = Path()
        pts.forEachIndexed { idx, (px, py) ->
            if (idx == 0) path.moveTo(px + dx, py + dy) else path.lineTo(px + dx, py + dy)
        }
        path.close()
        canvas.drawPath(path, paint)
    }
}
