package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.pimentel.band9uploader.n69.WatchfaceThemes.BarMode
import com.pimentel.band9uploader.n69.WatchfaceThemes.ColorPalette
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeLayoutSpec
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle

/**
 * Block 5 — Signature Collection (6 original bespoke compositions):
 * Teenage Engineering OP-1 Synth, Retro Airline Boarding Pass, 80s JDM Digital Cluster
 * (with diagonal rising RPM bar!), 5ATM Diver Depth Gauge, Celestial Moon Planisphere,
 * and Brazilian Modernist (Copacabana / Athos Bulcão tiles).
 */
object SignatureThemes {

    fun specFor(theme: ThemeStyle): ThemeLayoutSpec? = when (theme) {
        ThemeStyle.SYNTH_OP1 -> ThemeLayoutSpec(
            label = "Synth OP-1 Field",
            timeW = 50, timeH = 84,
            timeX = intArrayOf(12, 64, 12, 64),
            timeY = intArrayOf(58, 58, 148, 148),
            showColon = false,
            dateX = intArrayOf(132, 144, 132, 144),
            dateYArr = intArrayOf(82, 82, 102, 102),
            battX = intArrayOf(89, 99, 109), battY = 290,
            battIconX = 134, battIconY = 290,
            stepsX = 14, stepsY = 250, stepsLblX = 19, stepsLblY = 280,
            kcalX = 14, kcalY = 250, kcalLblX = 19, kcalLblY = 280,
            singleStepsColumn = true,
            wdaySpriteX = 124, wdaySpriteY = 58,
            barX = 136, barY = 222, barW = 16, barH = 7, barDx = 0, barDy = -10, barCount = 10,
            warnX = 134, warnY = 306, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.BOARDING_PASS -> ThemeLayoutSpec(
            label = "Ticket Aéreo",
            timeW = 34, timeH = 76,
            timeX = intArrayOf(10, 46, 92, 128),
            timeY = intArrayOf(82, 82, 82, 82),
            showColon = true, colonX = 83, colonY0 = 100, colonY1 = 128, colonW = 5, colonH = 7,
            forceStaticColon = true,
            dateX = intArrayOf(62, 72, 88, 98),
            dateYArr = intArrayOf(54, 54, 54, 54),
            battX = intArrayOf(89, 99, 109), battY = 54,
            battIconX = 134, battIconY = 54,
            hideBattNum = true,
            stepsX = 14, stepsY = 218, stepsLblX = 19, stepsLblY = 248,
            kcalX = 112, kcalY = 218, kcalLblX = 118, kcalLblY = 248,
            wdaySpriteX = 14, wdaySpriteY = 54,
            barX = 19, barY = 176, barW = 7, barH = 6, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 70, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.JDM_CLUSTER -> ThemeLayoutSpec(
            label = "Cluster JDM 80s",
            timeW = 32, timeH = 74,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(144, 144, 144, 144),
            showColon = true, colonX = 83, colonY0 = 162, colonY1 = 190, colonW = 5, colonH = 7,
            dateX = intArrayOf(60, 70, 86, 96),
            dateYArr = intArrayOf(294, 294, 294, 294),
            battX = intArrayOf(89, 99, 109), battY = 294,
            battIconX = 134, battIconY = 294,
            hideBattNum = true,
            stepsX = 14, stepsY = 236, stepsLblX = 19, stepsLblY = 266,
            kcalX = 112, kcalY = 236, kcalLblX = 118, kcalLblY = 266,
            wdaySpriteX = 14, wdaySpriteY = 294,
            // Iconic rising diagonal S2000/AE86 digital tachometer arc!
            barX = 16, barY = 104, barW = 7, barH = 12, barDx = 9, barDy = -4, barCount = 15,
            warnX = 134, warnY = 310, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.DIVER_5ATM -> ThemeLayoutSpec(
            label = "Profundímetro 5ATM",
            timeW = 48, timeH = 82,
            timeX = intArrayOf(36, 86, 36, 86),
            timeY = intArrayOf(46, 46, 138, 138),
            showColon = false,
            dateX = intArrayOf(82, 92, 108, 118),
            dateYArr = intArrayOf(16, 16, 16, 16),
            battX = intArrayOf(89, 99, 109), battY = 16,
            battIconX = 138, battIconY = 16,
            hideBattNum = true,
            stepsX = 36, stepsY = 238, stepsLblX = 41, stepsLblY = 268,
            kcalX = 112, kcalY = 238, kcalLblX = 118, kcalLblY = 268,
            wdaySpriteX = 36, wdaySpriteY = 16,
            barX = 144, barY = 208, barW = 16, barH = 8, barDx = 0, barDy = -12, barCount = 12,
            warnX = 138, warnY = 32, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.CELESTIAL_MOON -> ThemeLayoutSpec(
            label = "Planisfério Lunar",
            timeW = 28, timeH = 58,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(204, 204, 204, 204),
            showColon = true, colonX = 84, colonY0 = 218, colonY1 = 239, colonW = 5, colonH = 6,
            forceStaticColon = true,
            dateX = intArrayOf(60, 70, 86, 96),
            dateYArr = intArrayOf(290, 290, 290, 290),
            battX = intArrayOf(89, 99, 109), battY = 290,
            battIconX = 134, battIconY = 290,
            hideBattNum = true,
            wdaySpriteX = 14, wdaySpriteY = 290,
            barX = 19, barY = 272, barW = 7, barH = 5, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 306, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
        )

        ThemeStyle.BRASIL_MODERN -> ThemeLayoutSpec(
            label = "Mosaico Modernista",
            timeW = 28, timeH = 58,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(204, 204, 204, 204),
            showColon = true, colonX = 84, colonY0 = 218, colonY1 = 239, colonW = 5, colonH = 6,
            forceStaticColon = true,
            dateX = intArrayOf(60, 70, 86, 96),
            dateYArr = intArrayOf(290, 290, 290, 290),
            battX = intArrayOf(89, 99, 109), battY = 290,
            battIconX = 134, battIconY = 290,
            hideBattNum = true,
            wdaySpriteX = 14, wdaySpriteY = 290,
            barX = 19, barY = 272, barW = 7, barH = 5, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 306, warnW = 24, warnH = 3,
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
        barMode: BarMode,
        hideSteps: Boolean,
    ): Boolean {
        val paint = Paint().apply { isAntiAlias = false }
        val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { theme.defaultTitle }
        val cleanSub = cfg.subtitle.trim().uppercase().take(18).ifBlank { theme.defaultSubtitle }

        when (theme) {
            ThemeStyle.SYNTH_OP1 -> {
                // Teenage Engineering OP-1 Field Portable Synthesizer chassis
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(3f, 3f, 169f, 317f), 16f, 16f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(3f, 3f, 169f, 317f), 16f, 16f, paint)
                paint.strokeWidth = 1f

                // Top 4 Signature Rotary Encoders (Blue, Mint/Teal, Light Gray, Signal Orange)
                val knobColors = intArrayOf(0xFF38BDF8.toInt(), 0xFF34D399.toInt(), p.panelAlt, p.accentPrimary)
                for (i in 0 until 4) {
                    val kx = 26f + i * 40f
                    paint.style = Paint.Style.FILL; paint.color = knobColors[i]
                    canvas.drawCircle(kx, 24f, 11f, paint)
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                    canvas.drawCircle(kx, 24f, 11f, paint)
                    paint.style = Paint.Style.FILL; paint.color = p.panelBase
                    canvas.drawCircle(kx, 24f, 4.5f, paint)
                    paint.color = p.ink
                    canvas.drawRect(kx - 1f, 14f, kx + 1f, 20f, paint)
                }
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                paint.color = p.rule; canvas.drawRect(10f, 44f, 162f, 45f, paint)

                // Recessed OLED Screen Pod for XXL stacked digits (x=8..118, y=52..236)
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(8f, 52f, 118f, 236f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 52f, 118f, 236f), 8f, 8f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.rule
                canvas.drawLine(14f, 144f, 112f, 144f, paint)

                // Right modular fader rail & vertical date/wday column
                paint.color = p.rule
                canvas.drawLine(124f, 122f, 162f, 122f, paint)
                val faderTag = if (barMode == BarMode.STEPS_GOAL) "STP" else "PWR"
                RetroLcdGenerator.drawSmallText(bmp, faderTag, 136, 232, p.accentPrimary)

                // Lower modular keybed bar (y=242..312)
                paint.color = p.rule; canvas.drawRect(10f, 242f, 162f, 243f, paint)
                // Tactile OP-1 mini chiclet key dots along bottom-right above battery
                for (k in 0 until 5) {
                    val bx = 92f + k * 14f
                    paint.color = if (k == 4) p.accentPrimary else p.panelAlt
                    canvas.drawRoundRect(RectF(bx, 254f, bx + 10f, 274f), 3f, 3f, paint)
                    paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                    canvas.drawRoundRect(RectF(bx, 254f, bx + 10f, 274f), 3f, 3f, paint)
                    paint.style = Paint.Style.FILL
                }
                if (hideSteps) {
                    RetroLcdGenerator.drawMediumText(bmp, cleanTitle, 14, 258, p.ink)
                    RetroLcdGenerator.drawSmallText(bmp, cleanSub.take(12), 14, 278, p.accentSecondary)
                }
                return true
            }

            ThemeStyle.BOARDING_PASS -> {
                // Vintage Airline Boarding Pass with perforated tear-stub & barcode footer!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 14f, 14f, paint)

                // Airline Header Stripe (y=4..42) — static text only (bannerText over bannerBg!)
                paint.color = p.bannerBg
                canvas.drawRoundRect(RectF(4f, 4f, 168f, 42f), 14f, 14f, paint)
                canvas.drawRect(4f, 24f, 168f, 42f, paint)
                paint.color = p.accentPrimary; canvas.drawRect(4f, 40f, 168f, 43f, paint)
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle.take(10), 12, 14, p.bannerText)
                RetroLcdGenerator.drawSmallText(bmp, "GATE 09", 122, 16, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub.take(18), 12, 30, p.bannerText)

                // Main upper boarding stub (y=48..194) using high-contrast panelBase / panelAlt
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(10f, 48f, 162f, 76f), 6f, 6f, paint)
                paint.color = p.rule
                canvas.drawLine(14f, 167f, 158f, 167f, paint)
                RetroLcdGenerator.drawSmallText(bmp, "BOARDING", 18, 187, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "SEAT 9A", 120, 187, p.accentPrimary)

                // Iconic Perforated Tear Line at y=204 with semicircular side notches!
                paint.color = p.bgOuter
                canvas.drawCircle(4f, 204f, 8f, paint)
                canvas.drawCircle(168f, 204f, 8f, paint)
                paint.color = p.rule
                for (dx in 16..152 step 8) canvas.drawRect(dx.toFloat(), 203f, (dx + 4).toFloat(), 205f, paint)

                // Lower Tear-Off Stub (y=212..310) + decorative boarding barcode
                if (!hideSteps) {
                    paint.color = p.rule; canvas.drawLine(92f, 218f, 92f, 266f, paint)
                } else {
                    RetroLcdGenerator.drawMediumText(bmp, "GRU -> TYO", 28, 232, p.ink)
                    RetroLcdGenerator.drawSmallText(bmp, "PRIORITY · 1HZ ECO", 32, 252, p.accentSecondary)
                }
                // Crisp airline barcode at y=284..306
                paint.color = p.ink
                var bx = 18
                val widths = intArrayOf(3, 1, 2, 1, 4, 2, 1, 3, 1, 2, 3, 1, 2, 1, 4, 1, 2, 3, 1, 2, 1, 3, 2, 1, 2, 3)
                for (i in widths.indices) {
                    val w = widths[i]
                    if (bx + w > 154) break
                    if (i % 2 == 0) canvas.drawRect(bx.toFloat(), 284f, (bx + w).toFloat(), 306f, paint)
                    bx += w + 2
                }
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 14f, 14f, paint)
                return true
            }

            ThemeStyle.JDM_CLUSTER -> {
                // 1980s Japanese Digital Dash Cluster (Honda S2000 / Toyota AE86 / DeLorean)!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)

                // Upper Sweeping Digital Tachometer Hood (y=6..132)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 132f), 14f, 14f, paint)
                // Redline highlight zone under top-right RPM steps (blocks 11..14)
                paint.color = (p.accentPrimary and 0x00FFFFFF) or 0x33000000
                canvas.drawRect(112f, 40f, 160f, 76f, paint)
                // Diagonal stepped RPM curve guide + scale labels (1..9 x1000)
                paint.color = p.rule
                canvas.drawLine(14f, 122f, 158f, 64f, paint)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 14, p.ink)
                RetroLcdGenerator.drawSmallText(bmp, "RPM x1000", 14, 26, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "1", 16, 121, p.rule)
                RetroLcdGenerator.drawSmallText(bmp, "4", 60, 102, p.rule)
                RetroLcdGenerator.drawSmallText(bmp, "7", 106, 84, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "9", 148, 66, p.accentPrimary)
                RetroLcdGenerator.drawSmallText(bmp, "VTEC", 132, 114, p.accentPrimary)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 132f), 14f, 14f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL

                // Center Digital Speedometer/Clock Readout (y=138..224)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 138f, 166f, 224f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 138f, 166f, 224f), 10f, 10f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL

                // Lower Trip Odometer & Warning Strip (y=230..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 230f, 166f, 314f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 230f, 166f, 314f), 10f, 10f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.rule
                if (!hideSteps) canvas.drawLine(92f, 236f, 92f, 282f, paint)
                canvas.drawLine(14f, 287f, 158f, 287f, paint)
                return true
            }

            ThemeStyle.DIVER_5ATM -> {
                // 5ATM Professional Diver Depth Gauge Instrument!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(3f, 3f, 169f, 317f), 18f, 18f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(3f, 3f, 169f, 317f), 18f, 18f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL

                // Left Vertical Depth Scale Rail (x=6..30, y=14..306: 0M to 50M!)
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(7f, 14f, 30f, 306f), 6f, 6f, paint)
                for (m in 0..50 step 2) {
                    val ty = 24f + m * 5.4f
                    val major = m % 10 == 0
                    paint.color = if (m >= 40) p.accentPrimary else if (major) p.ink else p.rule
                    canvas.drawRect(if (major) 19f else 23f, ty, 29f, ty + if (major) 2f else 1f, paint)
                    if (major) {
                        RetroLcdGenerator.drawSmallText(bmp, m.toString(), 9, (ty - 2).toInt(), paint.color)
                    }
                }
                // Luminous triangular depth pointer at 20m
                val ptr = Path().apply { moveTo(31f, 132f); lineTo(35f, 128f); lineTo(35f, 136f); close() }
                paint.color = p.accentPrimary; canvas.drawPath(ptr, paint)

                // Top header divider & O2 tank header above right vertical bar
                paint.color = p.rule
                canvas.drawLine(36f, 38f, 162f, 38f, paint)
                canvas.drawLine(36f, 228f, 162f, 228f, paint)
                RetroLcdGenerator.drawSmallText(bmp, "O2", 147, 64, p.accentPrimary)
                RetroLcdGenerator.drawSmallText(bmp, "5ATM · $cleanTitle".take(18), 36, 298, p.accentSecondary)
                if (!hideSteps) {
                    paint.color = p.rule; canvas.drawLine(104f, 240f, 104f, 286f, paint)
                }
                return true
            }

