package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.pimentel.band9uploader.n69.WatchfaceThemes.ColorPalette
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle

/**
 * Unified 10-Theme on-device Watchface Studio renderer for Xiaomi Smart Band 9 Active
 * (172x320, dial15_nine layout + verified ARMv8-M Live Hook).
 *
 * Generates all 48 LVGL sprites (themed background, bespoke digits, segmented battery icons,
 * STEPS/KCAL labels, and live-simulated preview) directly on Android Canvas.
 */
object RetroLcdGenerator {

    data class Config(
        val theme: ThemeStyle = ThemeStyle.RETRO_LCD,
        val palette: ColorPalette = ThemeStyle.RETRO_LCD.palettes.first(),
        val title: String = ThemeStyle.RETRO_LCD.defaultTitle,
        val subtitle: String = ThemeStyle.RETRO_LCD.defaultSubtitle,
        val showGhosts: Boolean = true,
        val liveArmMode: Boolean = true,
        val customPhoto: Bitmap? = null,
    )

    data class GeneratedPack(
        val frames: Map<String, Bitmap>,
        val preview: Bitmap,
        val liveInkArgb: Int,
    )

    private const val CASE_BEVEL = 0xFF383D44.toInt()
    private const val CASE_GROOVE = 0xFF090B0C.toInt()

