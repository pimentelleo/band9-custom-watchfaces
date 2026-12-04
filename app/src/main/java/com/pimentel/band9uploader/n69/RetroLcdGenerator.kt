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
        val enableAnimation: Boolean = true,
        val customPhoto: Bitmap? = null,
    )

    data class GeneratedPack(
        val frames: Map<String, Bitmap>,
        val preview: Bitmap,
        val liveInkArgb: Int,
        val animArgb: Int,
        val layoutMode: WatchfaceThemes.LayoutMode,
        val activeAnimMode: Int,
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
        val layout = if (cfg.customPhoto != null) WatchfaceThemes.LayoutMode.CLASSIC_SPLIT else cfg.theme.layoutMode
        val activeAnim = if (cfg.customPhoto == null && cfg.enableAnimation) cfg.theme.animMode else 0
        val frames = LinkedHashMap<String, Bitmap>()

        val inkColor = if (cfg.customPhoto != null) Color.WHITE else p.ink
        val coreColor = if (cfg.customPhoto != null) Color.WHITE else p.inkCore
        val dropColor = if (cfg.customPhoto != null) 0xFF14181C.toInt() else p.dropShadow
        val ghostColor = if (cfg.customPhoto != null) 0xFF333C46.toInt() else p.ghost
        val liveBarColor = if (cfg.customPhoto != null) Color.WHITE else p.liveBarInk
        // Pocket Bot eyelid mask matches face panel background; Virtual Pet heart pops in accentPrimary
        val animColor = when (activeAnim) {
            1 -> p.panelBase
            2 -> p.accentPrimary
            else -> liveBarColor
        }
        val useDrop = cfg.theme != ThemeStyle.MINIMAL_NOTHING && cfg.theme != ThemeStyle.EINK_PAPER

        val bg = renderBackground(cfg, layout, inkColor, dropColor)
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

        // Compose realistic 172x320 preview matching EXACT layout coordinates!
        val preview = bg.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(preview)
        "08420".forEachIndexed { idx, ch ->
            c.drawBitmap(frames["dl15_steps_$ch"]!!, (13 + idx * 12).toFloat(), layout.stepsY.toFloat(), null)
        }
        c.drawBitmap(lblSteps, 18f, (layout.stepsY + 30).toFloat(), null)
        "0345".forEachIndexed { idx, ch ->
            c.drawBitmap(frames["dl15_steps_$ch"]!!, (112 + idx * 12).toFloat(), layout.stepsY.toFloat(), null)
        }
        c.drawBitmap(lblKcal, 118f, (layout.stepsY + 30).toFloat(), null)

        "1035".forEachIndexed { i, ch ->
            c.drawBitmap(frames["dl15_time_$ch"]!!, layout.timeX[i].toFloat(), layout.timeY[i].toFloat(), null)
        }
        listOf(14, 24, 40, 50).zip("1204".toList()).forEach { (dx, ch) ->
            c.drawBitmap(frames["dl15_date_$ch"]!!, dx.toFloat(), layout.dateY.toFloat(), null)
        }
        listOf(89, 99, 109).zip("085".toList()).forEach { (bx, ch) ->
            c.drawBitmap(frames["dl15_date_$ch"]!!, bx.toFloat(), layout.dateY.toFloat(), null)
        }
        c.drawBitmap(frames["dl15_battery_icon_8"]!!, 134f, layout.dateY.toFloat(), null)

        // Simulate the 27 live ARMv8-M widgets at EXACT layout coordinates (sec=28, wday=3 'Q', 24H ON)
        if (cfg.liveArmMode && cfg.customPhoto == null) {
            val livePaint = Paint().apply { isAntiAlias = false; color = liveBarColor }
            for (i in 0 until 7) {
                val bx = 19 + i * 9
                c.drawRect(bx.toFloat(), layout.barY.toFloat(), (bx + 7).toFloat(), (layout.barY + 11).toFloat(), livePaint)
            }
            c.drawBitmap(frames["dl15_date_2"]!!, 134f, (layout.wdayY - 10).toFloat(), null)
            c.drawBitmap(frames["dl15_date_8"]!!, 145f, (layout.wdayY - 10).toFloat(), null)
            val wdayX = 14 + 3 * 12
            c.drawRect(wdayX.toFloat(), layout.wdayY.toFloat(), (wdayX + 9).toFloat(), (layout.wdayY + 4).toFloat(), livePaint)
            c.drawRect(102f, layout.wdayY.toFloat(), 120f, (layout.wdayY + 4).toFloat(), livePaint)
            if (layout.showColon) {
                c.drawRect(layout.colonX.toFloat(), layout.colonY0.toFloat(), (layout.colonX + 6).toFloat(), (layout.colonY0 + 8).toFloat(), livePaint)
                c.drawRect(layout.colonX.toFloat(), layout.colonY1.toFloat(), (layout.colonX + 6).toFloat(), (layout.colonY1 + 8).toFloat(), livePaint)
            }
        }

        // Preview animated heart indicator on Virtual Pet when animation is enabled
        if (activeAnim == 2) {
            val hp = Paint().apply { isAntiAlias = false; color = animColor }
            c.drawRect(128f, 128f, 140f, 138f, hp)
        }

        frames["dl15_preview"] = Bitmap.createScaledBitmap(preview, 124, 222, true)
        return GeneratedPack(frames, preview, liveBarColor, animColor, layout, activeAnim)
    }

    // =========================================================================
    // 4 Distinct Multi-Layout Background Architectures x 14 Bespoke Themes
    // =========================================================================
    private fun renderBackground(
        cfg: Config,
        layout: WatchfaceThemes.LayoutMode,
        inkColor: Int,
        dropColor: Int,
    ): Bitmap {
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
            when (layout) {
                WatchfaceThemes.LayoutMode.CLASSIC_SPLIT -> when (theme) {
                    ThemeStyle.RETRO_LCD -> drawRetroLcdFrame(bmp, canvas, p, cfg)
                    ThemeStyle.CRT_TERMINAL -> drawCrtTerminalFrame(bmp, canvas, p, cfg)
                    ThemeStyle.GSHOCK_TACTICAL -> drawGshockFrame(bmp, canvas, p, cfg)
                    ThemeStyle.VFD_NIXIE -> drawVfdNixieFrame(bmp, canvas, p, cfg)
                    else -> drawRetroLcdFrame(bmp, canvas, p, cfg)
                }
                WatchfaceThemes.LayoutMode.STACKED_BIG -> drawStackedBigFrame(bmp, canvas, theme, p, cfg)
                WatchfaceThemes.LayoutMode.TACHOMETER_TOP -> drawTachometerTopFrame(bmp, canvas, theme, p, cfg)
                WatchfaceThemes.LayoutMode.CHARACTER_STAGE -> drawCharacterStageFrame(bmp, canvas, theme, p, cfg)
            }

            // Live ARM Row 1 (D S T Q Q S S + 24H + SEC) & Row 2 (0..60 Chronograph Bar) at EXACT layout Y!
            if (isLive) {
                drawLiveRowsBackground(bmp, canvas, theme, layout, p, cfg.showGhosts)
            }

            if (layout == WatchfaceThemes.LayoutMode.CLASSIC_SPLIT) {
                paint.style = Paint.Style.FILL
                paint.color = p.rule
                canvas.drawLine(13f, 189f, 159f, 189f, paint)
                canvas.drawLine(13f, 286f, 159f, 286f, paint)
                canvas.drawLine(74f, 290f, 74f, 308f, paint)
            }
        }

        // Ghosted 88 segments at exact layout positions
        if (cfg.showGhosts && cfg.customPhoto == null && theme.supportsGhosts) {
            val ghostStep = DigitRenderers.renderStepsDigit(theme.digitStyle, 8, p.ghost, null, ghostAll = true)
            for (sx in intArrayOf(13, 25, 37, 49, 61, 112, 124, 136, 148)) {
                canvas.drawBitmap(ghostStep, sx.toFloat(), layout.stepsY.toFloat(), null)
            }
            val ghostTime = DigitRenderers.renderTimeDigit(theme.digitStyle, 8, p.ghost, p.ghost, null, ghostAll = true)
            for (i in 0 until 4) {
                canvas.drawBitmap(ghostTime, layout.timeX[i].toFloat(), layout.timeY[i].toFloat(), null)
            }
            val ghostDate = DigitRenderers.renderDateDigit(theme.digitStyle, 8, p.ghost, null, ghostAll = true)
            for (dx in intArrayOf(14, 24, 40, 50, 89, 99, 109)) {
                canvas.drawBitmap(ghostDate, dx.toFloat(), layout.dateY.toFloat(), null)
            }
        }

        // Colon ':' (only on horizontal-clock layouts!)
        if (layout.showColon) {
            for (cy in intArrayOf(layout.colonY0, layout.colonY1)) {
                if (isLive) {
                    paint.color = p.ghost
                    canvas.drawRect(layout.colonX.toFloat(), cy.toFloat(), (layout.colonX + 6).toFloat(), (cy + 8).toFloat(), paint)
                } else {
                    if (useDrop) {
                        paint.color = dropColor
                        canvas.drawRect((layout.colonX + 2).toFloat(), (cy + 2).toFloat(), (layout.colonX + 8).toFloat(), (cy + 10).toFloat(), paint)
                    }
                    paint.color = inkColor
                    canvas.drawRect(layout.colonX.toFloat(), cy.toFloat(), (layout.colonX + 6).toFloat(), (cy + 8).toFloat(), paint)
                }
            }
        }

        // Date slash '/' in gap x=34..39 at exact layout.dateY
        val dy0 = layout.dateY + 1
        val slashPts = (0..9).map { k -> (38 - k / 2) to (dy0 + k) }
        if (useDrop) {
            for ((sx, sy) in slashPts) {
                if (sy + 1 < 320) {
                    bmp.setPixel(sx + 1, sy + 1, dropColor)
                    bmp.setPixel(sx + 2, sy + 1, dropColor)
                }
            }
        }
        for ((sx, sy) in slashPts) {
            if (sy < 320) {
                bmp.setPixel(sx, sy, inkColor)
                bmp.setPixel(sx + 1, sy, inkColor)
            }
        }

        // Battery '%' sign at x=122, y=layout.dateY + 3
        drawPixelText(bmp, "%", 122, layout.dateY + 3, inkColor, FONT_5X7, shadow = if (useDrop) dropColor else null)

        return bmp
    }

    private fun drawLiveRowsBackground(
        bmp: Bitmap,
        canvas: Canvas,
        theme: ThemeStyle,
        layout: WatchfaceThemes.LayoutMode,
        p: ColorPalette,
        showGhosts: Boolean,
    ) {
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val wy = layout.wdayY
        val by = layout.barY

        // Weekday D S T Q Q S S + 24H + SEC (at wy - 10)
        val days = charArrayOf('D', 'S', 'T', 'Q', 'Q', 'S', 'S')
        for (d in days.indices) {
            val bx = 14 + d * 12
            drawPixelText(bmp, days[d].toString(), bx + 2, wy - 11, p.ink, FONT_5X7, spacing = 0)
            paint.color = p.ghost
            canvas.drawRect(bx.toFloat(), wy.toFloat(), (bx + 9).toFloat(), (wy + 4).toFloat(), paint)
        }

        drawPixelText(bmp, "24H", 105, wy - 9, p.accentSecondary, FONT_3X5)
        paint.color = p.ghost
        canvas.drawRect(102f, wy.toFloat(), 120f, (wy + 4).toFloat(), paint)

        if (showGhosts) {
            val ghostSec = DigitRenderers.renderDateDigit(theme.digitStyle, 8, p.ghost, null, ghostAll = true)
            canvas.drawBitmap(ghostSec, 134f, (wy - 10).toFloat(), null)
            canvas.drawBitmap(ghostSec, 145f, (wy - 10).toFloat(), null)
        }

        // 60-second Chronograph Bar (15 unlit blocks at 19+i*9, by, 7x11)
        val showScale = (layout == WatchfaceThemes.LayoutMode.CLASSIC_SPLIT || layout == WatchfaceThemes.LayoutMode.TACHOMETER_TOP)
        if (showScale) {
            for ((idx, lbl) in listOf(0 to "0", 3 to "15", 7 to "30", 11 to "45", 14 to "60")) {
                val bx = 19 + idx * 9 + 3
                val lblColor = if (theme == ThemeStyle.RACING_DASH && idx >= 11) p.accentPrimary else p.rule
                drawPixelText(bmp, lbl, bx - textWidth(lbl, FONT_3X5) / 2, by - 8, lblColor, FONT_3X5)
            }
        }
        for (i in 0 until 15) {
            val bx = 19 + i * 9
            paint.color = p.ghost
            canvas.drawRect(bx.toFloat(), by.toFloat(), (bx + 7).toFloat(), (by + 11).toFloat(), paint)
            paint.color = when {
                theme == ThemeStyle.RACING_DASH && i >= 11 -> p.accentPrimary
                theme == ThemeStyle.AVIATION_COCKPIT && i % 3 == 0 -> p.accentSecondary
                else -> p.rule
            }
            val tickH = if (i == 0 || i == 4 || i == 7 || i == 11 || i == 14) 3 else 2
            canvas.drawLine((bx + 3).toFloat(), (by + 12).toFloat(), (bx + 3).toFloat(), (by + 12 + tickH).toFloat(), paint)
        }
    }

    // =========================================================================
    // NEW LAYOUT #2: STACKED_BIG (Nothing Dots, E-Ink Papel, Comic Pop, Arcade 8-bit)
    // Top date/batt (y=12) + Giant Vertical HH/MM (y=40..198) + Chrono (y=230..255) + Steps/Kcal (y=264)
    // =========================================================================
    private fun drawStackedBigFrame(bmp: Bitmap, canvas: Canvas, theme: ThemeStyle, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        when (theme) {
            ThemeStyle.MINIMAL_NOTHING -> {
                // Ultra-minimal pitch black with fine rounded hero frame & signature red LED dot!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 32f), 10f, 10f, paint)
                canvas.drawRoundRect(RectF(6f, 36f, 166f, 214f), 16f, 16f, paint)
                canvas.drawRoundRect(RectF(6f, 218f, 166f, 314f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 36f, 166f, 214f), 16f, 16f, paint)
                canvas.drawRoundRect(RectF(6f, 218f, 166f, 314f), 14f, 14f, paint)
                // Signature red Nothing LED dot + vertical micro dot ladder on left edge
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawCircle(24f, 78f, 5f, paint)
                paint.color = p.rule
                for (y in 96..184 step 10) canvas.drawCircle(24f, y.toFloat(), 1.5f, paint)
                for (x in 46..126 step 6) canvas.drawCircle(x.toFloat(), 119f, 1.2f, paint)
                // Vertical divider in bottom telemetry
                for (y in 268..306 step 6) canvas.drawCircle(92f, y.toFloat(), 1.2f, paint)
            }
            ThemeStyle.EINK_PAPER -> {
                // Crisp Bauhaus architectural matte paper layout with vertical primary color stripe!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(4f, 4f, 168f, 316f, paint)
                // Bold Bauhaus accent pillar on left side of stacked clock
                paint.color = p.accentPrimary
                canvas.drawRect(8f, 38f, 20f, 206f, paint)
                paint.color = p.bannerBg
                canvas.drawRect(8f, 202f, 164f, 214f, paint)
                // Crisp 2px black architectural rules
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRect(6f, 6f, 166f, 32f, paint)
                canvas.drawRect(6f, 36f, 166f, 214f, paint)
                canvas.drawRect(6f, 218f, 166f, 314f, paint)
                paint.strokeWidth = 1f
                paint.style = Paint.Style.FILL; paint.color = p.panelBorder
                canvas.drawRect(91f, 262f, 93f, 312f, paint)
            }
            ThemeStyle.COMIC_POP -> {
                // Bold comic-book panels with thick 3px ink frames & Ben-Day halftone side strips!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(6f, 6f, 166f, 32f, paint)
                canvas.drawRect(6f, 36f, 166f, 214f, paint)
                canvas.drawRect(6f, 218f, 166f, 314f, paint)
                // Ben-Day halftone dot columns flanking the stacked giant clock!
                paint.color = p.accentSecondary
                for (dy in 44..194 step 8) {
                    canvas.drawCircle(16f, dy.toFloat(), 2.2f, paint)
                    canvas.drawCircle(24f, (dy + 4).toFloat(), 1.6f, paint)
                    canvas.drawCircle(156f, dy.toFloat(), 2.2f, paint)
                    canvas.drawCircle(148f, (dy + 4).toFloat(), 1.6f, paint)
                }
                // Punchy red/magenta action bar under stacked clock
                paint.color = p.bannerBg
                canvas.drawRect(6f, 200f, 166f, 214f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f; paint.color = p.panelBorder
                canvas.drawRect(6f, 6f, 166f, 32f, paint)
                canvas.drawRect(6f, 36f, 166f, 214f, paint)
                canvas.drawRect(6f, 218f, 166f, 314f, paint)
                paint.strokeWidth = 1f
                paint.style = Paint.Style.FILL; paint.color = p.panelBorder
                canvas.drawRect(91f, 260f, 94f, 314f, paint)
            }
            else -> {
                // PIXEL_ARCADE: crisp stepped 8-bit cabinet scoreboard!
                drawPixelBox(canvas, 6, 6, 166, 32, p.panelBase, p.panelBorder, p.accentPrimary)
                drawPixelBox(canvas, 6, 36, 166, 214, p.panelBase, p.panelBorder, p.accentSecondary)
                drawPixelBox(canvas, 6, 218, 166, 314, p.panelBase, p.panelBorder, p.accentPrimary)
                paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                canvas.drawRect(10f, 200f, 162f, 211f, paint)
                paint.color = p.accentSecondary
                for (y in 268..306 step 6) canvas.drawRect(91f, y.toFloat(), 93f, (y + 2).toFloat(), paint)
            }
        }
        // Clean centered signature title at y=203 (between giant stacked MM and chrono bar)
        val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { theme.defaultTitle }
        val tw = textWidth(cleanTitle, FONT_3X5, spacing = 1)
        val titleCol = if (theme == ThemeStyle.MINIMAL_NOTHING) p.accentSecondary else p.bannerText
        drawPixelText(bmp, cleanTitle, (172 - tw) / 2, 204, titleCol, FONT_3X5, spacing = 1)
    }

    // =========================================================================
    // NEW LAYOUT #3: TACHOMETER_TOP (Motorsport, Cockpit, Cyber HUD, Portal Sci-Fi)
    // Top 0..60 RPM Bar (y=18) + Wday/Sec (y=47) + Center Clock (y=74) + Banner (y=160) + Steps (y=214) + Date (y=294)
    // =========================================================================
    private fun drawTachometerTopFrame(bmp: Bitmap, canvas: Canvas, theme: ThemeStyle, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Optional ambient backdrop texture
        if (theme == ThemeStyle.CYBER_HUD) {
            paint.color = p.panelAlt
            for (gx in 12..160 step 16) canvas.drawLine(gx.toFloat(), 6f, gx.toFloat(), 314f, paint)
            for (gy in 12..308 step 16) canvas.drawLine(6f, gy.toFloat(), 166f, gy.toFloat(), paint)
        } else if (theme == ThemeStyle.PORTAL_SCIFI) {
            paint.color = p.accentSecondary
            for ((sx, sy) in listOf(3 to 18, 167 to 28, 3 to 154, 168 to 194, 4 to 274, 167 to 300)) {
                canvas.drawRect(sx.toFloat(), sy.toFloat(), (sx + 2).toFloat(), (sy + 2).toFloat(), paint)
            }
        }

        // Top gauge pod (y=6..58), Center clock deck (y=64..156), Bottom telemetry deck (y=206..314)
        paint.style = Paint.Style.FILL; paint.color = p.panelBase
        canvas.drawRoundRect(RectF(6f, 6f, 166f, 58f), 8f, 8f, paint)
        canvas.drawRoundRect(RectF(6f, 64f, 166f, 156f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(6f, 206f, 166f, 314f), 10f, 10f, paint)

        if (theme == ThemeStyle.CYBER_HUD) {
            drawCornerBrackets(canvas, 6f, 6f, 166f, 58f, 10f, p.panelBorder)
            drawCornerBrackets(canvas, 6f, 64f, 166f, 156f, 12f, p.panelBorder)
            drawCornerBrackets(canvas, 6f, 206f, 166f, 314f, 12f, p.panelBorder)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (theme == ThemeStyle.PORTAL_SCIFI) 2f else 1f
            paint.color = p.panelBorder
            canvas.drawRoundRect(RectF(6f, 6f, 166f, 58f), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(6f, 64f, 166f, 156f), 10f, 10f, paint)
            canvas.drawRoundRect(RectF(6f, 206f, 166f, 314f), 10f, 10f, paint)
            paint.strokeWidth = 1f
        }

        // Aviation pitch-ladder horizon ticks flanking center clock
        if (theme == ThemeStyle.AVIATION_COCKPIT) {
            paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
            for (y in 76..146 step 10) {
                val len = if (y == 106 || y == 116) 6f else 3f
                canvas.drawLine(7f, y.toFloat(), 7f + len, y.toFloat(), paint)
                canvas.drawLine(165f - len, y.toFloat(), 165f, y.toFloat(), paint)
            }
        }

        // Lower-middle instrument banner (y=162..200) tailored per theme!
        paint.style = Paint.Style.FILL; paint.color = p.bannerBg
        canvas.drawRoundRect(RectF(6f, 162f, 166f, 200f), 6f, 6f, paint)
        when (theme) {
            ThemeStyle.RACING_DASH -> {
                // Carbon weave + checkered strip at top + racing red stripe at bottom!
                paint.color = p.panelAlt
                for (cy in 166..196 step 4) {
                    val off = if ((cy / 4) % 2 == 0) 0 else 2
                    for (cx in 10 + off..160 step 4) canvas.drawRect(cx.toFloat(), cy.toFloat(), (cx + 2).toFloat(), (cy + 2).toFloat(), paint)
                }
                for (i in 0 until 20) {
                    val x = 6f + i * 8f
                    paint.color = if (i % 2 == 0) p.ink else p.bgOuter
                    canvas.drawRect(x, 162f, x + 4f, 165f, paint)
                    paint.color = if (i % 2 == 0) p.bgOuter else p.ink
                    canvas.drawRect(x + 4f, 162f, x + 8f, 165f, paint)
                }
                paint.color = p.accentPrimary
                canvas.drawRect(6f, 197f, 166f, 200f, paint)
            }
            ThemeStyle.PORTAL_SCIFI -> {
                paint.style = Paint.Style.STROKE; paint.color = p.accentPrimary
                canvas.drawRoundRect(RectF(6f, 162f, 166f, 200f), 6f, 6f, paint)
                for (vx in floatArrayOf(24f, 148f)) {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f
                    paint.color = p.accentPrimary; canvas.drawCircle(vx, 181f, 12f, paint)
                    paint.color = p.ink; canvas.drawCircle(vx, 181f, 8f, paint)
                    paint.color = p.inkCore; canvas.drawCircle(vx, 181f, 4f, paint)
                    paint.style = Paint.Style.FILL; paint.color = p.accentSecondary
                    canvas.drawCircle(vx, 181f, 2f, paint)
                }
                paint.strokeWidth = 1f
            }
            ThemeStyle.CYBER_HUD -> {
                paint.style = Paint.Style.STROKE; paint.color = p.accentSecondary
                canvas.drawRect(6f, 162f, 166f, 200f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawRect(6f, 162f, 12f, 200f, paint)
                canvas.drawRect(160f, 162f, 166f, 200f, paint)
            }
            else -> {
                // AVIATION_COCKPIT horizon chevrons
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(6f, 162f, 166f, 200f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.accentSecondary
                canvas.drawRect(10f, 180f, 22f, 182f, paint)
                canvas.drawRect(150f, 180f, 162f, 182f, paint)
            }
        }
        drawBannerTextAt(bmp, p, cfg, titleY = 171, subY = 185)

        // Telemetry dividers in bottom deck (y=206..314)
        paint.style = Paint.Style.FILL; paint.color = p.rule
        canvas.drawLine(92f, 214f, 92f, 274f, paint)
        canvas.drawLine(13f, 286f, 159f, 286f, paint)
        canvas.drawLine(74f, 290f, 74f, 308f, paint)
    }

    // =========================================================================
    // NEW LAYOUT #4: CHARACTER_STAGE (Pocket Bot & Virtual Pet — Giant 100px Center Stage + Toggleable ARM Animation!)
    // Top date/batt (y=10) + Top Clock (y=28..104) + GIANT CENTER CHARACTER (y=112..212) + Chrono (y=230..255) + Steps (y=264)
    // =========================================================================
    private fun drawCharacterStageFrame(bmp: Bitmap, canvas: Canvas, theme: ThemeStyle, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Outer rounded handheld shell outline
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(2f, 2f, 170f, 318f), 22f, 22f, paint)
        paint.strokeWidth = 1f

        // Top clock + status window (y=6..108) & Bottom chrono + telemetry window (y=216..314)
        paint.style = Paint.Style.FILL; paint.color = p.panelBase
        canvas.drawRoundRect(RectF(8f, 6f, 164f, 108f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(8f, 216f, 164f, 314f), 10f, 10f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(8f, 6f, 164f, 108f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(8f, 216f, 164f, 314f), 10f, 10f, paint)
        paint.strokeWidth = 1f
        paint.style = Paint.Style.FILL; paint.color = p.rule
        canvas.drawLine(14f, 26f, 158f, 26f, paint)
        canvas.drawLine(92f, 264f, 92f, 308f, paint)

        if (theme == ThemeStyle.POCKET_BOT) {
            // GIANT POCKET BOT FACE SCREEN (y=114..184) + Handheld Console Controls (y=186..212)
            paint.style = Paint.Style.FILL; paint.color = p.panelBase
            canvas.drawRoundRect(RectF(10f, 114f, 162f, 184f), 10f, 10f, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
            canvas.drawRoundRect(RectF(10f, 114f, 162f, 184f), 10f, 10f, paint)
            paint.strokeWidth = 1f

            // Big expressive open eyes centered at (52, 145) & (120, 145) — aligned to ARM blink masks (42,136 20x18) & (110,136 20x18)!
            paint.style = Paint.Style.FILL; paint.color = p.ink
            canvas.drawCircle(52f, 145f, 7f, paint)
            canvas.drawCircle(120f, 145f, 7f, paint)
            // Cute eye shine dots
            paint.color = p.panelBase
            canvas.drawRect(49f, 141f, 52f, 144f, paint)
            canvas.drawRect(117f, 141f, 120f, 144f, paint)
            // Rosy blush cheeks
            paint.color = p.accentPrimary
            canvas.drawRect(28f, 155f, 40f, 161f, paint)
            canvas.drawRect(132f, 155f, 144f, 161f, paint)
            // Big happy curved pixel smile (x=66..106, y=156..170)
            paint.color = p.ink
            canvas.drawRect(70f, 164f, 102f, 168f, paint)
            canvas.drawRect(65f, 158f, 70f, 164f, paint)
            canvas.drawRect(102f, 158f, 107f, 164f, paint)

            // Handheld console controls strip below face (y=188..212): Gold D-pad + Title + Toy Buttons!
            paint.color = p.bannerBg
            canvas.drawRoundRect(RectF(10f, 188f, 162f, 212f), 6f, 6f, paint)
            paint.color = p.accentSecondary
            canvas.drawRect(23f, 192f, 29f, 208f, paint)
            canvas.drawRect(18f, 197f, 34f, 203f, paint)
            paint.color = p.accentPrimary
            canvas.drawCircle(148f, 196f, 4.5f, paint)
            paint.color = p.accentSecondary
            canvas.drawCircle(136f, 203f, 3.8f, paint)
            val cleanTitle = cfg.title.trim().uppercase().take(10).ifBlank { theme.defaultTitle }
            drawPixelText(bmp, cleanTitle, (172 - textWidth(cleanTitle, FONT_5X7)) / 2, 196, p.bannerText, FONT_5X7)
        } else {
            // VIRTUAL PET: Giant 90s Pixel-LCD Habitat Stage (y=114..212) with big original pixel kitten!
            paint.style = Paint.Style.FILL; paint.color = p.panelBase
            canvas.drawRoundRect(RectF(10f, 114f, 162f, 212f), 12f, 12f, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
            canvas.drawRoundRect(RectF(10f, 114f, 162f, 212f), 12f, 12f, paint)
            paint.strokeWidth = 1f
            // Habitat ground grass dots along y=196..202
            paint.style = Paint.Style.FILL; paint.color = p.rule
            for (gx in 18..154 step 8) {
                canvas.drawRect(gx.toFloat(), 196f, (gx + 4).toFloat(), 198f, paint)
                canvas.drawRect((gx + 2).toFloat(), 194f, (gx + 4).toFloat(), 196f, paint)
            }
            // Big adorable original 11x10 pixel-art kitten buddy (scale 5px -> 55x50px at x=58, y=140!)
            val bigPet = listOf(
                "01100000110",
                "01110001110",
                "01111111110",
                "11101110111",
                "11111111111",
                "01110101110",
                "00111111100",
                "01111111110",
                "01101110110",
                "01100000110",
            )
            paint.color = p.ink
            for (r in bigPet.indices) {
                for (col in bigPet[r].indices) {
                    if (bigPet[r][col] == '1') {
                        val px = 58f + col * 5f
                        val py = 142f + r * 5f
                        canvas.drawRect(px, py, px + 4.5f, py + 4.5f, paint)
                    }
                }
            }
            // Static faint ghost heart outline at (128, 128) for ARM animation pulse!
            paint.color = p.ghost
            canvas.drawRect(128f, 128f, 140f, 138f, paint)
            // Small title badge in top-left of habitat
            val cleanTitle = cfg.title.trim().uppercase().take(8).ifBlank { theme.defaultTitle }
            drawPixelText(bmp, cleanTitle, 18, 121, p.rule, FONT_3X5)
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

    private fun drawBannerText(bmp: Bitmap, p: ColorPalette, cfg: Config, xOffset: Int = 0) =
        drawBannerTextAt(bmp, p, cfg, titleY = 85, subY = 99, xOffset = xOffset)

    private fun drawBannerTextAt(bmp: Bitmap, p: ColorPalette, cfg: Config, titleY: Int, subY: Int, xOffset: Int = 0) {
        val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { cfg.theme.defaultTitle }
        val cleanSub = cfg.subtitle.trim().uppercase().take(22)
        val tw = textWidth(cleanTitle, FONT_5X7, spacing = 2)
        drawPixelText(bmp, cleanTitle, ((172 - tw) / 2 + xOffset).coerceIn(14, 158 - tw), titleY, p.bannerText, FONT_5X7, spacing = 2)
        if (cleanSub.isNotBlank()) {
            val sw = textWidth(cleanSub, FONT_3X5)
            drawPixelText(bmp, cleanSub, ((172 - sw) / 2 + xOffset).coerceIn(14, 158 - sw), subY, p.accentSecondary, FONT_3X5)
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
