package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.pimentel.band9uploader.n69.WatchfaceThemes.BarMode
import com.pimentel.band9uploader.n69.WatchfaceThemes.ColorPalette
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeLayoutSpec
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle

/**
 * Block 2 — Bespoke Compositions for the 10 Retro & LCD Watchface Themes.
 * Transforms every retro theme from a shared frame into an authentic hardware homage:
 * G-Shock 3-Eye, Linux/Pip-Boy Shell, 4x Tall Nixie Tubes, Apollo 11 DSKY, 1UP Arcade Cabinet,
 * Full-Hero 80s Cassette Deck, Windows 95 Desktop + Taskbar, Full-Bleed Matrix Rain, and Comic HQ Panels.
 */
object RetroLcdThemes {

    fun specFor(theme: ThemeStyle): ThemeLayoutSpec? = when (theme) {
        // Authentic Casio F-91W keeps its iconic classic proportions
        ThemeStyle.RETRO_LCD -> WatchfaceThemes.LayoutMode.CLASSIC_SPLIT.toSpec().copy(label = "Casio F-91W")

        ThemeStyle.GSHOCK_TACTICAL -> ThemeLayoutSpec(
            label = "G-Shock 3-Olhos",
            timeW = 32, timeH = 76,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(92, 92, 92, 92),
            showColon = true, colonX = 83, colonY0 = 110, colonY1 = 138,
            dateX = intArrayOf(14, 24, 40, 50),
            dateYArr = intArrayOf(292, 292, 292, 292),
            battX = intArrayOf(89, 99, 109), battY = 292,
            battIconX = 134, battIconY = 292,
            stepsX = 13, stepsY = 228, stepsLblX = 18, stepsLblY = 258,
            kcalX = 112, kcalY = 228, kcalLblX = 118, kcalLblY = 258,
            wdayX = 14, wdayY = 58, wdaySpriteX = 16, wdaySpriteY = 48,
            secX = 134, secY = 48, ind24X = 102, ind24Y = 58,
            barX = 19, barY = 22, barW = 7, barH = 11, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 308, warnW = 24, warnH = 3,
        )

        ThemeStyle.CRT_TERMINAL -> ThemeLayoutSpec(
            label = "Console Shell",
            timeW = 32, timeH = 76,
            timeX = intArrayOf(16, 50, 94, 128),
            timeY = intArrayOf(82, 82, 82, 82),
            showColon = true, colonX = 85, colonY0 = 100, colonY1 = 128,
            dateX = intArrayOf(26, 36, 52, 62),
            dateYArr = intArrayOf(26, 26, 26, 26),
            battX = intArrayOf(82, 92, 102), battY = 288,
            battIconX = 128, battIconY = 288,
            stepsX = 13, stepsY = 212, stepsLblX = 18, stepsLblY = 242,
            kcalX = 112, kcalY = 212, kcalLblX = 118, kcalLblY = 242,
            wdayX = 14, wdayY = 60, wdaySpriteX = 112, wdaySpriteY = 26,
            secX = 134, secY = 50, ind24X = 102, ind24Y = 60,
            barX = 19, barY = 176, barW = 7, barH = 10, barDx = 9, barDy = 0, barCount = 15,
            warnX = 128, warnY = 304, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.VFD_NIXIE -> ThemeLayoutSpec(
            label = "Tubos Nixie 4×",
            timeW = 34, timeH = 94,
            timeX = intArrayOf(8, 44, 94, 130),
            timeY = intArrayOf(78, 78, 78, 78),
            showColon = true, colonX = 83, colonY0 = 106, colonY1 = 140, colonW = 6, colonH = 8,
            dateX = intArrayOf(14, 24, 40, 50),
            dateYArr = intArrayOf(292, 292, 292, 292),
            battX = intArrayOf(89, 99, 109), battY = 292,
            battIconX = 134, battIconY = 292,
            stepsX = 13, stepsY = 216, stepsLblX = 18, stepsLblY = 246,
            kcalX = 112, kcalY = 216, kcalLblX = 118, kcalLblY = 246,
            wdayX = 14, wdayY = 26, wdaySpriteX = 16, wdaySpriteY = 16,
            secX = 134, secY = 16, ind24X = 102, ind24Y = 26,
            barX = 19, barY = 42, barW = 7, barH = 9, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 308, warnW = 24, warnH = 3,
        )

        ThemeStyle.APOLLO_DSKY -> ThemeLayoutSpec(
            label = "Apollo AGC 1969",
            timeW = 40, timeH = 70,
            timeX = intArrayOf(78, 120, 78, 120),
            timeY = intArrayOf(20, 20, 102, 102),
            showColon = false,
            dateX = intArrayOf(14, 24, 40, 50),
            dateYArr = intArrayOf(294, 294, 294, 294),
            battX = intArrayOf(89, 99, 109), battY = 294,
            battIconX = 134, battIconY = 294,
            stepsX = 13, stepsY = 234, stepsLblX = 18, stepsLblY = 264,
            kcalX = 112, kcalY = 234, kcalLblX = 118, kcalLblY = 264,
            wdayX = 14, wdayY = 202, wdaySpriteX = 16, wdaySpriteY = 192,
            secX = 134, secY = 192, ind24X = 102, ind24Y = 202,
            barX = 19, barY = 214, barW = 7, barH = 8, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 310, warnW = 24, warnH = 3,
        )

        ThemeStyle.PIXEL_ARCADE -> ThemeLayoutSpec(
            label = "Fliperama 1UP",
            timeW = 44, timeH = 72,
            timeX = intArrayOf(38, 90, 38, 90),
            timeY = intArrayOf(110, 110, 188, 188),
            showColon = false,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(274, 274, 274, 274),
            battX = intArrayOf(89, 99, 109), battY = 274,
            battIconX = 134, battIconY = 274,
            hideBattNum = true,
            stepsX = 13, stepsY = 48, stepsLblX = 18, stepsLblY = 78,
            kcalX = 112, kcalY = 48, kcalLblX = 118, kcalLblY = 78,
            wdaySpriteX = 12, wdaySpriteY = 274,
            barX = 19, barY = 298, barW = 7, barH = 8, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 290, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.CASSETTE_80S -> ThemeLayoutSpec(
            label = "Deck K7 Hero",
            timeW = 28, timeH = 58,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(206, 206, 206, 206),
            showColon = true, colonX = 84, colonY0 = 220, colonY1 = 241, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(290, 290, 290, 290),
            battX = intArrayOf(89, 99, 109), battY = 290,
            battIconX = 134, battIconY = 290,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 290,
            barX = 19, barY = 272, barW = 7, barH = 6, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 306, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
        )

        ThemeStyle.VAPORWAVE_95 -> ThemeLayoutSpec(
            label = "Janela Win95",
            timeW = 32, timeH = 76,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(64, 64, 64, 64),
            showColon = true, colonX = 83, colonY0 = 82, colonY1 = 110,
            forceStaticColon = true,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(294, 294, 294, 294),
            battX = intArrayOf(89, 99, 109), battY = 294,
            battIconX = 134, battIconY = 294,
            hideBattNum = true,
            stepsX = 13, stepsY = 206, stepsLblX = 18, stepsLblY = 236,
            kcalX = 112, kcalY = 206, kcalLblX = 118, kcalLblY = 236,
            wdaySpriteX = 16, wdaySpriteY = 178,
            barX = 19, barY = 160, barW = 7, barH = 10, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 310, warnW = 24, warnH = 3,
        )

        ThemeStyle.MATRIX_RAIN -> ThemeLayoutSpec(
            label = "Cascata Matrix",
            timeW = 48, timeH = 82,
            timeX = intArrayOf(14, 66, 58, 110),
            timeY = intArrayOf(38, 38, 132, 132),
            showColon = false,
            dateX = intArrayOf(130, 142, 130, 142),
            dateYArr = intArrayOf(78, 78, 98, 98),
            battX = intArrayOf(89, 99, 109), battY = 292,
            battIconX = 134, battIconY = 292,
            stepsX = 13, stepsY = 234, stepsLblX = 18, stepsLblY = 264,
            kcalX = 112, kcalY = 234, kcalLblX = 118, kcalLblY = 264,
            wdaySpriteX = 122, wdaySpriteY = 52,
            barX = 20, barY = 206, barW = 14, barH = 6, barDx = 0, barDy = -9, barCount = 8,
            warnX = 134, warnY = 308, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.COMIC_POP -> ThemeLayoutSpec(
            label = "HQ Diagonal",
            timeW = 50, timeH = 82,
            timeX = intArrayOf(12, 66, 56, 110),
            timeY = intArrayOf(46, 46, 138, 138),
            showColon = false,
            dateX = intArrayOf(62, 72, 88, 98),
            dateYArr = intArrayOf(14, 14, 14, 14),
            battX = intArrayOf(89, 99, 109), battY = 14,
            battIconX = 134, battIconY = 14,
            hideBattNum = true,
            stepsX = 13, stepsY = 256, stepsLblX = 18, stepsLblY = 286,
            kcalX = 112, kcalY = 256, kcalLblX = 118, kcalLblY = 286,
            wdaySpriteX = 14, wdaySpriteY = 14,
            barX = 19, barY = 236, barW = 7, barH = 8, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 30, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        else -> null
    }

    fun drawBackground(
        bmp: Bitmap,
        canvas: Canvas,
        theme: ThemeStyle,
        p: ColorPalette,
        cfg: RetroLcdGenerator.Config,
        hideSteps: Boolean,
    ): Boolean {
        val paint = Paint().apply { isAntiAlias = false }
        val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { theme.defaultTitle }
        val cleanSub = cfg.subtitle.trim().uppercase().take(20).ifBlank { theme.defaultSubtitle }

        when (theme) {
            ThemeStyle.GSHOCK_TACTICAL -> {
                // Bolted G-Shock Octagonal Armor: Top 3-Eye Gauge -> Heavy Center LCD -> Shock Bumper -> Lower Module
                paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(2f, 2f, 170f, 318f), 22f, 22f, paint)
                paint.color = p.bgOuter
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 314f), 18f, 18f, paint)
                // 4 metallic recessed hex bolts
                for ((bx, by) in listOf(14f to 14f, 158f to 14f, 14f to 306f, 158f to 306f)) {
                    paint.color = p.rule; canvas.drawCircle(bx, by, 4f, paint)
                    paint.color = p.bgOuter; canvas.drawLine(bx - 2f, by, bx + 2f, by, paint)
                }
                // Top 3-Eye Instrument Pod (y=10..70)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(10f, 10f, 162f, 70f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 10f, 162f, 70f), 10f, 10f, paint)
                // Heavy Center Clock Module (y=80..178)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(8f, 80f, 164f, 178f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 80f, 164f, 178f), 8f, 8f, paint)
                // Industrial Shock-Resist Bumper Strip (y=184..216)
                paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                canvas.drawRect(8f, 184f, 164f, 216f, paint)
                paint.color = p.accentPrimary
                canvas.drawRect(8f, 184f, 164f, 187f, paint)
                canvas.drawRect(8f, 213f, 164f, 216f, paint)
                val tw = RetroLcdGenerator.measureMediumText(cleanTitle, 2)
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle, (172 - tw) / 2, 191, p.bannerText, 2)
                val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, (172 - sw) / 2, 203, p.accentSecondary)
                // Lower Telemetry + Status Module (y=222..310)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(10f, 222f, 162f, 310f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 222f, 162f, 310f), 10f, 10f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL; paint.color = p.rule
                if (!hideSteps) canvas.drawRect(91f, 228f, 93f, 276f, paint)
                canvas.drawLine(16f, 285f, 156f, 285f, paint)
                return true
            }

            ThemeStyle.CRT_TERMINAL -> {
                // Authentic Left-Aligned Pip-Boy / Linux CRT Shell!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(5f, 6f, 167f, 314f), 16f, 16f, paint)
                paint.color = p.panelAlt
                for (y in 9..311 step 3) canvas.drawLine(7f, y.toFloat(), 165f, y.toFloat(), paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(5f, 6f, 167f, 314f), 16f, 16f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                // Shell prompt header
                RetroLcdGenerator.drawSmallText(bmp, "$cleanTitle // TTY0", 14, 14, p.accentPrimary)
                RetroLcdGenerator.drawMediumText(bmp, ">", 14, 29, p.accentPrimary)
                paint.color = p.panelBorder
                canvas.drawRect(12f, 72f, 160f, 73f, paint)
                canvas.drawRect(12f, 166f, 160f, 167f, paint)
                canvas.drawRect(12f, 198f, 160f, 199f, paint)
                // ASCII bracket ticks framing the 60s progress bar
                RetroLcdGenerator.drawSmallText(bmp, "[", 12, 178, p.accentPrimary)
                RetroLcdGenerator.drawSmallText(bmp, "]", 158, 178, p.accentPrimary)
                // Bottom shell telemetry prompts
                RetroLcdGenerator.drawSmallText(bmp, "> PWR", 14, 292, p.accentSecondary)
                if (!hideSteps) {
                    paint.color = p.rule
                    canvas.drawLine(92f, 214f, 92f, 266f, paint)
                } else {
                    RetroLcdGenerator.drawSmallText(bmp, "> $cleanSub", 14, 232, p.accentSecondary)
                    RetroLcdGenerator.drawSmallText(bmp, "> SYS OK", 14, 246, p.ink)
                }
                return true
            }

            ThemeStyle.VFD_NIXIE -> {
                // 4 Giant Individual Glowing Glass Vacuum Tubes (34x94 filaments!) mounted on a Walnut/Brass Base
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(5f, 6f, 167f, 58f), 10f, 10f, paint)
                canvas.drawRoundRect(RectF(5f, 204f, 167f, 314f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(5f, 6f, 167f, 58f), 10f, 10f, paint)
                canvas.drawRoundRect(RectF(5f, 204f, 167f, 314f), 12f, 12f, paint)

                // 4 tall glass Nixie cylinders (y=66..196 = 130px tall!) with copper sockets & crosshatch anode mesh
                for (tx in intArrayOf(6, 42, 92, 128)) {
                    paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                    canvas.drawRoundRect(RectF(tx.toFloat(), 66f, (tx + 38).toFloat(), 184f), 14f, 14f, paint)
                    // Fine hexagonal/crosshatch anode grid
                    paint.color = p.panelAlt
                    for (mx in tx + 5 until tx + 35 step 5) canvas.drawLine(mx.toFloat(), 72f, mx.toFloat(), 178f, paint)
                    for (my in 74 until 178 step 6) canvas.drawLine((tx + 3).toFloat(), my.toFloat(), (tx + 35).toFloat(), my.toFloat(), paint)
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                    canvas.drawRoundRect(RectF(tx.toFloat(), 66f, (tx + 38).toFloat(), 184f), 14f, 14f, paint)
                    // Brass/bakelite tube socket base (y=182..196)
                    paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                    canvas.drawRect((tx + 3).toFloat(), 182f, (tx + 35).toFloat(), 196f, paint)
                    paint.color = p.accentSecondary
                    canvas.drawRect((tx + 5).toFloat(), 185f, (tx + 33).toFloat(), 187f, paint)
                }
                paint.strokeWidth = 1f
                val tw = RetroLcdGenerator.measureSmallText(cleanTitle)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, (172 - tw) / 2, 198, p.accentSecondary)
                paint.color = p.rule
                if (!hideSteps) canvas.drawLine(92f, 218f, 92f, 266f, paint)
                canvas.drawLine(14f, 285f, 158f, 285f, paint)
                return true
            }

            ThemeStyle.APOLLO_DSKY -> {
                // Authentic 1969 Apollo 11 Lunar Module DSKY: Left Caution Lamp Matrix + Right Stacked EL Registers!
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(2f, 2f, 170f, 318f), 16f, 16f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL; paint.color = p.panelBorder
                for ((sx, sy) in listOf(9f to 9f, 163f to 9f, 9f to 311f, 163f to 311f)) canvas.drawCircle(sx, sy, 2.5f, paint)

                // Left Warning/Status Annunciator Lamp Panel (x=8..68, y=14..176)
                paint.color = p.bannerBg
                canvas.drawRoundRect(RectF(8f, 14f, 68f, 176f), 6f, 6f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 14f, 68f, 176f), 6f, 6f, paint)
                val lamps = listOf(
                    "COMP" to p.accentSecondary,
                    "PROG" to p.accentPrimary,
                    "UPLK" to p.panelAlt,
                    "NOAT" to p.panelAlt,
                    "STBY" to p.accentSecondary,
                    "AGC"  to p.panelAlt,
                )
                lamps.forEachIndexed { idx, (lbl, col) ->
                    val ly = 20f + idx * 25f
                    paint.style = Paint.Style.FILL; paint.color = col
                    canvas.drawRect(13f, ly, 63f, ly + 20f, paint)
                    paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                    canvas.drawRect(13f, ly, 63f, ly + 20f, paint)
                    val lit = col != p.panelAlt
                    val tc = if (lit) p.panelBase else p.rule
                    val lw = RetroLcdGenerator.measureSmallText(lbl)
                    RetroLcdGenerator.drawSmallText(bmp, lbl, 38 - lw / 2, (ly + 7).toInt(), tc)
                }

                // Right Stacked Electroluminescent Registers (x=73..164, y=14..176)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(73f, 14f, 164f, 94f), 6f, 6f, paint)
                canvas.drawRoundRect(RectF(73f, 98f, 164f, 176f), 6f, 6f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(73f, 14f, 164f, 94f), 6f, 6f, paint)
                canvas.drawRoundRect(RectF(73f, 98f, 164f, 176f), 6f, 6f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, "R1 HR", 128, 16, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "R2 MN", 128, 100, p.accentSecondary)

                // Lower EL chrono & register deck (y=184..312)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(8f, 184f, 164f, 312f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 184f, 164f, 312f), 8f, 8f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.rule
                if (!hideSteps) canvas.drawLine(92f, 236f, 92f, 282f, paint)
                canvas.drawLine(14f, 288f, 158f, 288f, paint)
                return true
            }

