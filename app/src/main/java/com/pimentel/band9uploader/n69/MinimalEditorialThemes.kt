package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.pimentel.band9uploader.n69.WatchfaceThemes.BarMode
import com.pimentel.band9uploader.n69.WatchfaceThemes.ColorPalette
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeLayoutSpec
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle

/**
 * Block 1 — Bespoke Compositions for the 9 Minimal & Editorial Watchface Themes.
 * Every theme owns its own pixel-verified ThemeLayoutSpec (zero shared template skeleton)
 * and bespoke Canvas artwork, powered directly by Clean-Room ARMv8-M Engine v2 (WFB9 v2).
 */
object MinimalEditorialThemes {

    fun specFor(theme: ThemeStyle): ThemeLayoutSpec? = when (theme) {
        ThemeStyle.MINIMAL_NOTHING -> ThemeLayoutSpec(
            label = "Degrau Diagonal",
            timeW = 52, timeH = 86,
            timeX = intArrayOf(10, 64, 58, 112),
            timeY = intArrayOf(26, 26, 130, 130),
            showColon = false,
            dateX = intArrayOf(133, 145, 133, 145),
            dateYArr = intArrayOf(68, 68, 88, 88),
            battX = intArrayOf(89, 99, 109), battY = 294,
            battIconX = 134, battIconY = 294,
            stepsX = 13, stepsY = 236, stepsLblX = 18, stepsLblY = 266,
            kcalX = 112, kcalY = 236, kcalLblX = 118, kcalLblY = 266,
            wdaySpriteX = 125, wdaySpriteY = 46,
            barX = 22, barY = 204, barW = 14, barH = 6, barDx = 0, barDy = -9, barCount = 8,
            warnX = 134, warnY = 310, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.ART_DECO -> ThemeLayoutSpec(
            label = "Catedral Gatsby",
            timeW = 46, timeH = 82,
            timeX = intArrayOf(36, 90, 36, 90),
            timeY = intArrayOf(56, 56, 148, 148),
            showColon = false,
            dateX = intArrayOf(64, 74, 90, 100),
            dateYArr = intArrayOf(20, 20, 20, 20),
            battX = intArrayOf(89, 99, 109), battY = 20,
            battIconX = 132, battIconY = 20,
            hideBattNum = true,
            stepsX = 13, stepsY = 258, stepsLblX = 18, stepsLblY = 288,
            kcalX = 112, kcalY = 258, kcalLblX = 118, kcalLblY = 288,
            wdaySpriteX = 16, wdaySpriteY = 20,
            barX = 20, barY = 244, barW = 8, barH = 6, barDx = 11, barDy = 0, barCount = 12,
            warnX = 132, warnY = 36, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.FLIP_CLOCK -> ThemeLayoutSpec(
            label = "Mesa Braun DN-40",
            timeW = 56, timeH = 90,
            timeX = intArrayOf(24, 92, 24, 92),
            timeY = intArrayOf(21, 21, 119, 119),
            showColon = false,
            dateX = intArrayOf(62, 72, 88, 98),
            dateYArr = intArrayOf(222, 222, 222, 222),
            battX = intArrayOf(89, 99, 109), battY = 222,
            battIconX = 134, battIconY = 222,
            hideBattNum = true,
            stepsX = 13, stepsY = 258, stepsLblX = 18, stepsLblY = 288,
            kcalX = 112, kcalY = 258, kcalLblX = 118, kcalLblY = 288,
            wdaySpriteX = 14, wdaySpriteY = 222,
            barX = 19, barY = 244, barW = 7, barH = 6, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 238, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.EINK_PAPER -> ThemeLayoutSpec(
            label = "Poster Bauhaus",
            timeW = 50, timeH = 84,
            timeX = intArrayOf(24, 76, 58, 110),
            timeY = intArrayOf(24, 24, 130, 130),
            showColon = false,
            dateX = intArrayOf(136, 148, 136, 148),
            dateYArr = intArrayOf(52, 52, 74, 74),
            battX = intArrayOf(92, 102, 112), battY = 282,
            battIconX = 138, battIconY = 282,
            stepsX = 24, stepsY = 254, stepsLblX = 29, stepsLblY = 284,
            kcalX = 24, kcalY = 254, kcalLblX = 29, kcalLblY = 284,
            singleStepsColumn = true,
            wdaySpriteX = 129, wdaySpriteY = 28,
            barX = 24, barY = 236, barW = 9, barH = 6, barDx = 12, barDy = 0, barCount = 12,
            warnX = 138, warnY = 298, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.RAILWAY_CHRONO -> ThemeLayoutSpec(
            label = "Estação Suíça",
            timeW = 34, timeH = 76,
            timeX = intArrayOf(10, 46, 92, 128),
            timeY = intArrayOf(84, 84, 84, 84),
            showColon = true, colonX = 83, colonY0 = 102, colonY1 = 130, colonW = 5, colonH = 7,
            forceStaticColon = true,
            dateX = intArrayOf(62, 72, 88, 98),
            dateYArr = intArrayOf(16, 16, 16, 16),
            battX = intArrayOf(89, 99, 109), battY = 16,
            battIconX = 134, battIconY = 16,
            hideBattNum = true,
            stepsX = 13, stepsY = 238, stepsLblX = 18, stepsLblY = 268,
            kcalX = 112, kcalY = 238, kcalLblX = 118, kcalLblY = 268,
            wdaySpriteX = 14, wdaySpriteY = 16,
            barX = 19, barY = 216, barW = 7, barH = 8, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 32, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.NORDIC_MINIMAL -> ThemeLayoutSpec(
            label = "Horizonte Nórdico",
            timeW = 52, timeH = 86,
            timeX = intArrayOf(30, 90, 30, 90),
            timeY = intArrayOf(60, 60, 154, 154),
            showColon = false,
            dateX = intArrayOf(112, 122, 138, 148),
            dateYArr = intArrayOf(17, 17, 17, 17),
            battX = intArrayOf(89, 99, 109), battY = 282,
            battIconX = 134, battIconY = 282,
            stepsX = 14, stepsY = 258, stepsLblX = 19, stepsLblY = 288,
            kcalX = 14, kcalY = 258, kcalLblX = 19, kcalLblY = 288,
            singleStepsColumn = true,
            wdaySpriteX = 28, wdaySpriteY = 17,
            barX = 18, barY = 248, barW = 9, barH = 4, barDx = 12, barDy = 0, barCount = 12,
            warnX = 134, warnY = 298, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.METRO_SWISS -> ThemeLayoutSpec(
            label = "Placa de Metrô",
            timeW = 48, timeH = 82,
            timeX = intArrayOf(10, 62, 10, 62),
            timeY = intArrayOf(56, 56, 148, 148),
            showColon = false,
            dateX = intArrayOf(133, 145, 133, 145),
            dateYArr = intArrayOf(82, 82, 104, 104),
            battX = intArrayOf(124, 134, 144), battY = 152,
            battIconX = 132, battIconY = 130,
            compactPctFont = true,
            stepsX = 30, stepsY = 246, stepsLblX = 35, stepsLblY = 276,
            kcalX = 30, kcalY = 246, kcalLblX = 35, kcalLblY = 276,
            singleStepsColumn = true,
            wdaySpriteX = 125, wdaySpriteY = 56,
            barX = 135, barY = 284, barW = 18, barH = 7, barDx = 0, barDy = -11, barCount = 10,
            warnX = 132, warnY = 146, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.ULTRA_ECO_1HZ -> ThemeLayoutSpec(
            label = "Maximalista 1Hz",
            timeW = 64, timeH = 104,
            timeX = intArrayOf(18, 90, 18, 90),
            timeY = intArrayOf(30, 30, 142, 142),
            showColon = false,
            dateX = intArrayOf(112, 122, 138, 148),
            dateYArr = intArrayOf(8, 8, 8, 8),
            battX = intArrayOf(89, 99, 109), battY = 282,
            battIconX = 134, battIconY = 282,
            stepsX = 14, stepsY = 266, stepsLblX = 19, stepsLblY = 294,
            kcalX = 14, kcalY = 266, kcalLblX = 19, kcalLblY = 294,
            singleStepsColumn = true,
            wdaySpriteX = 14, wdaySpriteY = 8,
            barX = 18, barY = 254, barW = 11, barH = 5, barDx = 14, barDy = 0, barCount = 10,
            warnX = 134, warnY = 298, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        // CHRONO_ATELIER uses the signature Editorial 1Hz layout directly
        ThemeStyle.CHRONO_ATELIER -> WatchfaceThemes.LayoutMode.ASYMMETRIC_EDITORIAL.toSpec().copy(label = "Atelier Assimétrico")

        else -> null
    }

    /**
     * Draws bespoke Canvas background artwork for Block 1 themes.
     * Returns true if handled, false to delegate to RetroLcdGenerator's other families.
     */
    fun drawBackground(
        bmp: Bitmap,
        canvas: Canvas,
        theme: ThemeStyle,
        p: ColorPalette,
        cfg: RetroLcdGenerator.Config,
        barMode: BarMode,
        hideSteps: Boolean,
    ): Boolean {
        val paint = Paint().apply { isAntiAlias = false }
        val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { theme.defaultTitle }
        val cleanSub = cfg.subtitle.trim().uppercase().take(18).ifBlank { theme.defaultSubtitle }

        when (theme) {
            ThemeStyle.MINIMAL_NOTHING -> {
                // Diagonal Step Nothing OS: pitch black surface, negative-space top-right telemetry & vertical left dot bar
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 20f, 20f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 20f, 20f, paint)

                // Signature red Nothing LED in top-right negative space + subtle dotted guide cross
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawCircle(144f, 30f, 5f, paint)
                paint.color = p.rule
                for (x in 16..156 step 7) canvas.drawCircle(x.toFloat(), 121f, 1.2f, paint)
                for (y in 26..108 step 7) canvas.drawCircle(120f, y.toFloat(), 1.1f, paint)
                for (y in 134..216 step 7) canvas.drawCircle(52f, y.toFloat(), 1.1f, paint)

                // Micro "STP" tag below vertical 8-dot bar in bottom-left negative space
                RetroLcdGenerator.drawSmallText(bmp, "STP", 23, 214, p.accentSecondary)
                // Clean title pill on lower-left above battery
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 297, p.accentSecondary)
                paint.color = p.rule
                for (x in 14..158 step 7) canvas.drawCircle(x.toFloat(), 226f, 1.1f, paint)
                if (!hideSteps) {
                    for (y in 238..282 step 6) canvas.drawCircle(92f, y.toFloat(), 1.1f, paint)
                } else {
                    val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                    RetroLcdGenerator.drawSmallText(bmp, cleanSub, (172 - sw) / 2, 256, p.accentSecondary)
                }
                return true
            }

            ThemeStyle.ART_DECO -> {
                // 1925 Gatsby Stepped Cathedral Arch: gilded top cartouche, twin recessed flutes, Deco diamond & plinth
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(4f, 4f, 168f, 316f, paint)
                // Stepped cathedral arch top header (y=8..44) — uses panelAlt so p.ink date/wday/battery stay crisp on ALL palettes!
                paint.color = p.panelAlt
                canvas.drawRect(8f, 12f, 164f, 44f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRect(6f, 6f, 166f, 314f, paint)
                canvas.drawRect(10f, 10f, 162f, 46f, paint)
                // Stepped Art Deco corner brackets
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawRect(6f, 6f, 18f, 8f, paint); canvas.drawRect(154f, 6f, 166f, 8f, paint)
                canvas.drawRect(6f, 312f, 18f, 314f, paint); canvas.drawRect(154f, 312f, 166f, 314f, paint)
                // Symmetrical gilded flutes flanking XXL 46x82 numerals (x=36..136)
                paint.color = p.rule
                for (px in floatArrayOf(14f, 20f, 150f, 156f)) canvas.drawRect(px, 56f, px + 2f, 228f, paint)
                paint.color = p.accentPrimary
                for (y in intArrayOf(64, 102, 143, 184, 220)) {
                    canvas.drawRect(12f, y.toFloat(), 26f, (y + 2).toFloat(), paint)
                    canvas.drawRect(146f, y.toFloat(), 160f, (y + 2).toFloat(), paint)
                }
                // Iconic Art Deco center diamond separator between HH and MM (y=143)
                canvas.drawRect(36f, 142f, 136f, 144f, paint)
                canvas.drawRect(83f, 140f, 89f, 146f, paint)
                // Sculpted base plinth (y=236..310)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(10f, 236f, 162f, 310f, paint)
                paint.style = Paint.Style.FILL
                if (!hideSteps) {
                    paint.color = p.rule
                    canvas.drawLine(92f, 260f, 92f, 304f, paint)
                } else {
                    val tw = RetroLcdGenerator.measureSmallText(cleanTitle)
                    RetroLcdGenerator.drawSmallText(bmp, cleanTitle, (172 - tw) / 2, 268, p.ink)
                    val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                    RetroLcdGenerator.drawSmallText(bmp, cleanSub, (172 - sw) / 2, 284, p.accentSecondary)
                }
                return true
            }

            ThemeStyle.FLIP_CLOCK -> {
                // Authentic Braun DN-40 Desk Flip Clock: 2 giant pairs of 60x88 mechanical cards + orange indicator
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 14f, 14f, paint)
                paint.strokeWidth = 1f

                // 4 giant mechanical split-flap cards behind 56x90 numerals
                for (rowY in intArrayOf(22, 120)) {
                    for (colX in intArrayOf(22, 90)) {
                        paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                        canvas.drawRoundRect(RectF(colX.toFloat(), rowY.toFloat(), (colX + 60).toFloat(), (rowY + 88).toFloat()), 7f, 7f, paint)
                        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                        canvas.drawRoundRect(RectF(colX.toFloat(), rowY.toFloat(), (colX + 60).toFloat(), (rowY + 88).toFloat()), 7f, 7f, paint)
                        // Center mechanical split seam & side metal hinges
                        paint.style = Paint.Style.FILL; paint.color = p.dropShadow
                        canvas.drawRect((colX + 1).toFloat(), (rowY + 42).toFloat(), (colX + 59).toFloat(), (rowY + 46).toFloat(), paint)
                        paint.color = p.rule
                        canvas.drawRect((colX - 3).toFloat(), (rowY + 41).toFloat(), (colX + 2).toFloat(), (rowY + 47).toFloat(), paint)
                        canvas.drawRect((colX + 58).toFloat(), (rowY + 41).toFloat(), (colX + 63).toFloat(), (rowY + 47).toFloat(), paint)
                    }
                }
                // Industrial Braun orange accent tab on left bezel
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawRect(9f, 26f, 14f, 48f, paint)
                paint.color = p.rule
                canvas.drawRect(9f, 54f, 14f, 204f, paint)
                canvas.drawRect(158f, 26f, 163f, 204f, paint)

                // Lower Braun control deck (y=216..310)
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(10f, 216f, 162f, 310f), 8f, 8f, paint)
                if (!hideSteps) {
                    paint.color = p.rule
                    canvas.drawLine(92f, 260f, 92f, 304f, paint)
                } else {
                    val tw = RetroLcdGenerator.measureSmallText(cleanTitle)
                    RetroLcdGenerator.drawSmallText(bmp, cleanTitle, (172 - tw) / 2, 268, p.ink)
                    paint.color = p.accentPrimary
                    canvas.drawRect(66f, 282f, 106f, 285f, paint)
                }
                return true
            }

            ThemeStyle.EINK_PAPER -> {
                // Bauhaus Asymmetric Poster: bold left color bar, diagonal HH/MM across 3px black grid rule
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // Full-height architectural Bauhaus primary color stripe on left
                paint.color = p.accentPrimary
                canvas.drawRect(0f, 0f, 16f, 320f, paint)
                paint.color = p.panelBorder
                canvas.drawRect(16f, 0f, 18f, 320f, paint)
                // Bold horizontal rule separating top HH/stamp from lower MM
                canvas.drawRect(16f, 117f, 172f, 120f, paint)
                // Vertical hairline separating top HH (x=24..126) from editorial date stamp (x=129..168)
                canvas.drawRect(126f, 14f, 128f, 117f, paint)
                // Bold geometric accent block in lower-left negative space beside MM (x=24..48, y=136..208)
                paint.color = p.bannerBg
                canvas.drawRect(26f, 138f, 48f, 162f, paint)
                paint.color = p.accentSecondary
                canvas.drawRect(26f, 168f, 48f, 176f, paint)
                paint.color = p.rule
                canvas.drawRect(26f, 182f, 48f, 184f, paint)
                canvas.drawRect(26f, 190f, 48f, 192f, paint)
                // Lower horizontal rule above battery bar & footer
                paint.color = p.panelBorder
                canvas.drawRect(16f, 224f, 172f, 226f, paint)
                if (hideSteps) {
                    RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 24, 282, p.ink)
                    RetroLcdGenerator.drawSmallText(bmp, cleanSub, 24, 294, p.accentSecondary)
                }
                return true
            }

            ThemeStyle.RAILWAY_CHRONO -> {
                // Swiss / Grand Central Station Clock: top brass header, centered 4-sided minute-track dial, bottom sub-panel
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 18f, 18f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 18f, 18f, paint)
                paint.strokeWidth = 1f

                // Top engraved station status header (y=10..52) — uses panelAlt so p.ink date & battery icon stay crisp on light & dark palettes!
                paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(10f, 10f, 162f, 52f), 8f, 8f, paint)
                paint.color = p.accentPrimary
                canvas.drawRect(14f, 10f, 158f, 13f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 10f, 162f, 52f), 8f, 8f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, (172 - sw) / 2, 39, p.accentSecondary)

                // Center Wide Railway Dial (y=60..198) with 4-sided minute-track ticks & brass corner rivets
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(8f, 60f, 164f, 198f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 60f, 164f, 198f), 12f, 12f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                paint.color = p.rule
                for (rx in 16..156 step 6) {
                    val h = if ((rx - 16) % 18 == 0) 5f else 2.5f
                    canvas.drawRect(rx.toFloat(), 62f, (rx + 1).toFloat(), 62f + h, paint)
                    canvas.drawRect(rx.toFloat(), 196f - h, (rx + 1).toFloat(), 196f, paint)
                }
                paint.color = p.accentSecondary
                for ((cx, cy) in listOf(16f to 74f, 156f to 74f, 16f to 184f, 156f to 184f)) {
                    canvas.drawCircle(cx, cy, 2.2f, paint)
                }
                val tw = RetroLcdGenerator.measureMediumText(cleanTitle)
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle, (172 - tw) / 2, 173, p.accentSecondary)

                // Bottom twin telemetry deck (y=206..310)
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(10f, 206f, 162f, 310f), 8f, 8f, paint)
                if (!hideSteps) {
                    paint.color = p.rule
                    canvas.drawLine(92f, 240f, 92f, 300f, paint)
                }
                return true
            }

            ThemeStyle.NORDIC_MINIMAL -> {
                // Scandinavian Calm Horizon: borderless pure negative space, terracotta sun dot, floating XXL time
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // Terracotta horizon dot top-left + whisper-thin top & center rules
                paint.color = p.accentPrimary
                canvas.drawCircle(17f, 24f, 4.5f, paint)
                paint.color = p.rule
                canvas.drawRect(18f, 42f, 154f, 43f, paint)
                canvas.drawRect(44f, 149f, 128f, 150f, paint)
                if (hideSteps) {
                    RetroLcdGenerator.drawMediumText(bmp, cleanTitle, 18, 284, p.ink)
                }
                return true
            }

            ThemeStyle.METRO_SWISS -> {
                // Vignelli Subway Signboard: full-bleed top colored transit line banner + asymmetric Swiss rail
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // Full-width transit line header bar (y=0..44)
                paint.color = p.bannerBg
                canvas.drawRect(0f, 0f, 172f, 44f, paint)
                paint.color = p.panelBorder
                canvas.drawRect(0f, 44f, 172f, 46f, paint)
                val bullets = if (p.id == "metro_sp") {
                    intArrayOf(0xFF38BDF8.toInt(), 0xFF00B140.toInt(), 0xFFEE2E24.toInt(), 0xFFFACC15.toInt())
                } else {
                    intArrayOf(p.accentPrimary, p.accentSecondary, p.bannerText)
                }
                bullets.forEachIndexed { idx, col ->
                    paint.color = col
                    canvas.drawCircle(16f + idx * 10f, 16f, 3.8f, paint)
                }
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle, 12, 28, p.bannerText)
                // Crisp Swiss directional arrow on right of transit header
                paint.color = p.bannerText
                canvas.drawRect(142f, 21f, 158f, 24f, paint)
                canvas.drawRect(153f, 17f, 156f, 20f, paint)
                canvas.drawRect(156f, 19f, 159f, 26f, paint)
                canvas.drawRect(153f, 25f, 156f, 28f, paint)

                // Recessed right schedule rail (x=119..166) + architectural vertical divider at x=117
                paint.color = p.panelAlt
                canvas.drawRect(118f, 46f, 172f, 320f, paint)
                paint.color = p.panelBorder
                canvas.drawRect(116f, 46f, 118f, 320f, paint)
                paint.color = p.rule
                canvas.drawRect(12f, 142f, 108f, 143f, paint)
                canvas.drawLine(125f, 75f, 161f, 75f, paint)
                canvas.drawLine(125f, 124f, 161f, 124f, paint)
                canvas.drawLine(125f, 174f, 161f, 174f, paint)
                val barLbl = if (barMode == BarMode.STEPS_GOAL) "STP" else "BAT"
                RetroLcdGenerator.drawSmallText(bmp, barLbl, 138, 298, p.accentSecondary)
                if (hideSteps) {
                    paint.color = p.rule
                    canvas.drawRect(12f, 242f, 108f, 243f, paint)
                    RetroLcdGenerator.drawSmallText(bmp, cleanSub, 14, 256, p.accentSecondary)
                    paint.color = p.accentPrimary
                    canvas.drawRect(14f, 272f, 76f, 276f, paint)
                }
                return true
            }

            ThemeStyle.ULTRA_ECO_1HZ -> {
                // Pure-Black Maximalist 64x104 Giant Numerals: minimal top/bottom hairlines, maximum battery autonomy!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                paint.color = p.panelBorder
                canvas.drawLine(16f, 25f, 156f, 25f, paint)
                canvas.drawLine(16f, 248f, 156f, 248f, paint)
                paint.color = p.accentPrimary
                canvas.drawRect(16f, 25f, 44f, 27f, paint)
                canvas.drawRect(128f, 248f, 156f, 250f, paint)
                if (hideSteps) {
                    RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 18, 286, p.accentSecondary)
                }
                return true
            }

            else -> return false
        }
    }
}
