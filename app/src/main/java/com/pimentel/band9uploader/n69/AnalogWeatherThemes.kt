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
import com.pimentel.band9uploader.n69.WatchfaceThemes.WeatherColorMode
import com.pimentel.band9uploader.n69.WatchfaceThemes.WeatherIconStyle
import kotlin.math.cos
import kotlin.math.sin

/**
 * Block 6 — Engine v4 Live Weather & Real Rotating Analog Watchface Collection:
 *   1. CHRONO_ANALOG   — Classic Horology Analog Dial + Subdial Live Weather Icon
 *   2. BAUHAUS_ANALOG  — Minimalist Geometric Analog Dial + Top-Right Live Weather Icon
 *   3. PILOT_CHRONO    — Tactical Flieger Cockpit Analog Dial + Live Weather Icon
 *   4. WEATHER_HORIZON — Dedicated Weather-First 1Hz Eco Digital Watchface
 *   5. SKY_MINIMAL     — Ultra-Clean 1Hz Eco Minimal XXL Editorial + Live Weather Icon
 *
 * Also hosts the crisp 7-state live weather icon renderer (`Sun`, `Moon`, `Partly Cloudy`,
 * `Cloudy`, `Rain`, `Storm`, `Snow`) and horological analog hand sprite generator used by
 * Clean-Room ARMv8-M Engine v4 (`ADL_WeatherClimateData` + `lv_img_set_pivot`/`lv_img_set_angle`).
 */
object AnalogWeatherThemes {