    private val FONT_5X7 = mapOf(
        'A' to listOf("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
        'B' to listOf("11110", "10001", "10001", "11110", "10001", "10001", "11110"),
        'C' to listOf("01110", "10001", "10000", "10000", "10000", "10001", "01110"),
        'D' to listOf("11110", "10001", "10001", "10001", "10001", "10001", "11110"),
        'E' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
        'F' to listOf("11111", "10000", "10000", "11110", "10000", "10000", "10000"),
        'G' to listOf("01110", "10001", "10000", "10111", "10001", "10001", "01110"),
        'H' to listOf("10001", "10001", "10001", "11111", "10001", "10001", "10001"),
        'I' to listOf("01110", "00100", "00100", "00100", "00100", "00100", "01110"),
        'J' to listOf("00111", "00010", "00010", "00010", "10010", "10010", "01100"),
        'K' to listOf("10001", "10010", "10100", "11000", "10100", "10010", "10001"),
        'L' to listOf("10000", "10000", "10000", "10000", "10000", "10000", "11111"),
        'M' to listOf("10001", "11011", "10101", "10101", "10001", "10001", "10001"),
        'N' to listOf("10001", "11001", "10101", "10011", "10001", "10001", "10001"),
        'O' to listOf("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
        'P' to listOf("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
        'Q' to listOf("01110", "10001", "10001", "10001", "10101", "10010", "01101"),
        'R' to listOf("11110", "10001", "10001", "11110", "10100", "10010", "10001"),
        'S' to listOf("01111", "10000", "10000", "01110", "00001", "00001", "11110"),
        'T' to listOf("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
        'U' to listOf("10001", "10001", "10001", "10001", "10001", "10001", "01110"),
        'V' to listOf("10001", "10001", "10001", "10001", "10001", "01010", "00100"),
        'W' to listOf("10001", "10001", "10001", "10101", "10101", "11011", "10001"),
        'X' to listOf("10001", "10001", "01010", "00100", "01010", "10001", "10001"),
        'Y' to listOf("10001", "10001", "01010", "00100", "00100", "00100", "00100"),
        'Z' to listOf("11111", "00001", "00010", "00100", "01000", "10000", "11111"),
        '0' to listOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        '1' to listOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to listOf("01110", "10001", "00001", "00110", "01000", "10000", "11111"),
        '3' to listOf("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
        '4' to listOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '5' to listOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '6' to listOf("01110", "10000", "11110", "10001", "10001", "10001", "01110"),
        '7' to listOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        '8' to listOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '9' to listOf("01110", "10001", "10001", "01111", "00001", "00001", "01110"),
        '-' to listOf("00000", "00000", "00000", "11111", "00000", "00000", "00000"),
        '.' to listOf("00000", "00000", "00000", "00000", "00000", "01100", "01100"),
        '/' to listOf("00001", "00010", "00010", "00100", "01000", "01000", "10000"),
        ':' to listOf("00000", "00100", "00100", "00000", "00100", "00100", "00000"),
        '!' to listOf("00100", "00100", "00100", "00100", "00100", "00000", "00100"),
        '%' to listOf("11001", "11010", "00010", "00100", "01000", "01011", "10011"),
        ' ' to listOf("000", "000", "000", "000", "000", "000", "000"),
    )

    private val FONT_3X5 = mapOf(
        'A' to listOf("010", "101", "111", "101", "101"),
        'B' to listOf("110", "101", "110", "101", "110"),
        'C' to listOf("011", "100", "100", "100", "011"),
        'D' to listOf("110", "101", "101", "101", "110"),
        'E' to listOf("111", "100", "110", "100", "111"),
        'F' to listOf("111", "100", "110", "100", "100"),
        'G' to listOf("011", "100", "101", "101", "011"),
        'H' to listOf("101", "101", "111", "101", "101"),
        'I' to listOf("111", "010", "010", "010", "111"),
        'J' to listOf("001", "001", "001", "101", "010"),
        'K' to listOf("101", "101", "110", "101", "101"),
        'L' to listOf("100", "100", "100", "100", "111"),
        'M' to listOf("10001", "11011", "10101", "10001", "10001"),
        'N' to listOf("1001", "1101", "1011", "1001", "1001"),
        'O' to listOf("010", "101", "101", "101", "010"),
        'P' to listOf("110", "101", "110", "100", "100"),
        'Q' to listOf("010", "101", "101", "111", "011"),
        'R' to listOf("110", "101", "110", "101", "101"),
        'S' to listOf("011", "100", "010", "001", "110"),
        'T' to listOf("111", "010", "010", "010", "010"),
        'U' to listOf("101", "101", "101", "101", "111"),
        'V' to listOf("101", "101", "101", "101", "010"),
        'W' to listOf("10001", "10001", "10101", "11011", "10001"),
        'X' to listOf("101", "101", "010", "101", "101"),
        'Y' to listOf("101", "101", "010", "010", "010"),
        'Z' to listOf("111", "001", "010", "100", "111"),
        '0' to listOf("111", "101", "101", "101", "111"),
        '1' to listOf("010", "110", "010", "010", "111"),
        '2' to listOf("110", "001", "010", "100", "111"),
        '3' to listOf("110", "001", "010", "001", "110"),
        '4' to listOf("101", "101", "111", "001", "001"),
        '5' to listOf("111", "100", "110", "001", "110"),
        '6' to listOf("011", "100", "111", "101", "111"),
        '7' to listOf("111", "001", "010", "010", "010"),
        '8' to listOf("111", "101", "111", "101", "111"),
        '9' to listOf("111", "101", "111", "001", "110"),
        '-' to listOf("000", "000", "111", "000", "000"),
        '.' to listOf("000", "000", "000", "000", "010"),
        '·' to listOf("000", "000", "010", "000", "000"),
        ':' to listOf("000", "010", "000", "010", "000"),
        '!' to listOf("010", "010", "010", "000", "010"),
        '/' to listOf("001", "001", "010", "100", "100"),
        ' ' to listOf("00", "00", "00", "00", "00"),
    )

    fun generate(cfg: Config): GeneratedPack {
        val p = cfg.palette
        val style = cfg.theme.digitStyle
        val frames = LinkedHashMap<String, Bitmap>()

        val inkColor = if (cfg.customPhoto != null) Color.WHITE else p.ink
        val coreColor = if (cfg.customPhoto != null) Color.WHITE else p.inkCore
        val dropColor = if (cfg.customPhoto != null) 0xFF14181C.toInt() else p.dropShadow
        val ghostColor = if (cfg.customPhoto != null) 0xFF333C46.toInt() else p.ghost
        val liveBarColor = if (cfg.customPhoto != null) Color.WHITE else p.liveBarInk
        val useDrop = cfg.theme != ThemeStyle.MINIMAL_NOTHING && cfg.theme != ThemeStyle.EINK_PAPER

        val bg = renderBackground(cfg, inkColor, dropColor)
        frames["dl15_bg"] = bg

        val digitShadow = if (useDrop) dropColor else null
        for (d in 0..9) {
            frames["dl15_time_$d"] = DigitRenderers.renderTimeDigit(style, d, inkColor, coreColor, digitShadow, ghostAll = false)
            frames["dl15_steps_$d"] = DigitRenderers.renderStepsDigit(style, d, inkColor, digitShadow, ghostAll = false)
            frames["dl15_date_$d"] = DigitRenderers.renderDateDigit(style, d, inkColor, digitShadow, ghostAll = false)
        }
        frames["dl15_date_10"] = renderDateSlash(inkColor, digitShadow)

        for (lvl in 0..10) {
            frames["dl15_battery_icon_$lvl"] = renderBatteryIcon(cfg.theme, lvl, inkColor, digitShadow, ghostColor, p.accentPrimary)
        }

        val lblSteps = renderLabel(cfg.theme, "STEPS", 50, 20, 2, 14, inkColor, digitShadow, p.accentPrimary)
        val lblKcal = renderLabel(cfg.theme, "KCAL", 36, 20, 4, 16, inkColor, digitShadow, p.accentPrimary)
        frames["dl15_steps_en"] = lblSteps
        frames["dl15_steps_zh"] = lblSteps
        frames["dl15_kcal_en"] = lblKcal
        frames["dl15_kcal_zh"] = lblKcal

        // Compose realistic 172x320 preview
        val preview = bg.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(preview)
        "08420".forEachIndexed { idx, ch -> c.drawBitmap(frames["dl15_steps_$ch"]!!, (13 + idx * 12).toFloat(), 16f, null) }
        c.drawBitmap(lblSteps, 18f, 47f, null)
        "0345".forEachIndexed { idx, ch -> c.drawBitmap(frames["dl15_steps_$ch"]!!, (112 + idx * 12).toFloat(), 16f, null) }
        c.drawBitmap(lblKcal, 118f, 45f, null)
        listOf(12, 47, 93, 128).zip("1035".toList()).forEach { (tx, ch) ->
            c.drawBitmap(frames["dl15_time_$ch"]!!, tx.toFloat(), 204f, null)
        }
        listOf(14, 24, 40, 50).zip("1204".toList()).forEach { (dx, ch) ->
            c.drawBitmap(frames["dl15_date_$ch"]!!, dx.toFloat(), 293f, null)
        }
        listOf(89, 99, 109).zip("085".toList()).forEach { (bx, ch) ->
            c.drawBitmap(frames["dl15_date_$ch"]!!, bx.toFloat(), 293f, null)
        }
        c.drawBitmap(frames["dl15_battery_icon_8"]!!, 134f, 293f, null)

        // Simulate the 27 live ARMv8-M widgets in the preview (sec=28 -> 7 blocks, wday=3 'Q', 24H ON, colon ON)
        if (cfg.liveArmMode && cfg.customPhoto == null) {
            val livePaint = Paint().apply { isAntiAlias = false; color = liveBarColor }
            for (i in 0 until 7) {
                val bx = 19 + i * 9
                c.drawRect(bx.toFloat(), 168f, (bx + 7).toFloat(), 179f, livePaint)
            }
            c.drawBitmap(frames["dl15_date_2"]!!, 134f, 134f, null)
            c.drawBitmap(frames["dl15_date_8"]!!, 145f, 134f, null)
            val wdayX = 14 + 3 * 12
            c.drawRect(wdayX.toFloat(), 144f, (wdayX + 9).toFloat(), 148f, livePaint)
            c.drawRect(102f, 144f, 120f, 148f, livePaint)
            c.drawRect(83f, 223f, 89f, 231f, livePaint)
            c.drawRect(83f, 251f, 89f, 259f, livePaint)
        }

        frames["dl15_preview"] = Bitmap.createScaledBitmap(preview, 124, 222, true)
        return GeneratedPack(frames, preview, liveBarColor)
    }

    // =========================================================================
    // 10 Bespoke Theme Background Architectures (172x320, <= 40 discrete colors)
    // =========================================================================
    private fun renderBackground(cfg: Config, inkColor: Int, dropColor: Int): Bitmap {
        val p = cfg.palette
        val theme = cfg.theme
        val bmp = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false }
        val isLive = cfg.liveArmMode && cfg.customPhoto == null
        val useDrop = theme != ThemeStyle.MINIMAL_NOTHING && theme != ThemeStyle.EINK_PAPER

        if (cfg.customPhoto != null) {
            drawCenterCropPhoto(canvas, cfg.customPhoto, 172, 320)
            paint.color = 0xAA0E1216.toInt()
            canvas.drawRoundRect(RectF(6f, 8f, 166f, 70f), 12f, 12f, paint)
            canvas.drawRoundRect(RectF(6f, 194f, 166f, 312f), 14f, 14f, paint)
        } else {
            canvas.drawColor(p.bgOuter)
            when (theme) {
                ThemeStyle.RETRO_LCD -> drawRetroLcdFrame(bmp, canvas, p, cfg)
                ThemeStyle.MINIMAL_NOTHING -> drawMinimalNothingFrame(bmp, canvas, p, cfg)
                ThemeStyle.CYBER_HUD -> drawCyberHudFrame(bmp, canvas, p, cfg)
                ThemeStyle.CRT_TERMINAL -> drawCrtTerminalFrame(bmp, canvas, p, cfg)
                ThemeStyle.GSHOCK_TACTICAL -> drawGshockFrame(bmp, canvas, p, cfg)
                ThemeStyle.VFD_NIXIE -> drawVfdNixieFrame(bmp, canvas, p, cfg)
                ThemeStyle.PIXEL_ARCADE -> drawPixelArcadeFrame(bmp, canvas, p, cfg)
                ThemeStyle.AVIATION_COCKPIT -> drawAviationCockpitFrame(bmp, canvas, p, cfg)
                ThemeStyle.RACING_DASH -> drawRacingDashFrame(bmp, canvas, p, cfg)
                ThemeStyle.EINK_PAPER -> drawEinkPaperFrame(bmp, canvas, p, cfg)
                ThemeStyle.POCKET_BOT -> drawPocketBotFrame(bmp, canvas, p, cfg)
                ThemeStyle.PORTAL_SCIFI -> drawPortalScifiFrame(bmp, canvas, p, cfg)
                ThemeStyle.VIRTUAL_PET -> drawVirtualPetFrame(bmp, canvas, p, cfg)
                ThemeStyle.COMIC_POP -> drawComicPopFrame(bmp, canvas, p, cfg)
            }

            // Live ARM Row 1 (D S T Q Q S S + 24H + SEC) & Row 2 (0..60 Chronograph Bar)
            if (isLive) {
                drawLiveRowsBackground(bmp, canvas, theme, p, cfg.showGhosts)
            } else {
                val info = "BAND 9 ACTIVE · 5ATM"
                drawPixelText(bmp, info, (172 - textWidth(info, FONT_3X5)) / 2, 154, p.rule, FONT_3X5)
            }

            // Common structural hairlines around main clock & bottom row
            paint.style = Paint.Style.FILL
            paint.color = p.rule
            canvas.drawLine(13f, 189f, 159f, 189f, paint)
            canvas.drawLine(13f, 286f, 159f, 286f, paint)
            canvas.drawLine(74f, 290f, 74f, 308f, paint)
        }

        // Ghosted 88 segments (when enabled and supported by theme)
        if (cfg.showGhosts && cfg.customPhoto == null && theme.supportsGhosts) {
            val ghostStep = DigitRenderers.renderStepsDigit(theme.digitStyle, 8, p.ghost, null, ghostAll = true)
            for (sx in intArrayOf(13, 25, 37, 49, 61, 112, 124, 136, 148)) {
                canvas.drawBitmap(ghostStep, sx.toFloat(), 16f, null)
            }
            val ghostTime = DigitRenderers.renderTimeDigit(theme.digitStyle, 8, p.ghost, p.ghost, null, ghostAll = true)
            for (tx in intArrayOf(12, 47, 93, 128)) {
                canvas.drawBitmap(ghostTime, tx.toFloat(), 204f, null)
            }
            val ghostDate = DigitRenderers.renderDateDigit(theme.digitStyle, 8, p.ghost, null, ghostAll = true)
            for (dx in intArrayOf(14, 24, 40, 50, 89, 99, 109)) {
                canvas.drawBitmap(ghostDate, dx.toFloat(), 293f, null)
            }
        }

        // Colon ':' between HH and MM (x=83..88): ghosted in Live ARM mode (blinks via ARM code!)
        for (cy in intArrayOf(223, 251)) {
            if (isLive) {
                paint.color = p.ghost
                canvas.drawRect(83f, cy.toFloat(), 89f, (cy + 8).toFloat(), paint)
            } else {
                if (useDrop) {
                    paint.color = dropColor
                    canvas.drawRect(85f, (cy + 2).toFloat(), 91f, (cy + 10).toFloat(), paint)
                }
                paint.color = inkColor
                canvas.drawRect(83f, cy.toFloat(), 89f, (cy + 8).toFloat(), paint)
            }
        }

        // Date slash '/' in gap x=34..39
        val slashPts = listOf(38 to 294, 38 to 295, 37 to 296, 37 to 297, 36 to 298, 36 to 299, 35 to 300, 35 to 301, 34 to 302, 34 to 303)
        if (useDrop) {
            for ((sx, sy) in slashPts) {
                bmp.setPixel(sx + 1, sy + 1, dropColor)
                bmp.setPixel(sx + 2, sy + 1, dropColor)
            }
        }
        for ((sx, sy) in slashPts) {
            bmp.setPixel(sx, sy, inkColor)
            bmp.setPixel(sx + 1, sy, inkColor)
        }

        // Battery '%' sign at x=122, y=296
        drawPixelText(bmp, "%", 122, 296, inkColor, FONT_5X7, shadow = if (useDrop) dropColor else null)

        return bmp
    }

    private fun drawLiveRowsBackground(
        bmp: Bitmap,
        canvas: Canvas,
        theme: ThemeStyle,
        p: ColorPalette,
        showGhosts: Boolean,
    ) {
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }

        // Row 1 (y=132..155): D S T Q Q S S + 24H + SEC
        val days = charArrayOf('D', 'S', 'T', 'Q', 'Q', 'S', 'S')
        for (d in days.indices) {
            val bx = 14 + d * 12
            drawPixelText(bmp, days[d].toString(), bx + 2, 133, p.ink, FONT_5X7, spacing = 0)
            paint.color = p.ghost
            canvas.drawRect(bx.toFloat(), 144f, (bx + 9).toFloat(), 148f, paint)
        }

        drawPixelText(bmp, "24H", 105, 135, p.accentSecondary, FONT_3X5)
        paint.color = p.ghost
        canvas.drawRect(102f, 144f, 120f, 148f, paint)

        if (showGhosts) {
            val ghostSec = DigitRenderers.renderDateDigit(theme.digitStyle, 8, p.ghost, null, ghostAll = true)
            canvas.drawBitmap(ghostSec, 134f, 134f, null)
            canvas.drawBitmap(ghostSec, 145f, 134f, null)
        }
        drawPixelText(bmp, "SEC", 139, 150, p.rule, FONT_3X5)

        paint.color = p.rule
        canvas.drawLine(13f, 157f, 159f, 157f, paint)

        // Row 2 (y=159..187): 60-second Chronograph Bar (15 unlit blocks at 19+i*9, 168, 7x11)
        for ((idx, lbl) in listOf(0 to "0", 3 to "15", 7 to "30", 11 to "45", 14 to "60")) {
            val bx = 19 + idx * 9 + 3
            val lblColor = if (theme == ThemeStyle.RACING_DASH && idx >= 11) p.accentPrimary else p.rule
            drawPixelText(bmp, lbl, bx - textWidth(lbl, FONT_3X5) / 2, 160, lblColor, FONT_3X5)
        }
        for (i in 0 until 15) {
            val bx = 19 + i * 9
            paint.color = p.ghost
            canvas.drawRect(bx.toFloat(), 168f, (bx + 7).toFloat(), 179f, paint)
            // Theme-specific chronograph track accent
            paint.color = when {
                theme == ThemeStyle.RACING_DASH && i >= 11 -> p.accentPrimary
                theme == ThemeStyle.AVIATION_COCKPIT && i % 3 == 0 -> p.accentSecondary
                else -> p.rule
            }
            val tickH = if (i == 0 || i == 4 || i == 7 || i == 11 || i == 14) 3 else 2
            canvas.drawLine((bx + 3).toFloat(), 181f, (bx + 3).toFloat(), (181 + tickH).toFloat(), paint)
        }
    }

    // ---- 1. RETRO LCD ----
    private fun drawRetroLcdFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        paint.style = Paint.Style.STROKE; paint.color = 0xFF1C1F23.toInt()
        canvas.drawRoundRect(RectF(1f, 1f, 170f, 318f), 22f, 22f, paint)
        drawBeveledLcdPanel(canvas, 7, 8, 164, 70, p, scanlines = true)
        paint.style = Paint.Style.FILL; paint.color = p.rule
        canvas.drawLine(92f, 14f, 92f, 66f, paint)
        for (ty in intArrayOf(20, 32, 44, 56)) canvas.drawLine(91f, ty.toFloat(), 94f, ty.toFloat(), paint)
        drawStandardBanner(bmp, canvas, p, cfg, doubleBorder = true)
        drawBeveledLcdPanel(canvas, 7, 121, 164, 312, p, scanlines = true)
    }

    // ---- 2. NOTHING DOTS (Ultra-minimal pitch black + red dot + micro dots) ----
    private fun drawMinimalNothingFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        paint.style = Paint.Style.FILL; paint.color = p.panelBase
        canvas.drawRoundRect(RectF(6f, 8f, 165f, 70f), 14f, 14f, paint)
        canvas.drawRoundRect(RectF(6f, 121f, 165f, 312f), 14f, 14f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(6f, 8f, 165f, 70f), 14f, 14f, paint)
        canvas.drawRoundRect(RectF(6f, 121f, 165f, 312f), 14f, 14f, paint)
        // Dotted vertical divider in top panel
        paint.style = Paint.Style.FILL; paint.color = p.rule
        for (y in 16..62 step 6) canvas.drawCircle(92f, y.toFloat(), 1.2f, paint)
        // Clean Nothing banner with signature red LED dot!
        paint.color = p.bannerBg
        canvas.drawRect(6f, 76f, 165f, 115f, paint)
        paint.color = p.accentPrimary
        canvas.drawCircle(20f, 95f, 4f, paint)
        drawBannerText(bmp, p, cfg, xOffset = 5)
    }

    // ---- 3. CYBERPUNK HUD (Tactical grid + chamfered neon corner brackets) ----
    private fun drawCyberHudFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Subtle background HUD micro-grid
        paint.color = p.panelAlt
        for (gx in 12..160 step 16) canvas.drawLine(gx.toFloat(), 6f, gx.toFloat(), 314f, paint)
        for (gy in 12..308 step 16) canvas.drawLine(6f, gy.toFloat(), 166f, gy.toFloat(), paint)
        // Top & main tactical panels
        paint.color = p.panelBase
        canvas.drawRect(7f, 8f, 165f, 70f, paint)
        canvas.drawRect(7f, 121f, 165f, 312f, paint)
        // Neon HUD corner brackets
        drawCornerBrackets(canvas, 7f, 8f, 165f, 70f, 10f, p.panelBorder)
        drawCornerBrackets(canvas, 7f, 121f, 165f, 312f, 12f, p.panelBorder)
        paint.color = p.accentPrimary
        canvas.drawRect(91f, 16f, 93f, 64f, paint)
        // Angular Cyber banner with diagonal accent bars
        paint.color = p.bannerBg
        canvas.drawRect(7f, 76f, 165f, 115f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.accentSecondary
        canvas.drawRect(7f, 76f, 165f, 115f, paint)
        paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
        canvas.drawRect(7f, 76f, 13f, 115f, paint)
        canvas.drawRect(159f, 76f, 165f, 115f, paint)
        drawBannerText(bmp, p, cfg)
    }

    // ---- 4. CRT TERMINAL / PIP-BOY (Phosphor scanlines + console frame) ----
    private fun drawCrtTerminalFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        paint.color = p.panelBase
        canvas.drawRoundRect(RectF(6f, 7f, 166f, 313f), 16f, 16f, paint)
        // CRT phosphor scanlines across the whole display
        paint.color = p.panelAlt
        for (y in 10..310 step 3) canvas.drawLine(8f, y.toFloat(), 164f, y.toFloat(), paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(6f, 7f, 166f, 313f), 16f, 16f, paint)
        canvas.drawRoundRect(RectF(9f, 10f, 163f, 310f), 13f, 13f, paint)
        // Console separator bars
        paint.style = Paint.Style.FILL; paint.color = p.panelBorder
        canvas.drawRect(11f, 73f, 161f, 75f, paint)
        canvas.drawRect(11f, 117f, 161f, 119f, paint)
        canvas.drawLine(92f, 15f, 92f, 67f, paint)
        // Console prompt prefix ">"
        drawPixelText(bmp, "OK", 16, 86, p.accentPrimary, FONT_3X5)
        drawBannerText(bmp, p, cfg, xOffset = 6)
    }

