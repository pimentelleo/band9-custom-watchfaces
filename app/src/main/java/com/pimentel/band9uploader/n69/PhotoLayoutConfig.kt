package com.pimentel.band9uploader.n69

import com.pimentel.band9uploader.n69.WatchfaceThemes.BarMode
import com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeLayoutSpec
import com.pimentel.band9uploader.n69.WatchfaceThemes.WeatherColorMode
import com.pimentel.band9uploader.n69.WatchfaceThemes.WeatherIconStyle
import com.pimentel.band9uploader.n69.WatchfaceThemes.WeatherSizePreset

/**
 * Pure-Kotlin customizable layout model for Watchface Studio Photo & GIF Watchfaces (172x320).
 * Every widget coordinate is strictly clamped to stay 100% inside the Band 9 Active LCD
 * and maps directly onto Clean-Room ARMv8-M Engine v4 (`WFB9` v4) without firmware changes.
 */
data class PhotoLayoutConfig(
    val clockStyle: ClockStyle = ClockStyle.HORIZONTAL,
    val clockX: Int = 16,
    val clockY: Int = 214,
    val showDate: Boolean = true,
    val showWday: Boolean = true,
    val dateDmy: Boolean = true,
    val dateX: Int = 16,
    val dateY: Int = 290,
    val showBattery: Boolean = true,
    val showBattPercent: Boolean = false,
    val battX: Int = 134,
    val battY: Int = 290,
    val showSteps: Boolean = false,
    val showKcal: Boolean = false,
    val showWeather: Boolean = false,
    val weatherAutoPos: Boolean = true,
    val weatherX: Int = 108,
    val weatherY: Int = 285,
    val weatherSize: WeatherSizePreset = WeatherSizePreset.MEDIUM,
    val weatherIconStyle: WeatherIconStyle = WeatherIconStyle.AUTO,
    val weatherColorMode: WeatherColorMode = WeatherColorMode.COLORFUL,
    val stepsX: Int = 56,
    val stepsY: Int = 148,
    val barMode: PhotoBarMode = PhotoBarMode.OFF,
    val barX: Int = 27,
    val barY: Int = 276,
    val captionText: String = "",
    val captionY: Int = 14,
    val inkStyle: InkStyle = InkStyle.WHITE,
    val customInkArgb: Int? = null,
    val textEffect: TextEffect = TextEffect.SHADOW,
    val scrimStyle: ScrimStyle = ScrimStyle.GRADIENT,
    val fitMode: FitMode = FitMode.FILL,
    val backdropMode: BackdropMode = BackdropMode.AUTO,
    val customBackdropArgb: Int? = null,
    val mediaZoom: Float = 1.0f,
    val mediaPanX: Int = 0, // -100..+100 (% of free pan travel)
    val mediaPanY: Int = 0, // -100..+100 (% of free pan travel)
) {
    enum class FitMode(val label: String) {
        FILL("Tela cheia"),
        STAGE("Palco 12q"),
        FIT("Inteiro"),
    }

    enum class BackdropMode(val label: String) {
        AUTO("Auto (borda)"),
        BLACK("Preto"),
        WHITE("Branco"),
        THEME("Paleta"),
        CUSTOM("Cor livre"),
    }

    enum class ClockStyle(val label: String, val digitW: Int, val digitH: Int, val blockW: Int, val blockH: Int) {
        COMPACT("Compacto", 22, 44, 109, 44),
        HORIZONTAL("Normal", 28, 58, 140, 58),
        LARGE("Grande", 32, 70, 148, 70),
        STACKED_XXL("Empilhado XXL", 48, 76, 104, 158),
    }

    enum class InkStyle(val label: String) {
        WHITE("Branco"),
        DARK("Escuro"),
        THEME("Paleta"),
        CUSTOM("Cor livre"),
    }

    enum class TextEffect(val label: String) {
        SHADOW("Sombra"),
        OUTLINE("Contorno"),
        NONE("Nenhum"),
    }

    enum class PhotoBarMode(val label: String, val engineBarMode: BarMode) {
        OFF("Nenhuma", BarMode.OFF),
        SEC60("Segundos 60s", BarMode.SEC60),
        STEPS_GOAL("Meta passos", BarMode.STEPS_GOAL),
        BATTERY("Bateria", BarMode.BATTERY),
    }

    enum class ColorSwatch(val label: String, val argb: Int) {
        WHITE("Branco", 0xFFFFFFFF.toInt()),
        DARK("Escuro", 0xFF111827.toInt()),
        MINT("Menta", 0xFF34D399.toInt()),
        GOLD("Ouro", 0xFFFBBF24.toInt()),
        CORAL("Coral", 0xFFFB7185.toInt()),
        CYAN("Ciano", 0xFF22D3EE.toInt()),
        LIME("Neon", 0xFFA3E635.toInt()),
        VIOLET("Violeta", 0xFFC084FC.toInt()),
        ORANGE("Âmbar", 0xFFFB923C.toInt()),
    }

    enum class ScrimStyle(val label: String) {
        GRADIENT("Degradê"),
        CARD("Cartão"),
        NONE("Nenhum"),
    }

    enum class Preset(val label: String) {
        BOTTOM("Rodapé"),
        TOP("Topo"),
        EDITORIAL("XXL Topo"),
        CENTER("Centro"),
    }

    fun maxClockX(): Int = (172 - clockStyle.blockW - 6).coerceAtLeast(6)
    fun maxClockY(): Int = (320 - clockStyle.blockH - 8).coerceAtLeast(8)

    fun dateBlockWidth(): Int = when {
        showWday && showDate -> 90
        showDate -> 46
        showWday -> 38
        else -> 46
    }

    fun maxDateX(): Int = (172 - dateBlockWidth() - 6).coerceAtLeast(6)

    fun battBlockWidth(): Int = if (showBattPercent) 67 else 24
    fun maxBattX(): Int = (172 - battBlockWidth() - 6).coerceAtLeast(6)

    fun maxStepsX(): Int = if (showKcal) 13 else 106

    // Progress bar: 12 segments * 8px wide with dx=10 -> 118px total width
    fun maxBarX(): Int = 48
    fun resolvedBarX(): Int = barX.coerceIn(6, maxBarX())
    fun resolvedBarY(): Int = barY.coerceIn(6, 308)
    fun resolvedCaptionY(): Int = captionY.coerceIn(6, 306)

    fun resolvedZoom(): Float = mediaZoom.coerceIn(0.5f, 2.5f)
    fun resolvedPanX(): Int = mediaPanX.coerceIn(-100, 100)
    fun resolvedPanY(): Int = mediaPanY.coerceIn(-100, 100)

    /** Resolves explicit canvas backdrop color behind the photo/GIF, or null when AUTO should sample the image border. */
    fun resolveExplicitBackdropArgb(palette: WatchfaceThemes.ColorPalette): Int? = when (backdropMode) {
        BackdropMode.AUTO -> null
        BackdropMode.BLACK -> 0xFF000000.toInt()
        BackdropMode.WHITE -> 0xFFFFFFFF.toInt()
        BackdropMode.THEME -> palette.bgOuter or 0xFF000000.toInt()
        BackdropMode.CUSTOM -> (customBackdropArgb ?: 0xFF000000.toInt()) or 0xFF000000.toInt()
    }

    fun resolvedClockX(): Int = clockX.coerceIn(6, maxClockX())
    fun resolvedClockY(): Int = clockY.coerceIn(8, maxClockY())
    fun resolvedDateX(): Int = dateX.coerceIn(6, maxDateX())
    fun resolvedDateY(): Int = dateY.coerceIn(6, 298)
    fun resolvedBattX(): Int = battX.coerceIn(6, maxBattX())
    fun resolvedBattY(): Int = battY.coerceIn(6, 298)
    fun resolvedStepsX(): Int = if (showKcal) 13 else stepsX.coerceIn(6, maxStepsX())
    fun resolvedStepsY(): Int = stepsY.coerceIn(6, 266)

    fun maxWeatherX(): Int = (172 - weatherSize.px - 6).coerceAtLeast(6)
    fun maxWeatherY(): Int = (320 - weatherSize.px - 6).coerceAtLeast(6)

    /**
     * Collision-free smart Auto-Placement that anchors the live weather icon right beside/near
     * the clock (and off the animated GIF stage in Rodapé layouts!) without overlapping any widget.
     */
    fun computeAutoWeatherPos(): Pair<Int, Int> {
        val sz = weatherSize.px
        val cx = resolvedClockX()
        val cy = resolvedClockY()
        val bw = clockStyle.blockW
        val bh = clockStyle.blockH
        val dx = resolvedDateX()
        val dy = resolvedDateY()
        val bx = resolvedBattX()
        val by = resolvedBattY()
        val sx = resolvedStepsX()
        val sy = resolvedStepsY()

        data class RectI(val x0: Int, val y0: Int, val x1: Int, val y1: Int)
        val occupied = ArrayList<RectI>(8)
        occupied += RectI(cx, cy, cx + bw, cy + bh)
        if (showDate || showWday) {
            occupied += RectI(dx, dy, dx + dateBlockWidth(), dy + 14)
        }
        if (showBattery) {
            occupied += RectI(bx, by, bx + battBlockWidth(), by + 14)
        }
        if (showSteps) {
            occupied += RectI(sx, sy, sx + 60, sy + 42)
            if (showKcal) occupied += RectI(112, sy, 160, sy + 42)
        }
        if (barMode != PhotoBarMode.OFF) {
            val brX = resolvedBarX()
            val brY = resolvedBarY()
            occupied += RectI(brX, brY, brX + 118, brY + 6)
        }
        if (captionText.isNotBlank()) {
            val capY = resolvedCaptionY()
            occupied += RectI(12, capY, 160, capY + 8)
        }

        fun fitsCleanly(x: Int, y: Int): Boolean {
            if (x < 6 || y < 6 || x + sz > 166 || y + sz > 314) return false
            val pad = 2
            for (r in occupied) {
                if (x - pad < r.x1 && x + sz + pad > r.x0 && y - pad < r.y1 && y + sz + pad > r.y0) {
                    return false
                }
            }
            return true
        }

        val candidates = ArrayList<Pair<Int, Int>>(16)

        // 1. Directly beside the clock (ideal for Compact & Stacked XXL clocks)
        candidates += (cx + bw + 6) to (cy + (bh - sz) / 2)
        candidates += (cx + bw + 6) to (cy + 4)
        candidates += (cx - sz - 6) to (cy + (bh - sz) / 2)

        // 2. Neatly centered between Date & Battery when that row hugs the clock (ideal for GIF + Rodapé!)
        val footerNearClock = kotlin.math.abs(dy - (cy + bh)) <= 36 || kotlin.math.abs(cy - (dy + 14)) <= 36
        if (footerNearClock && (showDate || showWday) && showBattery && kotlin.math.abs(dy - by) <= 8) {
            val gapLeft = dx + dateBlockWidth()
            val gapRight = bx
            if (gapRight - gapLeft >= sz + 4) {
                candidates += ((gapLeft + gapRight - sz) / 2) to (dy + 7 - sz / 2)
            }
        }

        // 3. Hugging immediately below the clock (or right below a progress bar under the clock!)
        candidates += (cx + bw - sz) to (cy + bh + 6)
        candidates += (cx + (bw - sz) / 2) to (cy + bh + 6)
        candidates += cx to (cy + bh + 6)
        if (barMode != PhotoBarMode.OFF) {
            val brY = resolvedBarY()
            candidates += (cx + bw - sz) to (brY + 10)
            candidates += (cx + (bw - sz) / 2) to (brY + 10)
            candidates += (cx + bw - sz) to (brY - sz - 6)
        }

        // 4. Hugging immediately above the clock (ideal for Bottom layouts with large icon / Batt %)
        candidates += (cx + bw - sz) to (cy - sz - 4)
        candidates += (cx + (bw - sz) / 2) to (cy - sz - 4)
        candidates += cx to (cy - sz - 4)

        // 5. Fallback open zones (corners & mid-edges)
        candidates += (172 - sz - 8) to 12
        candidates += 8 to 12
        candidates += (172 - sz - 8) to (320 - sz - 8)
        candidates += 8 to (320 - sz - 8)
        candidates += (172 - sz - 8) to ((320 - sz) / 2)
        candidates += 8 to ((320 - sz) / 2)

        for ((candX, candY) in candidates) {
            if (fitsCleanly(candX, candY)) return candX to candY
        }
        return (172 - sz - 8).coerceIn(6, maxWeatherX()) to 12.coerceIn(6, maxWeatherY())
    }

    fun resolvedWeatherPos(): Pair<Int, Int> = if (weatherAutoPos) {
        computeAutoWeatherPos()
    } else {
        weatherX.coerceIn(6, maxWeatherX()) to weatherY.coerceIn(6, maxWeatherY())
    }

    /** Resolves foreground ink, highlight core, shadow/outline, and accent color for digits/icons over the photo/GIF. */
    fun resolveColors(palette: WatchfaceThemes.ColorPalette): ResolvedColors {
        val explicit = customInkArgb?.let { it or 0xFF000000.toInt() }
        if (explicit != null) {
            return colorsForInk(explicit)
        }
        return when (inkStyle) {
            InkStyle.WHITE -> ResolvedColors(
                ink = 0xFFFFFFFF.toInt(),
                core = 0xFFFFFFFF.toInt(),
                shadow = 0xFF0A0D12.toInt(),
                ghost = 0xFF333C46.toInt(),
                accent = 0xFF34D399.toInt(),
                isLightInk = true,
            )
            InkStyle.DARK -> ResolvedColors(
                ink = 0xFF111827.toInt(),
                core = 0xFF090D16.toInt(),
                shadow = 0xFFF3F4F6.toInt(),
                ghost = 0xFF9CA3AF.toInt(),
                accent = 0xFF0F766E.toInt(),
                isLightInk = false,
            )
            InkStyle.CUSTOM -> colorsForInk(0xFF34D399.toInt())
            InkStyle.THEME -> {
                val luma = relativeLuma(palette.ink)
                ResolvedColors(
                    ink = palette.ink,
                    core = palette.inkCore,
                    shadow = if (luma >= 115.0) 0xFF0A0D12.toInt() else 0xFFF3F4F6.toInt(),
                    ghost = palette.ghost,
                    accent = palette.accentPrimary,
                    isLightInk = luma >= 115.0,
                )
            }
        }
    }

    data class ResolvedColors(
        val ink: Int,
        val core: Int,
        val shadow: Int,
        val ghost: Int,
        val accent: Int,
        val isLightInk: Boolean,
    )

    fun toLayoutSpec(): ThemeLayoutSpec {
        val cx = resolvedClockX()
        val cy = resolvedClockY()
        val dx = resolvedDateX()
        val dy = resolvedDateY()
        val bx = resolvedBattX()
        val by = resolvedBattY()
        val sx = resolvedStepsX()
        val sy = resolvedStepsY()

        val timeX: IntArray
        val timeY: IntArray
        val showColon: Boolean
        val colonX: Int
        val colonY0: Int
        val colonY1: Int
        val colonW: Int
        val colonH: Int
        when (clockStyle) {
            ClockStyle.COMPACT -> {
                timeX = intArrayOf(cx, cx + 25, cx + 62, cx + 87)
                timeY = intArrayOf(cy, cy, cy, cy)
                showColon = true
                colonX = cx + 52
                colonY0 = cy + 10
                colonY1 = cy + 28
                colonW = 4
                colonH = 5
            }
            ClockStyle.HORIZONTAL -> {
                timeX = intArrayOf(cx, cx + 32, cx + 80, cx + 112)
                timeY = intArrayOf(cy, cy, cy, cy)
                showColon = true
                colonX = cx + 68
                colonY0 = cy + 14
                colonY1 = cy + 35
                colonW = 5
                colonH = 6
            }
            ClockStyle.LARGE -> {
                timeX = intArrayOf(cx, cx + 35, cx + 81, cx + 116)
                timeY = intArrayOf(cy, cy, cy, cy)
                showColon = true
                colonX = cx + 72
                colonY0 = cy + 18
                colonY1 = cy + 44
                colonW = 5
                colonH = 7
            }
            ClockStyle.STACKED_XXL -> {
                timeX = intArrayOf(cx, cx + 56, cx, cx + 56)
                timeY = intArrayOf(cy, cy, cy + 82, cy + 82)
                showColon = false
                colonX = 83
                colonY0 = 100
                colonY1 = 128
                colonW = 5
                colonH = 6
            }
        }

        val dateBaseX = if (showWday) dx + 44 else dx
        val dateXArr = intArrayOf(dateBaseX, dateBaseX + 10, dateBaseX + 26, dateBaseX + 36)
        val dateYArr = intArrayOf(dy, dy, dy, dy)

        val battDigitsX = if (showBattPercent) {
            intArrayOf(bx, bx + 10, bx + 20)
        } else {
            intArrayOf(89, 99, 109)
        }
        val battIconX = if (showBattPercent) bx + 43 else bx

        val stepsXPos = if (showKcal) 13 else sx
        val stepsLblXPos = if (showKcal) 18 else (sx + 5).coerceAtMost(122)

        val hasBar = barMode != PhotoBarMode.OFF
        val (wxX, wxY) = resolvedWeatherPos()
        return ThemeLayoutSpec(
            label = "Foto · ${clockStyle.label}",
            timeW = clockStyle.digitW,
            timeH = clockStyle.digitH,
            timeX = timeX,
            timeY = timeY,
            showColon = showColon,
            colonX = colonX,
            colonY0 = colonY0,
            colonY1 = colonY1,
            colonW = colonW,
            colonH = colonH,
            forceStaticColon = true,
            dateX = dateXArr,
            dateYArr = dateYArr,
            battX = battDigitsX,
            battY = by,
            battIconX = battIconX,
            battIconY = by,
            hideBattNum = !showBattery || !showBattPercent,
            stepsX = stepsXPos,
            stepsY = sy,
            stepsLblX = stepsLblXPos,
            stepsLblY = (sy + 30).coerceAtMost(300),
            kcalX = 112,
            kcalY = sy,
            kcalLblX = 118,
            kcalLblY = (sy + 30).coerceAtMost(300),
            singleStepsColumn = !showKcal,
            wdaySpriteX = dx,
            wdaySpriteY = dy,
            barX = resolvedBarX(),
            barY = resolvedBarY(),
            barW = 8,
            barH = 6,
            barDx = 10,
            barDy = 0,
            barCount = if (hasBar) 12 else 0,
            warnX = battIconX,
            warnY = (by + 16).coerceAtMost(315),
            warnW = if (showBattery) 24 else 0,
            warnH = if (showBattery) 3 else 0,
            showBarCaption = false,
            hasStepsArea = true,
            weatherX = wxX,
            weatherY = wxY,
            weatherSize = weatherSize.px,
        )
    }

    companion object {
        fun relativeLuma(argb: Int): Double =
            0.299 * ((argb ushr 16) and 0xFF) +
                0.587 * ((argb ushr 8) and 0xFF) +
                0.114 * (argb and 0xFF)

        fun colorsForInk(argb: Int): ResolvedColors {
            val solid = argb or 0xFF000000.toInt()
            val isLight = relativeLuma(solid) >= 115.0
            val r = (solid ushr 16) and 0xFF
            val g = (solid ushr 8) and 0xFF
            val b = solid and 0xFF
            // Bright core highlight for neon/chrome digit styles
            val cr = (r + (255 - r) * 55 / 100).coerceIn(0, 255)
            val cg = (g + (255 - g) * 55 / 100).coerceIn(0, 255)
            val cb = (b + (255 - b) * 55 / 100).coerceIn(0, 255)
            val core = if (isLight) (0xFF shl 24) or (cr shl 16) or (cg shl 8) or cb else solid
            return ResolvedColors(
                ink = solid,
                core = core,
                shadow = if (isLight) 0xFF0A0D12.toInt() else 0xFFF3F4F6.toInt(),
                ghost = if (isLight) 0xFF333C46.toInt() else 0xFF9CA3AF.toInt(),
                accent = solid,
                isLightInk = isLight,
            )
        }

        fun forPreset(preset: Preset, current: PhotoLayoutConfig = PhotoLayoutConfig()): PhotoLayoutConfig = when (preset) {
            Preset.BOTTOM -> current.copy(
                clockStyle = ClockStyle.HORIZONTAL,
                clockX = 16, clockY = 214,
                showDate = true, showWday = true, dateX = 16, dateY = 290,
                showBattery = true, battX = if (current.showBattPercent) 98 else 134, battY = 290,
                stepsX = 56, stepsY = 152,
                barY = 278,
                weatherAutoPos = true,
            )
            Preset.TOP -> current.copy(
                clockStyle = ClockStyle.HORIZONTAL,
                clockX = 16, clockY = 20,
                showDate = true, showWday = true, dateX = 16, dateY = 290,
                showBattery = true, battX = if (current.showBattPercent) 98 else 134, battY = 290,
                stepsX = 56, stepsY = 228,
                barY = 86,
                weatherAutoPos = true,
            )
            Preset.EDITORIAL -> current.copy(
                clockStyle = ClockStyle.STACKED_XXL,
                clockX = 34, clockY = 22,
                showDate = true, showWday = true, dateX = 16, dateY = 290,
                showBattery = true, battX = if (current.showBattPercent) 98 else 134, battY = 290,
                stepsX = 56, stepsY = 222,
                barY = 190,
                weatherAutoPos = true,
            )
            Preset.CENTER -> current.copy(
                clockStyle = ClockStyle.HORIZONTAL,
                clockX = 16, clockY = 128,
                showDate = true, showWday = true, dateX = 16, dateY = 290,
                showBattery = true, battX = if (current.showBattPercent) 98 else 134, battY = 290,
                stepsX = 56, stepsY = 208,
                barY = 194,
                weatherAutoPos = true,
            )
        }
    }
}
