package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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

    /** Render 32x76 main HH:MM time digit in the selected theme's bespoke typography. */
    fun renderTimeDigit(
        style: DigitStyle,
        digit: Int,
        ink: Int,
        inkCore: Int,
        shadow: Int?,
        ghostAll: Boolean = false,
    ): Bitmap = when (style) {
        DigitStyle.CLASSIC_7SEG -> render7SegTime(digit, ink, shadow, ghostAll, thickness = 6f, slant = 0f, core = null)
        DigitStyle.DOT_MATRIX -> renderDotMatrixTime(digit, ink, shadow, ghostAll)
        DigitStyle.CYBER_ANGULAR -> renderCyberTime(digit, ink, inkCore, shadow, ghostAll)
        DigitStyle.CRT_MONO -> renderCrtTime(digit, ink, inkCore, shadow, ghostAll)
        DigitStyle.BOLD_SPORT -> render7SegTime(digit, ink, shadow, ghostAll, thickness = 8f, slant = 0f, core = null)
        DigitStyle.NIXIE_TUBE -> renderNixieTime(digit, ink, inkCore, shadow, ghostAll)
        DigitStyle.PIXEL_8BIT -> renderPixelArcadeTime(digit, ink, inkCore, shadow, ghostAll)
        DigitStyle.COCKPIT_TECH -> renderCockpitTime(digit, ink, shadow, ghostAll)
        DigitStyle.RACING_ITALIC -> render7SegTime(digit, ink, shadow, ghostAll, thickness = 6.5f, slant = 3.5f, core = inkCore)
        DigitStyle.BAUHAUS_SANS -> renderBauhausTime(digit, ink, shadow, ghostAll)
        DigitStyle.POCKET_ROUND -> renderPocketRoundTime(digit, ink, shadow, ghostAll)
        DigitStyle.PORTAL_NEON -> renderPortalNeonTime(digit, ink, inkCore, shadow, ghostAll)
        DigitStyle.PET_PIXEL -> renderPetPixelTime(digit, ink, shadow, ghostAll)
        DigitStyle.COMIC_BOLD -> renderComicBoldTime(digit, ink, inkCore, shadow, ghostAll)
        DigitStyle.FLIP_CARD -> renderFlipCardTime(digit, ink, shadow, ghostAll)
        DigitStyle.SYNTH_CHROME -> renderSynthChromeTime(digit, ink, inkCore, shadow, ghostAll)
        DigitStyle.DECO_DOUBLE -> renderDecoDoubleTime(digit, ink, inkCore, shadow, ghostAll)
        DigitStyle.STENCIL_MIL -> renderStencilMilTime(digit, ink, shadow, ghostAll)
    }

    /** Render 12x28 STEPS/KCAL telemetry digit tailored to the theme style (uniform 22px height: y=2..23). */
    fun renderStepsDigit(
        style: DigitStyle,
        digit: Int,
        ink: Int,
        shadow: Int?,
        ghostAll: Boolean = false,
    ): Bitmap {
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
            return bmp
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
        if (shadow != null) {
            for ((x, y) in coords) if (x + 1 < 12 && y + 1 < 28) bmp.setPixel(x + 1, y + 1, shadow)
        }
        for ((x, y) in coords) bmp.setPixel(x, y, ink)
        return bmp
    }

    /** Render 10x14 small digit (used for MM/DD, Battery %, AND live ARM digital :SS seconds; uniform y=1..11). */
    fun renderDateDigit(
        style: DigitStyle,
        digit: Int,
        ink: Int,
        shadow: Int?,
        ghostAll: Boolean = false,
    ): Bitmap {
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
            return bmp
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
        if (shadow != null) {
            for ((x, y) in coords) if (x + 1 < 10 && y + 1 < 14) bmp.setPixel(x + 1, y + 1, shadow)
        }
        for ((x, y) in coords) bmp.setPixel(x, y, ink)
        return bmp
    }

    // =========================================================================
    // Canonical 32x76 Main Clock Optical Bounds (shared by ALL 14 themes!)
    // Outer main ink spans x = [2..29] (27px wide) and y = [3..71] (68px tall),
    // leaving 2px right & 4px bottom headroom for optional drop shadows/halos.
    // =========================================================================
    private const val INK_L = 2f
    private const val INK_R = 29f
    private const val INK_T = 3f
    private const val INK_B = 71f

    private fun render7SegTime(
        d: Int,
        color: Int,
        shadow: Int?,
        ghostAll: Boolean,
        thickness: Float,
        slant: Float,
        core: Int?,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val segs = build7SegPolys(thickness, slant)
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[d]!!
        if (shadow != null) {
            paint.color = shadow
            for (ch in active) drawPoly(c, segs[ch]!!, 2f, 2f, paint)
        }
        paint.color = color
        for (ch in active) drawPoly(c, segs[ch]!!, 0f, 0f, paint)
        if (core != null && core != color && !ghostAll) {
            val inner = build7SegPolys((thickness * 0.4f).coerceAtLeast(2f), slant, inset = 1.5f)
            paint.color = core
            for (ch in active) drawPoly(c, inner[ch]!!, 0f, 0f, paint)
        }
        return bmp
    }

    private fun build7SegPolys(t: Float, slant: Float, inset: Float = 0f): Map<Char, List<Pair<Float, Float>>> {
        val x0 = INK_L + inset
        val x1 = INK_R - inset
        val y0 = INK_T + inset
        val ym = (INK_T + INK_B) * 0.5f
        val y1 = INK_B - inset
        val h = t * 0.5f

        fun sk(x: Float, y: Float): Pair<Float, Float> {
            val factor = (ym - y) / (ym - y0)
            return (x + slant * factor).coerceIn(0f, 31f) to y
        }

        return mapOf(
            'A' to listOf(sk(x0 + 2, y0), sk(x1 - 2, y0), sk(x1 - t - 1, y0 + t), sk(x0 + t + 1, y0 + t)),
            'D' to listOf(sk(x0 + t + 1, y1 - t), sk(x1 - t - 1, y1 - t), sk(x1 - 2, y1), sk(x0 + 2, y1)),
            'G' to listOf(sk(x0 + h + 1, ym), sk(x0 + t + 1, ym - h), sk(x1 - t - 1, ym - h), sk(x1 - h - 1, ym), sk(x1 - t - 1, ym + h), sk(x0 + t + 1, ym + h)),
            'F' to listOf(sk(x0, y0 + 2), sk(x0 + t, y0 + t + 2), sk(x0 + t, ym - h - 2), sk(x0 + h - 1, ym - 1), sk(x0, ym - h)),
            'B' to listOf(sk(x1, y0 + 2), sk(x1, ym - h), sk(x1 - h + 1, ym - 1), sk(x1 - t, ym - h - 2), sk(x1 - t, y0 + t + 2)),
            'E' to listOf(sk(x0, ym + h), sk(x0 + h - 1, ym + 1), sk(x0 + t, ym + h + 2), sk(x0 + t, y1 - t - 2), sk(x0, y1 - 2)),
            'C' to listOf(sk(x1, ym + h), sk(x1, y1 - 2), sk(x1 - t, y1 - t - 2), sk(x1 - t, ym + h + 2), sk(x1 - h + 1, ym + 1)),
        )
    }

    /** Nothing OS / Teenage Engineering circular 5x9 dot-matrix LED digits (exact 27x68px box). */
    private fun renderDotMatrixTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = GRID_5X9_DIGITS[if (ghostAll) 8 else d]!!
        val dotR = 2.3f
        val xStep = ((INK_R - dotR) - (INK_L + dotR)) / 4f // 5.6f -> exact outer [2..29]
        val yStep = ((INK_B - dotR) - (INK_T + dotR)) / 8f // 7.925f -> exact outer [3..71]
        for (r in 0 until 9) {
            val cy = INK_T + dotR + r * yStep
            for (col in 0 until 5) {
                val cx = INK_L + dotR + col * xStep
                if (ghostAll || grid[r][col] == '1') {
                    p.color = ink
                    c.drawCircle(cx, cy, dotR, p)
                } else if (shadow != null && shadow != 0xFF000000.toInt()) {
                    p.color = shadow
                    c.drawCircle(cx, cy, 1.2f, p)
                }
            }
        }
        return bmp
    }

    /** Cyberpunk sharp angular HUD digits with cut corners and bright neon core (exact 27x68px box). */
    private fun renderCyberTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[d]!!

        fun drawRectSeg(ch: Char, pad: Float, dx: Float, dy: Float) {
            val r = when (ch) {
                'A' -> RectF(INK_L + 2f + pad, INK_T + pad, INK_R - 2f - pad, INK_T + 6f - pad)
                'D' -> RectF(INK_L + 2f + pad, INK_B - 6f + pad, INK_R - 2f - pad, INK_B - pad)
                'G' -> RectF(INK_L + 4f + pad, 34f + pad, INK_R - 4f - pad, 40f - pad)
                'F' -> RectF(INK_L + pad, INK_T + 4f + pad, INK_L + 6f - pad, 35f - pad)
                'B' -> RectF(INK_R - 6f + pad, INK_T + 4f + pad, INK_R - pad, 35f - pad)
                'E' -> RectF(INK_L + pad, 39f + pad, INK_L + 6f - pad, INK_B - 4f - pad)
                'C' -> RectF(INK_R - 6f + pad, 39f + pad, INK_R - pad, INK_B - 4f - pad)
                else -> return
            }
            r.offset(dx, dy)
            c.drawRect(r, p)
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

    /** CRT Terminal blocky monospace digits with horizontal scanline cuts + phosphor core (exact 27x68px box). */
    private fun renderCrtTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = GRID_5X9_DIGITS[if (ghostAll) 8 else d]!!
        // 5 cols across [2..29] (each 4.6px wide, 1px gap), 9 rows across [3..71] (each 6.6px tall, 1px scanline gap)
        val colW = 4.6f
        val colStep = (27f - colW) / 4f
        val rowH = 6.6f
        val rowStep = (68f - rowH) / 8f

        for (r in 0 until 9) {
            val y = INK_T + r * rowStep
            for (col in 0 until 5) {
                if (grid[r][col] == '1') {
                    val x = INK_L + col * colStep
                    if (shadow != null && !ghostAll) {
                        p.color = shadow
                        c.drawRect(x - 0.5f, y - 0.5f, x + colW + 1f, y + rowH + 1f, p)
                    }
                    p.color = ink
                    c.drawRect(x, y, x + colW, y + rowH, p)
                    if (!ghostAll) {
                        p.color = core
                        c.drawRect(x + 1f, y + 2f, x + colW - 1f, y + rowH - 2f, p)
                    }
                }
            }
        }
        return bmp
    }

    /** Glowing Nixie / VFD vintage rounded filament tube digits with white-hot core (exact 27x68px box). */
    private fun renderNixieTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 5.5f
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
        )
        if (ghostAll) {
            p.color = ink
            p.strokeWidth = 3f
            c.drawPath(path, p)
            return bmp
        }
        // 3-layer glowing Nixie/VFD filament: outer halo -> neon body -> white-hot filament core
        if (shadow != null) {
            p.color = shadow
            p.strokeWidth = 8.5f
            c.drawPath(path, p)
        }
        p.color = ink
        p.strokeWidth = sw
        c.drawPath(path, p)
        p.color = core
        p.strokeWidth = 2f
        c.drawPath(path, p)
        return bmp
    }

    /** Crisp 8-bit Pixel Arcade digits with 2px retro drop shadow & top bevel highlight (exact 27x68px box). */
    private fun renderPixelArcadeTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = PIXEL_5X7_DIGITS[if (ghostAll) 8 else d]!!
        // Exact integer grid stops spanning x=[2..29] (27px) and y=[3..71] (68px) — zero shrinkage vs other themes!
        val xs = floatArrayOf(2f, 7f, 13f, 18f, 24f, 29f)
        val ys = floatArrayOf(3f, 13f, 22f, 32f, 42f, 51f, 61f, 71f)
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

    /** Aviation MFD / Cockpit ISO-3098 technical rounded-rect instrument digits (exact 27x68px box). */
    private fun renderCockpitTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 5f
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.BEVEL
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.SQUARE, roundness = 0.5f, serifOne = true)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        return bmp
    }

    /** Clean Swiss/Bauhaus high-contrast thick sans-serif digits for E-Ink Paper (exact 27x68px box). */
    private fun renderBauhausTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 6.5f
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.BUTT
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.BUTT, roundness = 0.85f, serifOne = false)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        return bmp
    }

    /** Chunky friendly rounded toy-console digits for Pocket Bot (exact 27x68px box). */
    private fun renderPocketRoundTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 6.8f
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.ROUND, roundness = 1.0f, serifOne = true)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        return bmp
    }

    /** Glowing sci-fi dimensional lab neon digits with double-layer bright plasma core (exact 27x68px box). */
    private fun renderPortalNeonTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 6f
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.ROUND, roundness = 0.85f, serifOne = true)
        if (ghostAll) {
            p.color = ink; p.strokeWidth = 3f; c.drawPath(path, p)
            return bmp
        }
        if (shadow != null) {
            p.color = shadow; p.strokeWidth = 9f; c.drawPath(path, p)
        }
        p.color = ink; p.strokeWidth = sw; c.drawPath(path, p)
        p.color = core; p.strokeWidth = 2.4f; c.drawPath(path, p)
        return bmp
    }

    /** 90s Virtual Pet crisp separated square-LCD pixel grid digits (exact 27x68px box). */
    private fun renderPetPixelTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = GRID_5X9_DIGITS[if (ghostAll) 8 else d]!!
        // Distinct 4.2x6.0px LCD squares across exact [2..29] x [3..71] optical box
        val cellW = 4.2f
        val colStep = (27f - cellW) / 4f
        val cellH = 6.0f
        val rowStep = (68f - cellH) / 8f
        for (r in 0 until 9) {
            val y = INK_T + r * rowStep
            for (col in 0 until 5) {
                if (grid[r][col] == '1') {
                    val x = INK_L + col * colStep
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

    /** Bold graphic-novel / comic pop-art digits with punchy hard offset color shadow (exact 27x68px box). */
    private fun renderComicBoldTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 7f
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.BEVEL
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.SQUARE, roundness = 0.55f, serifOne = true)
        // Hard 2.5px comic-book cyan/magenta pop shadow (fits cleanly inside 32x76 with zero clipping)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2.5f, 2.5f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        if (!ghostAll && core != ink) {
            p.color = core
            p.strokeWidth = 2.4f
            c.drawPath(path, p)
        }
        return bmp
    }

    /** Airport / Braun mechanical split-flap card digits with crisp horizontal center fold seam (exact 27x68px box). */
    private fun renderFlipCardTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 7.2f
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.BUTT
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.BUTT, roundness = 0.72f, serifOne = false)
        p.color = ink
        c.drawPath(path, p)
        if (!ghostAll) {
            // Iconic mechanical split-flap horizontal seam at y=36..38 cutting cleanly across the numeral!
            val seam = Paint().apply {
                isAntiAlias = false
                style = Paint.Style.FILL
                color = shadow ?: 0xFF0A0A0A.toInt()
            }
            c.drawRect(0f, 36f, 32f, 39f, seam)
        }
        return bmp
    }

    /** 1980s Synthwave chrome-highlight neon digits with top metallic sheen & vibrant offset shadow (exact 27x68px box). */
    private fun renderSynthChromeTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 6.6f
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.ROUND, roundness = 0.65f, serifOne = true)
        if (ghostAll) {
            p.color = ink; p.strokeWidth = 3f; c.drawPath(path, p)
            return bmp
        }
        if (shadow != null) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        // Bright 80s chrome upper-half specular sheen clipped to top half of numeral
        if (core != ink) {
            c.save()
            c.clipRect(0f, 0f, 32f, 36f)
            p.color = core
            p.strokeWidth = 2.6f
            c.drawPath(path, p)
            c.restore()
        }
        return bmp
    }

    /** 1925 Art Déco Gatsby double-line engraved geometric numerals (exact 27x68px optical box). */
    private fun renderDecoDoubleTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 6.6f
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.BEVEL
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.SQUARE, roundness = 0.62f, serifOne = true)
        p.color = ink
        c.drawPath(path, p)
        if (!ghostAll) {
            // Iconic Art Deco recessed inner pinstripe channel creating twin parallel metallic strokes
            p.color = shadow ?: 0xFF0E1114.toInt()
            p.strokeWidth = 2.2f
            c.drawPath(path, p)
            // Tiny brass diamond highlight along center axis
            if (core != ink) {
                val dot = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL; color = core }
                c.drawRect(14f, 36f, 17f, 39f, dot)
            }
        }
        return bmp
    }

    /** Military tactical stencil numerals with authentic cut stencil bridges (exact 27x68px optical box). */
    private fun renderStencilMilTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sw = 7.2f
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.BUTT
            strokeJoin = Paint.Join.BEVEL
        }
        val path = buildExactArcDigitPath(if (ghostAll) 8 else d, sw, Paint.Cap.BUTT, roundness = 0.48f, serifOne = true)
        p.color = ink
        c.drawPath(path, p)
        if (!ghostAll) {
            // Clear crisp 2px vertical stencil bridge gaps through top & bottom horizontal bars
            val cut = Paint().apply {
                isAntiAlias = false
                style = Paint.Style.FILL
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            }
            c.drawRect(14f, 2f, 17f, 12f, cut)
            c.drawRect(14f, 62f, 17f, 72f, cut)
            // Subtle horizontal bridge cut on left/right mid-waist
            c.drawRect(1f, 36f, 10f, 38f, cut)
        }
        return bmp
    }

    /**
     * Exact arc-based stroked digit geometry (0..9) where EVERY single digit's outer stroke
     * lands identically on [INK_L..INK_R] x [INK_T..INK_B] = 27x68px (zero Bezier undershoot,
     * zero BUTT-cap shortening, zero horizontal overflow).
     */
    private fun buildExactArcDigitPath(
        num: Int,
        strokeWidth: Float,
        cap: Paint.Cap,
        roundness: Float,
        serifOne: Boolean,
    ): Path {
        val half = strokeWidth * 0.5f
        val l = INK_L + half
        val r = INK_R - half
        val t = INK_T + half
        val b = INK_B - half
        val m = (t + b) * 0.5f
        val w = r - l
        val cx = (l + r) * 0.5f
        val rad = (w * 0.5f * roundness).coerceIn(3f, w * 0.5f)
        // For Cap.BUTT, open endpoints don't add `half` beyond the coordinate; compensate so outer ink still reaches INK_T/INK_B
        val buttExt = if (cap == Paint.Cap.BUTT) half else 0f

        val path = Path()
        when (num) {
            0 -> path.addRoundRect(RectF(l, t, r, b), rad, rad * 1.15f, Path.Direction.CW)

            1 -> {
                val stemX = if (serifOne) cx + 0.5f else cx + 1.5f
                // Separate vertical stem so top & bottom hit exact INK_T..INK_B under all Join/Cap styles
                path.moveTo(stemX, t - buttExt)
                path.lineTo(stemX, b + buttExt)
                path.moveTo(l + 2.5f, t + 10f)
                path.lineTo(stemX, t + 1f)
                if (serifOne) {
                    path.moveTo(l + 1.5f, b)
                    path.lineTo(r - 1.5f, b)
                }
            }

            2 -> {
                // Exact top arch tangent to y=t (never undershoots!), crisp diagonal to full-width bottom bar at y=b
                val archH = 26f
                path.arcTo(RectF(l, t, r, t + archH), 195f, 185f, true)
                path.lineTo(l, b - 4f)
                path.lineTo(l, b)
                path.lineTo(r + buttExt, b)
            }

            3 -> {
                // Exact symmetric upper & lower elliptical arcs tangent to y=t, y=m, y=b — identical height to 0 and 8
                path.arcTo(RectF(l, t, r, m), 200f, 250f, true)
                path.lineTo(cx - 2f, m)
                path.moveTo(cx, m)
                path.arcTo(RectF(l, m, r, b), 270f, 250f, false)
            }

            4 -> {
                // Separate vertical right stem so top & bottom hit exact INK_T..INK_B under all Join/Cap styles
                val stemX = r - 3.5f
                path.moveTo(stemX, t - buttExt)
                path.lineTo(stemX, b + buttExt)
                path.moveTo(stemX - 0.5f, t + 1f)
                path.lineTo(l, m + 10f)
                path.lineTo(r + buttExt, m + 10f)
            }

            5 -> {
                // Crisp top bar at y=t + exact lower elliptical belly tangent to y=b!
                path.moveTo(r + buttExt, t)
                path.lineTo(l, t)
                path.lineTo(l, m - 4f)
                path.lineTo(cx, m - 4f)
                path.arcTo(RectF(l, m - 4f, r, b), 270f, 245f, false)
            }

            6 -> {
                // Smooth top arch tangent to y=t descending straight into closed bottom bowl tangent to y=b!
                path.arcTo(RectF(l, t, r, t + 30f), 335f, -155f, true)
                path.lineTo(l, b - rad)
                path.addRoundRect(RectF(l, m - 3f, r, b), rad, rad * 1.1f, Path.Direction.CW)
            }

            7 -> {
                // Crisp top bar at y=t + clean diagonal down to exact y=b
                path.moveTo(l - buttExt, t)
                path.lineTo(r, t)
                path.lineTo(cx - 3.5f, b + buttExt)
            }

            8 -> {
                path.addRoundRect(RectF(l + 0.8f, t, r - 0.8f, m), rad * 0.85f, rad * 0.9f, Path.Direction.CW)
                path.addRoundRect(RectF(l, m, r, b), rad * 0.9f, rad * 0.95f, Path.Direction.CW)
            }

            9 -> {
                // Exact symmetric mirror of 6: closed top bowl tangent to y=t + smooth descending tail tangent to y=b!
                path.addRoundRect(RectF(l, t, r, m + 3f), rad, rad * 1.1f, Path.Direction.CW)
                path.moveTo(r, t + rad)
                path.lineTo(r, b - 15f)
                path.arcTo(RectF(l, b - 30f, r, b), 0f, 155f, false)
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
