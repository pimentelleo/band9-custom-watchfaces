package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.pimentel.band9uploader.n69.WatchfaceThemes.ColorPalette
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeLayoutSpec
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle

/**
 * Block 4 — Bespoke Tactical & Instrument Compositions for all 5 Tactical/Panel Themes:
 * Cyber HUD 2077 Asymmetric, Aviation Artificial Horizon PFD, Formula 1 Steering Wheel Shift-LED,
 * Aperture Science Chamber 09 Signboard, and Military Circular Field Compass Rose.
 */
object InstrumentTacticalThemes {

    fun specFor(theme: ThemeStyle): ThemeLayoutSpec? = when (theme) {
        ThemeStyle.CYBER_HUD -> ThemeLayoutSpec(
            label = "Cyber HUD 2077",
            timeW = 46, timeH = 80,
            timeX = intArrayOf(10, 60, 10, 60),
            timeY = intArrayOf(16, 16, 104, 104),
            showColon = false,
            dateX = intArrayOf(16, 26, 42, 52),
            dateYArr = intArrayOf(294, 294, 294, 294),
            battX = intArrayOf(89, 99, 109), battY = 294,
            battIconX = 134, battIconY = 294,
            stepsX = 14, stepsY = 238, stepsLblX = 19, stepsLblY = 268,
            kcalX = 112, kcalY = 238, kcalLblX = 118, kcalLblY = 268,
            wdayX = 16, wdayY = 227, wdaySpriteX = 16, wdaySpriteY = 216,
            secX = 130, secY = 30, ind24X = 104, ind24Y = 227,
            barX = 134, barY = 178, barW = 18, barH = 7, barDx = 0, barDy = -10, barCount = 12,
            warnX = 134, warnY = 310, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.AVIATION_COCKPIT -> ThemeLayoutSpec(
            label = "Horizonte PFD",
            timeW = 32, timeH = 74,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(140, 140, 140, 140),
            showColon = true, colonX = 83, colonY0 = 158, colonY1 = 186,
            dateX = intArrayOf(14, 24, 40, 50),
            dateYArr = intArrayOf(292, 292, 292, 292),
            battX = intArrayOf(89, 99, 109), battY = 292,
            battIconX = 134, battIconY = 292,
            stepsX = 13, stepsY = 232, stepsLblX = 18, stepsLblY = 262,
            kcalX = 112, kcalY = 232, kcalLblX = 118, kcalLblY = 262,
            wdayX = 14, wdayY = 262, wdaySpriteX = 16, wdaySpriteY = 252,
            secX = 134, secY = 252, ind24X = 102, ind24Y = 262,
            barX = 19, barY = 232, barW = 7, barH = 9, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 308, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
        )

        ThemeStyle.RACING_DASH -> ThemeLayoutSpec(
            label = "Volante F1 LED",
            timeW = 32, timeH = 76,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(76, 76, 76, 76),
            showColon = true, colonX = 83, colonY0 = 94, colonY1 = 122,
            dateX = intArrayOf(14, 24, 40, 50),
            dateYArr = intArrayOf(292, 292, 292, 292),
            battX = intArrayOf(89, 99, 109), battY = 292,
            battIconX = 134, battIconY = 292,
            stepsX = 13, stepsY = 204, stepsLblX = 18, stepsLblY = 234,
            kcalX = 112, kcalY = 204, kcalLblX = 118, kcalLblY = 234,
            wdayX = 14, wdayY = 58, wdaySpriteX = 16, wdaySpriteY = 48,
            secX = 134, secY = 48, ind24X = 102, ind24Y = 58,
            barX = 19, barY = 18, barW = 7, barH = 12, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 308, warnW = 24, warnH = 3,
        )

        ThemeStyle.PORTAL_SCIFI -> ThemeLayoutSpec(
            label = "Câmara Aperture",
            timeW = 32, timeH = 76,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(80, 80, 80, 80),
            showColon = true, colonX = 83, colonY0 = 98, colonY1 = 126,
            forceStaticColon = true,
            dateX = intArrayOf(14, 24, 40, 50),
            dateYArr = intArrayOf(292, 292, 292, 292),
            battX = intArrayOf(89, 99, 109), battY = 292,
            battIconX = 134, battIconY = 292,
            stepsX = 13, stepsY = 224, stepsLblX = 18, stepsLblY = 254,
            kcalX = 112, kcalY = 224, kcalLblX = 118, kcalLblY = 254,
            wdaySpriteX = 14, wdaySpriteY = 176,
            barX = 19, barY = 196, barW = 7, barH = 8, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 308, warnW = 24, warnH = 3,
        )

        ThemeStyle.MIL_COMPASS -> ThemeLayoutSpec(
            label = "Bússola de Campo",
            timeW = 32, timeH = 74,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(152, 152, 152, 152),
            showColon = true, colonX = 83, colonY0 = 170, colonY1 = 198,
            forceStaticColon = true,
            dateX = intArrayOf(60, 70, 86, 96),
            dateYArr = intArrayOf(246, 246, 246, 246),
            battX = intArrayOf(89, 99, 109), battY = 246,
            battIconX = 134, battIconY = 246,
            hideBattNum = true,
            wdaySpriteX = 14, wdaySpriteY = 246,
            barX = 19, barY = 270, barW = 7, barH = 8, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 262, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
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
            ThemeStyle.CYBER_HUD -> {
                // Night City Asymmetric Tactical HUD: Left Angular Clock Deck + Right Vertical Chrono Rail + Lower Breach Deck!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                paint.color = p.panelAlt
                for (gx in 12..160 step 16) canvas.drawLine(gx.toFloat(), 4f, gx.toFloat(), 316f, paint)
                for (gy in 12..308 step 16) canvas.drawLine(4f, gy.toFloat(), 168f, gy.toFloat(), paint)

                // Top-left angular cut-corner clock pod (x=6..114, y=10..190)
                paint.color = p.panelBase
                canvas.drawRect(6f, 10f, 114f, 190f, paint)
                drawCornerBrackets(canvas, 6f, 10f, 114f, 190f, 12f, p.panelBorder)
                paint.color = p.accentPrimary; canvas.drawRect(6f, 10f, 10f, 58f, paint)
                paint.color = p.rule; canvas.drawLine(14f, 100f, 106f, 100f, paint)

                // Right vertical telemetry rail (x=120..166, y=10..190)
                paint.color = p.panelBase
                canvas.drawRect(120f, 10f, 166f, 190f, paint)
                drawCornerBrackets(canvas, 120f, 10f, 166f, 190f, 8f, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "SEC", 134, 18, p.accentPrimary)

                // Dedicated gutter strip between upper pods (y=190) and lower deck (y=206)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 195, p.accentSecondary)

                // Lower Breach-Protocol Deck (y=206..314) — symmetric margins for weekday ruler, steps & footer
                paint.color = p.panelBase
                canvas.drawRect(6f, 206f, 166f, 314f, paint)
                drawCornerBrackets(canvas, 6f, 206f, 166f, 314f, 10f, p.panelBorder)
                paint.color = p.rule
                if (!hideSteps) canvas.drawLine(92f, 238f, 92f, 282f, paint)
                canvas.drawLine(12f, 287f, 160f, 287f, paint)
                return true
            }

            ThemeStyle.AVIATION_COCKPIT -> {
                // Authentic Primary Flight Display (PFD) Artificial Horizon Attitude Indicator at TOP (y=8..126)!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)

                // Artificial Horizon Window (x=8..164, y=8..126)
                canvas.save()
                canvas.clipRect(10f, 10f, 162f, 124f)
                // Upper sky hemisphere + lower ground hemisphere split at horizon y=68
                paint.color = p.panelAlt; canvas.drawRect(10f, 10f, 162f, 68f, paint)
                paint.color = p.panelBase; canvas.drawRect(10f, 68f, 162f, 124f, paint)
                // Bright horizon bar & pitch ladder (+20, +10, -10, -20)
                paint.color = p.ink; canvas.drawRect(12f, 67f, 160f, 69f, paint)
                paint.color = p.accentSecondary
                for ((py, halfW) in listOf(34f to 26f, 51f to 16f, 85f to 16f, 102f to 26f)) {
                    canvas.drawRect(86f - halfW, py, 86f + halfW, py + 1.5f, paint)
                }
                // Roll bank arc along top + yellow center aircraft reference wings symbol
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.rule
                canvas.drawArc(RectF(36f, 14f, 136f, 114f), 210f, 120f, false, paint)
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawRect(56f, 66f, 76f, 70f, paint)
                canvas.drawRect(73f, 66f, 76f, 75f, paint)
                canvas.drawRect(96f, 66f, 116f, 70f, paint)
                canvas.drawRect(96f, 66f, 99f, 75f, paint)
                canvas.drawRect(84f, 66f, 88f, 70f, paint)
                canvas.restore()
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 8f, 164f, 126f), 10f, 10f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, "HDG 360", 14, 14, p.ink)
                RetroLcdGenerator.drawSmallText(bmp, "FL340", 132, 14, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 114, p.ink)

                // Center MFD Digital Clock Frame (y=132..220)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(8f, 132f, 164f, 220f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 132f, 164f, 220f), 8f, 8f, paint)

                // Lower MFD Instrument Strip (y=226..314)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(8f, 226f, 164f, 314f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 226f, 164f, 314f), 8f, 8f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.rule
                canvas.drawLine(14f, 284f, 158f, 284f, paint)
                return true
            }

            ThemeStyle.RACING_DASH -> {
                // Formula 1 Steering Wheel Telemetry Display: Top Shift-Light LED Arc + Carbon Wheel Center + Pit Board!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // Top F1 Shift-Light Housing (y=6..38) with redline danger zone highlight on blocks 11..14
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 38f), 10f, 10f, paint)
                paint.color = (p.accentPrimary and 0x00FFFFFF) or 0x33000000
                canvas.drawRect(116f, 12f, 160f, 34f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 38f), 10f, 10f, paint)
                paint.strokeWidth = 1f

                // Carbon-Fiber Steering Wheel Center Display (y=44..180)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 44f, 166f, 180f), 12f, 12f, paint)
                paint.color = p.panelAlt
                for (cy in 156..176 step 4) {
                    val off = if ((cy / 4) % 2 == 0) 0 else 2
                    for (cx in 10 + off..160 step 4) canvas.drawRect(cx.toFloat(), cy.toFloat(), (cx + 2).toFloat(), (cy + 2).toFloat(), paint)
                }
                // Checkered flag strip at top of banner (y=154..158) + racing red stripe at bottom
                for (i in 0 until 20) {
                    val x = 6f + i * 8f
                    paint.color = if (i % 2 == 0) p.ink else p.bgOuter; canvas.drawRect(x, 154f, x + 4f, 157f, paint)
                    paint.color = if (i % 2 == 0) p.bgOuter else p.ink; canvas.drawRect(x + 4f, 154f, x + 8f, 157f, paint)
                }
                paint.color = p.accentPrimary; canvas.drawRect(6f, 177f, 166f, 180f, paint)
                val tw = RetroLcdGenerator.measureMediumText(cleanTitle, 2)
                paint.color = p.panelBase
                canvas.drawRect((86 - tw / 2 - 6).toFloat(), 160f, (86 + tw / 2 + 6).toFloat(), 174f, paint)
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle, (172 - tw) / 2, 163, p.ink, 2)

                // Lower Lap & Pit-Board Telemetry (y=186..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 186f, 166f, 314f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 186f, 166f, 314f), 10f, 10f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.rule
                if (!hideSteps) canvas.drawLine(92f, 204f, 92f, 264f, paint)
                canvas.drawLine(14f, 284f, 158f, 284f, paint)
                return true
            }

            ThemeStyle.PORTAL_SCIFI -> {
                // Aperture Science Test Chamber 09 Signboard: Giant "09" Chamber Header + Twin Portals + Backlit Lab Deck!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // Top Chamber Header Panel (y=6..64)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 64f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 64f), 10f, 10f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                // Chamber badge block on left + glowing dual portals on right
                paint.color = p.accentPrimary; canvas.drawRect(14f, 14f, 18f, 56f, paint)
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle, 24, 18, p.ink, 1)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub.take(15), 24, 34, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "CHAMBER 09/19", 24, 46, p.rule)
                // Glowing twin portal ovals on top-right
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f
                paint.color = p.accentPrimary; canvas.drawOval(RectF(126f, 16f, 142f, 54f), paint)
                paint.color = p.ink; canvas.drawOval(RectF(144f, 16f, 160f, 54f), paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL

                // Center Backlit Lab Clock Panel (y=70..168)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 70f, 166f, 168f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.accentPrimary
                canvas.drawRoundRect(RectF(6f, 70f, 166f, 168f), 10f, 10f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL

                // Lower Chamber Telemetry Deck (y=172..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 172f, 166f, 314f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 172f, 166f, 314f), 10f, 10f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.rule
                if (!hideSteps) canvas.drawLine(92f, 224f, 92f, 276f, paint)
                canvas.drawLine(14f, 284f, 158f, 284f, paint)
                return true
            }

            ThemeStyle.MIL_COMPASS -> {
                // Full-Width Military Circular Field Compass Rose at TOP (y=6..138) + Stencil Tactical Block Below!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // Compass Housing (x=6..166, y=6..138)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 138f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 138f), 12f, 12f, paint)
                paint.strokeWidth = 1f

                // Circular Compass Rose centered at (86, 72), outer radius 56px!
                val cx = 86f; val cy = 72f
                paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                canvas.drawCircle(cx, cy, 56f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawCircle(cx, cy, 56f, paint)
                paint.strokeWidth = 1f; paint.color = p.rule
                canvas.drawCircle(cx, cy, 38f, paint)
                // 24 degree ticks every 15° around the compass bezel
                for (deg in 0 until 360 step 15) {
                    val rad = Math.toRadians(deg.toDouble())
                    val rIn = if (deg % 45 == 0) 46f else 51f
                    paint.color = if (deg == 270) p.accentPrimary else p.rule
                    canvas.drawLine(
                        cx + (Math.cos(rad) * rIn).toFloat(), cy + (Math.sin(rad) * rIn).toFloat(),
                        cx + (Math.cos(rad) * 55f).toFloat(), cy + (Math.sin(rad) * 55f).toFloat(),
                        paint,
                    )
                }
                // Crosshair + Bold North Red Compass Needle + South Tail
                paint.color = p.rule
                canvas.drawLine(cx - 34f, cy, cx + 34f, cy, paint)
                canvas.drawLine(cx, cy - 34f, cx, cy + 34f, paint)
                val northNeedle = Path().apply {
                    moveTo(cx, cy - 32f); lineTo(cx + 6f, cy); lineTo(cx - 6f, cy); close()
                }
                val southNeedle = Path().apply {
                    moveTo(cx, cy + 32f); lineTo(cx + 6f, cy); lineTo(cx - 6f, cy); close()
                }
                paint.style = Paint.Style.FILL
                paint.color = p.accentPrimary; canvas.drawPath(northNeedle, paint)
                paint.color = p.accentSecondary; canvas.drawPath(southNeedle, paint)
                paint.color = p.panelBase; canvas.drawCircle(cx, cy, 3f, paint)
                // N / E / S / W cardinal markers
                RetroLcdGenerator.drawSmallText(bmp, "N", 84, 24, p.accentPrimary)
                RetroLcdGenerator.drawSmallText(bmp, "S", 84, 114, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "W", 36, 69, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "E", 132, 69, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "000", 14, 14, p.rule)
                RetroLcdGenerator.drawSmallText(bmp, "MAG", 138, 14, p.accentPrimary)

                // Center Stencil Military Clock Block (y=144..234)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 144f, 166f, 234f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 144f, 166f, 234f), 8f, 8f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL

                // Lower Tactical Field Strip (y=240..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 240f, 166f, 314f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 240f, 166f, 314f), 8f, 8f, paint)
                paint.style = Paint.Style.FILL
                val sw = RetroLcdGenerator.measureSmallText("$cleanTitle · $cleanSub".take(22))
                RetroLcdGenerator.drawSmallText(bmp, "$cleanTitle · $cleanSub".take(22), (172 - sw) / 2, 294, p.accentSecondary)
                return true
            }

            else -> return false
        }
    }

    private fun drawCornerBrackets(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, len: Float, color: Int) {
        val paint = Paint().apply { isAntiAlias = false; strokeWidth = 2f; this.color = color }
        canvas.drawLine(l, t, l + len, t, paint); canvas.drawLine(l, t, l, t + len, paint)
        canvas.drawLine(r - len, t, r, t, paint); canvas.drawLine(r, t, r, t + len, paint)
        canvas.drawLine(l, b, l + len, b, paint); canvas.drawLine(l, b - len, l, b, paint)
        canvas.drawLine(r - len, b, r, b, paint); canvas.drawLine(r, b - len, r, b, paint)
    }
}
