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
 * Block 6 — Curated Atelier Collection (11 original bespoke compositions, closing 50 themes):
 * Corrida Pro (sport running HUD), Aurora Boreal (Arctic sky & stars), Botânica Zen (minimal flora),
 * Janela Lo-Fi (cozy night coffee window), Visor 35mm (analog rangefinder viewfinder),
 * Braun 1977 (Dieter Rams ET66), Vinil Hi-Fi (SL-1200 turntable), Planta Blueprint (CAD sheet),
 * Portátil 89 (DMG-01 handheld console), Tóquio Neon (rainy Shinjuku alley), and
 * Gazeta Editorial (classic broadsheet front page).
 */
object CuratedAtelierThemes {

    fun specFor(theme: ThemeStyle): ThemeLayoutSpec? = when (theme) {
        ThemeStyle.MARATONA_PRO -> ThemeLayoutSpec(
            label = "Pace Maratona",
            timeW = 48, timeH = 70,
            timeX = intArrayOf(12, 64, 12, 64),
            timeY = intArrayOf(48, 48, 136, 136),
            showColon = false,
            dateX = intArrayOf(60, 70, 86, 96),
            dateYArr = intArrayOf(16, 16, 16, 16),
            battX = intArrayOf(89, 99, 109), battY = 16,
            battIconX = 134, battIconY = 16,
            hideBattNum = true,
            stepsX = 14, stepsY = 238, stepsLblX = 18, stepsLblY = 268,
            kcalX = 108, kcalY = 238, kcalLblX = 114, kcalLblY = 268,
            wdaySpriteX = 12, wdaySpriteY = 16,
            barX = 134, barY = 196, barW = 22, barH = 7, barDx = 0, barDy = -12, barCount = 12,
            warnX = 134, warnY = 30, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.AURORA_BOREAL -> ThemeLayoutSpec(
            label = "Céu Aurora",
            timeW = 28, timeH = 60,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(204, 204, 204, 204),
            showColon = true, colonX = 84, colonY0 = 219, colonY1 = 240, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(290, 290, 290, 290),
            battX = intArrayOf(89, 99, 109), battY = 290,
            battIconX = 134, battIconY = 290,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 290,
            barX = 19, barY = 274, barW = 7, barH = 5, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 306, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
        )

        ThemeStyle.BOTANICA_ZEN -> ThemeLayoutSpec(
            label = "Folhagem Zen",
            timeW = 28, timeH = 60,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(202, 202, 202, 202),
            showColon = true, colonX = 84, colonY0 = 217, colonY1 = 238, colonW = 5, colonH = 6,
            forceStaticColon = true,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(288, 288, 288, 288),
            battX = intArrayOf(89, 99, 109), battY = 288,
            battIconX = 134, battIconY = 288,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 288,
            barX = 19, barY = 272, barW = 7, barH = 5, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 304, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
        )

        ThemeStyle.LOFI_WINDOW -> ThemeLayoutSpec(
            label = "Janela Café",
            timeW = 28, timeH = 58,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(202, 202, 202, 202),
            showColon = true, colonX = 84, colonY0 = 216, colonY1 = 237, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(288, 288, 288, 288),
            battX = intArrayOf(89, 99, 109), battY = 288,
            battIconX = 134, battIconY = 288,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 288,
            barX = 19, barY = 270, barW = 7, barH = 5, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 304, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
        )

        ThemeStyle.CAMERA_35MM -> ThemeLayoutSpec(
            label = "Visor 35mm",
            timeW = 32, timeH = 74,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(76, 76, 76, 76),
            showColon = true, colonX = 83, colonY0 = 94, colonY1 = 122, colonW = 5, colonH = 7,
            forceStaticColon = true,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(14, 14, 14, 14),
            battX = intArrayOf(89, 99, 109), battY = 14,
            battIconX = 136, battIconY = 14,
            hideBattNum = true,
            stepsX = 14, stepsY = 224, stepsLblX = 18, stepsLblY = 254,
            kcalX = 108, kcalY = 224, kcalLblX = 114, kcalLblY = 254,
            wdaySpriteX = 12, wdaySpriteY = 14,
            barX = 19, barY = 176, barW = 7, barH = 7, barDx = 9, barDy = 0, barCount = 15,
            warnX = 136, warnY = 30, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.BRAUN_INDUSTRIAL -> ThemeLayoutSpec(
            label = "Industrial ET66",
            timeW = 48, timeH = 80,
            timeX = intArrayOf(12, 62, 12, 62),
            timeY = intArrayOf(58, 58, 144, 144),
            showColon = false,
            dateX = intArrayOf(132, 144, 132, 144),
            dateYArr = intArrayOf(80, 80, 100, 100),
            battX = intArrayOf(89, 99, 109), battY = 294,
            battIconX = 134, battIconY = 294,
            compactPctFont = true,
            stepsX = 14, stepsY = 244, stepsLblX = 18, stepsLblY = 274,
            kcalX = 14, kcalY = 244, kcalLblX = 18, kcalLblY = 274,
            singleStepsColumn = true,
            wdaySpriteX = 124, wdaySpriteY = 58,
            barX = 136, barY = 216, barW = 16, barH = 7, barDx = 0, barDy = -10, barCount = 10,
            warnX = 134, warnY = 310, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.VINIL_TURNTABLE -> ThemeLayoutSpec(
            label = "Prato SL-1200",
            timeW = 30, timeH = 58,
            timeX = intArrayOf(14, 47, 95, 128),
            timeY = intArrayOf(202, 202, 202, 202),
            showColon = true, colonX = 83, colonY0 = 216, colonY1 = 237, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(290, 290, 290, 290),
            battX = intArrayOf(89, 99, 109), battY = 290,
            battIconX = 134, battIconY = 290,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 290,
            barX = 19, barY = 272, barW = 7, barH = 5, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 306, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
        )

        ThemeStyle.BLUEPRINT_CAD -> ThemeLayoutSpec(
            label = "Projeto CAD",
            timeW = 46, timeH = 74,
            timeX = intArrayOf(34, 88, 34, 88),
            timeY = intArrayOf(40, 40, 122, 122),
            showColon = false,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(12, 12, 12, 12),
            battX = intArrayOf(89, 99, 109), battY = 12,
            battIconX = 136, battIconY = 12,
            hideBattNum = true,
            stepsX = 14, stepsY = 242, stepsLblX = 18, stepsLblY = 272,
            kcalX = 108, kcalY = 242, kcalLblX = 114, kcalLblY = 272,
            wdaySpriteX = 12, wdaySpriteY = 12,
            barX = 19, barY = 212, barW = 7, barH = 6, barDx = 9, barDy = 0, barCount = 15,
            warnX = 136, warnY = 28, warnW = 24, warnH = 3,
            showBarCaption = false,
        )

        ThemeStyle.GAMEBOY_DMG -> ThemeLayoutSpec(
            label = "Console DMG-89",
            timeW = 26, timeH = 58,
            timeX = intArrayOf(28, 57, 99, 128),
            timeY = intArrayOf(66, 66, 66, 66),
            showColon = true, colonX = 88, colonY0 = 80, colonY1 = 100, colonW = 5, colonH = 6,
            dateX = intArrayOf(72, 82, 98, 108),
            dateYArr = intArrayOf(36, 36, 36, 36),
            battX = intArrayOf(89, 99, 109), battY = 36,
            battIconX = 134, battIconY = 36,
            hideBattNum = true,
            wdaySpriteX = 26, wdaySpriteY = 36,
            barX = 28, barY = 148, barW = 6, barH = 6, barDx = 8, barDy = 0, barCount = 15,
            warnX = 134, warnY = 52, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
        )

        ThemeStyle.NEON_TOKYO -> ThemeLayoutSpec(
            label = "Rua Shinjuku",
            timeW = 28, timeH = 60,
            timeX = intArrayOf(16, 48, 96, 128),
            timeY = intArrayOf(204, 204, 204, 204),
            showColon = true, colonX = 84, colonY0 = 219, colonY1 = 240, colonW = 5, colonH = 6,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(290, 290, 290, 290),
            battX = intArrayOf(89, 99, 109), battY = 290,
            battIconX = 134, battIconY = 290,
            hideBattNum = true,
            wdaySpriteX = 12, wdaySpriteY = 290,
            barX = 19, barY = 274, barW = 7, barH = 5, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 306, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
        )

        ThemeStyle.VINTAGE_GAZETTE -> ThemeLayoutSpec(
            label = "Capa Gazeta",
            timeW = 46, timeH = 74,
            timeX = intArrayOf(34, 88, 34, 88),
            timeY = intArrayOf(58, 58, 138, 138),
            showColon = false,
            dateX = intArrayOf(58, 68, 84, 94),
            dateYArr = intArrayOf(34, 34, 34, 34),
            battX = intArrayOf(89, 99, 109), battY = 34,
            battIconX = 134, battIconY = 34,
            hideBattNum = true,
            stepsX = 14, stepsY = 246, stepsLblX = 18, stepsLblY = 276,
            kcalX = 108, kcalY = 246, kcalLblX = 114, kcalLblY = 276,
            wdaySpriteX = 12, wdaySpriteY = 34,
            barX = 19, barY = 224, barW = 7, barH = 5, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 50, warnW = 24, warnH = 3,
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
        barMode: WatchfaceThemes.BarMode,
        hideSteps: Boolean,
    ): Boolean {
        val paint = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL }
        val cleanTitle = RetroLcdGenerator.sanitizeCaption(cfg.title).ifEmpty { theme.defaultTitle }
        val cleanSub = RetroLcdGenerator.sanitizeCaption(cfg.subtitle).ifEmpty { theme.defaultSubtitle }

        when (theme) {
            ThemeStyle.MARATONA_PRO -> {
                // High-contrast athletic running HUD (Garmin/Nike Run inspired)
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 314f), 14f, 14f, paint)
                // Top telemetry bar strip
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(8f, 8f, 164f, 38f), 10f, 10f, paint)
                paint.color = p.accentPrimary
                canvas.drawRect(8f, 37f, 164f, 40f, paint)
                // Left giant time zone accent stripe
                paint.color = p.accentPrimary
                canvas.drawRoundRect(RectF(7f, 50f, 10f, 116f), 2f, 2f, paint)
                paint.color = p.accentSecondary
                canvas.drawRoundRect(RectF(7f, 138f, 10f, 204f), 2f, 2f, paint)
                // Right vertical 60S pace rail frame
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(128f, 48f, 162f, 210f), 6f, 6f, paint)
                paint.style = Paint.Style.FILL
                val lbl = barMode.shortLabel.ifEmpty { "60S" }
                val lw = RetroLcdGenerator.measureSmallText(lbl)
                RetroLcdGenerator.drawSmallText(bmp, lbl, 128 + (34 - lw) / 2, 213, p.accentPrimary)
                // Crisp split label between hour/minute rows
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 124, p.rule)
                // Lower athletic metric cards for Steps & Kcal
                if (!hideSteps) {
                    paint.color = p.panelAlt
                    canvas.drawRoundRect(RectF(10f, 228f, 90f, 290f), 8f, 8f, paint)
                    canvas.drawRoundRect(RectF(96f, 228f, 162f, 290f), 8f, 8f, paint)
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = p.panelBorder
                    canvas.drawRoundRect(RectF(10f, 228f, 90f, 290f), 8f, 8f, paint)
                    canvas.drawRoundRect(RectF(96f, 228f, 162f, 290f), 8f, 8f, paint)
                    paint.style = Paint.Style.FILL
                }
                val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, (172 - sw) / 2, 299, p.accentPrimary)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 314f), 14f, 14f, paint)
                return true
            }

            ThemeStyle.AURORA_BOREAL -> {
                // Arctic night sky with glowing aurora ribbons & pine ridge silhouettes
                canvas.save()
                val clip = Path().apply { addRoundRect(RectF(6f, 6f, 166f, 188f), 14f, 14f, Path.Direction.CW) }
                canvas.clipPath(clip)
                val sky = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(
                        0f, 6f, 0f, 188f,
                        intArrayOf(p.bgOuter, p.panelBase, p.panelAlt),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(6f, 6f, 166f, 188f, sky)
                // Upper glowing aurora curtain
                val aurora1 = Path().apply {
                    moveTo(6f, 92f)
                    cubicTo(46f, 44f, 108f, 126f, 166f, 62f)
                    lineTo(166f, 106f)
                    cubicTo(110f, 160f, 48f, 86f, 6f, 130f)
                    close()
                }
                paint.shader = LinearGradient(
                    6f, 52f, 166f, 140f,
                    intArrayOf(0x00000000, p.accentPrimary, p.accentSecondary, 0x00000000),
                    floatArrayOf(0f, 0.35f, 0.7f, 1f),
                    Shader.TileMode.CLAMP,
                )
                paint.alpha = 185
                canvas.drawPath(aurora1, paint)
                // Secondary softer aurora wave
                val aurora2 = Path().apply {
                    moveTo(6f, 118f)
                    cubicTo(54f, 74f, 120f, 136f, 166f, 88f)
                    lineTo(166f, 124f)
                    cubicTo(120f, 168f, 56f, 114f, 6f, 148f)
                    close()
                }
                paint.alpha = 120
                canvas.drawPath(aurora2, paint)
                paint.shader = null; paint.alpha = 255
                // Stars
                paint.color = p.inkCore
                for ((sx, sy, sr) in arrayOf(
                    Triple(28f, 24f, 1.5f), Triple(52f, 42f, 1f), Triple(78f, 18f, 1.2f),
                    Triple(110f, 22f, 1.5f), Triple(138f, 36f, 1.1f), Triple(94f, 48f, 1f),
                    Triple(38f, 64f, 1f), Triple(152f, 58f, 1.2f),
                )) {
                    canvas.drawCircle(sx, sy, sr, paint)
                }
                // Far snow-capped mountain range
                val mtnBack = Path().apply {
                    moveTo(6f, 188f); lineTo(6f, 152f); lineTo(42f, 124f); lineTo(76f, 148f)
                    lineTo(116f, 118f); lineTo(154f, 146f); lineTo(166f, 136f); lineTo(166f, 188f); close()
                }
                paint.color = p.panelAlt; canvas.drawPath(mtnBack, paint)
                // Near dark ridge + pine tree silhouettes
                val mtnFront = Path().apply {
                    moveTo(6f, 188f); lineTo(6f, 166f); lineTo(48f, 154f); lineTo(92f, 170f)
                    lineTo(136f, 156f); lineTo(166f, 166f); lineTo(166f, 188f); close()
                }
                paint.color = p.bgOuter; canvas.drawPath(mtnFront, paint)
                for ((tx, ty, th) in arrayOf(
                    Triple(22f, 166f, 18f), Triple(34f, 162f, 22f), Triple(58f, 160f, 14f),
                    Triple(122f, 164f, 18f), Triple(138f, 160f, 24f), Triple(150f, 166f, 16f),
                )) {
                    val pine = Path().apply {
                        moveTo(tx, ty - th); lineTo(tx - 6f, ty + 6f); lineTo(tx + 6f, ty + 6f); close()
                    }
                    canvas.drawPath(pine, paint)
                }
                canvas.restore()
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 188f), 14f, 14f, paint)
                paint.style = Paint.Style.FILL
                val tw = RetroLcdGenerator.measureSmallText(cleanTitle)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, (172 - tw) / 2, 175, p.accentPrimary)
                // Lower dock
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 194f, 166f, 314f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 194f, 166f, 314f), 14f, 14f, paint)
                return true
            }

            ThemeStyle.BOTANICA_ZEN -> {
                // Serene botanical illustration on warm paper or deep forest canvas
                canvas.save()
                val clip = Path().apply { addRoundRect(RectF(6f, 6f, 166f, 184f), 14f, 14f, Path.Direction.CW) }
                canvas.clipPath(clip)
                val bgGrad = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(
                        0f, 6f, 0f, 184f,
                        intArrayOf(p.panelAlt, p.panelBase),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(6f, 6f, 166f, 184f, bgGrad)
                // Soft organic sun/moon disc behind foliage
                paint.style = Paint.Style.FILL; paint.color = p.accentSecondary
                paint.alpha = 180
                canvas.drawCircle(112f, 68f, 34f, paint)
                paint.alpha = 255
                // Graceful curved botanical stem
                val stem = Path().apply {
                    moveTo(38f, 188f)
                    cubicTo(56f, 134f, 92f, 96f, 108f, 34f)
                }
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f; paint.color = p.accentPrimary
                paint.strokeCap = Paint.Cap.ROUND
                canvas.drawPath(stem, paint)
                paint.style = Paint.Style.FILL
                // Stylized symmetric leaves along the stem
                fun drawLeaf(cx: Float, cy: Float, angleDeg: Float, len: Float, wid: Float, color: Int) {
                    canvas.save()
                    canvas.translate(cx, cy)
                    canvas.rotate(angleDeg)
                    val leaf = Path().apply {
                        moveTo(0f, 0f)
                        quadTo(len * 0.45f, -wid, len, 0f)
                        quadTo(len * 0.45f, wid, 0f, 0f)
                        close()
                    }
                    paint.color = color
                    canvas.drawPath(leaf, paint)
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = p.panelBase
                    canvas.drawLine(2f, 0f, len * 0.8f, 0f, paint)
                    paint.style = Paint.Style.FILL
                    canvas.restore()
                }
                drawLeaf(56f, 142f, -155f, 38f, 13f, p.accentPrimary)
                drawLeaf(64f, 130f, -20f, 44f, 14f, p.accentPrimary)
                drawLeaf(76f, 104f, -150f, 36f, 12f, p.accentPrimary)
                drawLeaf(86f, 90f, -15f, 42f, 13f, p.accentPrimary)
                drawLeaf(98f, 64f, -142f, 28f, 10f, p.accentPrimary)
                drawLeaf(104f, 52f, -22f, 30f, 10f, p.accentPrimary)
                drawLeaf(108f, 34f, -88f, 22f, 8f, p.accentPrimary)
                canvas.restore()
                // Crisp editorial border around illustration
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 184f), 14f, 14f, paint)
                paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 16, p.rule)
                val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, 158 - sw, 168, p.rule)
                // Lower serene clock dock
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 190f, 166f, 314f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 190f, 166f, 314f), 14f, 14f, paint)
                return true
            }

            ThemeStyle.LOFI_WINDOW -> {
                // Cozy apartment window overlooking dusk city skyline + coffee mug
                canvas.save()
                val clip = Path().apply { addRoundRect(RectF(6f, 6f, 166f, 186f), 14f, 14f, Path.Direction.CW) }
                canvas.clipPath(clip)
                val sky = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(
                        0f, 6f, 0f, 148f,
                        intArrayOf(p.bgOuter, p.panelAlt, p.accentSecondary),
                        floatArrayOf(0f, 0.65f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(6f, 6f, 166f, 152f, sky)
                // Crescent moon
                paint.style = Paint.Style.FILL; paint.color = 0xFFFFF3C4.toInt()
                canvas.drawCircle(124f, 44f, 14f, paint)
                paint.color = p.bgOuter
                canvas.drawCircle(130f, 40f, 13f, paint)
                // City skyline silhouettes
                paint.color = p.bannerBg
                canvas.drawRect(14f, 82f, 40f, 152f, paint)
                canvas.drawRect(36f, 62f, 62f, 152f, paint)
                canvas.drawRect(58f, 78f, 86f, 152f, paint)
                canvas.drawRect(82f, 94f, 114f, 152f, paint)
                canvas.drawRect(110f, 72f, 142f, 152f, paint)
                canvas.drawRect(138f, 88f, 162f, 152f, paint)
                // Warm lit apartment windows
                paint.color = p.accentPrimary
                for ((wx, wy) in arrayOf(
                    22f to 94f, 28f to 108f, 44f to 74f, 50f to 96f, 68f to 86f,
                    74f to 112f, 94f to 108f, 122f to 88f, 128f to 114f, 146f to 100f,
                )) {
                    canvas.drawRect(wx, wy, wx + 4f, wy + 6f, paint)
                }
                // Wooden windowsill
                paint.color = p.panelBorder
                canvas.drawRect(6f, 150f, 166f, 186f, paint)
                paint.color = p.bannerBg
                canvas.drawRect(6f, 156f, 166f, 186f, paint)
                // Window mullions (cross frame)
                paint.color = p.bannerBg
                canvas.drawRect(82f, 6f, 88f, 152f, paint)
                canvas.drawRect(6f, 108f, 166f, 112f, paint)
                // Potted desk plant (left)
                paint.color = p.accentPrimary
                canvas.drawRoundRect(RectF(24f, 144f, 44f, 162f), 3f, 3f, paint)
                paint.color = p.accentSecondary
                canvas.drawOval(RectF(18f, 130f, 36f, 148f), paint)
                canvas.drawOval(RectF(32f, 126f, 48f, 146f), paint)
                // Ceramic coffee mug & saucer (right)
                paint.color = p.inkCore
                canvas.drawRoundRect(RectF(108f, 144f, 130f, 162f), 3f, 3f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f
                canvas.drawArc(RectF(126f, 148f, 136f, 158f), -90f, 180f, false, paint)
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(RectF(103f, 160f, 135f, 164f), 2f, 2f, paint)
                canvas.restore()
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 186f), 14f, 14f, paint)
                paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 174, p.inkCore)
                val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, 158 - sw, 174, p.accentPrimary)
                // Lower cozy clock dock
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 192f, 166f, 314f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 192f, 166f, 314f), 14f, 14f, paint)
                return true
            }

            ThemeStyle.CAMERA_35MM -> {
                // Analog Leica / SLR 35mm rangefinder viewfinder
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 314f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 314f), 12f, 12f, paint)
                // Optical brightline 35mm frame brackets around time
                paint.color = p.accentSecondary; paint.strokeWidth = 1.5f
                val fx0 = 10f; val fx1 = 162f; val fy0 = 60f; val fy1 = 160f
                val bl = 14f
                canvas.drawLine(fx0, fy0, fx0 + bl, fy0, paint); canvas.drawLine(fx0, fy0, fx0, fy0 + bl, paint)
                canvas.drawLine(fx1, fy0, fx1 - bl, fy0, paint); canvas.drawLine(fx1, fy0, fx1, fy0 + bl, paint)
                canvas.drawLine(fx0, fy1, fx0 + bl, fy1, paint); canvas.drawLine(fx0, fy1, fx0, fy1 - bl, paint)
                canvas.drawLine(fx1, fy1, fx1 - bl, fy1, paint); canvas.drawLine(fx1, fy1, fx1, fy1 - bl, paint)
                // Center rangefinder split-prism reticle
                paint.color = p.rule; paint.strokeWidth = 1f
                canvas.drawCircle(86f, 110f, 10f, paint)
                canvas.drawLine(72f, 110f, 100f, 110f, paint)
                // Optical shutter & aperture metadata row
                paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, "F/2.8   1/500   ISO400", 18, 44, p.accentPrimary)
                // EV Exposure meter scale centered precisely under the 15-bar meter (x=19..152)
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(12f, 166f, 160f, 198f), 6f, 6f, paint)
                for ((evLabel, barIdx) in arrayOf("-2" to 0, "-1" to 3, "0" to 7, "+1" to 11, "+2" to 14)) {
                    val cx = 19 + barIdx * 9 + 3
                    val lw = RetroLcdGenerator.measureSmallText(evLabel)
                    RetroLcdGenerator.drawSmallText(bmp, evLabel, (cx - lw / 2).coerceIn(14, 158 - lw), 189, p.rule)
                }
                paint.color = p.accentPrimary
                canvas.drawRect(85f, 169f, 87f, 174f, paint)
                // Film exposure counter footer
                paint.color = p.rule
                canvas.drawLine(14f, 210f, 158f, 210f, paint)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 294, p.accentPrimary)
                val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, 158 - sw, 294, p.rule)
                return true
            }

            ThemeStyle.BRAUN_INDUSTRIAL -> {
                // Dieter Rams Braun ET66 / DN40 industrial minimalist casing
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 314f), 14f, 14f, paint)
                // Iconic top speaker dot matrix (Braun hardware motif)
                paint.color = p.rule
                for (row in 0 until 3) {
                    for (col in 0 until 15) {
                        canvas.drawCircle(24f + col * 8.8f, 18f + row * 7f, 1.5f, paint)
                    }
                }
                // Subtle brand wordmark line
                paint.color = p.accentPrimary
                canvas.drawRect(14f, 42f, 36f, 46f, paint)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 42, 41, p.rule)
                // Recessed display bezel framing stacked hours + right date rail
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(10f, 52f, 162f, 232f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 52f, 162f, 232f), 8f, 8f, paint)
                paint.style = Paint.Style.FILL
                // Iconic Braun ET66 colorful tactile circular keycaps (bottom right, x=88..156, y=244..284)
                val keyColors = intArrayOf(0xFFFACC15.toInt(), 0xFF22C55E.toInt(), p.accentPrimary, p.panelBorder)
                for (r in 0 until 2) {
                    for (c in 0 until 3) {
                        val cx = 96f + c * 22f
                        val cy = 252f + r * 22f
                        val col = when (r * 3 + c) {
                            2 -> keyColors[0]
                            4 -> keyColors[1]
                            5 -> keyColors[2]
                            else -> keyColors[3]
                        }
                        paint.color = col
                        canvas.drawCircle(cx, cy, 8.5f, paint)
                    }
                }
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, 14, 297, p.rule)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 314f), 14f, 14f, paint)
                return true
            }

            ThemeStyle.VINIL_TURNTABLE -> {
                // SL-1200 vinyl turntable deck
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 186f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 186f), 12f, 12f, paint)
                // Dark aluminum platter rim + black vinyl disc
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawCircle(78f, 96f, 68f, paint)
                // Vinyl micro-grooves sheen rings
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = p.ghost
                for (r in floatArrayOf(61f, 54f, 47f, 40f, 33f)) {
                    canvas.drawCircle(78f, 96f, r, paint)
                }
                // Sheen highlight arcs
                paint.color = p.ink; paint.alpha = 55; paint.strokeWidth = 3f
                canvas.drawArc(RectF(26f, 44f, 130f, 148f), -50f, 38f, false, paint)
                canvas.drawArc(RectF(26f, 44f, 130f, 148f), 130f, 38f, false, paint)
                paint.alpha = 255
                // Record center label + metal spindle
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawCircle(78f, 96f, 22f, paint)
                paint.color = p.accentSecondary
                canvas.drawArc(RectF(56f, 74f, 100f, 118f), 180f, 180f, true, paint)
                paint.color = p.bgOuter
                canvas.drawCircle(78f, 96f, 4f, paint)
                // Metallic S-shaped tonearm + headshell (right side)
                paint.color = p.panelBorder
                canvas.drawCircle(144f, 38f, 12f, paint)
                paint.color = p.inkCore
                canvas.drawCircle(144f, 38f, 5f, paint)
                val arm = Path().apply {
                    moveTo(144f, 38f)
                    lineTo(144f, 88f)
                    quadTo(144f, 118f, 126f, 142f)
                }
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 3.5f; paint.color = p.inkCore
                canvas.drawPath(arm, paint)
                paint.style = Paint.Style.FILL; paint.color = p.accentSecondary
                canvas.save(); canvas.translate(124f, 144f); canvas.rotate(32f)
                canvas.drawRoundRect(RectF(-5f, -3f, 5f, 13f), 2f, 2f, paint)
                canvas.restore()
                // Pitch slider bar (bottom-right)
                paint.color = p.panelBorder
                canvas.drawRect(150f, 108f, 154f, 170f, paint)
                paint.color = p.accentPrimary
                canvas.drawRect(146f, 136f, 158f, 142f, paint)
                // Lower deck clock dock
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 192f, 166f, 314f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 192f, 166f, 314f), 12f, 12f, paint)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 14, p.accentPrimary)
                val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, 158 - sw, 14, p.rule)
                return true
            }

            ThemeStyle.BLUEPRINT_CAD -> {
                // Architectural CAD blueprint sheet with drafting grid & dimension ticks
                paint.color = p.panelBase
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // Fine 16px blueprint grid
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = p.ghost
                for (gx in 16 until 172 step 16) canvas.drawLine(gx.toFloat(), 6f, gx.toFloat(), 314f, paint)
                for (gy in 16 until 320 step 16) canvas.drawLine(6f, gy.toFloat(), 166f, gy.toFloat(), paint)
                // Outer double architectural border
                paint.color = p.panelBorder; paint.strokeWidth = 1.5f
                canvas.drawRect(5f, 5f, 167f, 315f, paint)
                paint.strokeWidth = 1f
                canvas.drawRect(8f, 8f, 164f, 312f, paint)
                // Left/right drafting ruler ticks beside stacked time
                paint.color = p.accentPrimary
                for (y in 44..196 step 12) {
                    canvas.drawLine(10f, y.toFloat(), 18f, y.toFloat(), paint)
                    canvas.drawLine(154f, y.toFloat(), 162f, y.toFloat(), paint)
                }
                // Horizontal dimension rule & center crosshairs
                paint.color = p.rule
                canvas.drawLine(12f, 34f, 160f, 34f, paint)
                canvas.drawLine(12f, 202f, 160f, 202f, paint)
                // Subtle center crosshairs behind time block
                canvas.drawLine(86f, 38f, 86f, 198f, paint)
                // Technical title stamp box around bottom metrics
                paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                canvas.drawRect(10f, 232f, 162f, 294f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(10f, 232f, 162f, 294f, paint)
                canvas.drawLine(96f, 232f, 96f, 294f, paint)
                paint.style = Paint.Style.FILL
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 300, p.accentPrimary)
                val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, 158 - sw, 300, p.rule)
                return true
            }

            ThemeStyle.GAMEBOY_DMG -> {
                // Classic Game Boy DMG-01 handheld console body
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 16f, 16f, paint)
                // Dark grey screen bezel (y=12..192)
                paint.color = p.bannerBg
                canvas.drawRoundRect(RectF(8f, 12f, 164f, 192f), 10f, 10f, paint)
                // Iconic dual magenta + navy horizontal stripes inside bezel header
                paint.color = p.accentPrimary
                canvas.drawRect(16f, 19f, 52f, 21f, paint)
                canvas.drawRect(118f, 19f, 156f, 21f, paint)
                paint.color = p.accentSecondary
                canvas.drawRect(16f, 23f, 52f, 25f, paint)
                canvas.drawRect(118f, 23f, 156f, 25f, paint)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, 56, 19, p.bannerText)
                // Olive-green recessed DMG LCD screen
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(20f, 30f, 158f, 182f), 4f, 4f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(20f, 30f, 158f, 182f), 4f, 4f, paint)
                paint.style = Paint.Style.FILL
                // Subtle battery LED label on left bezel
                paint.color = p.ghost
                canvas.drawCircle(12.5f, 84.5f, 2.5f, paint)
                // Lower embossed brand label
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 14, 199, p.accentSecondary)
                // Sculpted D-Pad (left side)
                paint.color = p.bgOuter
                canvas.drawRoundRect(RectF(36f, 216f, 54f, 266f), 3f, 3f, paint)
                canvas.drawRoundRect(RectF(20f, 232f, 70f, 250f), 3f, 3f, paint)
                paint.color = p.panelBorder
                canvas.drawCircle(45f, 241f, 6f, paint)
                // Angled A / B circular buttons (right side)
                paint.color = p.panelBorder
                canvas.save(); canvas.translate(128f, 240f); canvas.rotate(-25f)
                canvas.drawRoundRect(RectF(-26f, -13f, 26f, 13f), 13f, 13f, paint)
                canvas.restore()
                paint.color = p.accentPrimary
                canvas.drawCircle(114f, 246f, 9.5f, paint)
                canvas.drawCircle(140f, 234f, 9.5f, paint)
                // SELECT / START angled rubber pills
                paint.color = p.rule
                canvas.save(); canvas.translate(68f, 286f); canvas.rotate(-25f)
                canvas.drawRoundRect(RectF(-12f, -3.5f, 12f, 3.5f), 3.5f, 3.5f, paint)
                canvas.restore()
                canvas.save(); canvas.translate(98f, 286f); canvas.rotate(-25f)
                canvas.drawRoundRect(RectF(-12f, -3.5f, 12f, 3.5f), 3.5f, 3.5f, paint)
                canvas.restore()
                // Diagonal speaker grille slits (bottom-right)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f; paint.color = p.panelBorder
                paint.strokeCap = Paint.Cap.ROUND
                for (i in 0 until 5) {
                    val sx = 122f + i * 7f
                    canvas.drawLine(sx, 288f, sx + 8f, 304f, paint)
                }
                return true
            }

            ThemeStyle.NEON_TOKYO -> {
                // Rainy nighttime Japanese cyber-alley with vertical neon signs & wet street reflections
                canvas.save()
                val clip = Path().apply { addRoundRect(RectF(6f, 6f, 166f, 188f), 14f, 14f, Path.Direction.CW) }
                canvas.clipPath(clip)
                val sky = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(
                        0f, 6f, 0f, 188f,
                        intArrayOf(p.bgOuter, p.panelAlt, p.panelBase),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(6f, 6f, 166f, 188f, sky)
                // Alley perspective buildings (left & right) with subtle edge rims & lit windows
                paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                canvas.drawRect(6f, 16f, 46f, 152f, paint)
                canvas.drawRect(126f, 22f, 166f, 152f, paint)
                canvas.drawRect(46f, 52f, 70f, 134f, paint)
                canvas.drawRect(102f, 44f, 126f, 134f, paint)
                // Crisp building rim outlines so alley silhouette reads clearly
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = p.panelBorder; paint.alpha = 140
                canvas.drawLine(46f, 16f, 46f, 134f, paint)
                canvas.drawLine(126f, 22f, 126f, 134f, paint)
                canvas.drawLine(70f, 52f, 70f, 134f, paint)
                canvas.drawLine(102f, 44f, 102f, 134f, paint)
                paint.alpha = 255; paint.style = Paint.Style.FILL
                // Tiny warm lit building windows
                paint.color = p.accentSecondary; paint.alpha = 150
                for ((wx, wy) in arrayOf(
                    12f to 30f, 12f to 58f, 12f to 106f, 54f to 64f, 60f to 80f,
                    110f to 58f, 114f to 76f, 156f to 38f, 156f to 114f,
                )) {
                    canvas.drawRect(wx, wy, wx + 4f, wy + 5f, paint)
                }
                paint.alpha = 255
                // Glowing radial neon haze at vanishing point
                val haze = Paint().apply {
                    isAntiAlias = true
                    shader = RadialGradient(
                        86f, 112f, 68f,
                        intArrayOf(p.accentPrimary, 0x00000000),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    alpha = 125
                }
                canvas.drawCircle(86f, 112f, 68f, haze)
                // Hanging vertical neon signs with geometric kanji-inspired bars
                paint.color = p.accentPrimary
                canvas.drawRoundRect(RectF(20f, 34f, 34f, 92f), 2f, 2f, paint)
                paint.color = p.inkCore
                for (sy in intArrayOf(44, 56, 68, 80)) {
                    canvas.drawRect(23f, sy.toFloat(), 31f, (sy + 2).toFloat(), paint)
                }
                paint.color = p.accentSecondary
                canvas.drawRoundRect(RectF(138f, 42f, 152f, 102f), 2f, 2f, paint)
                paint.color = p.bgOuter
                for (sy in intArrayOf(52, 64, 76, 88)) {
                    canvas.drawRect(141f, sy.toFloat(), 149f, (sy + 2).toFloat(), paint)
                }
                paint.color = p.accentSecondary
                canvas.drawRoundRect(RectF(48f, 24f, 72f, 36f), 2f, 2f, paint)
                paint.color = p.bgOuter
                canvas.drawRect(52f, 28f, 68f, 32f, paint)
                // Warm izakaya paper lantern glow
                paint.color = 0xFFFB7185.toInt()
                canvas.drawOval(RectF(78f, 88f, 94f, 108f), paint)
                paint.color = p.bannerBg
                canvas.drawRect(82f, 86f, 90f, 89f, paint)
                canvas.drawRect(82f, 107f, 90f, 110f, paint)
                // Wet asphalt street with colorful neon reflection streaks
                paint.color = p.bgOuter
                canvas.drawRect(6f, 134f, 166f, 188f, paint)
                paint.color = p.accentPrimary; paint.alpha = 135
                canvas.drawRect(22f, 142f, 48f, 146f, paint)
                canvas.drawRect(72f, 150f, 102f, 154f, paint)
                canvas.drawRect(30f, 160f, 66f, 164f, paint)
                paint.color = p.accentSecondary; paint.alpha = 135
                canvas.drawRect(108f, 140f, 148f, 144f, paint)
                canvas.drawRect(98f, 158f, 132f, 162f, paint)
                paint.alpha = 255
                // Diagonal rain streaks
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = p.inkCore; paint.alpha = 65
                for (rx in 16..164 step 18) {
                    canvas.drawLine(rx.toFloat(), 12f, (rx - 12).toFloat(), 74f, paint)
                    canvas.drawLine((rx + 8).toFloat(), 62f, (rx - 6).toFloat(), 128f, paint)
                }
                paint.alpha = 255
                canvas.restore()
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 6f, 166f, 188f), 14f, 14f, paint)
                paint.style = Paint.Style.FILL
                val tw = RetroLcdGenerator.measureSmallText(cleanTitle)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, (172 - tw) / 2, 175, p.inkCore)
                // Lower dark clock dock
                paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 194f, 166f, 314f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 194f, 166f, 314f), 14f, 14f, paint)
                return true
            }

            ThemeStyle.VINTAGE_GAZETTE -> {
                // Classic editorial newspaper broadsheet front page
                paint.color = p.panelBase
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                // Double masthead header rules
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawLine(8f, 8f, 164f, 8f, paint)
                paint.strokeWidth = 1f
                canvas.drawLine(8f, 11f, 164f, 11f, paint)
                val tw = RetroLcdGenerator.measureMediumText(cleanTitle)
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle, ((172 - tw) / 2).coerceAtLeast(8), 15, p.ink)
                canvas.drawLine(8f, 26f, 164f, 26f, paint)
                canvas.drawLine(8f, 29f, 164f, 29f, paint)
                // Dateline bottom separator
                canvas.drawLine(8f, 52f, 164f, 52f, paint)
                // Editorial margin hairlines flanking the giant stacked time
                paint.color = p.rule
                canvas.drawLine(24f, 58f, 24f, 214f, paint)
                canvas.drawLine(148f, 58f, 148f, 214f, paint)
                canvas.drawLine(8f, 218f, 164f, 218f, paint)
                // Printed ruled box for Steps & Kcal columns
                paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                canvas.drawRect(10f, 236f, 162f, 296f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(10f, 236f, 162f, 296f, paint)
                canvas.drawLine(90f, 236f, 90f, 296f, paint)
                paint.style = Paint.Style.FILL
                // Accent ribbon + edition footer
                paint.color = p.accentPrimary
                canvas.drawRect(8f, 302f, 34f, 308f, paint)
                val sw = RetroLcdGenerator.measureSmallText(cleanSub)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub, 162 - sw, 302, p.rule)
                return true
            }

            else -> return false
        }
    }
}
