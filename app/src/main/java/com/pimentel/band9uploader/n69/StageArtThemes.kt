package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.pimentel.band9uploader.n69.WatchfaceThemes.ColorPalette
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeLayoutSpec
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle

/**
 * Block 3 — Bespoke Full-Hero Art & Stage Compositions for all 9 Stage/Art Themes.
 * Breaks completely out of the old sandwich layout: every artwork/character now commands
 * the top 55–66% of the Band 9 Active display with a dedicated lower clock dock and
 * 255-color smooth gradients.
 */
object StageArtThemes {

    fun specFor(theme: ThemeStyle): ThemeLayoutSpec? = rawSpecFor(theme)?.copy(hasStepsArea = false)

    private fun rawSpecFor(theme: ThemeStyle): ThemeLayoutSpec? = when (theme) {
        ThemeStyle.POCKET_BOT -> ThemeLayoutSpec(
            label = "Console BMO",
            timeW = 28, timeH = 58,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(198, 198, 198, 198),
            showColon = true, colonX = 84, colonY0 = 212, colonY1 = 233, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(286, 286, 286, 286),
            battX = intArrayOf(89, 99, 109), battY = 286,
            battIconX = 134, battIconY = 286,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 286,
            barX = 19, barY = 266, barW = 7, barH = 6, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 302, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.VIRTUAL_PET -> ThemeLayoutSpec(
            label = "Ovo Tamagotchi",
            timeW = 28, timeH = 58,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(198, 198, 198, 198),
            showColon = true, colonX = 84, colonY0 = 212, colonY1 = 233, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(282, 282, 282, 282),
            battX = intArrayOf(89, 99, 109), battY = 282,
            battIconX = 132, battIconY = 282,
            hideBattNum = true,
            wdaySpriteX = 14, wdaySpriteY = 282,
            barX = 19, barY = 264, barW = 7, barH = 6, barDx = 9, barDy = 0, barCount = 15,
            warnX = 132, warnY = 298, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.SYNTHWAVE_80S -> ThemeLayoutSpec(
            label = "Horizonte Outrun",
            timeW = 28, timeH = 60,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(212, 212, 212, 212),
            showColon = true, colonX = 84, colonY0 = 227, colonY1 = 248, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(294, 294, 294, 294),
            battX = intArrayOf(89, 99, 109), battY = 294,
            battIconX = 134, battIconY = 294,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 294,
            barX = 19, barY = 280, barW = 7, barH = 5, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 310, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.UKIYOE_ZEN -> ThemeLayoutSpec(
            label = "Gravura Ukiyo-e",
            timeW = 28, timeH = 60,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(218, 218, 218, 218),
            showColon = true, colonX = 84, colonY0 = 233, colonY1 = 254, colonW = 5, colonH = 6,
            forceStaticColon = true,
            dateX = intArrayOf(60, 70, 86, 96),
            dateYArr = intArrayOf(296, 296, 296, 296),
            battX = intArrayOf(89, 99, 109), battY = 296,
            battIconX = 134, battIconY = 296,
            hideBattNum = true,
            wdaySpriteX = 14, wdaySpriteY = 296,
            barX = 19, barY = 285, barW = 7, barH = 4, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 312, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.PIXEL_AQUARIUM -> ThemeLayoutSpec(
            label = "Aquário Hero",
            timeW = 28, timeH = 58,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(212, 212, 212, 212),
            showColon = true, colonX = 84, colonY0 = 226, colonY1 = 247, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(292, 292, 292, 292),
            battX = intArrayOf(89, 99, 109), battY = 292,
            battIconX = 134, battIconY = 292,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 292,
            barX = 19, barY = 278, barW = 7, barH = 5, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 308, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.HIFI_EQ -> ThemeLayoutSpec(
            label = "Rack Estéreo Hi-Fi",
            timeW = 30, timeH = 64,
            timeX = intArrayOf(14, 46, 96, 128),
            timeY = intArrayOf(192, 192, 192, 192),
            showColon = true, colonX = 84, colonY0 = 208, colonY1 = 232, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(286, 286, 286, 286),
            battX = intArrayOf(89, 99, 109), battY = 286,
            battIconX = 134, battIconY = 286,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 286,
            barX = 19, barY = 266, barW = 7, barH = 7, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 302, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.SONAR_RADAR -> ThemeLayoutSpec(
            label = "Radar Submarino",
            timeW = 30, timeH = 64,
            timeX = intArrayOf(14, 46, 96, 128),
            timeY = intArrayOf(188, 188, 188, 188),
            showColon = true, colonX = 84, colonY0 = 204, colonY1 = 228, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(286, 286, 286, 286),
            battX = intArrayOf(89, 99, 109), battY = 286,
            battIconX = 134, battIconY = 286,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 286,
            barX = 19, barY = 262, barW = 7, barH = 7, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 302, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.OSCILLOSCOPE -> ThemeLayoutSpec(
            label = "Osciloscópio CRT",
            timeW = 30, timeH = 64,
            timeX = intArrayOf(14, 46, 96, 128),
            timeY = intArrayOf(196, 196, 196, 196),
            showColon = true, colonX = 84, colonY0 = 212, colonY1 = 236, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(288, 288, 288, 288),
            battX = intArrayOf(89, 99, 109), battY = 288,
            battIconX = 134, battIconY = 288,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 288,
            barX = 19, barY = 268, barW = 7, barH = 7, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 304, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.ORBITAL_HUD -> ThemeLayoutSpec(
            label = "Escotilha Orbital",
            timeW = 30, timeH = 64,
            timeX = intArrayOf(14, 46, 96, 128),
            timeY = intArrayOf(192, 192, 192, 192),
            showColon = true, colonX = 84, colonY0 = 208, colonY1 = 232, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(286, 286, 286, 286),
            battX = intArrayOf(89, 99, 109), battY = 286,
            battIconX = 134, battIconY = 286,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 286,
            barX = 19, barY = 266, barW = 7, barH = 7, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 302, warnW = 24, warnH = 3,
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
    ): Boolean {
        val paint = Paint().apply { isAntiAlias = false }
        val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { theme.defaultTitle }
        val cleanSub = cfg.subtitle.trim().uppercase().take(18).ifBlank { theme.defaultSubtitle }

        when (theme) {
            ThemeStyle.POCKET_BOT -> {
                // True BMO Handheld Console: Giant Expressive Robot Face at TOP (y=12..148) + Console Controls + Clock Below!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(3f, 3f, 169f, 317f), 22f, 22f, paint)
                paint.strokeWidth = 1f

                // Giant Face Screen (x=10..162, y=14..148)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(10f, 14f, 162f, 148f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 14f, 162f, 148f), 14f, 14f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL

                // Big expressive eyes centered at (52, 68) & (120, 68) — aligned to blink masks (42,58,20,18) & (110,58,20,18)!
                paint.color = p.ink
                canvas.drawCircle(52f, 68f, 9f, paint)
                canvas.drawCircle(120f, 68f, 9f, paint)
                paint.color = p.panelBase
                canvas.drawRect(48f, 63f, 52f, 67f, paint)
                canvas.drawRect(116f, 63f, 120f, 67f, paint)
                // Rosy blush cheeks
                paint.color = p.accentPrimary
                canvas.drawRoundRect(RectF(24f, 84f, 40f, 92f), 4f, 4f, paint)
                canvas.drawRoundRect(RectF(132f, 84f, 148f, 92f), 4f, 4f, paint)
                // Happy smile (aligned to smile gleam anim rect at 76, 98, 20, 4)
                paint.color = p.ink
                canvas.drawRect(66f, 96f, 106f, 101f, paint)
                canvas.drawRect(60f, 88f, 66f, 96f, paint)
                canvas.drawRect(106f, 88f, 112f, 96f, paint)
                // Cute speaker dots along top-left & top-right of face bezel
                paint.color = p.rule
                for (dx in intArrayOf(22, 28, 34)) canvas.drawCircle(dx.toFloat(), 24f, 1.5f, paint)

                // Handheld Console D-Pad & A/B Buttons Strip (y=154..184)
                paint.color = p.bannerBg
                canvas.drawRoundRect(RectF(10f, 154f, 162f, 184f), 8f, 8f, paint)
                paint.color = p.accentSecondary
                canvas.drawRect(25f, 159f, 32f, 179f, paint)
                canvas.drawRect(19f, 166f, 38f, 172f, paint)
                paint.color = p.accentPrimary; canvas.drawCircle(148f, 164f, 5.5f, paint)
                paint.color = p.accentSecondary; canvas.drawCircle(133f, 174f, 4.5f, paint)
                val tw = RetroLcdGenerator.measureMediumText(cleanTitle)
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle, (172 - tw) / 2, 165, p.bannerText)

                // Lower Clock & Status LCD Dock (y=192..310)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(10f, 192f, 162f, 310f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 192f, 162f, 310f), 12f, 12f, paint)
                return true
            }

            ThemeStyle.VIRTUAL_PET -> {
                // Authentic 90s Tamagotchi Egg Shell with Top Habitat Window, 3 Physical Buttons & Lower Clock!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // Sculpted pastel/LCD egg body
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(5f, 6f, 167f, 314f), 44f, 44f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(5f, 6f, 167f, 314f), 44f, 44f, paint)
                paint.strokeWidth = 1f

                // Top Pixel-LCD Habitat Screen (x=14..158, y=24..162)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(14f, 24f, 158f, 162f), 16f, 16f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(14f, 24f, 158f, 162f), 16f, 16f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 24, 32, p.rule)
                // Grass habitat floor along y=144..152
                paint.color = p.rule
                for (gx in 22..148 step 8) {
                    canvas.drawRect(gx.toFloat(), 146f, (gx + 4).toFloat(), 148f, paint)
                    canvas.drawRect((gx + 2).toFloat(), 144f, (gx + 4).toFloat(), 146f, paint)
                }
                // Giant 11x10 pixel kitten buddy scaled 6px (66x60px!) at (53, 76)
                val bigPet = listOf(
                    "01100000110", "01110001110", "01111111110", "11101110111", "11111111111",
                    "01110101110", "00111111100", "01111111110", "01101110110", "01100000110",
                )
                paint.color = p.ink
                for (r in bigPet.indices) {
                    for (col in bigPet[r].indices) {
                        if (bigPet[r][col] == '1') {
                            val px = 53f + col * 6f
                            val py = 76f + r * 6f
                            canvas.drawRect(px, py, px + 5.4f, py + 5.4f, paint)
                        }
                    }
                }
                // Faint ghost heart outline at (126, 54) for pulsing ARM animation
                paint.color = p.ghost; canvas.drawRect(126f, 54f, 138f, 64f, paint)

                // 3 Iconic Round Tamagotchi Physical Buttons (A, B, C) at y=177
                for (bx in floatArrayOf(50f, 86f, 122f)) {
                    paint.color = p.accentPrimary; canvas.drawCircle(bx, 177f, 7f, paint)
                    paint.style = Paint.Style.STROKE; paint.color = p.panelBorder; canvas.drawCircle(bx, 177f, 7f, paint)
                    paint.style = Paint.Style.FILL
                }
                // Lower Egg LCD Clock Deck (y=192..304)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(12f, 192f, 160f, 304f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(12f, 192f, 160f, 304f), 14f, 14f, paint)
                return true
            }

            ThemeStyle.SYNTHWAVE_80S -> {
                // Full-Bleed 255-Color 1984 Outrun Sunset Vista occupying TOP 64% (y=0..204)!
                val skyGrad = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(
                        0f, 0f, 0f, 128f,
                        intArrayOf(p.bgOuter, p.panelAlt, p.accentPrimary),
                        floatArrayOf(0f, 0.56f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, 172f, 128f, skyGrad)
                paint.style = Paint.Style.FILL; paint.color = p.inkCore
                for ((sx, sy) in listOf(14 to 14, 42 to 24, 128 to 18, 154 to 30, 26 to 56, 148 to 64, 72 to 12, 108 to 38)) {
                    canvas.drawRect(sx.toFloat(), sy.toFloat(), (sx + 2).toFloat(), (sy + 2).toFloat(), paint)
                }
                // Giant sliced 255-color Outrun Sun (r=38px centered at 86, 86!)
                canvas.save()
                canvas.clipRect(0f, 0f, 172f, 126f)
                val sunGrad = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(86f, 48f, 86f, 126f, p.accentSecondary, p.accentPrimary, Shader.TileMode.CLAMP)
                }
                canvas.drawCircle(86f, 86f, 38f, sunGrad)
                paint.color = p.bgOuter
                canvas.drawRect(44f, 88f, 128f, 91f, paint)
                canvas.drawRect(44f, 97f, 128f, 101f, paint)
                canvas.drawRect(44f, 107f, 128f, 112f, paint)
                canvas.drawRect(44f, 118f, 128f, 123f, paint)
                canvas.restore()
                // Jagged Twin Outrun Mountain Range (horizon y=126)
                val mtn = Path().apply {
                    moveTo(0f, 126f); lineTo(28f, 88f); lineTo(54f, 118f); lineTo(76f, 98f)
                    lineTo(96f, 124f); lineTo(122f, 94f); lineTo(146f, 82f); lineTo(172f, 126f); close()
                }
                paint.color = p.panelBase; canvas.drawPath(mtn, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.accentPrimary
                canvas.drawPath(mtn, paint); paint.strokeWidth = 1f
                // 3D Perspective Neon Laser Grid (y=126..204)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(0f, 126f, 172f, 320f, paint)
                paint.color = p.accentPrimary; canvas.drawRect(0f, 125f, 172f, 128f, paint)
                paint.color = p.ink
                for (gy in intArrayOf(134, 144, 156, 170, 186, 204)) canvas.drawLine(0f, gy.toFloat(), 172f, gy.toFloat(), paint)
                for (bx in intArrayOf(-16, 14, 42, 66, 86, 106, 130, 158, 188)) {
                    val topX = 86f + (bx - 86f) * 0.22f
                    canvas.drawLine(topX, 126f, bx.toFloat(), 204f, paint)
                }
                val tw = RetroLcdGenerator.measureSmallText(cleanTitle, 2)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, (172 - tw) / 2, 16, p.bannerText, 2)
                return true
            }

            ThemeStyle.UKIYOE_ZEN -> {
                // Full-Bleed Vertical Japanese Woodblock Print across TOP 66% (y=0..210) — 1 Hz Eco!
                val washiSky = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(0f, 0f, 0f, 180f, p.panelAlt, p.panelBase, Shader.TileMode.CLAMP)
                }
                canvas.drawRect(0f, 0f, 172f, 320f, washiSky)
                // Warm radial sun halo + crimson rising sun disk at (120, 62), r=24px
                val sunHalo = Paint().apply {
                    isAntiAlias = true
                    shader = RadialGradient(120f, 62f, 44f, (p.accentPrimary and 0x00FFFFFF) or 0x55000000, 0x00000000, Shader.TileMode.CLAMP)
                }
                canvas.drawCircle(120f, 62f, 44f, sunHalo)
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawCircle(120f, 62f, 24f, paint)
                // Traditional vertical red hanko artist seal stamp at top-left (x=14..26, y=18..46)
                canvas.drawRect(14f, 18f, 26f, 46f, paint)
                paint.color = p.panelBase
                canvas.drawRect(17f, 22f, 23f, 25f, paint)
                canvas.drawRect(19f, 28f, 21f, 42f, paint)
                // Majestic Mount Fuji silhouette (y=68..164) + crisp snow cap
                val fuji = Path().apply {
                    moveTo(-4f, 164f); lineTo(50f, 94f); lineTo(64f, 70f); lineTo(80f, 70f)
                    lineTo(94f, 94f); lineTo(156f, 164f); close()
                }
                paint.color = p.accentSecondary; canvas.drawPath(fuji, paint)
                val snow = Path().apply {
                    moveTo(64f, 70f); lineTo(80f, 70f); lineTo(92f, 92f)
                    lineTo(82f, 86f); lineTo(72f, 95f); lineTo(62f, 86f); lineTo(52f, 92f); close()
                }
                paint.color = p.panelBase; canvas.drawPath(snow, paint)
                // 3 layered Hokusai geometric scalloped sea waves (y=154..210)
                canvas.save()
                canvas.clipRect(0f, 150f, 172f, 210f)
                paint.color = p.panelAlt; canvas.drawRect(0f, 162f, 172f, 210f, paint)
                for (row in 0..2) {
                    val wy = 166f + row * 16f
                    val xShift = if (row % 2 == 0) 0f else 14f
                    for (wx in -8..184 step 28) {
                        paint.style = Paint.Style.FILL; paint.color = p.accentSecondary
                        canvas.drawCircle(wx + xShift, wy, 13f, paint)
                        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBase
                        canvas.drawCircle(wx + xShift, wy, 13f, paint)
                        canvas.drawCircle(wx + xShift, wy, 8f, paint)
                    }
                }
                canvas.restore()
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                paint.color = p.panelBase; canvas.drawRect(0f, 210f, 172f, 320f, paint)
                paint.color = p.panelBorder; canvas.drawRect(0f, 209f, 172f, 211f, paint)
                return true
            }

            ThemeStyle.PIXEL_AQUARIUM -> {
                // Full-Bleed Panoramic 255-Color Deep-Ocean Aquarium across TOP 62% (y=6..202)!
                val ocean = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(0f, 6f, 0f, 198f, p.panelAlt, p.bgOuter, Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 202f), 14f, 14f, ocean)
                // Surface caustic ripples (y=16..20)
                paint.style = Paint.Style.FILL; paint.color = p.inkCore
                for (wx in 16..148 step 16) canvas.drawRect(wx.toFloat(), 16f, (wx + 10).toFloat(), 18f, paint)
                // Sandy ocean reef floor (y=174..202)
                paint.color = p.rule; canvas.drawRect(8f, 174f, 164f, 200f, paint)
                // Tall swaying pixel kelp stalks along left & right walls
                paint.color = p.accentSecondary
                for ((sx, topY) in listOf(18 to 88, 30 to 118, 136 to 108, 148 to 80)) {
                    for (sy in topY..170 step 8) {
                        val sway = if ((sy / 8) % 2 == 0) 0 else 4
                        canvas.drawRect((sx + sway).toFloat(), sy.toFloat(), (sx + sway + 5).toFloat(), (sy + 7).toFloat(), paint)
                    }
                }
                // Big 12x7 pixel tropical clownfish scaled 6px (72x42px!) centered at (50, 92)
                val fish = listOf(
                    "000011110000", "100111211000", "111112211110", "111112211011",
                    "111112211110", "100111211000", "000011110000",
                )
                for (r in fish.indices) {
                    for (col in fish[r].indices) {
                        val ch = fish[r][col]; if (ch == '0') continue
                        paint.color = if (ch == '1') p.accentPrimary else p.inkCore
                        val fx = 50f + col * 6f; val fy = 92f + r * 6f
                        canvas.drawRect(fx, fy, fx + 5.5f, fy + 5.5f, paint)
                    }
                }
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 202f), 14f, 14f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 16, 26, p.ink)
                // Sunken glass clock dock below (y=208..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 208f, 166f, 314f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 208f, 166f, 314f), 12f, 12f, paint)
                return true
            }

            ThemeStyle.HIFI_EQ -> {
                // Tall Stereo Hi-Fi Graphic Equalizer Rack (y=8..178) with 5 tall 12-segment VU columns!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRoundRect(RectF(6f, 8f, 166f, 178f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 8f, 166f, 178f), 10f, 10f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 16, p.bannerText)
                RetroLcdGenerator.drawSmallText(bmp, "PEAK dB", 122, 16, p.accentPrimary)
                // 5 tall 12-segment columns aligned to customAnimRects at x=18, 46, 74, 102, 130!
                val colXs = intArrayOf(18, 46, 74, 102, 130)
                val baseLit = intArrayOf(6, 5, 8, 6, 4)
                val bands = arrayOf("60", "250", "1K", "4K", "16K")
                for (i in colXs.indices) {
                    val cx = colXs[i]
                    for (seg in 0 until 12) {
                        val sy = 152 - seg * 10
                        paint.color = when {
                            seg < baseLit[i] && seg >= 9 -> p.accentPrimary
                            seg < baseLit[i] && seg >= 6 -> p.accentSecondary
                            seg < baseLit[i] -> p.ink
                            else -> p.ghost
                        }
                        canvas.drawRect(cx.toFloat(), sy.toFloat(), (cx + 22).toFloat(), (sy + 7).toFloat(), paint)
                    }
                    RetroLcdGenerator.drawSmallText(bmp, bands[i], cx + 4, 166, p.rule)
                }
                // Lower Receiver Digital Display (y=184..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 184f, 166f, 314f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 184f, 166f, 314f), 10f, 10f, paint)
                return true
            }

            ThemeStyle.SONAR_RADAR -> {
                // Giant 66px-Radius Full-Width Submarine Radar Scope (y=8..172) + Tactical Deck Below!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 8f, 166f, 172f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 8f, 166f, 172f), 12f, 12f, paint)
                paint.strokeWidth = 1f
                // Giant radar dish centered at (86, 90), radius 66px!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawCircle(86f, 90f, 66f, paint)
                paint.color = p.panelAlt
                canvas.drawArc(RectF(20f, 24f, 152f, 156f), 285f, 55f, true, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.rule
                for (rad in floatArrayOf(22f, 44f, 66f)) canvas.drawCircle(86f, 90f, rad, paint)
                canvas.drawLine(20f, 90f, 152f, 90f, paint)
                canvas.drawLine(86f, 24f, 86f, 156f, paint)
                // Bright sweep beam at 340°
                paint.strokeWidth = 2f; paint.color = p.ink
                canvas.drawLine(86f, 90f, 148f, 68f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 15, p.ink)
                RetroLcdGenerator.drawSmallText(bmp, "12NM", 136, 15, p.accentPrimary)
                RetroLcdGenerator.drawSmallText(bmp, "ACT", 14, 158, p.accentSecondary)
                // Lower tactical clock & step readout (y=178..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 178f, 166f, 314f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 178f, 166f, 314f), 12f, 12f, paint)
                return true
            }

            ThemeStyle.OSCILLOSCOPE -> {
                // Big Tektronix CRT Oscilloscope Screen (y=8..164) + Rotary Control Strip + Digital Readout Below!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRoundRect(RectF(6f, 8f, 166f, 164f), 10f, 10f, paint)
                // Full 8x6 measurement graticule
                paint.color = p.ghost
                for (gx in 22..150 step 18) canvas.drawLine(gx.toFloat(), 12f, gx.toFloat(), 160f, paint)
                for (gy in 24..148 step 20) canvas.drawLine(10f, gy.toFloat(), 162f, gy.toFloat(), paint)
                paint.color = p.rule
                canvas.drawLine(10f, 86f, 162f, 86f, paint)
                canvas.drawLine(86f, 12f, 86f, 160f, paint)
                // Tall glowing phosphor sine wave (amp = 38px across x=12..160!)
                val wave = Path()
                for (x in 12..160 step 2) {
                    val rad = (x - 12) * (2.0 * Math.PI / 74.0)
                    val wy = 86f - (Math.sin(rad) * 38.0).toFloat()
                    if (x == 12) wave.moveTo(x.toFloat(), wy) else wave.lineTo(x.toFloat(), wy)
                }
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 3.5f; paint.color = p.ink
                canvas.drawPath(wave, paint)
                paint.strokeWidth = 1.4f; paint.color = p.inkCore
                canvas.drawPath(wave, paint)
                paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 8f, 166f, 164f), 10f, 10f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 15, p.bannerText)
                RetroLcdGenerator.drawSmallText(bmp, "CH1 5V", 14, 152, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "TRIG", 132, 15, p.accentPrimary)
                // Physical front-panel rotary knobs bar (y=170..184)
                for (kx in floatArrayOf(28f, 66f, 106f, 144f)) {
                    paint.color = p.panelAlt; canvas.drawCircle(kx, 177f, 6f, paint)
                    paint.style = Paint.Style.STROKE; paint.color = p.panelBorder; canvas.drawCircle(kx, 177f, 6f, paint)
                    paint.style = Paint.Style.FILL; paint.color = p.accentSecondary
                    canvas.drawLine(kx, 177f, kx + 3f, 173f, paint)
                }
                // Lower Frequency/Time Counter Deck (y=188..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 188f, 166f, 314f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 188f, 166f, 314f), 10f, 10f, paint)
                return true
            }

            ThemeStyle.ORBITAL_HUD -> {
                // Deep-Space Orbital Porthole Viewport (y=6..178) with 255-Color Atmospheric Limb Glow!
                val spaceGrad = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(0f, 6f, 0f, 178f, p.bgOuter, p.panelAlt, Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 178f), 14f, 14f, spaceGrad)
                paint.style = Paint.Style.FILL; paint.color = p.inkCore
                for ((sx, sy) in listOf(18 to 20, 48 to 14, 108 to 18, 148 to 26, 26 to 62, 144 to 70, 82 to 28, 134 to 48)) {
                    canvas.drawRect(sx.toFloat(), sy.toFloat(), (sx + 2).toFloat(), (sy + 2).toFloat(), paint)
                }
                canvas.save()
                canvas.clipRect(8f, 8f, 164f, 176f)
                val atmo = Paint().apply {
                    isAntiAlias = true
                    shader = RadialGradient(86f, 232f, 128f, p.accentPrimary, 0x00000000, Shader.TileMode.CLAMP)
                }
                canvas.drawCircle(86f, 232f, 128f, atmo)
                paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                canvas.drawCircle(86f, 232f, 106f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.accentPrimary
                canvas.drawCircle(86f, 232f, 106f, paint)
                // Twin orbital rings sweeping across the planet horizon
                paint.strokeWidth = 1.2f; paint.color = p.rule
                canvas.drawOval(RectF(14f, 44f, 158f, 152f), paint)
                paint.color = p.ink
                canvas.drawOval(RectF(26f, 58f, 146f, 138f), paint)
                canvas.restore()
                paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 178f), 14f, 14f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 14, p.bannerText)
                RetroLcdGenerator.drawSmallText(bmp, "408KM", 14, 164, p.accentSecondary)
                RetroLcdGenerator.drawSmallText(bmp, "7.6KM/S", 122, 164, p.ink)
                // Lower Flight Telemetry Deck (y=184..314)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 184f, 166f, 314f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 184f, 166f, 314f), 12f, 12f, paint)
                return true
            }

            else -> return false
        }
    }
}
