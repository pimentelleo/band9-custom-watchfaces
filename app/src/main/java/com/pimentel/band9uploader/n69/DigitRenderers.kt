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
    }

    /** Render 12x28 STEPS/KCAL telemetry digit tailored to the theme style. */
    fun renderStepsDigit(
        style: DigitStyle,
        digit: Int,
        ink: Int,
        shadow: Int?,
        ghostAll: Boolean = false,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(12, 28, Bitmap.Config.ARGB_8888)
        if (style == DigitStyle.DOT_MATRIX && !ghostAll) {
            val c = Canvas(bmp)
            val p = Paint().apply { isAntiAlias = false; color = ink }
            val g = GRID_5X9_DIGITS[digit]!!
            for (r in 0 until 9) {
                for (col in 0 until 5) {
                    if (g[r][col] == '1') {
                        val cx = 1 + col * 2
                        val cy = 3 + r * 2
                        c.drawRect(cx.toFloat(), cy.toFloat(), (cx + 1.5f), (cy + 1.5f), p)
                    }
                }
            }
            return bmp
        }
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[digit]!!
        val bold = style == DigitStyle.BOLD_SPORT || style == DigitStyle.PIXEL_8BIT ||
            style == DigitStyle.BAUHAUS_SANS || style == DigitStyle.COMIC_BOLD || style == DigitStyle.POCKET_ROUND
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
                'A' to ((2..8).map { it to 3 } + (3..7).map { it to 4 }),
                'D' to ((3..7).map { it to 22 } + (2..8).map { it to 23 }),
                'G' to ((3..7).map { it to 12 } + (2..8).map { it to 13 } + (3..7).map { it to 14 }),
                'F' to ((4..11).map { 1 to it } + (5..11).map { 2 to it }),
                'B' to ((4..11).map { 9 to it } + (5..11).map { 8 to it }),
                'E' to ((15..22).map { 1 to it } + (15..21).map { 2 to it }),
                'C' to ((15..22).map { 9 to it } + (15..21).map { 8 to it }),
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

    /** Render 10x14 small digit (used for MM/DD, Battery %, AND live ARM digital :SS seconds!). */
    fun renderDateDigit(
        style: DigitStyle,
        digit: Int,
        ink: Int,
        shadow: Int?,
        ghostAll: Boolean = false,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(10, 14, Bitmap.Config.ARGB_8888)
        if (style == DigitStyle.DOT_MATRIX && !ghostAll) {
            val g = PIXEL_5X7_DIGITS[digit]!!
            for (r in 0 until 7) {
                for (col in 0 until 5) {
                    if (g[r][col] == '1') {
                        val px = col * 2
                        val py = r * 2
                        if (px < 10 && py < 14) bmp.setPixel(px, py, ink)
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

    // -------------------------------------------------------------------------
    // 8 Distinct 32x76 Main Clock Digit Geometries
    // -------------------------------------------------------------------------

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
        val x0 = 2f + inset
        val x1 = 29f - inset
        val y0 = 3f + inset
        val ym = 37f
        val y1 = 71f - inset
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

    /** Nothing OS / Teenage Engineering circular 5x9 dot-matrix LED digits. */
    private fun renderDotMatrixTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = GRID_5X9_DIGITS[if (ghostAll) 8 else d]!!
        // 5 cols * 6px pitch (x = 1..29), 9 rows * 8px pitch (y = 2..72)
        for (r in 0 until 9) {
            for (col in 0 until 5) {
                if (ghostAll || grid[r][col] == '1') {
                    val cx = 4f + col * 6f
                    val cy = 6f + r * 8f
                    p.color = ink
                    c.drawCircle(cx, cy, 2.3f, p)
                } else if (shadow != null && shadow != 0xFF000000.toInt()) {
                    // Subtle unlit dot matrix hole on non-pure-black palettes
                    val cx = 4f + col * 6f
                    val cy = 6f + r * 8f
                    p.color = shadow
                    c.drawCircle(cx, cy, 1.2f, p)
                }
            }
        }
        return bmp
    }

    /** Cyberpunk sharp angular HUD digits with cut corners and bright neon core. */
    private fun renderCyberTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val active = if (ghostAll) "ABCDEFG" else SEG_MAP[d]!!

        fun drawRectSeg(ch: Char, pad: Float, dx: Float, dy: Float) {
            val r = when (ch) {
                'A' -> RectF(4f + pad, 3f + pad, 28f - pad, 9f - pad)
                'D' -> RectF(4f + pad, 65f + pad, 28f - pad, 71f - pad)
                'G' -> RectF(6f + pad, 34f + pad, 26f - pad, 40f - pad)
                'F' -> RectF(2f + pad, 7f + pad, 8f - pad, 35f - pad)
                'B' -> RectF(24f + pad, 7f + pad, 30f - pad, 35f - pad)
                'E' -> RectF(2f + pad, 39f + pad, 8f - pad, 67f - pad)
                'C' -> RectF(24f + pad, 39f + pad, 30f - pad, 67f - pad)
                else -> return
            }
            r.offset(dx, dy)
            c.drawRect(r, p)
        }

        if (shadow != null && !ghostAll) {
            p.color = shadow
            for (ch in active) drawRectSeg(ch, -1f, 1f, 1f)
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
    private fun renderCrtTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = GRID_5X9_DIGITS[if (ghostAll) 8 else d]!!

        for (r in 0 until 9) {
            for (col in 0 until 5) {
                if (grid[r][col] == '1') {
                    val x = 1f + col * 6f
                    val y = 2f + r * 8f
                    if (shadow != null && !ghostAll) {
                        p.color = shadow
                        c.drawRect(x - 1f, y - 1f, x + 6f, y + 8f, p)
                    }
                    p.color = ink
                    c.drawRect(x, y, x + 5f, y + 7f, p)
                    if (!ghostAll) {
                        p.color = core
                        c.drawRect(x + 1f, y + 2f, x + 4f, y + 5f, p)
                    }
                }
            }
        }
        return bmp
    }

    /** Glowing Nixie / VFD vintage rounded filament tube digits with white-hot core. */
    private fun renderNixieTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        fun traceDigitPath(num: Int): Path {
            val path = Path()
            val l = 6f; val r = 26f; val cx = 16f
            val t = 7f; val m = 37f; val b = 68f
            when (num) {
                0 -> path.addRoundRect(RectF(l, t, r, b), 10f, 10f, Path.Direction.CW)
                1 -> {
                    path.moveTo(11f, 16f); path.lineTo(17f, t); path.lineTo(17f, b)
                    path.moveTo(10f, b); path.lineTo(24f, b)
                }
                2 -> {
                    path.moveTo(l, 18f); path.cubicTo(l, t, r, t, r, 19f)
                    path.cubicTo(r, 32f, l, 46f, l, b); path.lineTo(r, b)
                }
                3 -> {
                    path.moveTo(l, 15f); path.cubicTo(l, t, r, t, r, 20f)
                    path.cubicTo(r, 31f, 18f, m, 13f, m)
                    path.cubicTo(20f, m, r, 43f, r, 54f)
                    path.cubicTo(r, b, l, b, l, 58f)
                }
                4 -> {
                    path.moveTo(22f, b); path.lineTo(22f, t); path.lineTo(l, 48f); path.lineTo(r + 1f, 48f)
                }
                5 -> {
                    path.moveTo(r, t); path.lineTo(l + 1f, t); path.lineTo(l, 34f)
                    path.cubicTo(l + 5f, 30f, r, 32f, r, 50f)
                    path.cubicTo(r, b, l, b, l, 58f)
                }
                6 -> {
                    path.moveTo(r - 2f, 14f); path.cubicTo(r - 4f, t, l, t, l, 30f)
                    path.lineTo(l, 52f)
                    path.addRoundRect(RectF(l, 34f, r, b), 10f, 10f, Path.Direction.CW)
                }
                7 -> {
                    path.moveTo(l, t); path.lineTo(r, t); path.lineTo(13f, b)
                }
                8 -> {
                    path.addRoundRect(RectF(l + 1f, t, r - 1f, m), 9f, 9f, Path.Direction.CW)
                    path.addRoundRect(RectF(l, m, r, b), 10f, 10f, Path.Direction.CW)
                }
                9 -> {
                    path.addRoundRect(RectF(l, t, r, 40f), 10f, 10f, Path.Direction.CW)
                    path.moveTo(r, 24f); path.lineTo(r, 52f)
                    path.cubicTo(r, b, l + 2f, b, l + 2f, 60f)
                }
            }
            return path
        }

        val path = traceDigitPath(if (ghostAll) 8 else d)
        if (ghostAll) {
            p.color = ink
            p.strokeWidth = 3f
            c.drawPath(path, p)
            return bmp
        }
        // 3-layer glowing Nixie/VFD filament: outer halo -> neon body -> white-hot filament core
        if (shadow != null) {
            p.color = shadow
            p.strokeWidth = 9f
            c.drawPath(path, p)
        }
        p.color = ink
        p.strokeWidth = 5.5f
        c.drawPath(path, p)
        p.color = core
        p.strokeWidth = 2f
        c.drawPath(path, p)
        return bmp
    }

    /** Crisp 8-bit Pixel Arcade digits with 2px retro drop shadow & top bevel highlight. */
    private fun renderPixelArcadeTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = PIXEL_5X7_DIGITS[if (ghostAll) 8 else d]!!
        // Each pixel block = 5x9px (5*5=25 wide, 7*9=63 tall -> centered x=3, y=6)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            for (r in 0 until 7) {
                for (col in 0 until 5) {
                    if (grid[r][col] == '1') {
                        val x = 3f + col * 5f + 3f
                        val y = 6f + r * 9f + 3f
                        c.drawRect(x, y, x + 5f, y + 9f, p)
                    }
                }
            }
        }
        for (r in 0 until 7) {
            for (col in 0 until 5) {
                if (grid[r][col] == '1') {
                    val x = 3f + col * 5f
                    val y = 6f + r * 9f
                    p.color = ink
                    c.drawRect(x, y, x + 5f, y + 9f, p)
                    if (!ghostAll && r < 2 && core != ink) {
                        p.color = core
                        c.drawRect(x, y, x + 5f, y + 3f, p)
                    }
                }
            }
        }
        return bmp
    }

    /** Aviation MFD / Cockpit ISO-3098 technical rounded-rect instrument digits. */
    private fun renderCockpitTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.MITER
        }
        val path = buildGeometricSansPath(if (ghostAll) 8 else d, radius = 5f)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        return bmp
    }

    /** Clean Swiss/Bauhaus high-contrast thick sans-serif digits for E-Ink Paper. */
    private fun renderBauhausTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = 6.5f
            strokeCap = Paint.Cap.BUTT
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildGeometricSansPath(if (ghostAll) 8 else d, radius = 9f)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        return bmp
    }

    /** Chunky friendly rounded toy-console digits for Pocket Bot. */
    private fun renderPocketRoundTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildGeometricSansPath(if (ghostAll) 8 else d, radius = 10f)
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(2f, 2f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        return bmp
    }

    /** Glowing sci-fi dimensional lab neon digits with double-layer bright plasma core. */
    private fun renderPortalNeonTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = buildGeometricSansPath(if (ghostAll) 8 else d, radius = 8f)
        if (ghostAll) {
            p.color = ink; p.strokeWidth = 3f; c.drawPath(path, p)
            return bmp
        }
        if (shadow != null) {
            p.color = shadow; p.strokeWidth = 10f; c.drawPath(path, p)
        }
        p.color = ink; p.strokeWidth = 6f; c.drawPath(path, p)
        p.color = core; p.strokeWidth = 2.5f; c.drawPath(path, p)
        return bmp
    }

    /** 90s Virtual Pet crisp separated square-LCD pixel grid digits. */
    private fun renderPetPixelTime(d: Int, ink: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val grid = GRID_5X9_DIGITS[if (ghostAll) 8 else d]!!
        // Distinct 4x6px LCD squares with 2px crisp grid gap (classic 90s virtual pet LCD feel!)
        for (r in 0 until 9) {
            for (col in 0 until 5) {
                if (grid[r][col] == '1') {
                    val x = 2f + col * 6f
                    val y = 3f + r * 8f
                    if (shadow != null && !ghostAll) {
                        p.color = shadow
                        c.drawRect(x + 1f, y + 1f, x + 5f, y + 7f, p)
                    }
                    p.color = ink
                    c.drawRect(x, y, x + 4f, y + 6f, p)
                }
            }
        }
        return bmp
    }

    /** Bold graphic-novel / comic pop-art digits with punchy hard offset color shadow! */
    private fun renderComicBoldTime(d: Int, ink: Int, core: Int, shadow: Int?, ghostAll: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(32, 76, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            strokeWidth = 7.5f
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.BEVEL
        }
        val path = buildGeometricSansPath(if (ghostAll) 8 else d, radius = 4f)
        // Hard 3px comic-book cyan/magenta pop shadow!
        if (shadow != null && !ghostAll) {
            p.color = shadow
            c.save(); c.translate(3f, 3f); c.drawPath(path, p); c.restore()
        }
        p.color = ink
        c.drawPath(path, p)
        // Crisp inner comic highlight accent
        if (!ghostAll && core != ink) {
            p.color = core
            p.strokeWidth = 2.5f
            c.drawPath(path, p)
        }
        return bmp
    }

    private fun buildGeometricSansPath(num: Int, radius: Float): Path {
        val path = Path()
        val l = 5f; val r = 27f
        val t = 6f; val m = 37f; val b = 69f
        when (num) {
            0 -> path.addRoundRect(RectF(l, t, r, b), radius, radius, Path.Direction.CW)
            1 -> {
                path.moveTo(9f, 16f); path.lineTo(18f, t); path.lineTo(18f, b)
            }
            2 -> {
                path.moveTo(l, 19f); path.cubicTo(l, t, r, t, r, 19f)
                path.lineTo(r, 28f); path.lineTo(l, 56f); path.lineTo(l, b); path.lineTo(r, b)
            }
            3 -> {
                path.moveTo(l + 1f, 14f)
                path.cubicTo(l + 2f, t, r, t, r, 19f)
                path.cubicTo(r, 31f, 20f, m, 12f, m)
                path.cubicTo(20f, m, r, 44f, r, 55f)
                path.cubicTo(r, b, l + 2f, b, l + 1f, 60f)
            }
            4 -> {
                path.moveTo(23f, b); path.lineTo(23f, t); path.lineTo(l, 48f); path.lineTo(r + 1f, 48f)
            }
            5 -> {
                path.moveTo(r, t); path.lineTo(l + 1f, t); path.lineTo(l, 34f)
                path.lineTo(r - 6f, 34f)
                path.cubicTo(r, 34f, r, 44f, r, 52f)
                path.cubicTo(r, b, l + 4f, b, l, 62f)
            }
            6 -> {
                // Smooth curved top arch descending into the bottom bowl (no flat top, no protruding leg!)
                path.moveTo(r - 2f, 14f)
                path.cubicTo(r - 4f, t, l, t, l, 26f)
                path.lineTo(l, 52f)
                path.addRoundRect(RectF(l, 35f, r, b), radius * 0.85f, radius * 0.85f, Path.Direction.CW)
            }
            7 -> {
                path.moveTo(l, t); path.lineTo(r, t); path.lineTo(12f, b)
            }
            8 -> {
                path.addRoundRect(RectF(l + 1f, t, r - 1f, m), radius * 0.7f, radius * 0.7f, Path.Direction.CW)
                path.addRoundRect(RectF(l, m, r, b), radius * 0.75f, radius * 0.75f, Path.Direction.CW)
            }
            9 -> {
                // Clean symmetric mirror of '6' (no protruding bottom-right corner!)
                path.addRoundRect(RectF(l, t, r, 40f), radius * 0.85f, radius * 0.85f, Path.Direction.CW)
                path.moveTo(r, 23f)
                path.lineTo(r, 49f)
                path.cubicTo(r, b, l + 4f, b, l + 2f, 61f)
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