    // ---- 5. G-SHOCK TACTICAL (Bolted octagonal shock guard + corner hex screws) ----
    private fun drawGshockFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Heavy molded case bumpers
        paint.color = p.panelAlt
        canvas.drawRoundRect(RectF(2f, 2f, 170f, 318f), 20f, 20f, paint)
        paint.color = p.bgOuter
        canvas.drawRoundRect(RectF(5f, 5f, 167f, 315f), 16f, 16f, paint)
        // 4 metallic hex bolts in corners
        for ((bx, by) in listOf(12f to 12f, 160f to 12f, 12f to 308f, 160f to 308f)) {
            paint.color = p.rule
            canvas.drawCircle(bx, by, 4f, paint)
            paint.color = p.bgOuter
            canvas.drawLine(bx - 2f, by, bx + 2f, by, paint)
        }
        // Top & main recessed tactical modules
        paint.color = p.panelBase
        canvas.drawRoundRect(RectF(8f, 10f, 164f, 70f), 8f, 8f, paint)
        canvas.drawRoundRect(RectF(8f, 121f, 164f, 310f), 8f, 8f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(8f, 10f, 164f, 70f), 8f, 8f, paint)
        canvas.drawRoundRect(RectF(8f, 121f, 164f, 310f), 8f, 8f, paint)
        // Industrial accent bumper banner
        paint.style = Paint.Style.FILL; paint.color = p.bannerBg
        canvas.drawRect(8f, 76f, 164f, 115f, paint)
        paint.color = p.accentPrimary
        canvas.drawRect(8f, 76f, 164f, 79f, paint)
        canvas.drawRect(8f, 112f, 164f, 115f, paint)
        paint.color = p.rule
        canvas.drawRect(91f, 16f, 93f, 64f, paint)
        drawBannerText(bmp, p, cfg)
    }

    // ---- 6. VFD / NIXIE TUBE (Recessed glass capsules + crosshatch anode mesh!) ----
    private fun drawVfdNixieFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        paint.color = p.panelBase
        canvas.drawRoundRect(RectF(6f, 8f, 166f, 70f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(6f, 121f, 166f, 312f), 12f, 12f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(6f, 8f, 166f, 70f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(6f, 121f, 166f, 312f), 12f, 12f, paint)
        // 4 individual glass Nixie/VFD capsules behind HH:MM with crosshatch mesh!
        for (tx in intArrayOf(11, 46, 92, 127)) {
            paint.style = Paint.Style.FILL; paint.color = p.bgOuter
            canvas.drawRoundRect(RectF(tx.toFloat(), 199f, (tx + 34).toFloat(), 281f), 9f, 9f, paint)
            // Fine anode mesh grid
            paint.color = p.panelAlt
            for (mx in tx + 4 until tx + 32 step 5) canvas.drawLine(mx.toFloat(), 202f, mx.toFloat(), 278f, paint)
            for (my in 204 until 278 step 6) canvas.drawLine((tx + 2).toFloat(), my.toFloat(), (tx + 32).toFloat(), my.toFloat(), paint)
            paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
            canvas.drawRoundRect(RectF(tx.toFloat(), 199f, (tx + 34).toFloat(), 281f), 9f, 9f, paint)
        }
        paint.style = Paint.Style.FILL; paint.color = p.rule
        canvas.drawLine(92f, 14f, 92f, 64f, paint)
        drawStandardBanner(bmp, canvas, p, cfg, doubleBorder = true)
    }

    // ---- 7. PIXEL ARCADE 8-BIT (Crisp stepped pixel cabinet border) ----
    private fun drawPixelArcadeFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        // Stepped 8-bit beveled cabinet boxes (zero anti-alias curves!)
        drawPixelBox(canvas, 6, 8, 166, 70, p.panelBase, p.panelBorder, p.accentPrimary)
        drawPixelBox(canvas, 6, 76, 166, 115, p.bannerBg, p.accentSecondary, p.accentPrimary)
        drawPixelBox(canvas, 6, 121, 166, 312, p.panelBase, p.panelBorder, p.accentPrimary)
        // Pixel divider dots in top scoreboard
        paint.color = p.accentSecondary
        for (y in 16..62 step 6) canvas.drawRect(91f, y.toFloat(), 93f, (y + 2).toFloat(), paint)
        drawBannerText(bmp, p, cfg)
    }

    // ---- 8. AVIATION COCKPIT MFD (Flight deck instrument frame + attitude ticks) ----
    private fun drawAviationCockpitFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        paint.color = p.panelBase
        canvas.drawRect(6f, 8f, 166f, 70f, paint)
        canvas.drawRect(6f, 121f, 166f, 312f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRect(6f, 8f, 166f, 70f, paint)
        canvas.drawRect(6f, 121f, 166f, 312f, paint)
        // Pitch-ladder aviation ticks along left/right edges of clock display
        paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
        for (y in 206..276 step 10) {
            val len = if (y == 236 || y == 246) 6f else 3f
            canvas.drawLine(7f, y.toFloat(), 7f + len, y.toFloat(), paint)
            canvas.drawLine(165f - len, y.toFloat(), 165f, y.toFloat(), paint)
        }
        // Center horizon chevrons in banner
        paint.color = p.bannerBg
        canvas.drawRect(6f, 76f, 166f, 115f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRect(6f, 76f, 166f, 115f, paint)
        paint.style = Paint.Style.FILL; paint.color = p.accentSecondary
        canvas.drawRect(10f, 94f, 22f, 96f, paint)
        canvas.drawRect(150f, 94f, 162f, 96f, paint)
        paint.color = p.rule
        canvas.drawLine(92f, 14f, 92f, 66f, paint)
        drawBannerText(bmp, p, cfg)
    }

    // ---- 9. MOTORSPORT RACING DASH (Carbon weave + checkered strip + redline) ----
    private fun drawRacingDashFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        paint.color = p.panelBase
        canvas.drawRoundRect(RectF(6f, 8f, 166f, 70f), 8f, 8f, paint)
        canvas.drawRoundRect(RectF(6f, 121f, 166f, 312f), 8f, 8f, paint)
        // Banner with carbon-weave micro-checker + checkered flag top trim!
        paint.color = p.bannerBg
        canvas.drawRect(6f, 76f, 166f, 115f, paint)
        paint.color = p.panelAlt
        for (cy in 80..112 step 4) {
            val off = if ((cy / 4) % 2 == 0) 0 else 2
            for (cx in 10 + off..160 step 4) canvas.drawRect(cx.toFloat(), cy.toFloat(), (cx + 2).toFloat(), (cy + 2).toFloat(), paint)
        }
        // Checkered flag strip at top of banner (y=76..79)
        for (i in 0 until 20) {
            val x = 6f + i * 8f
            paint.color = if (i % 2 == 0) p.ink else p.bgOuter
            canvas.drawRect(x, 76f, x + 4f, 79f, paint)
            paint.color = if (i % 2 == 0) p.bgOuter else p.ink
            canvas.drawRect(x + 4f, 76f, x + 8f, 79f, paint)
        }
        // Racing accent stripe at bottom of banner
        paint.color = p.accentPrimary
        canvas.drawRect(6f, 112f, 166f, 115f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(6f, 8f, 166f, 70f), 8f, 8f, paint)
        canvas.drawRoundRect(RectF(6f, 121f, 166f, 312f), 8f, 8f, paint)
        paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
        canvas.drawRect(91f, 14f, 93f, 64f, paint)
        drawBannerText(bmp, p, cfg)
    }

    // ---- 10. E-INK PAPER / BAUHAUS (Architectural matte ink lines on paper) ----
    private fun drawEinkPaperFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        paint.color = p.panelBase
        canvas.drawRect(4f, 4f, 168f, 316f, paint)
        // Crisp 2px Bauhaus black outer & section rules
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRect(6f, 8f, 166f, 70f, paint)
        canvas.drawRect(6f, 121f, 166f, 312f, paint)
        paint.strokeWidth = 1f
        // Solid high-contrast Bauhaus title block with geometric color accent square
        paint.style = Paint.Style.FILL; paint.color = p.bannerBg
        canvas.drawRect(6f, 76f, 166f, 115f, paint)
        paint.color = p.accentPrimary
        canvas.drawRect(6f, 76f, 16f, 115f, paint)
        paint.color = p.panelBorder
        canvas.drawRect(91f, 10f, 93f, 68f, paint)
        drawBannerText(bmp, p, cfg, xOffset = 4)
    }

    // ---- 11. POCKET BOT (Original cute teal handheld robot-console with D-pad, toy buttons & smiling face!) ----
    private fun drawPocketBotFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Rounded handheld toy console shell highlight
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(2f, 2f, 170f, 318f), 20f, 20f, paint)
        paint.strokeWidth = 1f
        // Top & main pastel console screens
        paint.style = Paint.Style.FILL; paint.color = p.panelBase
        canvas.drawRoundRect(RectF(8f, 8f, 164f, 70f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(8f, 121f, 164f, 312f), 12f, 12f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(8f, 8f, 164f, 70f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(8f, 121f, 164f, 312f), 12f, 12f, paint)
        paint.strokeWidth = 1f
        paint.style = Paint.Style.FILL; paint.color = p.rule
        canvas.drawLine(92f, 15f, 92f, 64f, paint)

        // Middle console control strip (y=75..116): Left gold D-pad + Center cute smiling pixel face + Right toy buttons!
        paint.color = p.bannerBg
        canvas.drawRoundRect(RectF(8f, 75f, 164f, 116f), 8f, 8f, paint)
        // Left D-Pad cross (gold)
        paint.color = p.accentSecondary
        canvas.drawRect(22f, 85f, 28f, 105f, paint)
        canvas.drawRect(15f, 92f, 35f, 98f, paint)
        paint.color = p.panelBorder
        canvas.drawRect(24f, 94f, 26f, 96f, paint)
        // Cute original smiling pixel robot face capsule in center (x=46..126, y=79..112)
        paint.color = p.panelBase
        canvas.drawRoundRect(RectF(46f, 79f, 126f, 112f), 6f, 6f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(46f, 79f, 126f, 112f), 6f, 6f, paint)
        // Smiling eyes (^ ^) + smile + tiny rosy cheeks + title
        paint.style = Paint.Style.FILL; paint.color = p.ink
        canvas.drawCircle(60f, 89f, 2.5f, paint)
        canvas.drawCircle(112f, 89f, 2.5f, paint)
        // Crisp pixel smile arc between eyes
        canvas.drawRect(78f, 92f, 94f, 94f, paint)
        canvas.drawRect(75f, 89f, 78f, 92f, paint)
        canvas.drawRect(94f, 89f, 97f, 92f, paint)
        // Rosy blush pixels
        paint.color = p.accentPrimary
        canvas.drawRect(54f, 93f, 58f, 95f, paint)
        canvas.drawRect(114f, 93f, 118f, 95f, paint)
        // Tiny custom title below smile
        val cleanTitle = cfg.title.trim().uppercase().take(10).ifBlank { cfg.theme.defaultTitle }
        val tw = textWidth(cleanTitle, FONT_3X5)
        drawPixelText(bmp, cleanTitle, (172 - tw) / 2, 102, p.ink, FONT_3X5)
        // Right action buttons (coral circle + blue triangle/square!)
        paint.color = p.accentPrimary
        canvas.drawCircle(149f, 90f, 5f, paint)
        paint.color = p.accentSecondary
        canvas.drawCircle(139f, 102f, 4f, paint)
        paint.color = p.panelBase
        canvas.drawRect(148f, 99f, 156f, 104f, paint)
    }

    // ---- 12. PORTAL SCI-FI (Original glowing dimensional vortex rings & cosmic lab aesthetic!) ----
    private fun drawPortalScifiFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Subtle cosmic star pixels in outer space margin
        paint.color = p.accentSecondary
        for ((sx, sy) in listOf(4 to 14, 167 to 26, 3 to 108, 168 to 140, 4 to 240, 167 to 290)) {
            canvas.drawRect(sx.toFloat(), sy.toFloat(), (sx + 2).toFloat(), (sy + 2).toFloat(), paint)
        }
        // Top & main dark lab panels with glowing dimensional border
        paint.color = p.panelBase
        canvas.drawRoundRect(RectF(7f, 8f, 165f, 70f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(7f, 121f, 165f, 312f), 12f, 12f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(7f, 8f, 165f, 70f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(7f, 121f, 165f, 312f), 12f, 12f, paint)
        paint.strokeWidth = 1f
        paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
        canvas.drawRect(91f, 15f, 93f, 63f, paint)

        // Banner with twin swirling dimensional vortex portals flanking the lab title!
        paint.color = p.bannerBg
        canvas.drawRoundRect(RectF(7f, 76f, 165f, 115f), 8f, 8f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.accentPrimary
        canvas.drawRoundRect(RectF(7f, 76f, 165f, 115f), 8f, 8f, paint)
        // Left & right concentric sci-fi vortex rings
        for (vx in floatArrayOf(24f, 148f)) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f
            paint.color = p.accentPrimary; canvas.drawCircle(vx, 95f, 12f, paint)
            paint.color = p.ink; canvas.drawCircle(vx, 95f, 8f, paint)
            paint.color = p.inkCore; canvas.drawCircle(vx, 95f, 4f, paint)
            paint.style = Paint.Style.FILL; paint.color = p.accentSecondary
            canvas.drawCircle(vx, 95f, 2f, paint)
        }
        paint.strokeWidth = 1f
        drawBannerText(bmp, p, cfg)
    }

    // ---- 13. VIRTUAL PET (Original 90s pastel candy shell + cute pixel pet creature & pixel heart!) ----
    private fun drawVirtualPetFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Candy shell inner contour
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(3f, 3f, 169f, 317f), 24f, 24f, paint)
        paint.strokeWidth = 1f
        // Top & main classic 90s monochrome pixel-LCD windows
        paint.style = Paint.Style.FILL; paint.color = p.panelBase
        canvas.drawRoundRect(RectF(9f, 9f, 163f, 69f), 8f, 8f, paint)
        canvas.drawRoundRect(RectF(9f, 121f, 163f, 310f), 10f, 10f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(9f, 9f, 163f, 69f), 8f, 8f, paint)
        canvas.drawRoundRect(RectF(9f, 121f, 163f, 310f), 10f, 10f, paint)
        paint.strokeWidth = 1f
        paint.style = Paint.Style.FILL; paint.color = p.rule
        canvas.drawLine(92f, 15f, 92f, 63f, paint)

        // Banner strip: Cute original 8-bit pixel pet buddy on left + title + pixel heart on right!
        paint.color = p.bannerBg
        canvas.drawRoundRect(RectF(9f, 75f, 163f, 115f), 8f, 8f, paint)
        // Original 9x8 pixel-art pet kitten silhouette (left, x=17, y=86, 2x scale)
        val petSprite = listOf(
            "1000001",
            "1100011",
            "1111111",
            "1011101",
            "1110111",
            "0111110",
            "0100010",
        )
        paint.color = p.accentSecondary
        for (r in petSprite.indices) {
            for (col in petSprite[r].indices) {
                if (petSprite[r][col] == '1') {
                    canvas.drawRect((16 + col * 2).toFloat(), (88 + r * 2).toFloat(), (18 + col * 2).toFloat(), (90 + r * 2).toFloat(), paint)
                }
            }
        }
        // Cute 7x6 pixel heart (right, x=140, y=89, 2x scale)
        val heartSprite = listOf(
            "0110110",
            "1111111",
            "1111111",
            "0111110",
            "0011100",
            "0001000",
        )
        paint.color = p.accentSecondary
        for (r in heartSprite.indices) {
            for (col in heartSprite[r].indices) {
                if (heartSprite[r][col] == '1') {
                    canvas.drawRect((140 + col * 2).toFloat(), (89 + r * 2).toFloat(), (142 + col * 2).toFloat(), (91 + r * 2).toFloat(), paint)
                }
            }
        }
        drawBannerText(bmp, p, cfg)
    }

    // ---- 14. COMIC POP-ART (Thick black ink comic panels + Ben-Day halftone dots!) ----
    private fun drawComicPopFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Bold comic panel backgrounds with thick 3px ink frames
        paint.style = Paint.Style.FILL; paint.color = p.panelBase
        canvas.drawRect(6f, 7f, 166f, 70f, paint)
        canvas.drawRect(6f, 121f, 166f, 313f, paint)
        // Subtle Ben-Day halftone dot strip at top of main panel
        paint.color = p.panelAlt
        for (hx in 10..162 step 6) {
            canvas.drawCircle(hx.toFloat(), 126f, 1.5f, paint)
            canvas.drawCircle((hx + 3).toFloat(), 130f, 1.2f, paint)
        }
        // Punchy comic action banner with Ben-Day corner dots & thick black border
        paint.color = p.bannerBg
        canvas.drawRect(6f, 75f, 166f, 116f, paint)
        paint.color = p.accentSecondary
        for (dy in 80..110 step 6) {
            canvas.drawCircle(13f, dy.toFloat(), 1.8f, paint)
            canvas.drawCircle(19f, (dy + 3).toFloat(), 1.5f, paint)
            canvas.drawCircle(159f, dy.toFloat(), 1.8f, paint)
            canvas.drawCircle(153f, (dy + 3).toFloat(), 1.5f, paint)
        }
        // Thick 3px black comic-book ink borders around every panel
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f; paint.color = p.panelBorder
        canvas.drawRect(6f, 7f, 166f, 70f, paint)
        canvas.drawRect(6f, 75f, 166f, 116f, paint)
        canvas.drawRect(6f, 121f, 166f, 313f, paint)
        paint.strokeWidth = 1f
        paint.style = Paint.Style.FILL; paint.color = p.panelBorder
        canvas.drawRect(91f, 7f, 94f, 70f, paint)
        drawBannerText(bmp, p, cfg)
    }

    // =========================================================================
    // Shared Drawing Primitives
    // =========================================================================
    private fun drawBeveledLcdPanel(canvas: Canvas, x0: Int, y0: Int, x1: Int, y1: Int, p: ColorPalette, scanlines: Boolean) {
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        paint.color = CASE_BEVEL
        canvas.drawRoundRect(RectF((x0 - 3).toFloat(), (y0 - 3).toFloat(), (x1 + 4).toFloat(), (y1 + 4).toFloat()), 12f, 12f, paint)
        paint.color = CASE_GROOVE
        canvas.drawRoundRect(RectF((x0 - 2).toFloat(), (y0 - 2).toFloat(), (x1 + 3).toFloat(), (y1 + 3).toFloat()), 11f, 11f, paint)
        paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(x0.toFloat(), y0.toFloat(), (x1 + 1).toFloat(), (y1 + 1).toFloat()), 9f, 9f, paint)
        paint.color = p.panelBase
        canvas.drawRoundRect(RectF((x0 + 3).toFloat(), (y0 + 3).toFloat(), x1.toFloat(), y1.toFloat()), 7f, 7f, paint)
        if (scanlines) {
            paint.color = p.panelAlt
            for (y in y0 + 5 until y1 - 2 step 3) {
                canvas.drawLine((x0 + 4).toFloat(), y.toFloat(), (x1 - 1).toFloat(), y.toFloat(), paint)
            }
        }
    }

    private fun drawStandardBanner(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config, doubleBorder: Boolean) {
        val paint = Paint().apply { isAntiAlias = false }
        paint.style = Paint.Style.FILL; paint.color = p.bannerBg
        canvas.drawRoundRect(RectF(6f, 76f, 165f, 115f), 5f, 5f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.accentPrimary
        canvas.drawRoundRect(RectF(6f, 76f, 165f, 115f), 5f, 5f, paint)
        if (doubleBorder) {
            paint.color = p.accentSecondary
            canvas.drawRoundRect(RectF(8f, 78f, 163f, 113f), 4f, 4f, paint)
        }
        drawBannerText(bmp, p, cfg)
    }

    private fun drawBannerText(bmp: Bitmap, p: ColorPalette, cfg: Config, xOffset: Int = 0) {
        val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { cfg.theme.defaultTitle }
        val cleanSub = cfg.subtitle.trim().uppercase().take(22)
        val tw = textWidth(cleanTitle, FONT_5X7, spacing = 2)
        drawPixelText(bmp, cleanTitle, ((172 - tw) / 2 + xOffset).coerceIn(14, 158 - tw), 85, p.bannerText, FONT_5X7, spacing = 2)
        if (cleanSub.isNotBlank()) {
            val sw = textWidth(cleanSub, FONT_3X5)
            drawPixelText(bmp, cleanSub, ((172 - sw) / 2 + xOffset).coerceIn(14, 158 - sw), 99, p.accentSecondary, FONT_3X5)
        }
    }

    private fun drawCornerBrackets(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, len: Float, color: Int) {
        val paint = Paint().apply { isAntiAlias = false; strokeWidth = 2f; this.color = color }
        // Top-left
        canvas.drawLine(l, t, l + len, t, paint); canvas.drawLine(l, t, l, t + len, paint)
        // Top-right
        canvas.drawLine(r - len, t, r, t, paint); canvas.drawLine(r, t, r, t + len, paint)
        // Bottom-left
        canvas.drawLine(l, b, l + len, b, paint); canvas.drawLine(l, b - len, l, b, paint)
        // Bottom-right
        canvas.drawLine(r - len, b, r, b, paint); canvas.drawLine(r, b - len, r, b, paint)
    }

    private fun drawPixelBox(canvas: Canvas, l: Int, t: Int, r: Int, b: Int, fill: Int, border: Int, corner: Int) {
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        p.color = fill
        canvas.drawRect((l + 2).toFloat(), (t + 2).toFloat(), (r - 2).toFloat(), (b - 2).toFloat(), p)
        p.color = border
        canvas.drawRect((l + 2).toFloat(), t.toFloat(), (r - 2).toFloat(), (t + 2).toFloat(), p)
        canvas.drawRect((l + 2).toFloat(), (b - 2).toFloat(), (r - 2).toFloat(), b.toFloat(), p)
        canvas.drawRect(l.toFloat(), (t + 2).toFloat(), (l + 2).toFloat(), (b - 2).toFloat(), p)
        canvas.drawRect((r - 2).toFloat(), (t + 2).toFloat(), r.toFloat(), (b - 2).toFloat(), p)
        p.color = corner
        canvas.drawRect((l + 2).toFloat(), (t + 2).toFloat(), (l + 5).toFloat(), (t + 5).toFloat(), p)
        canvas.drawRect((r - 5).toFloat(), (t + 2).toFloat(), (r - 2).toFloat(), (t + 5).toFloat(), p)
        canvas.drawRect((l + 2).toFloat(), (b - 5).toFloat(), (l + 5).toFloat(), (b - 2).toFloat(), p)
        canvas.drawRect((r - 5).toFloat(), (b - 5).toFloat(), (r - 2).toFloat(), (b - 2).toFloat(), p)
    }

    private fun drawCenterCropPhoto(canvas: Canvas, src: Bitmap, dstW: Int, dstH: Int) {
        val scale = maxOf(dstW.toFloat() / src.width, dstH.toFloat() / src.height)
        val sw = (dstW / scale).toInt().coerceAtMost(src.width)
        val sh = (dstH / scale).toInt().coerceAtMost(src.height)
        val sx = (src.width - sw) / 2
        val sy = (src.height - sh) / 2
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, dstW, dstH), paint)
    }

    private fun renderDateSlash(color: Int, shadow: Int?): Bitmap {
        val bmp = Bitmap.createBitmap(14, 14, Bitmap.Config.ARGB_8888)
        drawPixelText(bmp, "/", 4, 3, color, FONT_5X7, shadow = shadow)
        return bmp
    }

    private fun renderBatteryIcon(theme: ThemeStyle, level: Int, ink: Int, drop: Int?, ghost: Int, accent: Int): Bitmap {
        val bmp = Bitmap.createBitmap(24, 14, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false }
        if (drop != null) {
            paint.style = Paint.Style.STROKE; paint.color = drop
            c.drawRect(2f, 3f, 20f, 12f, paint)
            paint.style = Paint.Style.FILL
            c.drawRect(21f, 5f, 24f, 11f, paint)
        }
        paint.style = Paint.Style.STROKE; paint.color = ink
        c.drawRect(1f, 2f, 19f, 11f, paint)
        paint.style = Paint.Style.FILL
        c.drawRect(20f, 4f, 23f, 10f, paint)

        val barsX = intArrayOf(3, 6, 9, 12, 15)
        paint.color = ghost
        for (bx in barsX) c.drawRect(bx.toFloat(), 4f, (bx + 2).toFloat(), 10f, paint)
        paint.color = if (level <= 2 && theme != ThemeStyle.RETRO_LCD) accent else ink
        var col = 0
        for (bx in barsX) {
            for (dx in 0..1) {
                if (col < level) c.drawLine((bx + dx).toFloat(), 4f, (bx + dx).toFloat(), 10f, paint)
                col++
            }
        }
        return bmp
    }

    private fun renderLabel(
        theme: ThemeStyle,
        text: String,
        w: Int,
        h: Int,
        y0: Int,
        y1: Int,
        ink: Int,
        drop: Int?,
        accent: Int,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.STROKE }
        val showBox = theme != ThemeStyle.MINIMAL_NOTHING && theme != ThemeStyle.EINK_PAPER
        if (showBox) {
            if (drop != null) {
                paint.color = drop
                c.drawRect(2f, (y0 + 1).toFloat(), (w - 3).toFloat(), (y1 + 1).toFloat(), paint)
            }
            paint.color = if (theme == ThemeStyle.CYBER_HUD || theme == ThemeStyle.RACING_DASH) accent else ink
            c.drawRect(1f, y0.toFloat(), (w - 4).toFloat(), y1.toFloat(), paint)
        } else {
            paint.style = Paint.Style.FILL
            paint.color = accent
            c.drawRect(1f, y1.toFloat(), (w - 4).toFloat(), (y1 + 1).toFloat(), paint)
        }
        val tw = textWidth(text, FONT_5X7)
        drawPixelText(bmp, text, 1 + (w - 4 - tw) / 2, y0 + 3, ink, FONT_5X7, shadow = drop)
        return bmp
    }

    private fun textWidth(text: String, font: Map<Char, List<String>>, spacing: Int = 1): Int {
        if (text.isEmpty()) return 0
        return text.sumOf { (font[it]?.firstOrNull()?.length ?: 3) + spacing } - spacing
    }

    private fun drawPixelText(
        bmp: Bitmap,
        text: String,
        x: Int,
        y: Int,
        color: Int,
        font: Map<Char, List<String>>,
        spacing: Int = 1,
        shadow: Int? = null,
    ) {
        val w = bmp.width; val h = bmp.height
        if (shadow != null) {
            var cx = x
            for (ch in text) {
                val g = font[ch] ?: font[' ']!!
                for (r in g.indices) {
                    val row = g[r]
                    for (k in row.indices) {
                        if (row[k] == '1') {
                            val tx = cx + k + 1; val ty = y + r + 1
                            if (tx in 0 until w && ty in 0 until h) bmp.setPixel(tx, ty, shadow)
                        }
                    }
                }
                cx += g[0].length + spacing
            }
        }
        var cx = x
        for (ch in text) {
            val g = font[ch] ?: font[' ']!!
            for (r in g.indices) {
                val row = g[r]
                for (k in row.indices) {
                    if (row[k] == '1') {
                        val tx = cx + k; val ty = y + r
                        if (tx in 0 until w && ty in 0 until h) bmp.setPixel(tx, ty, color)
                    }
                }
            }
            cx += g[0].length + spacing
        }
    }
}