    fun specFor(theme: ThemeStyle): ThemeLayoutSpec? = when (theme) {
        ThemeStyle.CHRONO_ANALOG -> ThemeLayoutSpec(
            label = "Analógico Clássico",
            timeW = 2, timeH = 2,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(204, 204, 204, 204),
            showColon = false,
            dateX = intArrayOf(60, 70, 86, 96),
            dateYArr = intArrayOf(288, 288, 288, 288),
            battX = intArrayOf(89, 99, 109), battY = 288,
            battIconX = 134, battIconY = 288,
            hideBattNum = true,
            wdaySpriteX = 14, wdaySpriteY = 288,
            barCount = 0,
            warnX = 134, warnY = 304, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
            weatherX = 72, weatherY = 172, weatherSize = 28,
            analogHands = true,
            analogShowSec = true,
            hideTimeDigits = true,
            analogCx = 86, analogCy = 146,
            handW = intArrayOf(12, 10, 6),
            handH = intArrayOf(54, 74, 82),
            handPx = intArrayOf(6, 5, 3),
            handPy = intArrayOf(44, 62, 68),
        )

        ThemeStyle.BAUHAUS_ANALOG -> ThemeLayoutSpec(
            label = "Bauhaus Analógico",
            timeW = 2, timeH = 2,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(204, 204, 204, 204),
            showColon = false,
            dateX = intArrayOf(60, 70, 86, 96),
            dateYArr = intArrayOf(288, 288, 288, 288),
            battX = intArrayOf(89, 99, 109), battY = 288,
            battIconX = 134, battIconY = 288,
            hideBattNum = true,
            wdaySpriteX = 14, wdaySpriteY = 288,
            barCount = 0,
            warnX = 134, warnY = 304, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
            weatherX = 130, weatherY = 14, weatherSize = 28,
            analogHands = true,
            analogShowSec = true,
            hideTimeDigits = true,
            analogCx = 86, analogCy = 156,
            handW = intArrayOf(10, 8, 8),
            handH = intArrayOf(54, 74, 82),
            handPx = intArrayOf(5, 4, 4),
            handPy = intArrayOf(44, 62, 68),
        )

        ThemeStyle.PILOT_CHRONO -> ThemeLayoutSpec(
            label = "Flieger Aviação",
            timeW = 2, timeH = 2,
            timeX = intArrayOf(12, 47, 93, 128),
            timeY = intArrayOf(204, 204, 204, 204),
            showColon = false,
            dateX = intArrayOf(60, 70, 86, 96),
            dateYArr = intArrayOf(288, 288, 288, 288),
            battX = intArrayOf(89, 99, 109), battY = 288,
            battIconX = 134, battIconY = 288,
            hideBattNum = true,
            wdaySpriteX = 14, wdaySpriteY = 288,
            barCount = 0,
            warnX = 134, warnY = 304, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
            weatherX = 130, weatherY = 14, weatherSize = 28,
            analogHands = true,
            analogShowSec = true,
            hideTimeDigits = true,
            analogCx = 86, analogCy = 156,
            handW = intArrayOf(14, 10, 6),
            handH = intArrayOf(56, 76, 84),
            handPx = intArrayOf(7, 5, 3),
            handPy = intArrayOf(44, 62, 68),
        )

        ThemeStyle.WEATHER_HORIZON -> ThemeLayoutSpec(
            label = "Horizonte Clima",
            timeW = 34, timeH = 76,
            timeX = intArrayOf(10, 46, 92, 128),
            timeY = intArrayOf(138, 138, 138, 138),
            showColon = true, colonX = 83, colonY0 = 156, colonY1 = 184, colonW = 5, colonH = 7,
            forceStaticColon = true,
            dateX = intArrayOf(76, 86, 102, 112),
            dateYArr = intArrayOf(66, 66, 66, 66),
            battX = intArrayOf(89, 99, 109), battY = 288,
            battIconX = 134, battIconY = 288,
            wdaySpriteX = 76, wdaySpriteY = 42,
            barX = 19, barY = 248, barW = 7, barH = 8, barDx = 9, barDy = 0, barCount = 15,
            warnX = 134, warnY = 304, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
            weatherX = 18, weatherY = 38, weatherSize = 44,
        )

        ThemeStyle.SKY_MINIMAL -> ThemeLayoutSpec(
            label = "Céu Minimal 1Hz",
            timeW = 48, timeH = 80,
            timeX = intArrayOf(12, 62, 12, 62),
            timeY = intArrayOf(54, 54, 144, 144),
            showColon = false,
            dateX = intArrayOf(130, 142, 130, 142),
            dateYArr = intArrayOf(130, 130, 152, 152),
            battX = intArrayOf(89, 99, 109), battY = 290,
            battIconX = 134, battIconY = 290,
            wdaySpriteX = 122, wdaySpriteY = 104,
            barX = 134, barY = 220, barW = 16, barH = 6, barDx = 0, barDy = -9, barCount = 6,
            warnX = 134, warnY = 306, warnW = 24, warnH = 3,
            showBarCaption = false,
            hasStepsArea = false,
            weatherX = 122, weatherY = 54, weatherSize = 36,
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
    ): Boolean {
        val paint = Paint().apply { isAntiAlias = true }
        val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { theme.defaultTitle }
        val cleanSub = cfg.subtitle.trim().uppercase().take(18).ifBlank { theme.defaultSubtitle }

        when (theme) {
            ThemeStyle.CHRONO_ANALOG -> {
                // Luxury horology dial with radial vignette, 60-tick bezel & 6h weather subdial
                val cx = 86f
                val cy = 146f
                paint.shader = RadialGradient(
                    cx, cy - 20f, 165f,
                    intArrayOf(p.panelAlt, p.panelBase, p.bgOuter),
                    floatArrayOf(0f, 0.58f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                paint.shader = null

                // Top header title
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, (172 - cleanTitle.length * 4) / 2, 16, p.accentPrimary)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub.take(14), (172 - cleanSub.take(14).length * 4) / 2, 30, p.rule)

                // Outer metallic bezel ring (R = 76)
                paint.style = Paint.Style.FILL
                paint.color = p.panelBase
                canvas.drawCircle(cx, cy, 76f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.0f
                paint.color = p.panelBorder
                canvas.drawCircle(cx, cy, 76f, paint)
                paint.strokeWidth = 1.0f
                paint.color = p.rule
                canvas.drawCircle(cx, cy, 71f, paint)

                // 60 minute ticks + 12 baton hour markers (double baton at 12h)
                for (i in 0 until 60) {
                    val rad = Math.toRadians((i * 6 - 90).toDouble())
                    val cosA = cos(rad).toFloat()
                    val sinA = sin(rad).toFloat()
                    val isHour = (i % 5 == 0)
                    val isCardinal = (i % 15 == 0)
                    val rOut = 69f
                    val rIn = when {
                        isCardinal -> 56f
                        isHour -> 59f
                        else -> 65f
                    }
                    paint.color = when {
                        isCardinal -> p.accentPrimary
                        isHour -> p.ink
                        else -> p.rule
                    }
                    paint.strokeWidth = when {
                        isCardinal -> 2.8f
                        isHour -> 2.0f
                        else -> 1.0f
                    }
                    if (i == 0) {
                        // Iconic double baton at 12 o'clock
                        val px = -sinA * 2.5f
                        val py = cosA * 2.5f
                        canvas.drawLine(cx + cosA * rIn + px, cy + sinA * rIn + py, cx + cosA * rOut + px, cy + sinA * rOut + py, paint)
                        canvas.drawLine(cx + cosA * rIn - px, cy + sinA * rIn - py, cx + cosA * rOut - px, cy + sinA * rOut - py, paint)
                    } else {
                        canvas.drawLine(cx + cosA * rIn, cy + sinA * rIn, cx + cosA * rOut, cy + sinA * rOut, paint)
                    }
                }

                // Subtle recessed 6h weather subdial ring around (86, 186)
                paint.style = Paint.Style.FILL
                paint.color = p.panelAlt
                canvas.drawCircle(86f, 186f, 19f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.0f
                paint.color = p.rule
                canvas.drawCircle(86f, 186f, 19f, paint)

                // Footer rule & subtle branding
                paint.style = Paint.Style.FILL
                paint.color = p.rule
                canvas.drawRect(14f, 272f, 158f, 273f, paint)
                RetroLcdGenerator.drawSmallText(bmp, "SWISS · 172X320", 54, 252, p.rule)
                return true
            }

            ThemeStyle.BAUHAUS_ANALOG -> {
                // Dieter Rams / Mondaine architectural minimalist dial
                paint.style = Paint.Style.FILL
                paint.color = p.panelBase
                canvas.drawRect(0f, 0f, 172f, 320f, paint)

                // Top header strip: crisp title left, weather pill right
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle.take(10), 14, 16, p.ink)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub.take(14), 14, 32, p.rule)
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(126f, 10f, 162f, 46f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.0f
                paint.color = p.rule
                canvas.drawRoundRect(RectF(126f, 10f, 162f, 46f), 10f, 10f, paint)

                val cx = 86f
                val cy = 156f
                paint.style = Paint.Style.FILL
                paint.color = p.panelAlt
                canvas.drawCircle(cx, cy, 74f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.5f
                paint.color = p.panelBorder
                canvas.drawCircle(cx, cy, 74f, paint)

                // Clean Mondaine geometric tick marks
                for (i in 0 until 60) {
                    val rad = Math.toRadians((i * 6 - 90).toDouble())
                    val cosA = cos(rad).toFloat()
                    val sinA = sin(rad).toFloat()
                    val isHour = (i % 5 == 0)
                    val rOut = 69f
                    val rIn = if (isHour) 57f else 64f
                    paint.color = if (i == 0) p.accentPrimary else if (isHour) p.ink else p.rule
                    paint.strokeWidth = if (isHour) 3.0f else 1.0f
                    canvas.drawLine(cx + cosA * rIn, cy + sinA * rIn, cx + cosA * rOut, cy + sinA * rOut, paint)
                }

                // Minimalist inner geometric ring + bottom hairline
                paint.strokeWidth = 1.0f
                paint.color = p.ghost
                canvas.drawCircle(cx, cy, 42f, paint)
                paint.style = Paint.Style.FILL
                paint.color = p.accentPrimary
                canvas.drawRect(14f, 272f, 44f, 274f, paint)
                paint.color = p.rule
                canvas.drawRect(44f, 273f, 158f, 274f, paint)
                return true
            }

            ThemeStyle.PILOT_CHRONO -> {
                // Tactical Flieger B-Uhr Aviation Instrument Dial
                paint.style = Paint.Style.FILL
                paint.color = p.bgOuter
                canvas.drawRect(0f, 0f, 172f, 320f, paint)

                // Top instrument bar
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(8f, 8f, 164f, 48f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.0f
                paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 8f, 164f, 48f), 8f, 8f, paint)
                RetroLcdGenerator.drawMediumText(bmp, cleanTitle.take(10), 16, 15, p.ink)
                RetroLcdGenerator.drawSmallText(bmp, "ALT · METAR LIVE", 16, 32, p.accentPrimary)

                val cx = 86f
                val cy = 156f
                paint.style = Paint.Style.FILL
                paint.color = p.panelBase
                canvas.drawCircle(cx, cy, 76f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.0f
                paint.color = p.panelBorder
                canvas.drawCircle(cx, cy, 76f, paint)

                // Subtle cockpit crosshair lines
                paint.strokeWidth = 1.0f
                paint.color = p.ghost
                canvas.drawLine(cx - 52f, cy, cx + 52f, cy, paint)
                canvas.drawLine(cx, cy - 52f, cx, cy + 52f, paint)
                canvas.drawCircle(cx, cy, 48f, paint)

                // 60 aviation minute ticks + iconic 12-o'clock Flieger triangle & twin dots
                for (i in 0 until 60) {
                    if (i == 0 || i == 59 || i == 1) continue
                    val rad = Math.toRadians((i * 6 - 90).toDouble())
                    val cosA = cos(rad).toFloat()
                    val sinA = sin(rad).toFloat()
                    val isHour = (i % 5 == 0)
                    val isCard = (i % 15 == 0)
                    val rOut = 72f
                    val rIn = when {
                        isCard -> 56f
                        isHour -> 60f
                        else -> 67f
                    }
                    paint.color = if (isCard) p.accentPrimary else if (isHour) p.ink else p.rule
                    paint.strokeWidth = if (isCard) 3.2f else if (isHour) 2.2f else 1.0f
                    canvas.drawLine(cx + cosA * rIn, cy + sinA * rIn, cx + cosA * rOut, cy + sinA * rOut, paint)
                }
                // Flieger 12h luminous triangle + flanking dots
                paint.style = Paint.Style.FILL
                paint.color = p.accentPrimary
                val tri = Path().apply {
                    moveTo(cx, cy - 71f)
                    lineTo(cx - 6f, cy - 58f)
                    lineTo(cx + 6f, cy - 58f)
                    close()
                }
                canvas.drawPath(tri, paint)
                paint.color = p.ink
                canvas.drawCircle(cx - 10f, cy - 64f, 2.2f, paint)
                canvas.drawCircle(cx + 10f, cy - 64f, 2.2f, paint)

                // Tactical bottom instrument bar
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(8f, 274f, 164f, 312f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.0f
                paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 274f, 164f, 312f), 8f, 8f, paint)
                return true
            }

            ThemeStyle.WEATHER_HORIZON -> {
                // Atmospheric sky-gradient top card + crisp 1Hz Eco editorial clock
                paint.shader = LinearGradient(
                    0f, 0f, 0f, 320f,
                    intArrayOf(p.panelAlt, p.panelBase, p.bgOuter),
                    floatArrayOf(0f, 0.42f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                paint.shader = null

                // Top sky weather card (y = 10..108)
                paint.style = Paint.Style.FILL
                paint.color = p.bannerBg
                canvas.drawRoundRect(RectF(8f, 10f, 164f, 106f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.2f
                paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(8f, 10f, 164f, 106f), 14f, 14f, paint)

                // Soft weather icon halo inside top card
                paint.style = Paint.Style.FILL
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(14f, 34f, 66f, 86f), 12f, 12f, paint)

                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 16, 18, p.accentPrimary)
                RetroLcdGenerator.drawSmallText(bmp, "CLIMA AO VIVO", 76, 88, p.rule)

                // Crisp divider & lower footer card
                paint.color = p.rule
                canvas.drawRect(14f, 232f, 158f, 233f, paint)
                val barLbl = if (barMode == BarMode.STEPS_GOAL) "PASSOS" else "BATERIA"
                RetroLcdGenerator.drawSmallText(bmp, barLbl, 19, 264, p.accentSecondary)
                paint.color = p.rule
                canvas.drawRect(14f, 278f, 158f, 279f, paint)
                RetroLcdGenerator.drawSmallText(bmp, cleanSub.take(12), 14, 292, p.rule)
                return true
            }

            ThemeStyle.SKY_MINIMAL -> {
                // Ultra-clean 1Hz Eco asymmetric minimal face with live weather icon column
                paint.style = Paint.Style.FILL
                paint.color = p.panelBase
                canvas.drawRect(0f, 0f, 172f, 320f, paint)

                // Header accent bar & minimal title
                paint.color = p.accentPrimary
                canvas.drawRect(12f, 18f, 32f, 21f, paint)
                RetroLcdGenerator.drawSmallText(bmp, cleanTitle, 38, 16, p.ink)
                paint.color = p.rule
                canvas.drawRect(12f, 38f, 160f, 39f, paint)

                // Vertical asymmetric divider separating XXL time (left) from Weather + Date + Bar (right)
                paint.color = p.rule
                canvas.drawRect(114f, 48f, 115f, 260f, paint)

                // Soft minimal weather badge behind 36x36 icon at (122, 54)
                paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(119f, 51f, 161f, 93f), 10f, 10f, paint)

                // Horizontal bar between stacked DD / MM at y=148
                paint.color = p.accentPrimary
                canvas.drawRect(130f, 148f, 152f, 149f, paint)

                // Bottom clean footer line
                paint.color = p.rule
                canvas.drawRect(12f, 276f, 160f, 277f, paint)
                RetroLcdGenerator.drawSmallText(bmp, "1HZ ECO", 14, 294, p.rule)
                return true
            }

            else -> return false
        }
    }

    /**
     * Renders one of the 7 clean, unmistakable weather condition icons for Engine v4:
     *   0 = Sun (clear day)
     *   1 = Moon (clear night)
     *   2 = Partly Cloudy (sun + cloud)
     *   3 = Cloudy (layered clouds)
     *   4 = Rain (cloud + raindrops)
     *   5 = Thunderstorm (dark cloud + lightning bolt)
     *   6 = Snow (crisp 6-arm snowflake)
     *
     * Supports 4 distinct art styles (`SOLID`, `LINE_NEON`, `PIXEL`, `DOT_MATRIX`),
     * 2 color modes (`COLORFUL` vs `MONO_INK` matching the clock's exact ink),
     * plus synchronized drop shadow or crisp outline for maximum legibility over GIFs.
     */
    fun renderWeatherIcon(
        index: Int,
        size: Int,
        darkBackground: Boolean = true,
        iconStyle: WeatherIconStyle = WeatherIconStyle.SOLID,
        colorMode: WeatherColorMode = WeatherColorMode.COLORFUL,
        inkArgb: Int = 0xFFFFFFFF.toInt(),
        inkCoreArgb: Int = inkArgb,
        shadowArgb: Int? = null,
        outlineArgb: Int? = null,
    ): Bitmap {
        val s = size.coerceIn(18, 64)
        val resolvedStyle = if (iconStyle == WeatherIconStyle.AUTO) WeatherIconStyle.SOLID else iconStyle
        val mono = colorMode == WeatherColorMode.MONO_INK

        val sunYellow = if (mono) inkArgb else 0xFFFBBF24.toInt()
        val sunCore = if (mono) inkCoreArgb else 0xFFFEF08A.toInt()
        val moonGold = if (mono) inkArgb else if (darkBackground) 0xFFFDE68A.toInt() else 0xFFD97706.toInt()
        val cloudFront = if (mono) inkArgb else if (darkBackground) 0xFFF1F5F9.toInt() else 0xFF475569.toInt()
        val cloudBack = if (mono) blendArgb(inkArgb, 0xFF000000.toInt(), 0.30f) else 0xFF94A3B8.toInt()
        val stormCloud = if (mono) inkArgb else if (darkBackground) 0xFFCBD5E1.toInt() else 0xFF334155.toInt()
        val rainBlue = if (mono) inkCoreArgb else 0xFF38BDF8.toInt()
        val boltYellow = if (mono) inkCoreArgb else 0xFFFACC15.toInt()
        val snowCyan = if (mono) inkArgb else if (darkBackground) 0xFF7DD3FC.toInt() else 0xFF0284C7.toInt()

        // Reserve 1px edge pad when outline or drop shadow is active so edges never clip
        val pad = if (outlineArgb != null || shadowArgb != null) 1 else 0
        val innerSize = (s - pad * 2).coerceAtLeast(16)

        val coreBmp = when (resolvedStyle) {
            WeatherIconStyle.PIXEL -> renderPixelWeather(
                index = index, size = innerSize,
                sun = sunYellow, moon = moonGold, cloud = cloudFront, back = cloudBack,
                rain = rainBlue, bolt = boltYellow, snow = snowCyan,
            )
            WeatherIconStyle.DOT_MATRIX -> renderDotMatrixWeather(
                index = index, size = innerSize,
                sun = sunYellow, moon = moonGold, cloud = cloudFront, back = cloudBack,
                rain = rainBlue, bolt = boltYellow, snow = snowCyan,
            )
            WeatherIconStyle.LINE_NEON -> renderLineNeonWeather(
                index = index, size = innerSize,
                sun = sunYellow, core = sunCore, moon = moonGold, cloud = cloudFront,
                rain = rainBlue, bolt = boltYellow, snow = snowCyan,
            )
            else -> renderSolidWeather(
                index = index, size = innerSize,
                sun = sunYellow, core = sunCore, moon = moonGold, cloud = cloudFront,
                back = cloudBack, storm = stormCloud, rain = rainBlue, bolt = boltYellow, snow = snowCyan,
            )
        }

        val padded = if (pad == 0) {
            coreBmp
        } else {
            Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888).also { out ->
                Canvas(out).drawBitmap(coreBmp, pad.toFloat(), pad.toFloat(), null)
            }
        }

        if (outlineArgb != null) {
            return DigitRenderers.applyCrispOutline(padded, outlineArgb, 1)
        }
        if (shadowArgb != null) {
            return applyDropShadow(padded, shadowArgb)
        }
        return padded
    }

    private fun blendArgb(a: Int, b: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val r = (((a ushr 16) and 0xFF) * (1f - t) + ((b ushr 16) and 0xFF) * t).toInt().coerceIn(0, 255)
        val g = (((a ushr 8) and 0xFF) * (1f - t) + ((b ushr 8) and 0xFF) * t).toInt().coerceIn(0, 255)
        val bl = ((a and 0xFF) * (1f - t) + (b and 0xFF) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }

    private fun applyDropShadow(src: Bitmap, shadowArgb: Int): Bitmap {
        val w = src.width
        val h = src.height
        val pix = IntArray(w * h)
        src.getPixels(pix, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        val shRgb = shadowArgb and 0x00FFFFFF
        for (y in 0 until h) {
            for (x in 0 until w) {
                val p = pix[y * w + x]
                val a = (p ushr 24) and 0xFF
                if (a > 40 && x + 1 < w && y + 1 < h) {
                    val shA = ((a * 190) / 255).coerceIn(0, 255)
                    out[(y + 1) * w + (x + 1)] = (shA shl 24) or shRgb
                }
            }
        }
        for (i in pix.indices) {
            if (((pix[i] ushr 24) and 0xFF) > 20) out[i] = pix[i]
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun renderSolidWeather(
        index: Int,
        size: Int,
        sun: Int,
        core: Int,
        moon: Int,
        cloud: Int,
        back: Int,
        storm: Int,
        rain: Int,
        bolt: Int,
        snow: Int,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = true; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val u = size / 32f

        fun drawSun(cx: Float, cy: Float, r: Float, rayInner: Float, rayOuter: Float) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = (2.2f * u).coerceAtLeast(1.5f)
            p.color = sun
            for (k in 0 until 8) {
                val a = Math.toRadians(k * 45.0)
                val ca = cos(a).toFloat()
                val sa = sin(a).toFloat()
                c.drawLine(cx + ca * rayInner, cy + sa * rayInner, cx + ca * rayOuter, cy + sa * rayOuter, p)
            }
            p.style = Paint.Style.FILL
            p.color = sun
            c.drawCircle(cx, cy, r, p)
            p.color = core
            c.drawCircle(cx - r * 0.18f, cy - r * 0.18f, r * 0.58f, p)
        }

        fun drawCloud(ox: Float, oy: Float, scale: Float, color: Int) {
            p.style = Paint.Style.FILL
            p.color = color
            val sc = u * scale
            c.drawCircle(ox + 9.5f * sc, oy + 11f * sc, 5.2f * sc, p)
            c.drawCircle(ox + 15.5f * sc, oy + 8.5f * sc, 6.4f * sc, p)
            c.drawCircle(ox + 21.5f * sc, oy + 11.5f * sc, 4.8f * sc, p)
            c.drawRoundRect(
                RectF(ox + 5.5f * sc, oy + 10.5f * sc, ox + 25.5f * sc, oy + 16.5f * sc),
                3.2f * sc, 3.2f * sc, p,
            )
        }

        when (index) {
            0 -> drawSun(16f * u, 16f * u, 6.6f * u, 9.6f * u, 13.0f * u)
            1 -> {
                val moonBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val mc = Canvas(moonBmp)
                val mp = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL }
                mp.color = moon
                mc.drawCircle(15f * u, 16.5f * u, 9.4f * u, mp)
                mp.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
                mc.drawCircle(20.5f * u, 13.0f * u, 8.2f * u, mp)
                c.drawBitmap(moonBmp, 0f, 0f, null)
                p.style = Paint.Style.FILL
                p.color = core
                c.drawCircle(23.5f * u, 8.5f * u, 1.7f * u, p)
                c.drawCircle(26.5f * u, 15.0f * u, 1.2f * u, p)
            }
            2 -> {
                drawSun(20.5f * u, 11.0f * u, 5.0f * u, 7.2f * u, 9.6f * u)
                drawCloud(1.0f * u, 9.5f * u, 0.96f, cloud)
            }
            3 -> {
                drawCloud(5.5f * u, 4.5f * u, 0.85f, back)
                drawCloud(0.5f * u, 9.5f * u, 1.0f, cloud)
            }
            4 -> {
                drawCloud(1.0f * u, 3.0f * u, 0.96f, cloud)
                p.style = Paint.Style.STROKE
                p.strokeWidth = (2.3f * u).coerceAtLeast(1.6f)
                p.color = rain
                for (dx in floatArrayOf(10.5f, 16.0f, 21.5f)) {
                    c.drawLine(dx * u, 21.5f * u, (dx - 2.0f) * u, 27.5f * u, p)
                }
            }
            5 -> {
                drawCloud(1.0f * u, 2.0f * u, 0.96f, storm)
                p.style = Paint.Style.FILL
                p.color = bolt
                val boltPath = Path().apply {
                    moveTo(17.5f * u, 16.5f * u)
                    lineTo(12.2f * u, 23.0f * u)
                    lineTo(16.0f * u, 23.0f * u)
                    lineTo(13.8f * u, 29.8f * u)
                    lineTo(20.6f * u, 21.5f * u)
                    lineTo(16.8f * u, 21.5f * u)
                    close()
                }
                c.drawPath(boltPath, p)
            }
            else -> {
                val cx = 16f * u
                val cy = 16f * u
                p.style = Paint.Style.STROKE
                p.strokeWidth = (2.0f * u).coerceAtLeast(1.4f)
                p.color = snow
                for (k in 0 until 6) {
                    val a = Math.toRadians(k * 60.0)
                    val ca = cos(a).toFloat()
                    val sa = sin(a).toFloat()
                    c.drawLine(cx, cy, cx + ca * 11.5f * u, cy + sa * 11.5f * u, p)
                    val bx = cx + ca * 7.2f * u
                    val by = cy + sa * 7.2f * u
                    val a1 = Math.toRadians(k * 60.0 + 38.0)
                    val a2 = Math.toRadians(k * 60.0 - 38.0)
                    c.drawLine(bx, by, bx + cos(a1).toFloat() * 3.4f * u, by + sin(a1).toFloat() * 3.4f * u, p)
                    c.drawLine(bx, by, bx + cos(a2).toFloat() * 3.4f * u, by + sin(a2).toFloat() * 3.4f * u, p)
                }
                p.style = Paint.Style.FILL
                p.color = core
                c.drawCircle(cx, cy, 2.4f * u, p)
            }
        }
        return bmp
    }

    private fun renderLineNeonWeather(
        index: Int,
        size: Int,
        sun: Int,
        core: Int,
        moon: Int,
        cloud: Int,
        rain: Int,
        bolt: Int,
        snow: Int,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val u = size / 32f
        val sw = (2.0f * u).coerceAtLeast(1.5f)
        val p = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        fun drawNeonCloud(ox: Float, oy: Float, sc: Float, col: Int) {
            val path = Path().apply {
                moveTo(ox + 7.5f * sc, oy + 16.5f * sc)
                lineTo(ox + 23.0f * sc, oy + 16.5f * sc)
                quadTo(ox + 27.2f * sc, oy + 16.5f * sc, ox + 26.8f * sc, oy + 12.2f * sc)
                quadTo(ox + 26.4f * sc, oy + 8.6f * sc, ox + 22.0f * sc, oy + 8.6f * sc)
                quadTo(ox + 20.8f * sc, oy + 3.2f * sc, ox + 15.2f * sc, oy + 3.6f * sc)
                quadTo(ox + 10.2f * sc, oy + 4.0f * sc, ox + 9.6f * sc, oy + 8.8f * sc)
                quadTo(ox + 4.8f * sc, oy + 9.0f * sc, ox + 4.8f * sc, oy + 12.8f * sc)
                quadTo(ox + 4.8f * sc, oy + 16.5f * sc, ox + 7.5f * sc, oy + 16.5f * sc)
                close()
            }
            p.color = col
            p.strokeWidth = sw
            c.drawPath(path, p)
        }

        when (index) {
            0 -> {
                val cx = 16f * u
                val cy = 16f * u
                p.color = sun
                c.drawCircle(cx, cy, 6.2f * u, p)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    c.drawLine(cx + cos(a).toFloat() * 9.5f * u, cy + sin(a).toFloat() * 9.5f * u, cx + cos(a).toFloat() * 13.0f * u, cy + sin(a).toFloat() * 13.0f * u, p)
                }
                p.strokeWidth = (sw * 0.45f).coerceAtLeast(0.8f)
                p.color = core
                c.drawCircle(cx, cy, 6.2f * u, p)
            }
            1 -> {
                p.color = moon
                val path = Path().apply {
                    addArc(RectF(6.5f * u, 6.5f * u, 24.5f * u, 24.5f * u), -65f, 250f)
                    quadTo(12.0f * u, 16.5f * u, 19.2f * u, 7.2f * u)
                }
                c.drawPath(path, p)
                p.color = core
                c.drawLine(22.5f * u, 9f * u, 26.5f * u, 9f * u, p)
                c.drawLine(24.5f * u, 7f * u, 24.5f * u, 11f * u, p)
            }
            2 -> {
                val sx = 21.5f * u
                val sy = 10.5f * u
                p.color = sun
                c.drawCircle(sx, sy, 4.4f * u, p)
                for (k in intArrayOf(0, 1, 5, 6, 7)) {
                    val a = Math.toRadians(k * 45.0)
                    c.drawLine(sx + cos(a).toFloat() * 6.8f * u, sy + sin(a).toFloat() * 6.8f * u, sx + cos(a).toFloat() * 9.0f * u, sy + sin(a).toFloat() * 9.0f * u, p)
                }
                drawNeonCloud(0.5f * u, 10.0f * u, u * 0.94f, cloud)
            }
            3 -> {
                drawNeonCloud(0.5f * u, 8.0f * u, u * 1.0f, cloud)
            }
            4 -> {
                drawNeonCloud(0.5f * u, 2.5f * u, u * 0.96f, cloud)
                p.color = rain
                for (dx in floatArrayOf(10.5f, 16.0f, 21.5f)) {
                    c.drawLine(dx * u, 21.5f * u, (dx - 2.0f) * u, 27.5f * u, p)
                }
            }
            5 -> {
                drawNeonCloud(0.5f * u, 1.5f * u, u * 0.96f, cloud)
                p.color = bolt
                val bp = Path().apply {
                    moveTo(17.5f * u, 18.0f * u)
                    lineTo(13.2f * u, 23.2f * u)
                    lineTo(17.2f * u, 23.2f * u)
                    lineTo(14.0f * u, 29.2f * u)
                }
                c.drawPath(bp, p)
            }
            else -> {
                val cx = 16f * u
                val cy = 16f * u
                p.color = snow
                for (k in 0 until 6) {
                    val a = Math.toRadians(k * 60.0)
                    val ca = cos(a).toFloat()
                    val sa = sin(a).toFloat()
                    c.drawLine(cx, cy, cx + ca * 11.5f * u, cy + sa * 11.5f * u, p)
                    val bx = cx + ca * 7.5f * u
                    val by = cy + sa * 7.5f * u
                    val a1 = Math.toRadians(k * 60.0 + 40.0)
                    val a2 = Math.toRadians(k * 60.0 - 40.0)
                    c.drawLine(bx, by, bx + cos(a1).toFloat() * 3.2f * u, by + sin(a1).toFloat() * 3.2f * u, p)
                    c.drawLine(bx, by, bx + cos(a2).toFloat() * 3.2f * u, by + sin(a2).toFloat() * 3.2f * u, p)
                }
            }
        }
        return bmp
    }

    private val PIXEL_14_ICONS = arrayOf(
        // 0: Sun
        arrayOf(
            "......S.......",
            "..S...S...S...",
            "...S.....S....",
            ".....SSS......",
            "....SSSSS.....",
            "...SSSSSSS....",
            "SS.SSSSSSS..SS",
            "...SSSSSSS....",
            "....SSSSS.....",
            ".....SSS......",
            "...S.....S....",
            "..S...S...S...",
            "......S.......",
            "..............",
        ),
        // 1: Moon
        arrayOf(
            "..............",
            ".....MMMM...S.",
            "...MMMMMM.....",
            "..MMMMM.......",
            "..MMMM........",
            ".MMMMM.....S..",
            ".MMMMM........",
            ".MMMMM........",
            "..MMMM........",
            "..MMMMM.......",
            "...MMMMMMM....",
            ".....MMMMM....",
            "..............",
            "..............",
        ),
        // 2: Partly Cloudy
        arrayOf(
            ".........S....",
            "......S..S..S.",
            "........SSS...",
            ".......SSSSS..",
            "....CC.SSSSS.S",
            "...CCCCSSSS...",
            "..CCCCCCSS....",
            ".CCCCCCCCCC...",
            ".CCCCCCCCCCC..",
            ".CCCCCCCCCCC..",
            "..CCCCCCCCCC..",
            "..............",
            "..............",
            "..............",
        ),
        // 3: Cloudy
        arrayOf(
            "..............",
            "......BBBB....",
            ".....BBBBBB...",
            "....BBBBBBBB..",
            "...CCCBBBBBB..",
            "..CCCCCBBBB...",
            ".CCCCCCCCCC...",
            ".CCCCCCCCCCC..",
            ".CCCCCCCCCCC..",
            ".CCCCCCCCCCC..",
            "..CCCCCCCCCC..",
            "..............",
            "..............",
            "..............",
        ),
        // 4: Rain
        arrayOf(
            "..............",
            ".....CCCC.....",
            "....CCCCCC....",
            "..CCCCCCCCCC..",
            ".CCCCCCCCCCCC.",
            ".CCCCCCCCCCCC.",
            "..CCCCCCCCCC..",
            "..............",
            "...R...R...R..",
            "..R...R...R...",
            "..R...R...R...",
            ".R...R...R....",
            "..............",
            "..............",
        ),
        // 5: Thunderstorm
        arrayOf(
            "..............",
            ".....BBBB.....",
            "....BBBBBB....",
            "..BBBBBBBBBB..",
            ".BBBBBBBBBBBB.",
            ".BBBBBBBBBBBB.",
            "..BBBB..BBBB..",
            "......SS......",
            ".....SSS......",
            "....SSSSSS....",
            "......SSS.....",
            ".....SS.......",
            "....S.........",
            "..............",
        ),
        // 6: Snow
        arrayOf(
            "......W.......",
            "..W...W...W...",
            "...W.WWW.W....",
            "....WWWWW.....",
            "..W..WWW..W...",
            ".WWWWWWWWWWW..",
            "....WWWWW.....",
            "..W..WWW..W...",
            "....WWWWW.....",
            "...W.WWW.W....",
            "..W...W...W...",
            "......W.......",
            "..............",
            "..............",
        ),
    )

    private val DOT_11_ICONS = arrayOf(
        // 0: Sun
        arrayOf(
            ".....S.....",
            ".S...S...S.",
            "....SSS....",
            "...SSSSS...",
            "..SSSSSSS..",
            "SS.SSSSS.SS",
            "..SSSSSSS..",
            "...SSSSS...",
            "....SSS....",
            ".S...S...S.",
            ".....S.....",
        ),
        // 1: Moon
        arrayOf(
            "....MMM..S.",
            "..MMMMM....",
            ".MMMM......",
            ".MMMM...S..",
            ".MMMM......",
            ".MMMM......",
            ".MMMM......",
            ".MMMMM.....",
            "..MMMMMM...",
            "....MMMM...",
            "...........",
        ),
        // 2: Partly Cloudy
        arrayOf(
            ".......S...",
            ".....S.S.S.",
            "......SSS..",
            "...CC.SSSS.",
            "..CCCCSSS..",
            ".CCCCCCCC..",
            ".CCCCCCCCC.",
            ".CCCCCCCCC.",
            "..CCCCCCCC.",
            "...........",
            "...........",
        ),
        // 3: Cloudy
        arrayOf(
            "...........",
            "....BBB....",
            "...BBBBB...",
            "..CCBBBBB..",
            ".CCCCCCCB..",
            ".CCCCCCCCC.",
            ".CCCCCCCCC.",
            ".CCCCCCCCC.",
            "..CCCCCCCC.",
            "...........",
            "...........",
        ),
        // 4: Rain
        arrayOf(
            "....CCC....",
            "...CCCCC...",
            ".CCCCCCCCC.",
            ".CCCCCCCCC.",
            "..CCCCCCC..",
            "...........",
            "..R..R..R..",
            ".R..R..R...",
            ".R..R..R...",
            "R..R..R....",
            "...........",
        ),
        // 5: Thunderstorm
        arrayOf(
            "....BBB....",
            "...BBBBB...",
            ".BBBBBBBBB.",
            ".BBBBBBBBB.",
            "..BB...BB..",
            ".....SS....",
            "....SSSS...",
            ".....SS....",
            "....SS.....",
            "...S.......",
            "...........",
        ),
        // 6: Snow
        arrayOf(
            ".....W.....",
            ".W...W...W.",
            "..W.WWW.W..",
            "...WWWWW...",
            "..W..W..W..",
            "WWWWWWWWWWW",
            "..W..W..W..",
            "...WWWWW...",
            "..W.WWW.W..",
            ".W...W...W.",
            ".....W.....",
        ),
    )

    private fun colorForGridChar(
        ch: Char,
        sun: Int,
        moon: Int,
        cloud: Int,
        back: Int,
        rain: Int,
        bolt: Int,
        snow: Int,
        isStorm: Boolean,
    ): Int? = when (ch) {
        'S' -> if (isStorm) bolt else sun
        'M' -> moon
        'C' -> cloud
        'B' -> back
        'R' -> rain
        'W' -> snow
        else -> null
    }

    private fun renderPixelWeather(
        index: Int,
        size: Int,
        sun: Int,
        moon: Int,
        cloud: Int,
        back: Int,
        rain: Int,
        bolt: Int,
        snow: Int,
    ): Bitmap {
        val grid = PIXEL_14_ICONS[index.coerceIn(0, 6)]
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        val n = grid.size
        val step = size.toFloat() / n
        for (row in 0 until n) {
            val line = grid[row]
            for (col in 0 until line.length) {
                val color = colorForGridChar(line[col], sun, moon, cloud, back, rain, bolt, snow, index == 5) ?: continue
                p.color = color
                val x0 = kotlin.math.floor(col * step).toFloat()
                val y0 = kotlin.math.floor(row * step).toFloat()
                val x1 = kotlin.math.ceil((col + 1) * step).toFloat()
                val y1 = kotlin.math.ceil((row + 1) * step).toFloat()
                c.drawRect(x0, y0, x1, y1, p)
            }
        }
        return bmp
    }

    private fun renderDotMatrixWeather(
        index: Int,
        size: Int,
        sun: Int,
        moon: Int,
        cloud: Int,
        back: Int,
        rain: Int,
        bolt: Int,
        snow: Int,
    ): Bitmap {
        val grid = DOT_11_ICONS[index.coerceIn(0, 6)]
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL }
        val n = grid.size
        val step = size.toFloat() / n
        val radius = (step * 0.39f).coerceAtLeast(0.8f)
        for (row in 0 until n) {
            val line = grid[row]
            for (col in 0 until line.length) {
                val color = colorForGridChar(line[col], sun, moon, cloud, back, rain, bolt, snow, index == 5) ?: continue
                p.color = color
                c.drawCircle((col + 0.5f) * step, (row + 0.5f) * step, radius, p)
            }
        }
        return bmp
    }

    /**
     * Renders vertical (12 o'clock) rotating analog watch hands for LVGL `lv_img_set_pivot` + `lv_img_set_angle`:
     *   handIndex 0 = Hour hand
     *   handIndex 1 = Minute hand
     *   handIndex 2 = Second hand (with central pinion cap!)
     */
    fun renderAnalogHand(
        theme: ThemeStyle,
        handIndex: Int,
        width: Int,
        height: Int,
        pivotX: Int,
        pivotY: Int,
        palette: ColorPalette,
    ): Bitmap {
        val w = width.coerceAtLeast(4)
        val h = height.coerceAtLeast(16)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = true; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val cx = pivotX.toFloat()
        val cy = pivotY.toFloat()
        val isDark = PhotoLayoutConfig.relativeLuma(palette.panelBase) < 120.0
        val outlineColor = if (isDark) 0xFF070A0F.toInt() else 0xFF1F2937.toInt()

        when (handIndex) {
            0 -> {
                // Hour Hand
                when (theme) {
                    ThemeStyle.BAUHAUS_ANALOG -> {
                        // Pure straight geometric baton
                        p.style = Paint.Style.FILL
                        p.color = palette.ink
                        c.drawRoundRect(RectF(cx - 2.6f, 2f, cx + 2.6f, cy + 7f), 2f, 2f, p)
                        p.color = palette.panelBase
                        c.drawCircle(cx, cy, 1.8f, p)
                    }
                    ThemeStyle.PILOT_CHRONO -> {
                        // Broad Flieger diamond-syringe hour hand
                        val path = Path().apply {
                            moveTo(cx, 1.5f)
                            lineTo(cx + 5.0f, 13f)
                            lineTo(cx + 3.2f, cy + 8f)
                            lineTo(cx - 3.2f, cy + 8f)
                            lineTo(cx - 5.0f, 13f)
                            close()
                        }
                        p.style = Paint.Style.FILL; p.color = palette.ink; c.drawPath(path, p)
                        p.style = Paint.Style.STROKE; p.strokeWidth = 1.0f; p.color = outlineColor; c.drawPath(path, p)
                        p.style = Paint.Style.FILL; p.color = palette.inkCore
                        c.drawRect(cx - 1.4f, 12f, cx + 1.4f, cy - 6f, p)
                    }
                    else -> {
                        // Classic Dauphine / tapered horology hour hand
                        val path = Path().apply {
                            moveTo(cx, 1.5f)
                            lineTo(cx + 4.2f, cy - 2f)
                            lineTo(cx + 2.4f, cy + 8f)
                            lineTo(cx - 2.4f, cy + 8f)
                            lineTo(cx - 4.2f, cy - 2f)
                            close()
                        }
                        p.style = Paint.Style.FILL; p.color = palette.ink; c.drawPath(path, p)
                        p.style = Paint.Style.STROKE; p.strokeWidth = 0.9f; p.color = outlineColor; c.drawPath(path, p)
                        p.style = Paint.Style.FILL; p.color = palette.accentPrimary
                        c.drawRect(cx - 1.0f, 11f, cx + 1.0f, cy - 8f, p)
                    }
                }
            }
            1 -> {
                // Minute Hand
                when (theme) {
                    ThemeStyle.BAUHAUS_ANALOG -> {
                        p.style = Paint.Style.FILL
                        p.color = palette.ink
                        c.drawRoundRect(RectF(cx - 2.0f, 2f, cx + 2.0f, cy + 9f), 1.6f, 1.6f, p)
                        p.color = palette.inkCore
                        c.drawCircle(cx, cy, 3.2f, p)
                    }
                    ThemeStyle.PILOT_CHRONO -> {
                        val path = Path().apply {
                            moveTo(cx, 1.5f)
                            lineTo(cx + 3.4f, 11f)
                            lineTo(cx + 2.4f, cy + 10f)
                            lineTo(cx - 2.4f, cy + 10f)
                            lineTo(cx - 3.4f, 11f)
                            close()
                        }
                        p.style = Paint.Style.FILL; p.color = palette.ink; c.drawPath(path, p)
                        p.style = Paint.Style.STROKE; p.strokeWidth = 0.9f; p.color = outlineColor; c.drawPath(path, p)
                        p.style = Paint.Style.FILL; p.color = palette.inkCore
                        c.drawRect(cx - 1.0f, 11f, cx + 1.0f, cy - 6f, p)
                    }
                    else -> {
                        val path = Path().apply {
                            moveTo(cx, 1.5f)
                            lineTo(cx + 3.4f, cy - 2f)
                            lineTo(cx + 2.0f, cy + 9f)
                            lineTo(cx - 2.0f, cy + 9f)
                            lineTo(cx - 3.4f, cy - 2f)
                            close()
                        }
                        p.style = Paint.Style.FILL; p.color = palette.ink; c.drawPath(path, p)
                        p.style = Paint.Style.STROKE; p.strokeWidth = 0.8f; p.color = outlineColor; c.drawPath(path, p)
                        p.style = Paint.Style.FILL; p.color = palette.inkCore
                        c.drawRect(cx - 0.8f, 10f, cx + 0.8f, cy - 8f, p)
                    }
                }
            }
            else -> {
                // Second Hand + Central Pinion Cap
                p.style = Paint.Style.FILL
                p.color = palette.accentPrimary
                c.drawRect(cx - 0.9f, 4f, cx + 0.9f, cy + 12f, p)
                if (theme == ThemeStyle.BAUHAUS_ANALOG) {
                    // Iconic Mondaine railway lollipop tip!
                    c.drawCircle(cx, 11f, 3.2f, p)
                } else {
                    // Crisp needle tip + balanced tail
                    c.drawRect(cx - 1.6f, cy + 6f, cx + 1.6f, cy + 12f, p)
                }
                // Central pinion cap
                p.color = palette.accentPrimary
                c.drawCircle(cx, cy, 2.8f, p)
                p.color = palette.panelBase
                c.drawCircle(cx, cy, 1.1f, p)
            }
        }
        return bmp
    }
}