            ThemeStyle.CELESTIAL_MOON -> {
                // Full-Bleed 255-Color Night Sky Planisphere & Detailed Relief Moon (y=6..184)!
                val sky = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(0f, 6f, 0f, 184f, p.bgOuter, p.panelAlt, Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 184f), 16f, 16f, sky)

                // Golden astrolabe concentric celestial rings + meridian ticks
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = p.rule
                canvas.drawCircle(86f, 94f, 68f, paint)
                canvas.drawCircle(86f, 94f, 54f, paint)
                canvas.drawLine(18f, 94f, 154f, 94f, paint)
                canvas.drawLine(86f, 26f, 86f, 162f, paint)

                // Constellation lines & twinkling starfield
                val stars = listOf(22 to 28, 38 to 44, 28 to 64, 144 to 34, 132 to 54, 148 to 72, 24 to 146, 46 to 158, 140 to 148)
                paint.color = p.rule
                canvas.drawLine(22f, 28f, 38f, 44f, paint); canvas.drawLine(38f, 44f, 28f, 64f, paint)
                canvas.drawLine(144f, 34f, 132f, 54f, paint); canvas.drawLine(132f, 54f, 148f, 72f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.inkCore
                for ((sx, sy) in stars) canvas.drawCircle(sx.toFloat(), sy.toFloat(), 1.6f, paint)

                // Luminous 255-color radial moon aura + sculpted full moon sphere centered at (86, 94), r=38
                val halo = Paint().apply {
                    isAntiAlias = true
                    shader = RadialGradient(86f, 94f, 58f, (p.accentPrimary and 0x00FFFFFF) or 0x55000000, 0x00000000, Shader.TileMode.CLAMP)
                }
                canvas.drawCircle(86f, 94f, 58f, halo)
                val moonSphere = Paint().apply {
                    isAntiAlias = true
                    shader = RadialGradient(74f, 80f, 50f, p.inkCore, p.accentSecondary, Shader.TileMode.CLAMP)
                }
                canvas.drawCircle(86f, 94f, 38f, moonSphere)
                // Subtle lunar maria craters
                paint.color = (p.bgOuter and 0x00FFFFFF) or 0x33000000
                canvas.drawCircle(74f, 84f, 10f, paint)
                canvas.drawCircle(98f, 78f, 7f, paint)
                canvas.drawCircle(96f, 108f, 12f, paint)
                canvas.drawCircle(72f, 108f, 6f, paint)

                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 184f), 16f, 16f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                val tw = RetroLcdGenerator.measureSmallText(cleanTitle)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, (172 - tw) / 2, 16, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "LUNA · 1HZ", 14, 170, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "23.4°", 136, 170, p.ink)

                // Lower Observatory Clock Dock (y=192..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 192f, 166f, 314f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 192f, 166f, 314f), 14f, 14f, paint)
                return true
            }

            ThemeStyle.BRASIL_MODERN -> {
                // Brazilian Modernist Hero Art (y=6..188): Copacabana Sunset+Waves OR Athos Bulcão Tile Mosaic!
                canvas.save()
                val clipPath = Path().apply { addRoundRect(RectF(6f, 6f, 166f, 188f), 14f, 14f, Path.Direction.CW) }
                canvas.clipPath(clipPath)

                if (p.id == "br_copa") {
                    // Copacabana Golden Sunset over Sugarloaf Mountain + Iconic Calçadão Wave Mosaic!
                    val sky = Paint().apply {
                        isAntiAlias = true
                        shader = LinearGradient(
                            0f, 6f, 0f, 138f,
                            intArrayOf(p.accentSecondary, p.accentPrimary, p.panelAlt),
                            floatArrayOf(0f, 0.55f, 1f),
                            Shader.TileMode.CLAMP,
                        )
                    }
                    canvas.drawRect(6f, 6f, 166f, 138f, sky)
                    // Golden Rio sun
                    paint.style = Paint.Style.FILL; paint.color = 0xFFFFF3B0.toInt()
                    canvas.drawCircle(122f, 52f, 18f, paint)
                    // Iconic Morro da Urca + Pão de Açúcar silhouette
                    val sugarloaf = Path().apply {
                        moveTo(6f, 138f); lineTo(24f, 102f); quadTo(42f, 84f, 60f, 104f)
                        lineTo(76f, 114f); quadTo(96f, 54f, 114f, 92f); lineTo(138f, 138f); close()
                    }
                    paint.color = p.bannerBg; canvas.drawPath(sugarloaf, paint)
                    // Iconic Copacabana black & white wave promenade strip (y=138..188)
                    paint.color = 0xFFF8F5EC.toInt(); canvas.drawRect(6f, 138f, 166f, 188f, paint)
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 7f; paint.color = 0xFF14171A.toInt()
                    for (wy in floatArrayOf(150f, 166f, 182f)) {
                        val wave = Path()
                        for (x in 6..166 step 4) {
                            val y = wy + (Math.sin((x - 6) * Math.PI / 20.0) * 4.5).toFloat()
                            if (x == 6) wave.moveTo(x.toFloat(), y) else wave.lineTo(x.toFloat(), y)
                        }
                        canvas.drawPath(wave, paint)
                    }
                    paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                } else {
                    // Authentic Athos Bulcão / Brasília Modernist Geometric Azulejo Tile Mural (4x4 tiles!)
                    paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                    canvas.drawRect(6f, 6f, 166f, 188f, paint)
                    val tileW = 40f; val tileH = 45.5f
                    val pattern = intArrayOf(0, 1, 2, 0, 2, 3, 0, 1, 1, 0, 3, 2, 3, 2, 1, 0)
                    for (row in 0 until 4) {
                        for (col in 0 until 4) {
                            val x0 = 6f + col * tileW
                            val y0 = 6f + row * tileH
                            val kind = pattern[row * 4 + col]
                            val colFill = when ((row + col) % 3) {
                                0 -> p.accentPrimary
                                1 -> p.accentSecondary
                                else -> p.bannerBg
                            }
                            paint.style = Paint.Style.FILL; paint.color = colFill
                            when (kind) {
                                0 -> {
                                    val tri = Path().apply { moveTo(x0, y0); lineTo(x0 + tileW, y0); lineTo(x0, y0 + tileH); close() }
                                    canvas.drawPath(tri, paint)
                                }
                                1 -> {
                                    val tri = Path().apply { moveTo(x0 + tileW, y0); lineTo(x0 + tileW, y0 + tileH); lineTo(x0, y0 + tileH); close() }
                                    canvas.drawPath(tri, paint)
                                }
                                2 -> {
                                    canvas.drawArc(RectF(x0 - tileW, y0 - tileH, x0 + tileW, y0 + tileH), 0f, 90f, true, paint)
                                }
                                else -> {
                                    canvas.drawCircle(x0 + tileW / 2f, y0 + tileH / 2f, 13f, paint)
                                }
                            }
                            paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = p.panelBase
                            canvas.drawRect(x0, y0, x0 + tileW, y0 + tileH, paint)
                        }
                    }
                    paint.style = Paint.Style.FILL
                }
                canvas.restore()

                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 188f), 14f, 14f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL

                // Lower Clean Architectural Clock Dock (y=194..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 194f, 166f, 314f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 194f, 166f, 314f), 12f, 12f, paint)
                return true
            }

            else -> return false
        }
    }
}
