package com.pimentel.band9uploader.n69

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.pimentel.band9uploader.n69.WatchfaceThemes.BarMode
import com.pimentel.band9uploader.n69.WatchfaceThemes.ColorPalette
import com.pimentel.band9uploader.n69.WatchfaceThemes.DigitStyle
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle
import com.pimentel.band9uploader.n69.WatchfaceThemes.WdayMode
import java.text.Normalizer

/**
 * Unified 33-Theme on-device Watchface Studio renderer for Xiaomi Smart Band 9 Active
 * (172x320, Clean-Room ARMv8-M Engine v2 with free digit sizing, PT-BR weekday sprites,
 * multi-mode progress bars, 255-color gradients, and 6 distinct layouts).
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
        val showStepsKcal: Boolean = !theme.defaultHideStepsKcal,
        val showWeather: Boolean = theme.defaultShowWeather,
        val weatherIconStyle: WatchfaceThemes.WeatherIconStyle = WatchfaceThemes.WeatherIconStyle.AUTO,
        val weatherColorMode: WatchfaceThemes.WeatherColorMode = WatchfaceThemes.WeatherColorMode.COLORFUL,
        val stepsGoal: Int = 8000,
        val dateDmy: Boolean = true,
        val digitStyleOverride: DigitStyle? = null,
        val customTypeface: Typeface? = null,
        val customInkArgbOverride: Int? = null,
        val digitEffectOverride: PhotoLayoutConfig.TextEffect? = null,
        val customPhoto: Bitmap? = null,
        val customGifFrames: List<Bitmap> = emptyList(),
        val gifPeriodMs: Int = 180,
        val gifViewport: GifFrameExtractor.GifViewport = GifFrameExtractor.GifViewport(0, 0, 172, 320),
        val photoLayout: PhotoLayoutConfig = PhotoLayoutConfig(),
    )

    data class GeneratedPack(
        val frames: Map<String, Bitmap>,
        val preview: Bitmap,
        val liveInkArgb: Int,
        val animArgb: Int,
        val warnArgb: Int,
        val layoutSpec: WatchfaceThemes.ThemeLayoutSpec,
        val layoutMode: WatchfaceThemes.LayoutMode,
        val activeAnimMode: Int,
        val wdayMode: WdayMode,
        val barMode: BarMode,
        val dateDmy: Boolean = true,
        val hideSteps: Boolean,
        val hideKcal: Boolean,
        val hideDate: Boolean = false,
        val hideLeadingZeros: Boolean,
        val hideBattNum: Boolean,
        val hideBattIcon: Boolean = false,
        val blinkColon: Boolean,
        val customAnimRects: List<Dial15LiveHook.AnimRect>? = null,
        val previewAlt: Bitmap? = null,
        val previewFrames: List<Bitmap> = emptyList(),
        val gifFrameCount: Int = 0,
        val gifPeriodMs: Int = 0,
        val gifViewport: GifFrameExtractor.GifViewport = GifFrameExtractor.GifViewport(0, 0, 172, 320),
        val showWeather: Boolean = false,
        val analogHands: Boolean = false,
        val analogShowSec: Boolean = false,
        val hideTimeDigits: Boolean = false,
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
        val style = cfg.digitStyleOverride ?: cfg.theme.digitStyle
        val customTf = cfg.customTypeface
        val gifList = cfg.customGifFrames.take(N69CleanRoomBuilder.MAX_GIF_FRAMES)
        val isGif = gifList.size > 1
        val isPhoto = isGif || cfg.customPhoto != null
        val pl = cfg.photoLayout
        val dateDmy = if (isPhoto) pl.dateDmy else cfg.dateDmy
        val layoutMode = if (isPhoto) WatchfaceThemes.LayoutMode.PHOTO_CLEAN else cfg.theme.layoutMode
        val layout = if (isPhoto) pl.toLayoutSpec() else cfg.theme.layoutSpec
        val activeAnim = if (!isPhoto && cfg.enableAnimation) cfg.theme.animMode else 0

        val wdayMode = when {
            isPhoto -> if (pl.showWday) WdayMode.PTBR_SPRITE else WdayMode.OFF
            !cfg.liveArmMode && cfg.theme.defaultWdayMode == WdayMode.CASIO_RULER -> WdayMode.PTBR_SPRITE
            else -> cfg.theme.defaultWdayMode
        }
        val barMode = when {
            isPhoto -> pl.barMode.engineBarMode
            !cfg.liveArmMode && cfg.theme.defaultBarMode == BarMode.SEC60 -> BarMode.BATTERY
            else -> cfg.theme.defaultBarMode
        }
        val hideSteps = if (isPhoto) !pl.showSteps else (!layout.hasStepsArea || !cfg.showStepsKcal)
        val hideKcal = if (isPhoto) !(pl.showSteps && pl.showKcal) else (!layout.hasStepsArea || !cfg.showStepsKcal || layout.singleStepsColumn)
        val hideDate = if (isPhoto) !pl.showDate else false
        val hideBattIcon = if (isPhoto) !pl.showBattery else false
        val hideLeadingZeros = isPhoto || cfg.theme.defaultHideLeadingZeros
        val hideBattNum = if (isPhoto) (!pl.showBattery || !pl.showBattPercent) else layout.hideBattNum
        val showWeather = if (isPhoto) pl.showWeather else cfg.showWeather
        val analogHands = !isPhoto && layout.analogHands
        val analogShowSec = analogHands && layout.analogShowSec && cfg.liveArmMode
        val hideTimeDigits = !isPhoto && layout.hideTimeDigits
        val blinkColon = !hideTimeDigits && layout.showColon && !layout.forceStaticColon && !isPhoto && (cfg.liveArmMode || barMode == BarMode.SEC60)

        // Avoid overlapping top-right Kcal when the user enables live weather on a legacy theme with steps/kcal
        val effectiveLayout = if (showWeather && !isPhoto && !cfg.theme.defaultShowWeather && !hideKcal && layout.kcalY < 48) {
            layout.copy(weatherX = 76, weatherY = 14, weatherSize = 24)
        } else {
            layout
        }

        val frames = LinkedHashMap<String, Bitmap>()

        val effectivePhotoLayout = if (isPhoto && cfg.customInkArgbOverride != null) {
            pl.copy(customInkArgb = cfg.customInkArgbOverride)
        } else {
            pl
        }
        val photoColors = if (isPhoto) effectivePhotoLayout.resolveColors(p) else null
        val themeInkOverride = if (!isPhoto && cfg.customInkArgbOverride != null) {
            PhotoLayoutConfig.colorsForInk(cfg.customInkArgbOverride)
        } else {
            null
        }
        val inkColor = photoColors?.ink ?: themeInkOverride?.ink ?: p.ink
        val coreColor = photoColors?.core ?: themeInkOverride?.core ?: p.inkCore
        val dropColor = photoColors?.shadow ?: themeInkOverride?.shadow ?: p.dropShadow
        val ghostColor = photoColors?.ghost ?: p.ghost
        val liveBarColor = photoColors?.accent ?: themeInkOverride?.accent ?: p.liveBarInk
        // High-contrast low-battery warning color (amber on red themes, crimson everywhere else)
        val warnColor = if (p.id.contains("red") || p.id.contains("crimson") || p.id.contains("firewall")) {
            0xFFF59E0B.toInt()
        } else {
            0xFFEF4444.toInt()
        }
        val animColor = when (activeAnim) {
            1 -> p.panelBase
            2 -> p.accentPrimary
            else -> liveBarColor
        }
        val defaultThemeDrop = cfg.theme != ThemeStyle.MINIMAL_NOTHING &&
            cfg.theme != ThemeStyle.EINK_PAPER &&
            cfg.theme != ThemeStyle.UKIYOE_ZEN &&
            cfg.theme != ThemeStyle.METRO_SWISS &&
            cfg.theme != ThemeStyle.FLIP_CLOCK &&
            cfg.theme != ThemeStyle.ART_DECO &&
            cfg.theme != ThemeStyle.MIL_COMPASS &&
            cfg.theme != ThemeStyle.NORDIC_MINIMAL &&
            cfg.theme != ThemeStyle.CHRONO_ATELIER &&
            cfg.theme != ThemeStyle.ULTRA_ECO_1HZ &&
            cfg.theme != ThemeStyle.SYNTH_OP1 &&
            cfg.theme != ThemeStyle.BOARDING_PASS &&
            cfg.theme != ThemeStyle.BRASIL_MODERN &&
            cfg.theme != ThemeStyle.MARATONA_PRO &&
            cfg.theme != ThemeStyle.BOTANICA_ZEN &&
            cfg.theme != ThemeStyle.BRAUN_INDUSTRIAL &&
            cfg.theme != ThemeStyle.BLUEPRINT_CAD &&
            cfg.theme != ThemeStyle.GAMEBOY_DMG &&
            cfg.theme != ThemeStyle.VINTAGE_GAZETTE
        val activeEffect = cfg.digitEffectOverride ?: if (isPhoto) pl.textEffect else null
        val useDrop = when (activeEffect) {
            PhotoLayoutConfig.TextEffect.SHADOW -> true
            PhotoLayoutConfig.TextEffect.OUTLINE, PhotoLayoutConfig.TextEffect.NONE -> false
            null -> defaultThemeDrop
        }
        val digitOutline: Int? = if (activeEffect == PhotoLayoutConfig.TextEffect.OUTLINE) {
            if (PhotoLayoutConfig.relativeLuma(inkColor) >= 115.0) 0xFF06080C.toInt() else 0xFFF8FAFC.toInt()
        } else {
            null
        }
        val customAnimRects = if (activeAnim != 0 && cfg.theme.customAnimRects.size == 5) {
            cfg.theme.customAnimRects
        } else {
            null
        }

        val bgPhoto = if (isGif) gifList.first() else cfg.customPhoto
        val bg = renderBackground(
            cfg = cfg,
            activeStyle = style,
            layoutMode = layoutMode,
            layout = layout,
            wdayMode = wdayMode,
            barMode = barMode,
            hideSteps = hideSteps,
            hideKcal = hideKcal,
            hideDate = hideDate,
            hideBattNum = hideBattNum,
            hideBattIcon = hideBattIcon,
            blinkColon = blinkColon,
            inkColor = inkColor,
            dropColor = dropColor,
            useDrop = useDrop,
            digitOutline = digitOutline,
            photoColors = photoColors,
            photoOverride = bgPhoto,
        )
        frames["dl15_bg"] = bg

        // Render additional animated GIF frames (wf_gif_1 .. wf_gif_N) with matching scrim & static separators.
        // In STAGE / FIT modes, crop frames 1..N-1 to the exact tight animated viewport so 12 frames fit under 500 KB!
        val vp = cfg.gifViewport
        val gifBgFrames = ArrayList<Bitmap>(if (isGif) gifList.size else 0)
        if (isGif) {
            gifBgFrames.add(bg)
            for (idx in 1 until gifList.size) {
                val frameBg = renderBackground(
                    cfg = cfg,
                    activeStyle = style,
                    layoutMode = layoutMode,
                    layout = layout,
                    wdayMode = wdayMode,
                    barMode = barMode,
                    hideSteps = hideSteps,
                    hideKcal = hideKcal,
                    hideDate = hideDate,
                    hideBattNum = hideBattNum,
                    hideBattIcon = hideBattIcon,
                    blinkColon = blinkColon,
                    inkColor = inkColor,
                    dropColor = dropColor,
                    useDrop = useDrop,
                    digitOutline = digitOutline,
                    photoColors = photoColors,
                    photoOverride = gifList[idx],
                )
                frames["wf_gif_$idx"] = if (vp.isFullScreen) {
                    frameBg
                } else {
                    Bitmap.createBitmap(
                        frameBg,
                        vp.x.coerceIn(0, 171),
                        vp.y.coerceIn(0, 319),
                        vp.width.coerceIn(4, 172 - vp.x.coerceIn(0, 171)),
                        vp.height.coerceIn(4, 320 - vp.y.coerceIn(0, 319)),
                    )
                }
                gifBgFrames.add(frameBg)
            }
        }

        val digitShadow = if (digitOutline == null && (useDrop || (!isPhoto && (style == DigitStyle.FLIP_CARD || style == DigitStyle.DECO_DOUBLE)))) dropColor else null
        for (d in 0..9) {
            if (!hideTimeDigits) {
                frames["dl15_time_$d"] = DigitRenderers.renderTimeDigit(
                    style = style,
                    digit = d,
                    ink = inkColor,
                    inkCore = coreColor,
                    shadow = digitShadow,
                    ghostAll = false,
                    width = effectiveLayout.timeW,
                    height = effectiveLayout.timeH,
                    outline = digitOutline,
                    customTypeface = customTf,
                )
            }
            frames["dl15_steps_$d"] = DigitRenderers.renderStepsDigit(
                style = style,
                digit = d,
                ink = inkColor,
                shadow = digitShadow,
                ghostAll = false,
                outline = digitOutline,
                customTypeface = customTf,
            )
            frames["dl15_date_$d"] = DigitRenderers.renderDateDigit(
                style = style,
                digit = d,
                ink = inkColor,
                shadow = digitShadow,
                ghostAll = false,
                outline = digitOutline,
                customTypeface = customTf,
            )
        }
        frames["dl15_date_10"] = renderDateSlash(inkColor, digitShadow)

        // Engine v4: 7 live weather condition icon sprites (Sun, Moon, Partly, Cloudy, Rain, Storm, Snow)
        if (showWeather) {
            val isDarkBg = if (isPhoto) {
                photoColors?.isLightInk != false
            } else {
                PhotoLayoutConfig.relativeLuma(p.panelBase) < 130.0
            }
            val requestedWxStyle = if (isPhoto) pl.weatherIconStyle else cfg.weatherIconStyle
            val resolvedWxStyle = requestedWxStyle.resolveFor(style)
            val resolvedWxColor = if (isPhoto) pl.weatherColorMode else cfg.weatherColorMode
            val wxShadow = if (digitOutline == null && useDrop && isPhoto) dropColor else null
            for (wxIdx in 0 until 7) {
                frames["wf_wx_$wxIdx"] = AnalogWeatherThemes.renderWeatherIcon(
                    index = wxIdx,
                    size = effectiveLayout.weatherSize,
                    darkBackground = isDarkBg,
                    iconStyle = resolvedWxStyle,
                    colorMode = resolvedWxColor,
                    inkArgb = inkColor,
                    inkCoreArgb = coreColor,
                    shadowArgb = wxShadow,
                    outlineArgb = digitOutline,
                )
            }
        }

        // Engine v4: Real rotating analog hands (vertical 12 o'clock sprites for lv_img_set_pivot/angle)
        if (analogHands) {
            val handKeys = arrayOf("wf_hand_h", "wf_hand_m", "wf_hand_s")
            for (hi in 0 until 3) {
                frames[handKeys[hi]] = AnalogWeatherThemes.renderAnalogHand(
                    theme = cfg.theme,
                    handIndex = hi,
                    width = effectiveLayout.handW[hi],
                    height = effectiveLayout.handH[hi],
                    pivotX = effectiveLayout.handPx[hi],
                    pivotY = effectiveLayout.handPy[hi],
                    palette = p,
                )
            }
        }

        // 7 themed PT-BR weekday sprites (DOM..SÁB) for Engine v3
        val wdayAccent = photoColors?.accent ?: themeInkOverride?.accent ?: p.accentPrimary
        for (dayIdx in 0..6) {
            frames["wf_wday_$dayIdx"] = DigitRenderers.renderWeekdaySprite(
                style = style,
                dayIndex = dayIdx,
                ink = inkColor,
                accent = wdayAccent,
                shadow = if (useDrop && digitOutline == null) dropColor else null,
                outline = digitOutline,
            )
        }

        for (lvl in 0..10) {
            frames["dl15_battery_icon_$lvl"] = renderBatteryIcon(cfg.theme, lvl, inkColor, digitShadow, ghostColor, warnColor)
        }

        val rawLblSteps = renderLabel(cfg.theme, "STEPS", 50, 20, 2, 14, inkColor, digitShadow, wdayAccent)
        val rawLblKcal = renderLabel(cfg.theme, "KCAL", 36, 20, 4, 16, inkColor, digitShadow, wdayAccent)
        val lblSteps = if (digitOutline != null) DigitRenderers.applyCrispOutline(rawLblSteps, digitOutline, 1) else rawLblSteps
        val lblKcal = if (digitOutline != null) DigitRenderers.applyCrispOutline(rawLblKcal, digitOutline, 1) else rawLblKcal
        frames["dl15_steps_en"] = lblSteps
        frames["dl15_steps_zh"] = lblSteps
        frames["dl15_kcal_en"] = lblKcal
        frames["dl15_kcal_zh"] = lblKcal

        // Compose pixel-exact 172x320 Studio preview matching Engine v3 on real hardware!
        val livePaint = Paint().apply { isAntiAlias = false; color = liveBarColor }

        fun composePreviewOnto(baseBg: Bitmap): Bitmap {
            val out = baseBg.copy(Bitmap.Config.ARGB_8888, true)
            val c = Canvas(out)

            if (!hideSteps) {
                val stepsStr = if (hideLeadingZeros) "8420" else "08420"
                val stepsBaseX = layout.stepsX + if (hideLeadingZeros) (5 - stepsStr.length) * 6 else 0
                stepsStr.forEachIndexed { idx, ch ->
                    c.drawBitmap(frames["dl15_steps_$ch"]!!, (stepsBaseX + idx * 12).toFloat(), layout.stepsY.toFloat(), null)
                }
                c.drawBitmap(lblSteps, layout.stepsLblX.toFloat(), layout.stepsLblY.toFloat(), null)
            }
            if (!hideKcal) {
                val kcalStr = if (hideLeadingZeros) "345" else "0345"
                val kcalBaseX = layout.kcalX + if (hideLeadingZeros) (4 - kcalStr.length) * 6 else 0
                kcalStr.forEachIndexed { idx, ch ->
                    c.drawBitmap(frames["dl15_steps_$ch"]!!, (kcalBaseX + idx * 12).toFloat(), layout.kcalY.toFloat(), null)
                }
                c.drawBitmap(lblKcal, layout.kcalLblX.toFloat(), layout.kcalLblY.toFloat(), null)
            }

            // Main time digits (10:35) — skipped in pure analog faces
            if (!hideTimeDigits) {
                "1035".forEachIndexed { i, ch ->
                    c.drawBitmap(frames["dl15_time_$ch"]!!, effectiveLayout.timeX[i].toFloat(), effectiveLayout.timeY[i].toFloat(), null)
                }
            }

            // Live weather icon preview (drawn below analog hands!)
            if (showWeather) {
                frames["wf_wx_0"]?.let { wxBmp ->
                    c.drawBitmap(wxBmp, effectiveLayout.weatherX.toFloat(), effectiveLayout.weatherY.toFloat(), null)
                }
            }

            // Real rotating analog hands preview (classic horological 10:10:28 pose!)
            if (analogHands) {
                val handPaint = Paint().apply { isAntiAlias = true; isFilterBitmap = true }
                val angles = floatArrayOf(305f, 60f, 168f) // 10:10:28
                val keys = arrayOf("wf_hand_h", "wf_hand_m", "wf_hand_s")
                val count = if (analogShowSec) 3 else 2
                for (hi in 0 until count) {
                    val hBmp = frames[keys[hi]] ?: continue
                    c.save()
                    c.rotate(angles[hi], effectiveLayout.analogCx.toFloat(), effectiveLayout.analogCy.toFloat())
                    c.drawBitmap(
                        hBmp,
                        (effectiveLayout.analogCx - effectiveLayout.handPx[hi]).toFloat(),
                        (effectiveLayout.analogCy - effectiveLayout.handPy[hi]).toFloat(),
                        handPaint,
                    )
                    c.restore()
                }
            }

            // Date (DD/MM -> 06/12, or MM/DD -> 12/06)
            if (!hideDate) {
                val dateDigits = if (dateDmy) "0612" else "1206"
                dateDigits.forEachIndexed { i, ch ->
                    c.drawBitmap(frames["dl15_date_$ch"]!!, layout.dateX[i].toFloat(), layout.dateYArr[i].toFloat(), null)
                }
            }

            // Battery % + Icon (85%)
            if (!hideBattNum) {
                val battStr = if (hideLeadingZeros) " 85" else "085"
                battStr.forEachIndexed { i, ch ->
                    if (ch != ' ') {
                        c.drawBitmap(frames["dl15_date_$ch"]!!, layout.battX[i].toFloat(), layout.battY.toFloat(), null)
                    }
                }
            }
            if (!hideBattIcon) {
                c.drawBitmap(frames["dl15_battery_icon_8"]!!, layout.battIconX.toFloat(), layout.battIconY.toFloat(), null)
            }

            // Progress bar preview (60s -> 7/15, Steps -> ~80%, Battery -> ~85%)
            if (barMode != BarMode.OFF && layout.barCount > 0) {
                val lit = when (barMode) {
                    BarMode.SEC60 -> (layout.barCount * 7) / 15
                    BarMode.STEPS_GOAL -> {
                        val goal = cfg.stepsGoal.coerceAtLeast(100)
                        if (8420 >= goal) layout.barCount else (8420 * layout.barCount) / goal
                    }
                    BarMode.BATTERY -> ((85 * layout.barCount) + 99) / 100
                    BarMode.OFF -> 0
                }.coerceIn(1, layout.barCount)
                for (i in 0 until lit) {
                    val bx = (layout.barX + i * layout.barDx).toFloat()
                    val by = (layout.barY + i * layout.barDy).toFloat()
                    c.drawRect(bx, by, bx + layout.barW, by + layout.barH, livePaint)
                }
            }

            // Weekday preview (Casio ruler OR themed PT-BR sprite "QUA")
            when (wdayMode) {
                WdayMode.CASIO_RULER -> {
                    c.drawBitmap(frames["dl15_date_2"]!!, layout.secX.toFloat(), layout.secY.toFloat(), null)
                    c.drawBitmap(frames["dl15_date_8"]!!, (layout.secX + 11).toFloat(), layout.secY.toFloat(), null)
                    val wx = (layout.wdayX + 3 * 12).toFloat()
                    c.drawRect(wx, layout.wdayY.toFloat(), wx + 9f, (layout.wdayY + 4).toFloat(), livePaint)
                    c.drawRect(layout.ind24X.toFloat(), layout.ind24Y.toFloat(), (layout.ind24X + 18).toFloat(), (layout.ind24Y + 4).toFloat(), livePaint)
                }
                WdayMode.PTBR_SPRITE -> {
                    c.drawBitmap(frames["wf_wday_3"]!!, layout.wdaySpriteX.toFloat(), layout.wdaySpriteY.toFloat(), null)
                }
                WdayMode.OFF -> Unit
            }

            // Blinking colon preview
            if (blinkColon) {
                c.drawRect(layout.colonX.toFloat(), layout.colonY0.toFloat(), (layout.colonX + layout.colonW).toFloat(), (layout.colonY0 + layout.colonH).toFloat(), livePaint)
                c.drawRect(layout.colonX.toFloat(), layout.colonY1.toFloat(), (layout.colonX + layout.colonW).toFloat(), (layout.colonY1 + layout.colonH).toFloat(), livePaint)
            }
            return out
        }

        val preview = composePreviewOnto(bg)
        val c = Canvas(preview)

        // Multi-frame live preview for animated GIFs!
        val previewFrames: List<Bitmap> = if (isGif) {
            buildList(gifBgFrames.size) {
                add(preview)
                for (idx in 1 until gifBgFrames.size) {
                    add(composePreviewOnto(gifBgFrames[idx]))
                }
            }
        } else {
            emptyList()
        }

        // Preview active native ARM animation frames (frame 0 = primary, previewAlt = frame 1 for Studio live preview!)
        var previewAlt: Bitmap? = null
        if (activeAnim != 0) {
            previewAlt = preview.copy(Bitmap.Config.ARGB_8888, true)
            val cAlt = Canvas(previewAlt)
            val hp = Paint().apply { isAntiAlias = false; this.style = Paint.Style.FILL }

            fun drawRectList(canvas: Canvas, rects: List<Dial15LiveHook.AnimRect>, indices: IntArray) {
                for (idx in indices) {
                    val r = rects[idx]
                    hp.color = if (r.useAnimColor) animColor else liveBarColor
                    canvas.drawRect(r.x.toFloat(), r.y.toFloat(), (r.x + r.w).toFloat(), (r.y + r.h).toFloat(), hp)
                }
            }

            if (activeAnim == 1) {
                val rects = customAnimRects ?: listOf(
                    Dial15LiveHook.AnimRect(42, 58, 20, 20, true),
                    Dial15LiveHook.AnimRect(110, 58, 20, 20, true),
                    Dial15LiveHook.AnimRect(44, 67, 16, 4, false),
                    Dial15LiveHook.AnimRect(112, 67, 16, 4, false),
                    Dial15LiveHook.AnimRect(76, 98, 20, 4, false),
                )
                drawRectList(c, rects, intArrayOf(4))
                drawRectList(cAlt, rects, intArrayOf(0, 1, 2, 3))
            } else if (activeAnim == 2) {
                val rects = customAnimRects ?: listOf(
                    Dial15LiveHook.AnimRect(54, 134, 10, 8, false),
                    Dial15LiveHook.AnimRect(108, 134, 10, 8, false),
                    Dial15LiveHook.AnimRect(58, 138, 8, 6, false),
                    Dial15LiveHook.AnimRect(106, 138, 8, 6, false),
                    Dial15LiveHook.AnimRect(128, 128, 12, 10, true),
                )
                drawRectList(c, rects, intArrayOf(0, 1, 4))
                drawRectList(cAlt, rects, intArrayOf(2, 3))
            }
        }

        frames["dl15_preview"] = Bitmap.createScaledBitmap(preview, 124, 222, true)
        return GeneratedPack(
            frames = frames,
            preview = preview,
            liveInkArgb = liveBarColor,
            animArgb = animColor,
            warnArgb = warnColor,
            layoutSpec = effectiveLayout,
            layoutMode = layoutMode,
            activeAnimMode = activeAnim,
            wdayMode = wdayMode,
            barMode = barMode,
            dateDmy = dateDmy,
            hideSteps = hideSteps,
            hideKcal = hideKcal,
            hideDate = hideDate,
            hideLeadingZeros = hideLeadingZeros,
            hideBattNum = hideBattNum,
            hideBattIcon = hideBattIcon,
            blinkColon = blinkColon,
            customAnimRects = customAnimRects,
            previewAlt = previewAlt,
            previewFrames = previewFrames,
            gifFrameCount = if (isGif) gifList.size else 0,
            gifPeriodMs = if (isGif) cfg.gifPeriodMs.coerceIn(GifFrameExtractor.MIN_PERIOD_MS, GifFrameExtractor.MAX_PERIOD_MS) else 0,
            gifViewport = vp,
            showWeather = showWeather,
            analogHands = analogHands,
            analogShowSec = analogShowSec,
            hideTimeDigits = hideTimeDigits,
        )
    }

    // =========================================================================
    // Bespoke Theme & Family Background Renderer
    // =========================================================================
    private fun renderBackground(
        cfg: Config,
        activeStyle: DigitStyle,
        layoutMode: WatchfaceThemes.LayoutMode,
        layout: WatchfaceThemes.ThemeLayoutSpec,
        wdayMode: WdayMode,
        barMode: BarMode,
        hideSteps: Boolean,
        hideKcal: Boolean,
        hideDate: Boolean,
        hideBattNum: Boolean,
        hideBattIcon: Boolean,
        blinkColon: Boolean,
        inkColor: Int,
        dropColor: Int,
        useDrop: Boolean,
        digitOutline: Int?,
        photoColors: PhotoLayoutConfig.ResolvedColors?,
        photoOverride: Bitmap? = cfg.customPhoto,
    ): Bitmap {
        val p = cfg.palette
        val theme = cfg.theme
        val bmp = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false }
        val isPhoto = photoOverride != null

        if (photoOverride != null) {
            if (photoOverride.width == 172 && photoOverride.height == 320) {
                canvas.drawBitmap(photoOverride, 0f, 0f, null)
            } else {
                GifFrameExtractor.renderFramedBitmap(
                    canvas,
                    photoOverride,
                    172,
                    320,
                    cfg.photoLayout.fitMode,
                    zoom = cfg.photoLayout.resolvedZoom(),
                    panX = cfg.photoLayout.resolvedPanX(),
                    panY = cfg.photoLayout.resolvedPanY(),
                    backdropArgb = cfg.photoLayout.resolveExplicitBackdropArgb(p),
                )
            }
            drawPhotoScrim(canvas, cfg.photoLayout, layout, photoColors, hideDate, hideBattIcon, hideSteps, hideKcal)

            // Photo/GIF optional progress bar unlit track (live segments painted by Engine v3 on top)
            if (barMode != BarMode.OFF && layout.barCount > 0) {
                val trackFill = if (photoColors?.isLightInk != false) 0x88111622.toInt() else 0x88E5E7EB.toInt()
                val trackStroke = digitOutline ?: if (photoColors?.isLightInk != false) 0xAA000000.toInt() else 0xAAFFFFFF.toInt()
                for (i in 0 until layout.barCount) {
                    val bx = (layout.barX + i * layout.barDx).toFloat()
                    val by = (layout.barY + i * layout.barDy).toFloat()
                    paint.style = Paint.Style.FILL; paint.color = trackFill
                    canvas.drawRect(bx, by, bx + layout.barW, by + layout.barH, paint)
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = trackStroke
                    canvas.drawRect(bx - 0.5f, by - 0.5f, bx + layout.barW + 0.5f, by + layout.barH + 0.5f, paint)
                }
                paint.style = Paint.Style.FILL
            }

            // Photo/GIF optional custom caption / signature
            val rawCaption = sanitizeCaption(cfg.photoLayout.captionText)
            if (rawCaption.isNotEmpty()) {
                val tw = textWidth(rawCaption, FONT_5X7)
                val tx = ((172 - tw) / 2).coerceIn(4, 168)
                val ty = cfg.photoLayout.resolvedCaptionY()
                drawPixelText(
                    bmp = bmp,
                    text = rawCaption,
                    x = tx,
                    y = ty,
                    color = inkColor,
                    font = FONT_5X7,
                    shadow = if (useDrop && digitOutline == null) dropColor else null,
                    outline = digitOutline,
                )
            }
        } else {
            canvas.drawColor(p.bgOuter)
            val handledBespoke = AnalogWeatherThemes.drawBackground(bmp, canvas, theme, p, cfg, barMode) ||
                MinimalEditorialThemes.drawBackground(bmp, canvas, theme, p, cfg, barMode, hideSteps) ||
                RetroLcdThemes.drawBackground(bmp, canvas, theme, p, cfg, hideSteps) ||
                StageArtThemes.drawBackground(bmp, canvas, theme, p, cfg) ||
                InstrumentTacticalThemes.drawBackground(bmp, canvas, theme, p, cfg, hideSteps) ||
                SignatureThemes.drawBackground(bmp, canvas, theme, p, cfg, barMode, hideSteps) ||
                CuratedAtelierThemes.drawBackground(bmp, canvas, theme, p, cfg, barMode, hideSteps)
            if (!handledBespoke) {
                when (layoutMode) {
                    WatchfaceThemes.LayoutMode.CLASSIC_SPLIT -> when (theme) {
                        ThemeStyle.RETRO_LCD -> drawRetroLcdFrame(bmp, canvas, p, cfg)
                        ThemeStyle.CRT_TERMINAL -> drawCrtTerminalFrame(bmp, canvas, p, cfg)
                        ThemeStyle.GSHOCK_TACTICAL -> drawGshockFrame(bmp, canvas, p, cfg)
                        ThemeStyle.VFD_NIXIE -> drawVfdNixieFrame(bmp, canvas, p, cfg)
                        ThemeStyle.APOLLO_DSKY -> drawApolloDskyFrame(bmp, canvas, p, cfg)
                        ThemeStyle.RAILWAY_CHRONO -> drawRailwayChronoFrame(bmp, canvas, p, cfg)
                        ThemeStyle.NORDIC_MINIMAL -> drawNordicMinimalFrame(bmp, canvas, p, cfg)
                        else -> drawRetroLcdFrame(bmp, canvas, p, cfg)
                    }
                    WatchfaceThemes.LayoutMode.STACKED_BIG -> drawStackedBigFrame(bmp, canvas, theme, p, cfg, hideSteps)
                    WatchfaceThemes.LayoutMode.TACHOMETER_TOP -> drawTachometerTopFrame(bmp, canvas, theme, p, cfg, hideSteps)
                    WatchfaceThemes.LayoutMode.CHARACTER_STAGE -> drawCharacterStageFrame(bmp, canvas, theme, p, cfg, hideSteps)
                    WatchfaceThemes.LayoutMode.ASYMMETRIC_EDITORIAL -> drawAsymmetricEditorialFrame(bmp, canvas, theme, p, cfg, barMode, hideSteps)
                    WatchfaceThemes.LayoutMode.PHOTO_CLEAN -> Unit
                }
            }

            // Draw Casio ruler OR modern progress bar track & caption
            drawLiveRowsBackground(bmp, canvas, theme, layoutMode, layout, wdayMode, barMode, p, cfg.showGhosts, cfg.stepsGoal)

            if (!handledBespoke && layoutMode == WatchfaceThemes.LayoutMode.CLASSIC_SPLIT) {
                paint.style = Paint.Style.FILL
                paint.color = p.rule
                canvas.drawLine(13f, 189f, 159f, 189f, paint)
                canvas.drawLine(13f, 286f, 159f, 286f, paint)
                canvas.drawLine(74f, 290f, 74f, 308f, paint)
            }
        }

        // Ghosted 88 segments at exact layout positions (skip when custom TTF font or photo/GIF is active)
        if (cfg.showGhosts && !isPhoto && theme.supportsGhosts && cfg.customTypeface == null) {
            if ((!hideSteps || !hideKcal) && !theme.defaultHideLeadingZeros) {
                val ghostStep = DigitRenderers.renderStepsDigit(activeStyle, 8, p.ghost, null, ghostAll = true)
                if (!hideSteps) {
                    for (i in 0 until 5) canvas.drawBitmap(ghostStep, (layout.stepsX + i * 12).toFloat(), layout.stepsY.toFloat(), null)
                }
                if (!hideKcal) {
                    for (i in 0 until 4) canvas.drawBitmap(ghostStep, (layout.kcalX + i * 12).toFloat(), layout.kcalY.toFloat(), null)
                }
            }
            val ghostTime = DigitRenderers.renderTimeDigit(
                activeStyle, 8, p.ghost, p.ghost, null, ghostAll = true, width = layout.timeW, height = layout.timeH,
            )
            for (i in 0 until 4) {
                canvas.drawBitmap(ghostTime, layout.timeX[i].toFloat(), layout.timeY[i].toFloat(), null)
            }
            val ghostDate = DigitRenderers.renderDateDigit(activeStyle, 8, p.ghost, null, ghostAll = true)
            for (i in 0 until 4) canvas.drawBitmap(ghostDate, layout.dateX[i].toFloat(), layout.dateYArr[i].toFloat(), null)
            if (!hideBattNum) {
                for (bx in layout.battX) canvas.drawBitmap(ghostDate, bx.toFloat(), layout.battY.toFloat(), null)
            }
        }

        // Colon ':' (only on horizontal-clock layouts!)
        if (layout.showColon) {
            for (cy in intArrayOf(layout.colonY0, layout.colonY1)) {
                if (blinkColon) {
                    paint.color = p.ghost
                    canvas.drawRect(layout.colonX.toFloat(), cy.toFloat(), (layout.colonX + layout.colonW).toFloat(), (cy + layout.colonH).toFloat(), paint)
                } else {
                    if (digitOutline != null) {
                        paint.color = digitOutline
                        canvas.drawRect((layout.colonX - 1).toFloat(), (cy - 1).toFloat(), (layout.colonX + layout.colonW + 1).toFloat(), (cy + layout.colonH + 1).toFloat(), paint)
                    } else if (useDrop) {
                        paint.color = dropColor
                        canvas.drawRect((layout.colonX + 2).toFloat(), (cy + 2).toFloat(), (layout.colonX + layout.colonW + 2).toFloat(), (cy + layout.colonH + 2).toFloat(), paint)
                    }
                    paint.color = inkColor
                    canvas.drawRect(layout.colonX.toFloat(), cy.toFloat(), (layout.colonX + layout.colonW).toFloat(), (cy + layout.colonH).toFloat(), paint)
                }
            }
        }

        // Date separator: '/' for horizontal DD/MM, subtle horizontal bar for stacked vertical DD/MM!
        if (!hideDate) {
            if (layout.dateYArr[0] == layout.dateYArr[2]) {
                val gapX = layout.dateX[1] + 10
                val dy0 = layout.dateYArr[0] + 1
                val slashPts = (0..9).map { k -> (gapX + 4 - k / 2) to (dy0 + k) }
                if (digitOutline != null) {
                    for ((sx, sy) in slashPts) {
                        for (oy in -1..1) {
                            for (ox in -1..2) {
                                val px = sx + ox; val py = sy + oy
                                if (px in 0 until 172 && py in 0 until 320) bmp.setPixel(px, py, digitOutline)
                            }
                        }
                    }
                } else if (useDrop) {
                    for ((sx, sy) in slashPts) {
                        if (sy + 1 < 320 && sx + 2 < 172) {
                            bmp.setPixel(sx + 1, sy + 1, dropColor)
                            bmp.setPixel(sx + 2, sy + 1, dropColor)
                        }
                    }
                }
                for ((sx, sy) in slashPts) {
                    if (sy < 320 && sx + 1 < 172) {
                        bmp.setPixel(sx, sy, inkColor)
                        bmp.setPixel(sx + 1, sy, inkColor)
                    }
                }
            } else {
                paint.style = Paint.Style.FILL; paint.color = photoColors?.accent ?: p.accentPrimary
                val sepY = (layout.dateYArr[0] + 16).toFloat()
                canvas.drawRect(layout.dateX[0].toFloat(), sepY, (layout.dateX[1] + 10).toFloat(), sepY + 1.5f, paint)
            }
        }

        // Battery '%' sign (only when numeric battery % is shown!)
        if (!hideBattNum) {
            val pctX = (layout.battX[2] + 13).coerceAtMost(164)
            val pctFont = if (layout.compactPctFont) FONT_3X5 else FONT_5X7
            drawPixelText(
                bmp,
                "%",
                pctX,
                layout.battY + 3,
                inkColor,
                pctFont,
                shadow = if (useDrop && digitOutline == null) dropColor else null,
                outline = digitOutline,
            )
        }

        return bmp
    }

    private fun drawPhotoScrim(
        canvas: Canvas,
        pl: PhotoLayoutConfig,
        layout: WatchfaceThemes.ThemeLayoutSpec,
        colors: PhotoLayoutConfig.ResolvedColors?,
        hideDate: Boolean,
        hideBattIcon: Boolean,
        hideSteps: Boolean,
        hideKcal: Boolean,
    ) {
        if (pl.scrimStyle == PhotoLayoutConfig.ScrimStyle.NONE) return
        val darkScrim = colors?.isLightInk != false
        val baseRgb = if (darkScrim) 0x0A0D12 else 0xF4F6F9
        val borderArgb = if (darkScrim) 0x55FFFFFF else 0x55111827

        val cx = pl.resolvedClockX().toFloat()
        val cy = pl.resolvedClockY().toFloat()
        val cw = pl.clockStyle.blockW.toFloat()
        val ch = pl.clockStyle.blockH.toFloat()

        if (pl.scrimStyle == PhotoLayoutConfig.ScrimStyle.GRADIENT) {
            val centerY = cy + ch / 2f
            val gradPaint = Paint().apply { isAntiAlias = true }
            when {
                centerY < 115f -> {
                    val endY = (cy + ch + 38f).coerceAtMost(320f)
                    gradPaint.shader = LinearGradient(
                        0f, 0f, 0f, endY,
                        intArrayOf((0xD8 shl 24) or baseRgb, (0xAA shl 24) or baseRgb, baseRgb),
                        floatArrayOf(0f, 0.72f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    canvas.drawRect(0f, 0f, 172f, endY, gradPaint)
                }
                centerY > 205f -> {
                    val startY = (cy - 32f).coerceAtLeast(0f)
                    gradPaint.shader = LinearGradient(
                        0f, startY, 0f, 320f,
                        intArrayOf(baseRgb, (0xB0 shl 24) or baseRgb, (0xE0 shl 24) or baseRgb),
                        floatArrayOf(0f, 0.28f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    canvas.drawRect(0f, startY, 172f, 320f, gradPaint)
                }
                else -> {
                    val topY = (cy - 26f).coerceAtLeast(0f)
                    val botY = (cy + ch + 26f).coerceAtMost(320f)
                    gradPaint.shader = LinearGradient(
                        0f, topY, 0f, botY,
                        intArrayOf(baseRgb, (0xB8 shl 24) or baseRgb, (0xB8 shl 24) or baseRgb, baseRgb),
                        floatArrayOf(0f, 0.22f, 0.78f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    canvas.drawRect(0f, topY, 172f, botY, gradPaint)
                }
            }
            // Also give bottom edge a light readability fade if Date/Battery/Steps sit near the bottom away from clock
            val hasBottomWidget = ((!hideDate || pl.showWday) && pl.resolvedDateY() >= 250) ||
                (!hideBattIcon && pl.resolvedBattY() >= 250) ||
                (!hideSteps && pl.resolvedStepsY() >= 210)
            if (hasBottomWidget && centerY <= 205f) {
                gradPaint.shader = LinearGradient(
                    0f, 250f, 0f, 320f,
                    intArrayOf(baseRgb, (0xCC shl 24) or baseRgb),
                    null,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 250f, 172f, 320f, gradPaint)
            }
            val hasTopWidget = ((!hideDate || pl.showWday) && pl.resolvedDateY() <= 45) ||
                (!hideBattIcon && pl.resolvedBattY() <= 45) ||
                (!hideSteps && pl.resolvedStepsY() <= 45)
            if (hasTopWidget && centerY >= 115f) {
                gradPaint.shader = LinearGradient(
                    0f, 0f, 0f, 64f,
                    intArrayOf((0xC8 shl 24) or baseRgb, baseRgb),
                    null,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, 172f, 64f, gradPaint)
            }
            return
        }

        // PhotoLayoutConfig.ScrimStyle.CARD: translucent glass card around the clock + compact pills for separate widgets
        val fillPaint = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL; color = (0xA8 shl 24) or baseRgb }
        val strokePaint = Paint().apply { isAntiAlias = true; style = Paint.Style.STROKE; strokeWidth = 1f; color = borderArgb }
        fun drawGlass(left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
            val r = RectF(left.coerceAtLeast(3f), top.coerceAtLeast(3f), right.coerceAtMost(169f), bottom.coerceAtMost(317f))
            canvas.drawRoundRect(r, radius, radius, fillPaint)
            canvas.drawRoundRect(r, radius, radius, strokePaint)
        }
        drawGlass(cx - 8f, cy - 8f, cx + cw + 8f, cy + ch + 8f, 14f)

        val clockRect = RectF(cx - 8f, cy - 8f, cx + cw + 8f, cy + ch + 8f)
        if (!hideDate || pl.showWday) {
            val dr = RectF(pl.resolvedDateX() - 6f, pl.resolvedDateY() - 4f, pl.resolvedDateX() + pl.dateBlockWidth() + 6f, pl.resolvedDateY() + 18f)
            if (!RectF.intersects(clockRect, dr)) drawGlass(dr.left, dr.top, dr.right, dr.bottom, 8f)
        }
        if (!hideBattIcon) {
            val br = RectF(pl.resolvedBattX() - 5f, pl.resolvedBattY() - 4f, pl.resolvedBattX() + pl.battBlockWidth() + 5f, pl.resolvedBattY() + 18f)
            if (!RectF.intersects(clockRect, br)) drawGlass(br.left, br.top, br.right, br.bottom, 8f)
        }
        if (!hideSteps) {
            val sr = if (!hideKcal) {
                RectF(8f, layout.stepsY - 5f, 164f, layout.stepsY + 49f)
            } else {
                RectF(layout.stepsX - 6f, layout.stepsY - 5f, layout.stepsX + 66f, layout.stepsY + 49f)
            }
            if (!RectF.intersects(clockRect, sr)) drawGlass(sr.left, sr.top, sr.right, sr.bottom, 10f)
        }
    }

    private fun drawLiveRowsBackground(
        bmp: Bitmap,
        canvas: Canvas,
        theme: ThemeStyle,
        layoutMode: WatchfaceThemes.LayoutMode,
        layout: WatchfaceThemes.ThemeLayoutSpec,
        wdayMode: WdayMode,
        barMode: BarMode,
        p: ColorPalette,
        showGhosts: Boolean,
        stepsGoal: Int = 8000,
    ) {
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }

        // Casio D S T Q Q S S + 24H + SEC ruler (ONLY when wdayMode == CASIO_RULER!)
        if (wdayMode == WdayMode.CASIO_RULER) {
            val wy = layout.wdayY
            val days = charArrayOf('D', 'S', 'T', 'Q', 'Q', 'S', 'S')
            for (d in days.indices) {
                val bx = layout.wdayX + d * 12
                drawPixelText(bmp, days[d].toString(), bx + 2, wy - 11, p.ink, FONT_5X7, spacing = 0)
                paint.color = p.ghost
                canvas.drawRect(bx.toFloat(), wy.toFloat(), (bx + 9).toFloat(), (wy + 4).toFloat(), paint)
            }
            drawPixelText(bmp, "24H", layout.ind24X + 3, layout.ind24Y - 9, p.accentSecondary, FONT_3X5)
            paint.color = p.ghost
            canvas.drawRect(layout.ind24X.toFloat(), layout.ind24Y.toFloat(), (layout.ind24X + 18).toFloat(), (layout.ind24Y + 4).toFloat(), paint)
            if (showGhosts) {
                val ghostSec = DigitRenderers.renderDateDigit(theme.digitStyle, 8, p.ghost, null, ghostAll = true)
                canvas.drawBitmap(ghostSec, layout.secX.toFloat(), layout.secY.toFloat(), null)
                canvas.drawBitmap(ghostSec, (layout.secX + 11).toFloat(), layout.secY.toFloat(), null)
            }
        } else if (wdayMode == WdayMode.PTBR_SPRITE && barMode != BarMode.OFF && layout.showBarCaption) {
            // Clean non-Casio status caption on right of weekday sprite (e.g. "META 8K" or "BAT · 1HZ")
            val tag = when (barMode) {
                BarMode.STEPS_GOAL -> {
                    val g = stepsGoal.coerceIn(1000, 50000)
                    if (g % 1000 == 0) "META ${g / 1000}K" else "META ${g / 1000}.${(g % 1000) / 100}K"
                }
                BarMode.BATTERY -> "BAT · 1HZ"
                BarMode.SEC60 -> "CHRONO 60S"
                BarMode.OFF -> ""
            }
            if (tag.isNotEmpty()) {
                val tw = textWidth(tag, FONT_3X5)
                drawPixelText(bmp, tag, (156 - tw).coerceAtLeast(62), layout.wdaySpriteY + 4, p.accentSecondary, FONT_3X5)
            }
        }

        // Unified Progress Bar unlit track (horizontal OR vertical!)
        if (barMode != BarMode.OFF && layout.barCount > 0) {
            val isHorizontal = layout.barDy == 0
            val showScale = isHorizontal && barMode == BarMode.SEC60 && theme == ThemeStyle.RETRO_LCD
            if (showScale) {
                for ((idx, lbl) in listOf(0 to "0", 3 to "15", 7 to "30", 11 to "45", 14 to "60")) {
                    val bx = layout.barX + idx * layout.barDx + layout.barW / 2
                    val lblColor = if (theme == ThemeStyle.RACING_DASH && idx >= 11) p.accentPrimary else p.rule
                    drawPixelText(bmp, lbl, bx - textWidth(lbl, FONT_3X5) / 2, layout.barY - 8, lblColor, FONT_3X5)
                }
            }
            for (i in 0 until layout.barCount) {
                val bx = (layout.barX + i * layout.barDx).toFloat()
                val by = (layout.barY + i * layout.barDy).toFloat()
                paint.color = p.ghost
                canvas.drawRect(bx, by, bx + layout.barW, by + layout.barH, paint)
                if (isHorizontal) {
                    paint.color = when {
                        theme == ThemeStyle.RACING_DASH && i >= 11 -> p.accentPrimary
                        theme == ThemeStyle.AVIATION_COCKPIT && i % 3 == 0 -> p.accentSecondary
                        else -> p.rule
                    }
                    val tickH = if (i == 0 || i == 4 || i == 7 || i == 11 || i == 14) 3 else 2
                    val tx = bx + layout.barW / 2f
                    canvas.drawLine(tx, by + layout.barH + 1f, tx, by + layout.barH + 1f + tickH, paint)
                }
            }
        }
    }

    // =========================================================================
    // LAYOUT #2: STACKED_BIG (XXL 48x82 Digits! Nothing, E-Ink, Comic, Flip, Art Deco, Matrix, Arcade, Ultra Eco 1Hz)
    // =========================================================================
    private fun drawStackedBigFrame(
        bmp: Bitmap,
        canvas: Canvas,
        theme: ThemeStyle,
        p: ColorPalette,
        cfg: Config,
        hideSteps: Boolean,
    ) {
        val paint = Paint().apply { isAntiAlias = false }
        when (theme) {
            ThemeStyle.ULTRA_ECO_1HZ -> {
                // Pure high-contrast 1 Hz autonomy layout — zero visual clutter, crisp hairline rules
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(0f, 0f, 172f, 320f, paint)
                paint.color = p.panelBorder
                canvas.drawLine(14f, 30f, 158f, 30f, paint)
                canvas.drawLine(14f, 214f, 158f, 214f, paint)
                paint.color = p.accentPrimary
                canvas.drawRect(14f, 30f, 38f, 32f, paint)
                canvas.drawRect(134f, 214f, 158f, 216f, paint)
                if (!hideSteps) {
                    paint.color = p.rule
                    canvas.drawLine(92f, 264f, 92f, 309f, paint)
                }
            }
            ThemeStyle.MINIMAL_NOTHING -> {
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 5f, 166f, 28f), 10f, 10f, paint)
                canvas.drawRoundRect(RectF(6f, 32f, 166f, 211f), 16f, 16f, paint)
                canvas.drawRoundRect(RectF(6f, 215f, 166f, 315f), 14f, 14f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 32f, 166f, 211f), 16f, 16f, paint)
                canvas.drawRoundRect(RectF(6f, 215f, 166f, 315f), 14f, 14f, paint)
                // Signature red Nothing LED dot + vertical micro dot ladder cleanly outside XXL x=34..138
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawCircle(19f, 74f, 4.5f, paint)
                paint.color = p.rule
                for (y in 92..182 step 10) canvas.drawCircle(19f, y.toFloat(), 1.4f, paint)
                for (x in 38..134 step 6) canvas.drawCircle(x.toFloat(), 117f, 1.1f, paint)
                if (!hideSteps) {
                    for (y in 266..307 step 6) canvas.drawCircle(92f, y.toFloat(), 1.2f, paint)
                }
            }
            ThemeStyle.EINK_PAPER -> {
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(4f, 4f, 168f, 316f, paint)
                paint.color = p.accentPrimary
                canvas.drawRect(8f, 34f, 18f, 198f, paint)
                paint.color = p.bannerBg
                canvas.drawRect(8f, 198f, 164f, 210f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRect(6f, 5f, 166f, 28f, paint)
                canvas.drawRect(6f, 32f, 166f, 211f, paint)
                canvas.drawRect(6f, 215f, 166f, 315f, paint)
                paint.strokeWidth = 1f
                if (!hideSteps) {
                    paint.style = Paint.Style.FILL; paint.color = p.panelBorder
                    canvas.drawRect(91f, 262f, 93f, 313f, paint)
                }
            }
            ThemeStyle.COMIC_POP -> {
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(6f, 5f, 166f, 28f, paint)
                canvas.drawRect(6f, 32f, 166f, 211f, paint)
                canvas.drawRect(6f, 215f, 166f, 315f, paint)
                // Crisp Ben-Day halftone columns cleanly flanking XXL x=34..138
                paint.color = p.accentSecondary
                for (dy in 42..190 step 8) {
                    canvas.drawCircle(15f, dy.toFloat(), 2.1f, paint)
                    canvas.drawCircle(23f, (dy + 4).toFloat(), 1.5f, paint)
                    canvas.drawCircle(157f, dy.toFloat(), 2.1f, paint)
                    canvas.drawCircle(149f, (dy + 4).toFloat(), 1.5f, paint)
                }
                paint.color = p.bannerBg
                canvas.drawRect(6f, 197f, 166f, 211f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f; paint.color = p.panelBorder
                canvas.drawRect(6f, 5f, 166f, 28f, paint)
                canvas.drawRect(6f, 32f, 166f, 211f, paint)
                canvas.drawRect(6f, 215f, 166f, 315f, paint)
                paint.strokeWidth = 1f
                if (!hideSteps) {
                    paint.style = Paint.Style.FILL; paint.color = p.panelBorder
                    canvas.drawRect(91f, 262f, 94f, 315f, paint)
                }
            }
            ThemeStyle.FLIP_CLOCK -> {
                // Braun / Airport industrial split-flap XXL tiles (54x78px cards behind 48x82 XXL numerals!)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 5f, 166f, 28f), 8f, 8f, paint)
                canvas.drawRoundRect(RectF(6f, 32f, 166f, 211f), 10f, 10f, paint)
                canvas.drawRoundRect(RectF(6f, 215f, 166f, 315f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 5f, 166f, 28f), 8f, 8f, paint)
                canvas.drawRoundRect(RectF(6f, 32f, 166f, 211f), 10f, 10f, paint)
                canvas.drawRoundRect(RectF(6f, 215f, 166f, 315f), 10f, 10f, paint)
                for (rowY in intArrayOf(36, 118)) {
                    for (colX in intArrayOf(31, 87)) {
                        paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                        canvas.drawRoundRect(RectF(colX.toFloat(), (rowY + 1).toFloat(), (colX + 54).toFloat(), (rowY + 79).toFloat()), 6f, 6f, paint)
                        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                        canvas.drawRoundRect(RectF(colX.toFloat(), (rowY + 1).toFloat(), (colX + 54).toFloat(), (rowY + 79).toFloat()), 6f, 6f, paint)
                        paint.style = Paint.Style.FILL; paint.color = p.dropShadow
                        canvas.drawRect((colX + 1).toFloat(), (rowY + 38).toFloat(), (colX + 53).toFloat(), (rowY + 41).toFloat(), paint)
                        paint.color = p.rule
                        canvas.drawRect((colX - 2).toFloat(), (rowY + 37).toFloat(), (colX + 2).toFloat(), (rowY + 42).toFloat(), paint)
                        canvas.drawRect((colX + 52).toFloat(), (rowY + 37).toFloat(), (colX + 56).toFloat(), (rowY + 42).toFloat(), paint)
                    }
                }
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawRect(13f, 40f, 18f, 58f, paint)
                paint.color = p.rule
                canvas.drawRect(13f, 64f, 18f, 190f, paint)
                canvas.drawRect(154f, 40f, 159f, 190f, paint)
                paint.color = p.bannerBg
                canvas.drawRoundRect(RectF(36f, 198f, 136f, 209f), 4f, 4f, paint)
                if (!hideSteps) {
                    paint.color = p.rule
                    canvas.drawLine(92f, 264f, 92f, 309f, paint)
                }
            }
            ThemeStyle.ART_DECO -> {
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(6f, 5f, 166f, 28f, paint)
                canvas.drawRect(6f, 32f, 166f, 211f, paint)
                canvas.drawRect(6f, 215f, 166f, 315f, paint)
                // Gilded Deco flutes cleanly framing XXL x=34..138
                paint.color = p.rule
                for (px in floatArrayOf(13f, 19f, 151f, 157f)) {
                    canvas.drawRect(px, 40f, px + 2f, 192f, paint)
                }
                paint.color = p.accentPrimary
                for (y in intArrayOf(48, 88, 116, 144, 184)) {
                    canvas.drawRect(11f, y.toFloat(), 24f, (y + 2).toFloat(), paint)
                    canvas.drawRect(148f, y.toFloat(), 161f, (y + 2).toFloat(), paint)
                }
                canvas.drawRect(36f, 116f, 136f, 118f, paint)
                canvas.drawRect(83f, 114f, 89f, 120f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRect(6f, 5f, 166f, 28f, paint)
                canvas.drawRect(6f, 32f, 166f, 211f, paint)
                canvas.drawRect(10f, 36f, 162f, 196f, paint)
                canvas.drawRect(6f, 215f, 166f, 315f, paint)
                paint.strokeWidth = 1f
                paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                canvas.drawRect(24f, 198f, 148f, 210f, paint)
                if (!hideSteps) {
                    paint.color = p.rule
                    canvas.drawLine(92f, 264f, 92f, 309f, paint)
                }
            }
            ThemeStyle.RAILWAY_CHRONO -> {
                // Grand Central brass railway chronometer with XXL 48x82 numerals, minute track & side rivets!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(6f, 5f, 166f, 28f), 8f, 8f, paint)
                canvas.drawRoundRect(RectF(6f, 32f, 166f, 211f), 10f, 10f, paint)
                canvas.drawRoundRect(RectF(6f, 215f, 166f, 315f), 10f, 10f, paint)
                // Railway minute-track ticks along top & bottom edges of XXL dial
                paint.color = p.rule
                for (rx in 14..158 step 6) {
                    val h = if ((rx - 14) % 18 == 0) 4f else 2f
                    canvas.drawRect(rx.toFloat(), 34f, (rx + 1).toFloat(), 34f + h, paint)
                }
                // Engraved brass side rails + station rivets flanking XXL x=34..138
                paint.color = p.accentSecondary
                for (ry in floatArrayOf(58f, 117f, 174f)) {
                    canvas.drawCircle(16f, ry, 2.5f, paint)
                    canvas.drawCircle(156f, ry, 2.5f, paint)
                }
                paint.color = p.rule
                canvas.drawLine(36f, 117f, 136f, 117f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(6f, 5f, 166f, 28f), 8f, 8f, paint)
                canvas.drawRoundRect(RectF(6f, 32f, 166f, 211f), 10f, 10f, paint)
                canvas.drawRoundRect(RectF(6f, 215f, 166f, 315f), 10f, 10f, paint)
                paint.strokeWidth = 1f
                paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                canvas.drawRoundRect(RectF(26f, 198f, 146f, 210f), 4f, 4f, paint)
                if (!hideSteps) {
                    paint.color = p.rule
                    canvas.drawLine(92f, 264f, 92f, 309f, paint)
                }
            }
            ThemeStyle.MATRIX_RAIN -> {
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(6f, 5f, 166f, 28f, paint)
                canvas.drawRect(6f, 32f, 166f, 211f, paint)
                canvas.drawRect(6f, 215f, 166f, 315f, paint)
                val cols = listOf(12 to 44, 20 to 62, 27 to 48, 141 to 52, 149 to 42, 157 to 68)
                for ((cx, startY) in cols) {
                    var gy = startY
                    var step = 0
                    while (gy < 192) {
                        paint.color = when {
                            gy >= 178 -> p.inkCore
                            step % 3 == 0 -> p.accentPrimary
                            else -> p.rule
                        }
                        canvas.drawRect(cx.toFloat(), gy.toFloat(), (cx + 4).toFloat(), (gy + 5).toFloat(), paint)
                        gy += 8; step++
                    }
                }
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(6f, 5f, 166f, 28f, paint)
                canvas.drawRect(6f, 32f, 166f, 211f, paint)
                canvas.drawRect(6f, 215f, 166f, 315f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                canvas.drawRect(10f, 198f, 162f, 210f, paint)
                if (!hideSteps) {
                    paint.color = p.rule
                    canvas.drawLine(92f, 264f, 92f, 309f, paint)
                }
            }
            else -> {
                drawPixelBox(canvas, 6, 5, 166, 28, p.panelBase, p.panelBorder, p.accentPrimary)
                drawPixelBox(canvas, 6, 32, 166, 211, p.panelBase, p.panelBorder, p.accentSecondary)
                drawPixelBox(canvas, 6, 215, 166, 315, p.panelBase, p.panelBorder, p.accentPrimary)
                paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                canvas.drawRect(10f, 197f, 162f, 208f, paint)
                if (!hideSteps) {
                    paint.color = p.accentSecondary
                    for (y in 266..307 step 6) canvas.drawRect(91f, y.toFloat(), 93f, (y + 2).toFloat(), paint)
                }
            }
        }
        val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { theme.defaultTitle }
        val tw = textWidth(cleanTitle, FONT_3X5, spacing = 1)
        val titleCol = if (theme == ThemeStyle.MINIMAL_NOTHING || theme == ThemeStyle.ULTRA_ECO_1HZ) p.accentSecondary else p.bannerText
        drawPixelText(bmp, cleanTitle, (172 - tw) / 2, 201, titleCol, FONT_3X5, spacing = 1)

        // When steps/kcal are hidden in minimalist mode, draw a serene centered subtitle signature in the bottom breathing space!
        if (hideSteps) {
            val cleanSub = cfg.subtitle.trim().uppercase().take(20).ifBlank { theme.defaultSubtitle }
            if (cleanSub.isNotEmpty()) {
                val sw = textWidth(cleanSub, FONT_3X5, spacing = 1)
                drawPixelText(bmp, cleanSub, (172 - sw) / 2, 280, p.accentSecondary, FONT_3X5, spacing = 1)
            }
            paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
            canvas.drawRect(66f, 294f, 106f, 296f, paint)
        }
    }

    // =========================================================================
    // LAYOUT #3: TACHOMETER_TOP (Motorsport, Cockpit, Cyber HUD, Portal Sci-Fi, Mil Compass, Vaporwave 95)
    // =========================================================================
    private fun drawTachometerTopFrame(
        bmp: Bitmap,
        canvas: Canvas,
        theme: ThemeStyle,
        p: ColorPalette,
        cfg: Config,
        hideSteps: Boolean,
    ) {
        val paint = Paint().apply { isAntiAlias = false }
        if (theme == ThemeStyle.VAPORWAVE_95) {
            // Smooth 255-color pastel sunset gradient backdrop!
            val sky = Paint().apply {
                isAntiAlias = true
                shader = LinearGradient(
                    0f, 0f, 0f, 320f,
                    intArrayOf(p.bgOuter, p.panelAlt, p.accentSecondary, p.bgOuter),
                    floatArrayOf(0f, 0.35f, 0.65f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, 172f, 320f, sky)
        } else if (theme == ThemeStyle.CYBER_HUD) {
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
            ThemeStyle.METRO_SWISS -> {
                // Vignelli / Metrô SP / Tokyo / SBB transit signage banner with line bullets & arrow!
                paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                canvas.drawRect(6f, 162f, 166f, 200f, paint)
                paint.color = p.panelBorder
                canvas.drawRect(6f, 162f, 166f, 164f, paint)
                canvas.drawRect(6f, 198f, 166f, 200f, paint)
                // Signature transit line colored dots on left
                val bullets = if (p.id == "metro_sp") {
                    intArrayOf(0xFF38BDF8.toInt(), 0xFF00B140.toInt(), 0xFFEE2E24.toInt(), 0xFFFACC15.toInt())
                } else {
                    intArrayOf(p.accentPrimary, p.accentSecondary, p.bannerText)
                }
                bullets.forEachIndexed { idx, col ->
                    paint.color = col
                    canvas.drawCircle(14f + idx * 8.5f, 181f, 3.2f, paint)
                }
                // Crisp Swiss directional arrow on right (->)
                paint.color = p.bannerText
                canvas.drawRect(142f, 180f, 156f, 182f, paint)
                canvas.drawRect(152f, 177f, 155f, 179f, paint)
                canvas.drawRect(154f, 178f, 157f, 184f, paint)
                canvas.drawRect(152f, 183f, 155f, 185f, paint)
            }
            ThemeStyle.MIL_COMPASS -> {
                // Tactical Field Compass Bearing Tape (W · NW · N · NE · E) with red lubber needle!
                paint.style = Paint.Style.FILL; paint.color = p.bannerBg
                canvas.drawRect(6f, 162f, 166f, 200f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(6f, 162f, 166f, 200f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.rule
                for (tx in 14..158 step 6) {
                    val h = if ((tx - 14) % 24 == 0) 6f else 3f
                    canvas.drawRect(tx.toFloat(), 164f, (tx + 1).toFloat(), 164f + h, paint)
                }
                // Center red lubber triangle pointer at x=86
                paint.color = p.accentPrimary
                canvas.drawRect(83f, 163f, 89f, 166f, paint)
                canvas.drawRect(85f, 166f, 87f, 170f, paint)
                for ((cx, lbl) in listOf(14 to "W", 44 to "NW", 83 to "N", 118 to "NE", 154 to "E")) {
                    val col = if (lbl == "N") p.accentPrimary else p.accentSecondary
                    drawPixelText(bmp, lbl, cx, 171, col, FONT_3X5)
                }
            }
            ThemeStyle.VAPORWAVE_95 -> {
                // Retro 1995 Window Chrome titlebar ([_][□][X]) + pastel checkerboard stripe!
                paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                canvas.drawRect(6f, 162f, 166f, 200f, paint)
                // Classic blue/pink active window titlebar along top of banner (y=162..176)
                paint.color = p.bannerBg
                canvas.drawRect(7f, 163f, 165f, 176f, paint)
                // Mini 3D window buttons [_][□][X] on top-right
                for (bx in floatArrayOf(133f, 144f, 155f)) {
                    paint.color = p.panelBase
                    canvas.drawRect(bx, 165f, bx + 8f, 174f, paint)
                    paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                    canvas.drawRect(bx, 165f, bx + 8f, 174f, paint)
                    paint.style = Paint.Style.FILL
                }
                // Pastel Vaporwave checkerboard ribbon along bottom (y=192..200)
                for (i in 0 until 20) {
                    paint.color = if (i % 2 == 0) p.accentSecondary else p.panelBase
                    canvas.drawRect(6f + i * 8f, 192f, 14f + i * 8f, 196f, paint)
                    paint.color = if (i % 2 == 0) p.panelBase else p.accentSecondary
                    canvas.drawRect(6f + i * 8f, 196f, 14f + i * 8f, 200f, paint)
                }
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRect(6f, 162f, 166f, 200f, paint)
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
        when (theme) {
            ThemeStyle.MIL_COMPASS -> {
                val cleanSub = cfg.subtitle.trim().uppercase().take(20).ifBlank { theme.defaultSubtitle }
                drawPixelText(bmp, cleanSub, (172 - textWidth(cleanSub, FONT_3X5)) / 2, 187, p.bannerText, FONT_3X5)
            }
            ThemeStyle.VAPORWAVE_95 -> {
                val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { theme.defaultTitle }
                val cleanSub = cfg.subtitle.trim().uppercase().take(18).ifBlank { theme.defaultSubtitle }
                drawPixelText(bmp, cleanTitle, 12, 167, p.bannerText, FONT_3X5)
                drawPixelText(bmp, cleanSub, (172 - textWidth(cleanSub, FONT_3X5)) / 2, 181, p.panelBorder, FONT_3X5)
            }
            else -> drawBannerTextAt(bmp, p, cfg, titleY = 171, subY = 185)
        }

        // Telemetry dividers in bottom deck (y=206..314)
        paint.style = Paint.Style.FILL; paint.color = p.rule
        if (!hideSteps) {
            canvas.drawLine(92f, 214f, 92f, 274f, paint)
        }
        canvas.drawLine(13f, 286f, 159f, 286f, paint)
        canvas.drawLine(74f, 290f, 74f, 308f, paint)
    }

    // =========================================================================
    // LAYOUT #4: CHARACTER_STAGE (Compact 28x60 Top Clock + Giant 118px Art Stage + 255-Color Gradients!)
    // =========================================================================
    private fun drawCharacterStageFrame(
        bmp: Bitmap,
        canvas: Canvas,
        theme: ThemeStyle,
        p: ColorPalette,
        cfg: Config,
        hideSteps: Boolean,
    ) {
        val paint = Paint().apply { isAntiAlias = false }
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(2f, 2f, 170f, 318f), 22f, 22f, paint)
        paint.strokeWidth = 1f

        // Compact top clock window (y=6..94) + Bottom telemetry window (y=218..315)
        paint.style = Paint.Style.FILL; paint.color = p.panelBase
        canvas.drawRoundRect(RectF(8f, 6f, 164f, 94f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(8f, 218f, 164f, 315f), 10f, 10f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(8f, 6f, 164f, 94f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(8f, 218f, 164f, 315f), 10f, 10f, paint)
        paint.strokeWidth = 1f
        paint.style = Paint.Style.FILL; paint.color = p.rule
        canvas.drawLine(14f, 26f, 158f, 26f, paint)
        if (!hideSteps) {
            canvas.drawLine(92f, 258f, 92f, 309f, paint)
        } else {
            val cleanSub = cfg.subtitle.trim().uppercase().take(20).ifBlank { theme.defaultSubtitle }
            if (cleanSub.isNotEmpty()) {
                val sw = textWidth(cleanSub, FONT_3X5, spacing = 1)
                drawPixelText(bmp, cleanSub, (172 - sw) / 2, 276, p.accentSecondary, FONT_3X5, spacing = 1)
            }
            paint.color = p.accentPrimary
            canvas.drawRect(66f, 290f, 106f, 292f, paint)
        }

        // Subtle atmospheric stage canopy backdrop in the expanded 118px stage (y=98..214)
        paint.style = Paint.Style.FILL; paint.color = p.panelAlt
        canvas.drawRoundRect(RectF(10f, 98f, 162f, 114f), 6f, 6f, paint)
        val stageHeader = cfg.title.trim().uppercase().take(14).ifBlank { theme.defaultTitle }
        drawPixelText(bmp, stageHeader, (172 - textWidth(stageHeader, FONT_3X5, spacing = 1)) / 2, 103, p.accentSecondary, FONT_3X5, spacing = 1)

        when (theme) {
            ThemeStyle.POCKET_BOT -> {
                // GIANT POCKET BOT FACE SCREEN (y=113..183) + Handheld Console Controls (y=187..211)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 183f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 183f), 10f, 10f, paint)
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

                // Handheld console controls strip below face (y=187..211): Gold D-pad + Title + Toy Buttons!
                paint.color = p.bannerBg
                canvas.drawRoundRect(RectF(10f, 187f, 162f, 211f), 6f, 6f, paint)
                paint.color = p.accentSecondary
                canvas.drawRect(23f, 191f, 29f, 207f, paint)
                canvas.drawRect(18f, 196f, 34f, 202f, paint)
                paint.color = p.accentPrimary
                canvas.drawCircle(148f, 195f, 4.5f, paint)
                paint.color = p.accentSecondary
                canvas.drawCircle(136f, 202f, 3.8f, paint)
                val cleanTitle = cfg.title.trim().uppercase().take(10).ifBlank { theme.defaultTitle }
                drawPixelText(bmp, cleanTitle, (172 - textWidth(cleanTitle, FONT_5X7)) / 2, 195, p.bannerText, FONT_5X7)
            }
            ThemeStyle.CASSETTE_80S -> {
                // Retro 80s Compact Cassette Deck (y=113..211) with dual spinning reels & striped label!
                paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 8f, 8f, paint)
                paint.strokeWidth = 1f
                // 4 tiny corner screws
                paint.style = Paint.Style.FILL; paint.color = p.rule
                for ((sx, sy) in listOf(16f to 119f, 156f to 119f, 16f to 205f, 156f to 205f)) {
                    canvas.drawCircle(sx, sy, 2f, paint)
                }
                // Paper cassette top label (x=18..154, y=117..138) + accent color tape stripe
                paint.color = p.bannerBg
                canvas.drawRoundRect(RectF(20f, 117f, 152f, 138f), 3f, 3f, paint)
                paint.color = p.accentPrimary
                canvas.drawRect(20f, 132f, 152f, 135f, paint)
                paint.color = p.accentSecondary
                canvas.drawRect(20f, 135f, 152f, 138f, paint)
                val cleanTitle = cfg.title.trim().uppercase().take(10).ifBlank { theme.defaultTitle }
                drawPixelText(bmp, "A", 24, 122, p.accentPrimary, FONT_5X7)
                drawPixelText(bmp, cleanTitle, (172 - textWidth(cleanTitle, FONT_5X7)) / 2, 122, p.bannerText, FONT_5X7)
                // Recessed transparent center tape window (x=24..148, y=142..178)
                paint.color = p.bgOuter
                canvas.drawRoundRect(RectF(24f, 142f, 148f, 178f), 6f, 6f, paint)
                // Magnetic tape ribbon connecting left & right spools
                paint.color = p.panelBase
                canvas.drawRect(52f, 148f, 120f, 172f, paint)
                paint.color = p.rule
                canvas.drawLine(52f, 154f, 120f, 154f, paint)
                canvas.drawLine(52f, 166f, 120f, 166f, paint)
                // Left & right spoked tape reels at (52, 160) & (120, 160) — aligned with ARM customAnimRects!
                for (rx in floatArrayOf(52f, 120f)) {
                    paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                    canvas.drawCircle(rx, 160f, 14f, paint)
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                    canvas.drawCircle(rx, 160f, 13f, paint)
                    paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                    canvas.drawCircle(rx, 160f, 7f, paint)
                    paint.color = p.accentSecondary
                    canvas.drawCircle(rx, 160f, 3f, paint)
                }
                paint.strokeWidth = 1f
                // Bottom trapezoidal tape-head bridge (x=34..138, y=184..209) with capstan holes
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(34f, 184f, 138f, 209f), 4f, 4f, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(34f, 184f, 138f, 209f), 4f, 4f, paint)
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawCircle(50f, 197f, 4f, paint)
                canvas.drawCircle(122f, 197f, 4f, paint)
                canvas.drawRect(70f, 193f, 102f, 201f, paint)
            }
            ThemeStyle.SYNTHWAVE_80S -> {
                // Iconic 1984 Outrun Vista with smooth 255-color twilight & sunset gradients!
                val skyGrad = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(
                        0f, 113f, 0f, 168f,
                        intArrayOf(p.bgOuter, p.panelAlt, p.accentPrimary),
                        floatArrayOf(0f, 0.58f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 10f, 10f, skyGrad)
                paint.color = p.inkCore
                for ((sx, sy) in listOf(19 to 121, 46 to 119, 126 to 124, 150 to 120, 31 to 142, 146 to 139)) {
                    canvas.drawRect(sx.toFloat(), sy.toFloat(), (sx + 2).toFloat(), (sy + 2).toFloat(), paint)
                }
                // Giant sliced sunset sun with smooth 255-color gold->magenta vertical gradient
                canvas.save()
                canvas.clipRect(12f, 115f, 160f, 166f)
                val sunPaint = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(86f, 128f, 86f, 166f, p.accentSecondary, p.accentPrimary, Shader.TileMode.CLAMP)
                }
                canvas.drawCircle(86f, 154f, 26f, sunPaint)
                paint.color = p.bgOuter
                canvas.drawRect(58f, 146f, 114f, 148f, paint)
                canvas.drawRect(58f, 152f, 114f, 155f, paint)
                canvas.drawRect(58f, 159f, 114f, 163f, paint)
                canvas.restore()
                // Twin dark jagged mountain peaks on horizon (y=166)
                val mtn = android.graphics.Path().apply {
                    moveTo(11f, 166f); lineTo(34f, 142f); lineTo(56f, 162f)
                    lineTo(74f, 150f); lineTo(92f, 166f)
                    lineTo(114f, 146f); lineTo(136f, 138f); lineTo(161f, 166f)
                    close()
                }
                paint.color = p.panelBase
                canvas.drawPath(mtn, paint)
                paint.style = Paint.Style.STROKE; paint.color = p.accentPrimary
                canvas.drawPath(mtn, paint)
                // 3D perspective neon laser grid below horizon (y=166..209)
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRect(11f, 166f, 161f, 210f, paint)
                paint.color = p.accentPrimary
                canvas.drawLine(11f, 166f, 161f, 166f, paint)
                paint.color = p.ink
                for (gy in intArrayOf(170, 175, 182, 191, 202)) {
                    canvas.drawLine(11f, gy.toFloat(), 161f, gy.toFloat(), paint)
                }
                for (bx in intArrayOf(12, 36, 60, 86, 112, 136, 160)) {
                    val topX = 86f + (bx - 86f) * 0.25f
                    canvas.drawLine(topX, 166f, bx.toFloat(), 210f, paint)
                }
                // Crisp outer neon frame
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 10f, 10f, paint)
                paint.strokeWidth = 1f
                val cleanTitle = cfg.title.trim().uppercase().take(10).ifBlank { theme.defaultTitle }
                drawPixelText(bmp, cleanTitle, (172 - textWidth(cleanTitle, FONT_3X5)) / 2, 118, p.bannerText, FONT_3X5)
            }
            ThemeStyle.SONAR_RADAR -> {
                // Tactical Submarine Sonar / Radar Scope (y=113..211) with circular range rings & sweep wedge!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 10f, 10f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 10f, 10f, paint)
                paint.strokeWidth = 1f
                // Circular radar dish centered at (86, 162), radius 42px
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawCircle(86f, 162f, 42f, paint)
                // Faint sonar sweep wedge (upper-right quadrant 290°..345°)
                paint.color = p.panelAlt
                canvas.drawArc(RectF(44f, 120f, 128f, 204f), 290f, 55f, true, paint)
                // 3 concentric range rings + N/E/S/W crosshairs + sweep needle
                paint.style = Paint.Style.STROKE; paint.color = p.rule
                canvas.drawCircle(86f, 162f, 14f, paint)
                canvas.drawCircle(86f, 162f, 28f, paint)
                paint.color = p.panelBorder
                canvas.drawCircle(86f, 162f, 42f, paint)
                paint.color = p.rule
                canvas.drawLine(44f, 162f, 128f, 162f, paint)
                canvas.drawLine(86f, 120f, 86f, 204f, paint)
                // Bright active sweep beam line at 345°
                paint.color = p.ink
                canvas.drawLine(86f, 162f, 126f, 151f, paint)
                // Static faint echo dots + tactical corner readouts
                paint.style = Paint.Style.FILL; paint.color = p.ghost
                canvas.drawRect(102f, 142f, 108f, 148f, paint)
                canvas.drawRect(60f, 174f, 65f, 179f, paint)
                drawPixelText(bmp, "RNG", 15, 119, p.rule, FONT_3X5)
                drawPixelText(bmp, "12M", 142, 119, p.rule, FONT_3X5)
                val cleanTitle = cfg.title.trim().uppercase().take(8).ifBlank { theme.defaultTitle }
                drawPixelText(bmp, cleanTitle, 15, 201, p.ink, FONT_3X5)
                drawPixelText(bmp, "ACT", 142, 201, p.accentPrimary, FONT_3X5)
            }
            ThemeStyle.UKIYOE_ZEN -> {
                // Serene Japanese Ukiyo-e Woodblock Print with smooth 255-color dawn paper gradient!
                val skyPaint = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(0f, 113f, 0f, 190f, p.panelAlt, p.panelBase, Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 8f, 8f, skyPaint)
                // Warm radial glow halo behind crimson rising sun disk
                val sunHalo = Paint().apply {
                    isAntiAlias = true
                    shader = RadialGradient(120f, 140f, 28f, (p.accentPrimary and 0x00FFFFFF) or 0x55000000, 0x00000000, Shader.TileMode.CLAMP)
                }
                canvas.drawCircle(120f, 140f, 28f, sunHalo)
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawCircle(120f, 140f, 16f, paint)
                // Minimalist Mount Fuji silhouette (peak at x=72, y=132)
                val fuji = android.graphics.Path().apply {
                    moveTo(14f, 186f); lineTo(58f, 146f); lineTo(67f, 133f)
                    lineTo(77f, 133f); lineTo(86f, 146f); lineTo(132f, 186f)
                    close()
                }
                paint.color = p.accentSecondary
                canvas.drawPath(fuji, paint)
                // Crisp contrasting snow-cap zigzag on Mt. Fuji summit
                val snow = android.graphics.Path().apply {
                    moveTo(67f, 133f); lineTo(77f, 133f); lineTo(84f, 144f)
                    lineTo(78f, 141f); lineTo(72f, 146f); lineTo(66f, 141f); lineTo(60f, 144f)
                    close()
                }
                paint.color = p.panelBase
                canvas.drawPath(snow, paint)
                // Stylized layered Ukiyo-e scalloped geometric waves along y=184..209
                canvas.save()
                canvas.clipRect(12f, 180f, 160f, 209f)
                paint.color = p.panelAlt
                canvas.drawRect(12f, 186f, 160f, 209f, paint)
                for (row in 0..1) {
                    val wy = 191f + row * 12f
                    val xShift = if (row == 0) 0f else 12f
                    for (wx in 12..164 step 24) {
                        paint.style = Paint.Style.FILL; paint.color = p.accentSecondary
                        canvas.drawCircle(wx + xShift, wy, 10f, paint)
                        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBase
                        canvas.drawCircle(wx + xShift, wy, 10f, paint)
                        canvas.drawCircle(wx + xShift, wy, 6f, paint)
                    }
                }
                canvas.restore()
                paint.strokeWidth = 1f
                // Traditional tiny vertical red artist seal stamp (hanko) at top-left
                paint.style = Paint.Style.FILL; paint.color = p.accentPrimary
                canvas.drawRect(17f, 120f, 25f, 136f, paint)
                paint.color = p.panelBase
                canvas.drawRect(19f, 123f, 23f, 125f, paint)
                canvas.drawRect(20f, 127f, 22f, 133f, paint)
                // Crisp double woodblock ink border
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 8f, 8f, paint)
                paint.strokeWidth = 1f
            }
            ThemeStyle.HIFI_EQ -> {
                // Stereo Hi-Fi 5-Band Spectrum Analyzer & VU Meter Stage (y=113..211)!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 8f, 8f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 8f, 8f, paint)
                paint.strokeWidth = 1f
                // Top deck readout ("STEREO EQ · dB")
                val cleanTitle = cfg.title.trim().uppercase().take(10).ifBlank { theme.defaultTitle }
                drawPixelText(bmp, cleanTitle, 16, 119, p.bannerText, FONT_3X5)
                drawPixelText(bmp, "PEAK", 136, 119, p.accentPrimary, FONT_3X5)
                // 5 segmented equalizer columns aligned to customAnimRects at x=26, 50, 76, 102, 128!
                val colXs = intArrayOf(26, 50, 76, 102, 128)
                val baseLit = intArrayOf(4, 3, 5, 4, 3)
                val bands = arrayOf("60", "250", "1K", "4K", "16K")
                for (i in colXs.indices) {
                    val cx = colXs[i]
                    for (seg in 0 until 8) {
                        val sy = 192 - seg * 8
                        paint.style = Paint.Style.FILL
                        paint.color = when {
                            seg < baseLit[i] && seg >= 6 -> p.accentPrimary
                            seg < baseLit[i] && seg >= 4 -> p.accentSecondary
                            seg < baseLit[i] -> p.ink
                            else -> p.ghost
                        }
                        canvas.drawRect(cx.toFloat(), sy.toFloat(), (cx + 18).toFloat(), (sy + 5).toFloat(), paint)
                    }
                    drawPixelText(bmp, bands[i], cx + 3, 202, p.rule, FONT_3X5)
                }
            }
            ThemeStyle.PIXEL_AQUARIUM -> {
                // Retro Pixel-Art Tropical Aquarium with smooth 255-color deep-ocean depth gradient!
                val waterGrad = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(0f, 113f, 0f, 196f, p.panelAlt, p.bgOuter, Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 10f, 10f, waterGrad)
                // Water surface ripple shimmer along y=118..122
                paint.color = p.panelAlt
                for (wx in 16..152 step 12) canvas.drawRect(wx.toFloat(), 118f, (wx + 8).toFloat(), 120f, paint)
                // Sandy ocean floor (y=194..210)
                paint.color = p.rule
                canvas.drawRect(12f, 194f, 160f, 210f, paint)
                // Swaying pixel seaweed stalks (left x=22, 30 & right x=142, 150)
                paint.color = p.accentSecondary
                for (sx in intArrayOf(22, 146)) {
                    for (sy in 156..190 step 6) {
                        val sway = if ((sy / 6) % 2 == 0) 0 else 3
                        canvas.drawRect((sx + sway).toFloat(), sy.toFloat(), (sx + sway + 4).toFloat(), (sy + 5).toFloat(), paint)
                    }
                }
                // Cute 12x7 original pixel tropical clownfish centered around (66, 144) (scale 4px -> 48x28px!)
                val fish = listOf(
                    "000011110000",
                    "100111211000",
                    "111112211110",
                    "111112211011",
                    "111112211110",
                    "100111211000",
                    "000011110000",
                )
                for (r in fish.indices) {
                    for (col in fish[r].indices) {
                        val ch = fish[r][col]
                        if (ch == '0') continue
                        paint.color = if (ch == '1') p.accentPrimary else p.inkCore
                        val fx = 66f + col * 4f
                        val fy = 146f + r * 4f
                        canvas.drawRect(fx, fy, fx + 3.6f, fy + 3.6f, paint)
                    }
                }
                // Crisp tank frame
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 10f, 10f, paint)
                paint.strokeWidth = 1f
                val cleanTitle = cfg.title.trim().uppercase().take(8).ifBlank { theme.defaultTitle }
                drawPixelText(bmp, cleanTitle, 16, 123, p.ink, FONT_3X5)
            }
            ThemeStyle.OSCILLOSCOPE -> {
                // Tektronix CRT Graticule Oscilloscope Screen (y=113..211) with precision sine waveform!
                paint.style = Paint.Style.FILL; paint.color = p.bgOuter
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 8f, 8f, paint)
                // Graticule measurement grid (8x5 divisions + center crosshair ticks)
                paint.color = p.ghost
                for (gx in 28..146 step 18) canvas.drawLine(gx.toFloat(), 116f, gx.toFloat(), 208f, paint)
                for (gy in 128..196 step 16) canvas.drawLine(13f, gy.toFloat(), 159f, gy.toFloat(), paint)
                paint.color = p.rule
                canvas.drawLine(13f, 160f, 159f, 160f, paint)
                canvas.drawLine(86f, 116f, 86f, 208f, paint)
                // Bright phosphor sine wave trace across x=16..156 centered at y=160, amp=22px
                val wave = android.graphics.Path()
                for (x in 16..156 step 2) {
                    val rad = (x - 16) * (2.0 * Math.PI / 68.0)
                    val wy = 160f - (Math.sin(rad) * 22.0).toFloat()
                    if (x == 16) wave.moveTo(x.toFloat(), wy) else wave.lineTo(x.toFloat(), wy)
                }
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f; paint.color = p.ink
                canvas.drawPath(wave, paint)
                paint.strokeWidth = 1.2f; paint.color = p.inkCore
                canvas.drawPath(wave, paint)
                paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 8f, 8f, paint)
                paint.strokeWidth = 1f
                paint.style = Paint.Style.FILL
                val cleanTitle = cfg.title.trim().uppercase().take(10).ifBlank { theme.defaultTitle }
                drawPixelText(bmp, cleanTitle, 16, 119, p.bannerText, FONT_3X5)
                drawPixelText(bmp, "CH1 5V", 16, 201, p.accentSecondary, FONT_3X5)
                drawPixelText(bmp, "TRIG", 122, 119, p.accentPrimary, FONT_3X5)
            }
            ThemeStyle.ORBITAL_HUD -> {
                // Orbital Telemetry Viewport with smooth 255-color deep-space atmospheric limb glow!
                val spaceGrad = Paint().apply {
                    isAntiAlias = true
                    shader = LinearGradient(0f, 113f, 0f, 211f, p.bgOuter, p.panelAlt, Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 10f, 10f, spaceGrad)
                paint.color = p.inkCore
                for ((sx, sy) in listOf(22 to 122, 48 to 119, 108 to 121, 148 to 128, 30 to 150, 142 to 158)) {
                    canvas.drawRect(sx.toFloat(), sy.toFloat(), (sx + 2).toFloat(), (sy + 2).toFloat(), paint)
                }
                // Clipped giant curved planet horizon with smooth 255-color atmospheric radial glow!
                canvas.save()
                canvas.clipRect(12f, 115f, 160f, 209f)
                val atmo = Paint().apply {
                    isAntiAlias = true
                    shader = RadialGradient(86f, 248f, 94f, p.panelAlt, 0x00000000, Shader.TileMode.CLAMP)
                }
                canvas.drawCircle(86f, 248f, 94f, atmo)
                paint.style = Paint.Style.FILL; paint.color = p.panelAlt
                canvas.drawCircle(86f, 248f, 82f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.accentPrimary
                canvas.drawCircle(86f, 248f, 82f, paint)
                // Dual orbital trajectory ellipses around the planet
                paint.strokeWidth = 1.2f; paint.color = p.rule
                canvas.drawOval(RectF(20f, 130f, 152f, 198f), paint)
                paint.color = p.ink
                canvas.drawOval(RectF(32f, 138f, 140f, 186f), paint)
                canvas.restore()
                paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 10f, 10f, paint)
                paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
                val cleanTitle = cfg.title.trim().uppercase().take(10).ifBlank { theme.defaultTitle }
                drawPixelText(bmp, cleanTitle, 16, 119, p.bannerText, FONT_3X5)
                drawPixelText(bmp, "408KM", 16, 200, p.accentSecondary, FONT_3X5)
                drawPixelText(bmp, "7.6KM/S", 120, 200, p.ink, FONT_3X5)
            }
            else -> {
                // VIRTUAL PET: Giant 90s Pixel-LCD Habitat Stage (y=113..211) with big original pixel kitten!
                paint.style = Paint.Style.FILL; paint.color = p.panelBase
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 12f, 12f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
                canvas.drawRoundRect(RectF(10f, 113f, 162f, 211f), 12f, 12f, paint)
                paint.strokeWidth = 1f
                // Habitat ground grass dots along y=196..202
                paint.style = Paint.Style.FILL; paint.color = p.rule
                for (gx in 18..154 step 8) {
                    canvas.drawRect(gx.toFloat(), 196f, (gx + 4).toFloat(), 198f, paint)
                    canvas.drawRect((gx + 2).toFloat(), 194f, (gx + 4).toFloat(), 196f, paint)
                }
                // Big adorable original 11x10 pixel-art kitten buddy (scale 5px -> 55x50px at x=58, y=142!)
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
    }

    // =========================================================================
    // NEW LAYOUT #5: ASYMMETRIC_EDITORIAL (XXL 48x82 Left Clock + Clean Right Vertical Column, 1 Hz!)
    // Used by Chrono Atelier, Nórdico Minimal, and Metrô Suíço.
    // =========================================================================
    private fun drawAsymmetricEditorialFrame(
        bmp: Bitmap,
        canvas: Canvas,
        theme: ThemeStyle,
        p: ColorPalette,
        cfg: Config,
        barMode: BarMode,
        hideSteps: Boolean,
    ) {
        val paint = Paint().apply { isAntiAlias = false }
        // Full-bleed architectural surface + recessed right telemetry rail
        paint.style = Paint.Style.FILL; paint.color = p.panelBase
        canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 18f, 18f, paint)
        paint.color = p.panelAlt
        canvas.drawRoundRect(RectF(119f, 10f, 164f, 310f), 12f, 12f, paint)

        // Outer hairline border + crisp architectural vertical divider at x=117
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(4f, 4f, 168f, 316f), 18f, 18f, paint)
        paint.strokeWidth = 1f
        paint.style = Paint.Style.FILL; paint.color = p.panelBorder
        canvas.drawRect(116f, 14f, 118f, 306f, paint)

        // Horizontal hairline dividing XXL HH (y=44..126) and XXL MM (y=142..224)
        paint.color = p.rule
        canvas.drawRect(12f, 134f, 108f, 135f, paint)

        // Left header brand signature (y=14..32)
        val cleanTitle = cfg.title.trim().uppercase().take(10).ifBlank { theme.defaultTitle }
        val cleanSub = cfg.subtitle.trim().uppercase().take(14).ifBlank { theme.defaultSubtitle }
        when (theme) {
            ThemeStyle.METRO_SWISS -> {
                val bullets = if (p.id == "metro_sp") {
                    intArrayOf(0xFF38BDF8.toInt(), 0xFF00B140.toInt(), 0xFFEE2E24.toInt(), 0xFFFACC15.toInt())
                } else {
                    intArrayOf(p.accentPrimary, p.accentSecondary, p.ink)
                }
                bullets.forEachIndexed { idx, col ->
                    paint.color = col
                    canvas.drawCircle(16f + idx * 9f, 20f, 3.2f, paint)
                }
                drawPixelText(bmp, cleanTitle, 14, 29, p.bannerText, FONT_3X5)
            }
            ThemeStyle.CHRONO_ATELIER -> {
                paint.color = p.accentPrimary
                canvas.drawRect(12f, 16f, 16f, 30f, paint)
                paint.color = p.accentSecondary
                canvas.drawRect(18f, 16f, 20f, 30f, paint)
                drawPixelText(bmp, cleanTitle, 25, 16, p.bannerText, FONT_5X7)
                drawPixelText(bmp, "1HZ", 25, 26, p.accentPrimary, FONT_3X5)
            }
            else -> {
                paint.color = p.accentPrimary
                canvas.drawCircle(17f, 22f, 3.5f, paint)
                drawPixelText(bmp, cleanTitle, 26, 18, p.bannerText, FONT_5X7)
            }
        }

        // Bottom-left minimalist signature when steps are hidden
        if (hideSteps) {
            paint.color = p.rule
            canvas.drawRect(12f, 240f, 108f, 241f, paint)
            drawPixelText(bmp, cleanSub, 14, 254, p.accentSecondary, FONT_3X5)
            paint.color = p.accentPrimary
            canvas.drawRect(14f, 268f, 52f, 271f, paint)
            paint.color = p.accentSecondary
            canvas.drawRect(56f, 268f, 70f, 271f, paint)
            drawPixelText(bmp, "BAND 9 · 1HZ", 14, 282, p.rule, FONT_3X5)
        } else {
            paint.color = p.rule
            canvas.drawRect(12f, 238f, 108f, 239f, paint)
        }

        // Right column micro dividers & vertical bar caption ("BAT" or "STP") at y=294
        paint.color = p.rule
        canvas.drawLine(125f, 47f, 159f, 47f, paint)
        canvas.drawLine(125f, 101f, 159f, 101f, paint)
        canvas.drawLine(125f, 156f, 159f, 156f, paint)
        val barLbl = when (barMode) {
            BarMode.BATTERY -> "BAT"
            BarMode.STEPS_GOAL -> "STP"
            else -> ""
        }
        if (barLbl.isNotEmpty()) {
            val lw = textWidth(barLbl, FONT_3X5)
            drawPixelText(bmp, barLbl, 144 - lw / 2, 294, p.accentSecondary, FONT_3X5)
        }
    }

    // ---- 1b. APOLLO DSKY (1969 Lunar Guidance Computer EL panel + caution lamps) ----
    private fun drawApolloDskyFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Machined spacecraft aluminum faceplate border + 4 corner hex screws
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(2f, 2f, 170f, 318f), 16f, 16f, paint)
        paint.strokeWidth = 1f
        paint.style = Paint.Style.FILL; paint.color = p.panelBorder
        for ((sx, sy) in listOf(9f to 9f, 163f to 9f, 9f to 311f, 163f to 311f)) {
            canvas.drawCircle(sx, sy, 2.5f, paint)
        }
        // Top EL register panel (y=8..70)
        paint.color = p.panelBase
        canvas.drawRoundRect(RectF(7f, 8f, 165f, 70f), 6f, 6f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(7f, 8f, 165f, 70f), 6f, 6f, paint)
        paint.strokeWidth = 1f
        paint.style = Paint.Style.FILL; paint.color = p.rule
        canvas.drawLine(92f, 14f, 92f, 64f, paint)
        // Authentic DSKY Annunciator Bar (y=75..116): left COMP/UPLK status lamps + right AGC telemetry title!
        paint.color = p.bannerBg
        canvas.drawRoundRect(RectF(7f, 75f, 165f, 116f), 5f, 5f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(7f, 75f, 165f, 116f), 5f, 5f, paint)
        // Lit caution lamp pills on left (COMP ACTY + PROG)
        paint.style = Paint.Style.FILL; paint.color = p.accentSecondary
        canvas.drawRect(12f, 80f, 44f, 93f, paint)
        drawPixelText(bmp, "COMP", 16, 84, p.panelBase, FONT_3X5)
        paint.color = p.accentPrimary
        canvas.drawRect(12f, 97f, 44f, 110f, paint)
        drawPixelText(bmp, "PROG", 16, 101, p.panelBase, FONT_3X5)
        // Right side: mission title & VERB/NOUN subtitle
        val cleanTitle = cfg.title.trim().uppercase().take(10).ifBlank { cfg.theme.defaultTitle }
        val cleanSub = cfg.subtitle.trim().uppercase().take(16).ifBlank { cfg.theme.defaultSubtitle }
        drawPixelText(bmp, cleanTitle, 52, 82, p.bannerText, FONT_5X7)
        drawPixelText(bmp, cleanSub, 52, 98, p.accentSecondary, FONT_3X5)
        // Main EL clock & chrono readout window (y=121..312)
        paint.color = p.panelBase
        canvas.drawRoundRect(RectF(7f, 121f, 165f, 312f), 8f, 8f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(7f, 121f, 165f, 312f), 8f, 8f, paint)
        paint.strokeWidth = 1f
    }

    // ---- 1c. RAILWAY CHRONOMETER (Grand Central / Swiss precision brass & railway minute track) ----
    private fun drawRailwayChronoFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Outer polished rail-watch bezel
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(3f, 3f, 169f, 317f), 18f, 18f, paint)
        paint.strokeWidth = 1f
        // Top telemetry dial (y=8..70)
        paint.style = Paint.Style.FILL; paint.color = p.panelBase
        canvas.drawRoundRect(RectF(7f, 8f, 165f, 70f), 8f, 8f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(7f, 8f, 165f, 70f), 8f, 8f, paint)
        paint.style = Paint.Style.FILL; paint.color = p.rule
        canvas.drawLine(92f, 14f, 92f, 64f, paint)
        // Engraved brass station chronometer nameplate (y=75..116) with side rivets
        paint.color = p.bannerBg
        canvas.drawRoundRect(RectF(7f, 75f, 165f, 116f), 6f, 6f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(7f, 75f, 165f, 116f), 6f, 6f, paint)
        paint.strokeWidth = 1f; paint.style = Paint.Style.FILL
        paint.color = p.accentSecondary
        canvas.drawCircle(15f, 95f, 2.5f, paint)
        canvas.drawCircle(157f, 95f, 2.5f, paint)
        drawBannerTextAt(bmp, p, cfg, titleY = 83, subY = 99)
        // Main clock dial (y=121..312) with classic railway minute track along top & bottom edges
        paint.color = p.panelBase
        canvas.drawRoundRect(RectF(7f, 121f, 165f, 312f), 10f, 10f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(7f, 121f, 165f, 312f), 10f, 10f, paint)
        paint.strokeWidth = 1f; paint.style = Paint.Style.FILL; paint.color = p.rule
        for (rx in 14..158 step 6) {
            val h = if ((rx - 14) % 18 == 0) 4f else 2f
            canvas.drawRect(rx.toFloat(), 123f, (rx + 1).toFloat(), 123f + h, paint)
        }
    }

    // ---- 1d. NORDIC MINIMAL (Scandinavian architectural matte calm + single terracotta dot) ----
    private fun drawNordicMinimalFrame(bmp: Bitmap, canvas: Canvas, p: ColorPalette, cfg: Config) {
        val paint = Paint().apply { isAntiAlias = false }
        // Clean full-bleed matte Scandinavian surface with subtle hairline frames
        paint.style = Paint.Style.FILL; paint.color = p.panelBase
        canvas.drawRoundRect(RectF(6f, 8f, 166f, 70f), 14f, 14f, paint)
        canvas.drawRoundRect(RectF(6f, 121f, 166f, 312f), 16f, 16f, paint)
        paint.style = Paint.Style.STROKE; paint.color = p.panelBorder
        canvas.drawRoundRect(RectF(6f, 8f, 166f, 70f), 14f, 14f, paint)
        canvas.drawRoundRect(RectF(6f, 121f, 166f, 312f), 16f, 16f, paint)
        // Minimal centered title strip (y=75..116) with signature single Scandinavian warm dot
        paint.style = Paint.Style.FILL; paint.color = p.bannerBg
        canvas.drawRoundRect(RectF(6f, 75f, 166f, 116f), 12f, 12f, paint)
        paint.color = p.accentPrimary
        canvas.drawCircle(20f, 95f, 4f, paint)
        val cleanTitle = cfg.title.trim().uppercase().take(12).ifBlank { cfg.theme.defaultTitle }
        val cleanSub = cfg.subtitle.trim().uppercase().take(20).ifBlank { cfg.theme.defaultSubtitle }
        drawPixelText(bmp, cleanTitle, 32, 83, p.bannerText, FONT_5X7)
        drawPixelText(bmp, cleanSub, 32, 99, p.accentSecondary, FONT_3X5)
        paint.color = p.rule
        canvas.drawLine(92f, 16f, 92f, 62f, paint)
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

    private fun renderDateSlash(color: Int, shadow: Int?): Bitmap {
        val bmp = Bitmap.createBitmap(14, 14, Bitmap.Config.ARGB_8888)
        drawPixelText(bmp, "/", 4, 3, color, FONT_5X7, shadow = shadow)
        return bmp
    }

    private fun renderBatteryIcon(theme: ThemeStyle, level: Int, ink: Int, drop: Int?, ghost: Int, warnColor: Int): Bitmap {
        val bmp = Bitmap.createBitmap(24, 14, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false }
        val isLow = level <= 2 && theme != ThemeStyle.RETRO_LCD
        val frameCol = if (isLow) warnColor else ink
        if (drop != null) {
            paint.style = Paint.Style.STROKE; paint.color = drop
            c.drawRect(2f, 3f, 20f, 12f, paint)
            paint.style = Paint.Style.FILL
            c.drawRect(21f, 5f, 24f, 11f, paint)
        }
        paint.style = Paint.Style.STROKE; paint.color = frameCol
        c.drawRect(1f, 2f, 19f, 11f, paint)
        paint.style = Paint.Style.FILL
        c.drawRect(20f, 4f, 23f, 10f, paint)

        val barsX = intArrayOf(3, 6, 9, 12, 15)
        paint.color = ghost
        for (bx in barsX) c.drawRect(bx.toFloat(), 4f, (bx + 2).toFloat(), 10f, paint)
        paint.color = frameCol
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
        val rightEdge = (w - 2).toFloat()
        if (showBox) {
            if (drop != null) {
                paint.color = drop
                c.drawRect(2f, (y0 + 1).toFloat(), (w - 1).toFloat(), (y1 + 1).toFloat(), paint)
            }
            paint.color = if (theme == ThemeStyle.CYBER_HUD || theme == ThemeStyle.RACING_DASH) accent else ink
            c.drawRect(1f, y0.toFloat(), rightEdge, y1.toFloat(), paint)
        } else {
            paint.style = Paint.Style.FILL
            paint.color = accent
            c.drawRect(1f, y1.toFloat(), rightEdge, (y1 + 1).toFloat(), paint)
        }
        val tw = textWidth(text, FONT_5X7)
        drawPixelText(bmp, text, (w - tw) / 2, y0 + 3, ink, FONT_5X7, shadow = drop)
        return bmp
    }

    internal fun measureSmallText(text: String, spacing: Int = 1): Int = textWidth(text, FONT_3X5, spacing)
    internal fun measureMediumText(text: String, spacing: Int = 1): Int = textWidth(text, FONT_5X7, spacing)
    internal fun drawSmallText(bmp: Bitmap, text: String, x: Int, y: Int, color: Int, spacing: Int = 1, shadow: Int? = null) =
        drawPixelText(bmp, text, x, y, color, FONT_3X5, spacing, shadow)
    internal fun drawMediumText(bmp: Bitmap, text: String, x: Int, y: Int, color: Int, spacing: Int = 1, shadow: Int? = null) =
        drawPixelText(bmp, text, x, y, color, FONT_5X7, spacing, shadow)

    private fun textWidth(text: String, font: Map<Char, List<String>>, spacing: Int = 1): Int {
        if (text.isEmpty()) return 0
        return text.sumOf { (font[it]?.firstOrNull()?.length ?: 3) + spacing } - spacing
    }

    internal fun sanitizeCaption(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val decomposed = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
        val ascii = buildString(decomposed.length) {
            for (ch in decomposed) {
                val u = ch.uppercaseChar()
                if (u in FONT_5X7) append(u)
            }
        }
        return ascii.trim().take(18)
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
        outline: Int? = null,
    ) {
        val w = bmp.width; val h = bmp.height
        if (outline != null) {
            var cx = x
            for (ch in text) {
                val g = font[ch] ?: font[' ']!!
                for (r in g.indices) {
                    val row = g[r]
                    for (k in row.indices) {
                        if (row[k] == '1') {
                            for (oy in -1..1) {
                                for (ox in -1..1) {
                                    if (ox == 0 && oy == 0) continue
                                    val tx = cx + k + ox; val ty = y + r + oy
                                    if (tx in 0 until w && ty in 0 until h) bmp.setPixel(tx, ty, outline)
                                }
                            }
                        }
                    }
                }
                cx += g[0].length + spacing
            }
        } else if (shadow != null) {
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