            ThemeStyle.PIXEL_ARCADE -> {
                // Authentic 1982 Coin-Op Arcade Cabinet: Top Illuminated Marquee -> 1UP/HI Score -> Center CRT -> Coin Deck!
                paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                canvas.drawRect(6f, 6f, 166f, 38f, paint)
                paint.color = p.accentPrimary
                canvas.drawRect(6f, 6f, 166f, 10f, paint)
                canvas.drawRect(6f, 34f, 166f, 38f, paint)
                val tw = RetroLcdGenerator.measureMediumText(cleanTitle, 2)
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle, (172 - tw) / 2, 16, p.bannerText, 2)
                // Scoreboard band (y=42..98)
                paint.color = p.panelBase
                canvas.drawRect(6f, 42f, 166f, 98f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRect(6f, 42f, 166f, 98f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                if (hideSteps) {
                    val sw = RetroLcdGenerator.measureSmallText("INSERT COIN · $cleanSub")
                    RetroLcdGenerator.drawSmallText(bmp, "INSERT COIN · $cleanSub".take(22), (172 - sw.coerceAtMost(148)) / 2, 66, p.accentSecondary)
                } else {
                    paint.color = p.accentSecondary
                    for (y in 48..92 step 6) canvas.drawRect(91f, y.toFloat(), 93f, (y + 3).toFloat(), paint)
                }
                // Center Coin-Op CRT Bezel (y=104..266) with pixel starfield along margins
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 104f, 166f, 266f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.accentSecondary
                canvas.drawRoundRect(RectF(6f, 104f, 166f, 266f), 10f, 10f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                for ((sx, sy, col) in listOf(
                    Triple(16, 124, p.accentPrimary), Triple(24, 166, p.accentSecondary), Triple(18, 224, p.ink),
                    Triple(150, 134, p.accentSecondary), Triple(146, 198, p.accentPrimary), Triple(152, 240, p.ink),
                )) {
                    paint.color = col
                    canvas.drawRect(sx.toFloat(), sy.toFloat(), (sx + 4).toFloat(), (sy + 4).toFloat(), paint)
                }
                // Bottom Coin Slot & Power-Up Bar (y=270..314)
                paint.color = p.panelAlt
                canvas.drawRect(6f, 270f, 166f, 314f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(6f, 270f, 166f, 314f, paint)
                return true
            }

            ThemeStyle.CASSETTE_80S -> {
                // Full-Hero 80s Compact Cassette Deck filling the TOP 58% (y=8..190)!
                paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(6f, 8f, 166f, 190f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 8f, 166f, 190f), 12f, 12f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                // 4 corner screws
                paint.color = p.rule
                for ((sx, sy) in listOf(14f to 16f, 158f to 16f, 14f to 182f, 158f to 182f)) canvas.drawCircle(sx, sy, 2.5f, paint)
                // Giant retro striped paper cassette label (y=20..62)
                paint.color = p.bannerBg
                canvas.drawRoundRect(RectF(16f, 20f, 156f, 62f), 5f, 5f, paint)
                paint.color = p.accentPrimary; canvas.drawRect(16f, 48f, 156f, 54f, paint)
                paint.color = p.accentSecondary; canvas.drawRect(16f, 54f, 156f, 60f, paint)
                RetroLcdGenerator.drawMediumText(bmp, "A", 22, 27, p.accentPrimary)
                val tw = RetroLcdGenerator.measureMediumText(cleanTitle)
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle, (172 - tw) / 2, 27, p.bannerText)
                RetroLcdGenerator.drawSmallText(bmp, "C-90", 132, 28, p.accentSecondary)
                // Huge recessed magnetic tape window (y=70..136) with twin big spoked reels at (52, 103) & (120, 103)
                paint.color = p.bgOuter
                canvas.drawRoundRect(RectF(18f, 70f, 154f, 136f), 8f, 8f, paint)
                paint.color = p.panelBase
                canvas.drawRect(52f, 84f, 120f, 122f, paint)
                paint.color = p.rule
                canvas.drawLine(52f, 92f, 120f, 92f, paint)
                canvas.drawLine(52f, 114f, 120f, 114f, paint)
                for (rx in floatArrayOf(52f, 120f)) {
                    paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                    canvas.drawCircle(rx, 103f, 20f, paint)
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                    canvas.drawCircle(rx, 103f, 19f, paint)
                    paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                    canvas.drawCircle(rx, 103f, 10f, paint)
                    paint.color = p.accentSecondary
                    canvas.drawCircle(rx, 103f, 4f, paint)
                }
                paint.strokeWidth = 1f
                // Trapezoidal capstan head bridge (y=146..186)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(28f, 146f, 144f, 186f), 6f, 6f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(28f, 146f, 144f, 186f), 6f, 6f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawCircle(46f, 166f, 5f, paint)
                canvas.drawCircle(126f, 166f, 5f, paint)
                canvas.drawRect(66f, 160f, 106f, 172f, paint)

                // Lower Brushed Walkman LCD Deck (y=198..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 198f, 166f, 314f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 198f, 166f, 314f), 12f, 12f, paint)
                return true
            }

            ThemeStyle.VAPORWAVE_95 -> {
                // Authentic Windows 95 Desktop + 3D Beveled Window + Bottom Taskbar with [Start]!
                val sky = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(
                        0f, 0f, 0f, 286f,
                        intArrayOf(p.bgOuter, p.panelAlt, p.accentSecondary, p.bgOuter),
                        floatArrayOf(0f, 0.35f, 0.72f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, 172f, 286f, sky)

                // Main 3D-Beveled Win95 Application Window (x=7..165, y=14..276)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(7f, 14f, 165f, 276f, paint)
                // 3D Win95 highlight (top/left white) & shadow (bottom/right dark)
                paint.color = 0xFFFFFFFF.toInt()
                canvas.drawRect(7f, 14f, 165f, 16f, paint)
                canvas.drawRect(7f, 14f, 9f, 276f, paint)
                paint.color = p.panelBorder
                canvas.drawRect(7f, 274f, 165f, 276f, paint)
                canvas.drawRect(163f, 14f, 165f, 276f, paint)

                // Royal-blue active titlebar (y=18..36) + [_][□][X] buttons
                paint.color = p.bannerBg
                canvas.drawRect(10f, 18f, 162f, 36f, paint)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 24, p.bannerText)
                for (bx in floatArrayOf(128f, 139f, 150f)) {
                    paint.color = p.panelBase; canvas.drawRect(bx, 21f, bx + 9f, 33f, paint)
                    paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                    canvas.drawRect(bx, 21f, bx + 9f, 33f, paint)
                    paint.style = Paint.Style.FILL
                }
                // Classic Menu Bar ("FILE  EDIT  VIEW")
                RetroLcdGenerator.drawSmallText(bmp, "FILE  EDIT  VIEW", 14, 41, p.panelBorder)
                paint.color = p.rule; canvas.drawLine(10f, 50f, 162f, 50f, paint)
                // Recessed clock panel (y=54..152)
                paint.color = p.panelAlt
                canvas.drawRect(10f, 54f, 162f, 152f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(10f, 54f, 162f, 152f, paint)
                paint.style = Paint.Style.FILL
                // Lower recessed telemetry panel (y=198..268)
                paint.color = p.panelAlt
                canvas.drawRect(10f, 198f, 162f, 268f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(10f, 198f, 162f, 268f, paint)
                paint.style = Paint.Style.FILL
                if (!hideSteps) {
                    paint.color = p.rule; canvas.drawLine(92f, 204f, 92f, 262f, paint)
                } else {
                    val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                    RetroLcdGenerator.drawSmallText(bmp, cleanSub, (172 - sw) / 2, 230, p.panelBorder)
                }

                // Authentic Windows 95 Bottom Taskbar (y=282..320) with raised [START] button & recessed system tray!
                paint.color = p.panelBase
                canvas.drawRect(0f, 282f, 172f, 320f, paint)
                paint.color = 0xFFFFFFFF.toInt()
                canvas.drawRect(0f, 282f, 172f, 284f, paint)
                // Raised [START] button (x=4..48, y=287..315)
                paint.color = p.panelAlt; canvas.drawRect(4f, 287f, 48f, 315f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(4f, 287f, 48f, 315f, paint)
                paint.style = Paint.Style.FILL
                paint.color = p.accentSecondary; canvas.drawRect(8f, 297f, 13f, 305f, paint)
                RetroLcdGenerator.drawSmallText(bmp, "WIN", 17, 299, p.panelBorder)
                // Recessed right system tray (x=54..166, y=287..315)
                paint.color = p.panelAlt; canvas.drawRect(54f, 287f, 166f, 315f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.rule
                canvas.drawRect(54f, 287f, 166f, 315f, paint)
                return true
            }

            ThemeStyle.MATRIX_RAIN -> {
                // Full-Bleed Falling Matrix Digital Rain Curtain across the ENTIRE 172x320 display!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // 19 falling digital rain streams spanning full screen (subtle dim rain behind digits, bright heads on sides!)
                for (colIdx in 0 until 19) {
                    val cx = 4 + colIdx * 9
                    val startY = ((colIdx * 37) % 110)
                    val endY = 170 + ((colIdx * 53) % 140)
                    val isEdge = cx < 24 || cx > 142
                    var gy = startY
                    var step = 0
                    while (gy < endY) {
                        val isHead = gy + 9 >= endY
                        paint.color = when {
                            isHead && isEdge -> p.inkCore
                            isHead -> p.accentPrimary
                            step % 4 == 0 && isEdge -> p.accentSecondary
                            else -> p.ghost
                        }
                        canvas.drawRect(cx.toFloat(), gy.toFloat(), (cx + 4).toFloat(), (gy + 5).toFloat(), paint)
                        gy += 8; step++
                    }
                }
                // Dark translucent readability scrim directly behind staggered HH / MM
                paint.color = (p.panelBase and 0x00FFFFFF) or 0xCC000000.toInt()
                canvas.drawRoundRect(RectF(8f, 32f, 118f, 124f), 8f, 8f, paint)
                canvas.drawRoundRect(RectF(52f, 126f, 164f, 218f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 32f, 118f, 124f), 8f, 8f, paint)
                canvas.drawRoundRect(RectF(52f, 126f, 164f, 218f), 8f, 8f, paint)
                paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, "SYS://$cleanTitle", 14, 14, p.accentPrimary)
                RetroLcdGenerator.drawSmallText(bmp, "STP", 21, 214, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "ROOT>", 14, 296, p.accentPrimary)
                return true
            }

            ThemeStyle.COMIC_POP -> {
                // Dynamic Comic-Book Diagonal Action Panels with Halftone Bursts & Speech Caption!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // Top comic caption box (y=6..36) — uses panelAlt so p.ink date/wday/battery stay sharp on light comic paper!
                paint.color = p.panelAlt
                canvas.drawRect(6f, 6f, 166f, 36f, paint)
                paint.color = p.accentPrimary
                canvas.drawRect(6f, 6f, 12f, 36f, paint)
                // Main action stage (y=42..226) split diagonally by a bold black comic gutter!
                paint.color = p.panelBase
                canvas.drawRect(6f, 42f, 166f, 226f, paint)
                val lowerPanel = Path().apply {
                    moveTo(6f, 148f); lineTo(166f, 118f); lineTo(166f, 226f); lineTo(6f, 226f); close()
                }
                paint.color = p.panelAlt
                canvas.drawPath(lowerPanel, paint)
                // Ben-Day halftone dots in opposing corners
                paint.color = p.accentSecondary
                for (dx in 124..160 step 7) {
                    for (dy in 50..112 step 7) canvas.drawCircle(dx.toFloat(), dy.toFloat(), 1.8f, paint)
                }
                paint.color = p.accentPrimary
                for (dx in 12..46 step 7) {
                    for (dy in 156..218 step 7) canvas.drawCircle(dx.toFloat(), dy.toFloat(), 1.8f, paint)
                }
                // Bold slanted black comic gutter dividing HH and MM panels
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 4f; paint.color = p.panelBorder
                canvas.drawLine(6f, 148f, 166f, 118f, paint)
                // Bottom comic strip (y=232..314)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(6f, 232f, 166f, 314f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f; paint.color = p.panelBorder
                canvas.drawRect(6f, 6f, 166f, 36f, paint)
                canvas.drawRect(6f, 42f, 166f, 226f, paint)
                canvas.drawRect(6f, 232f, 166f, 314f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                // Punchy comic title tag tucked into top-right of HH panel
                paint.color = p.bannerBg
                canvas.drawRect(120f, 50f, 162f, 64f, paint)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle.take(6), 124, 54, p.bannerText)
                if (!hideSteps) {
                    paint.color = p.panelBorder; canvas.drawRect(91f, 254f, 94f, 314f, paint)
                }
                return true
            }

            else -> return false
        }
    }
}
