package com.pimentel.band9uploader.n69

import android.content.Context
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 100% Clean-Room Open-Source N69 Watchface Packager for Xiaomi Smart Band 9 Active.
 *
 * Combines our from-scratch ARMv8-M engine (`assets/band9_engine_app.so`, compiled from
 * `firmware_engine/band9_engine.c`) with a dynamically generated ELF32 `resource.so`
 * and full N69 binary container (4KB header + CRC-16/XMODEM + 128B footer).
 *
 * Eliminates any dependency on proprietary Xiaomi `dial15_nine.bin` base files while
 * unlocking dynamic cf=25 palettes (up to 255 colors for backgrounds & previews) and
 * ultra-efficient dirty-tracked redraws on the watch.
 */
object N69CleanRoomBuilder {

    const val ENGINE_ASSET_NAME = "band9_engine_app.so"
    const val SPRITE_COUNT = 73
    const val MAX_GIF_FRAMES = 12
    /** Hardware-proven Band 9 Active (ATS3085E, 1 MB SRAM) glitch-free watchface ceiling (~535 KB). */
    const val MAX_SAFE_BIN_BYTES = 548_000

    private const val MAGIC_WFB9   = 0x39424657 // "WFB9"
    private const val ENGINE_VER   = 4
    private const val MAGIC_IDB9   = 0x39424449 // "IDB9"
    private const val MAGIC_N69    = 0x1234ABCD

    private const val FLAG_COLON           = 1 shl 0
    private const val FLAG_HIDE_STEPS      = 1 shl 1
    private const val FLAG_HIDE_KCAL       = 1 shl 2
    private const val FLAG_DATE_DMY        = 1 shl 3
    private const val FLAG_HIDE_LEAD_ZEROS = 1 shl 4
    private const val FLAG_HIDE_DATE       = 1 shl 5
    private const val FLAG_HIDE_BATT_NUM   = 1 shl 6
    private const val FLAG_HIDE_BATT_ICON  = 1 shl 7

    private const val FLAG2_SHOW_WEATHER   = 1 shl 0
    private const val FLAG2_ANALOG_HANDS   = 1 shl 1
    private const val FLAG2_ANALOG_SEC     = 1 shl 2
    private const val FLAG2_HIDE_TIME      = 1 shl 3

    data class SpriteSpec(
        val engineName: String,
        val studioFrameKey: String,
        val width: Int,
        val height: Int,
        val maxColors: Int,
    )

    data class EncodedSprite(
        val name: String,
        val width: Int,
        val height: Int,
        val cf25Blob: ByteArray,
    )

    /** Exact 73-sprite order matching `g_imgs.dsc[]` in `firmware_engine/band9_engine.c` v4. */
    fun spriteSpecs(
        timeW: Int = 32,
        timeH: Int = 76,
        gifFrames: Int = 0,
        gifW: Int = 172,
        gifH: Int = 320,
        wxSize: Int = 0,
        analogHands: Boolean = false,
        hideTimeDigits: Boolean = false,
        handW: IntArray = intArrayOf(12, 10, 6),
        handH: IntArray = intArrayOf(54, 74, 82),
    ): List<SpriteSpec> = buildList {
        val activeGifFrames = if (gifFrames > 1) gifFrames.coerceAtMost(MAX_GIF_FRAMES) else 0
        val safeGw = gifW.coerceIn(4, 172)
        val safeGh = gifH.coerceIn(4, 320)
        val safeWx = if (wxSize > 2) wxSize.coerceIn(16, 64) else 2
        val effTimeW = if (hideTimeDigits) 2 else timeW
        val effTimeH = if (hideTimeDigits) 2 else timeH
        add(SpriteSpec("wf_bg",      "dl15_bg",      172, 320, 255))
        add(SpriteSpec("wf_preview", "dl15_preview", 124, 222, 255))
        for (d in 0..9) add(SpriteSpec("wf_time_$d",  "dl15_time_$d",  effTimeW, effTimeH, if (hideTimeDigits) 2 else 64))
        for (d in 0..9) add(SpriteSpec("wf_steps_$d", "dl15_steps_$d", 12, 28, 48))
        for (d in 0..9) add(SpriteSpec("wf_date_$d",  "dl15_date_$d",  10, 14, 32))
        for (lvl in 0..10) add(SpriteSpec("wf_batt_$lvl", "dl15_battery_icon_$lvl", 24, 14, 32))
        add(SpriteSpec("wf_lbl_steps", "dl15_steps_en", 50, 20, 48))
        add(SpriteSpec("wf_lbl_kcal",  "dl15_kcal_en",  36, 20, 48))
        for (day in 0..6) add(SpriteSpec("wf_wday_$day", "wf_wday_$day", 38, 14, 32))
        for (idx in 1 until MAX_GIF_FRAMES) {
            val active = idx < activeGifFrames
            add(SpriteSpec(
                engineName = "wf_gif_$idx",
                studioFrameKey = "wf_gif_$idx",
                width = if (active) safeGw else 2,
                height = if (active) safeGh else 2,
                maxColors = if (active) 255 else 2,
            ))
        }
        for (idx in 0 until 7) {
            add(SpriteSpec(
                engineName = "wf_wx_$idx",
                studioFrameKey = "wf_wx_$idx",
                width = safeWx,
                height = safeWx,
                maxColors = if (safeWx > 2) 48 else 2,
            ))
        }
        val handKeys = arrayOf("wf_hand_h", "wf_hand_m", "wf_hand_s")
        for (i in 0 until 3) {
            val hw = if (analogHands) handW.getOrElse(i) { 10 }.coerceIn(4, 32) else 2
            val hh = if (analogHands) handH.getOrElse(i) { 64 }.coerceIn(16, 120) else 2
            add(SpriteSpec(
                engineName = handKeys[i],
                studioFrameKey = handKeys[i],
                width = hw,
                height = hh,
                maxColors = if (analogHands) 32 else 2,
            ))
        }
    }

    /** Estimates the final N69 `.bin` size in bytes for a given GIF frame count & cropped viewport. */
    fun estimateBinarySizeBytes(
        gifFrames: Int,
        gifW: Int = 172,
        gifH: Int = 320,
        timeW: Int = 28,
        timeH: Int = 58,
        hideSteps: Boolean = true,
    ): Int {
        val extraFrames = (gifFrames - 1).coerceIn(0, MAX_GIF_FRAMES - 1)
        val timeBytes = 10 * (timeW * timeH + 64 * 4 + 4)
        val stepsBytes = if (hideSteps) 12 * 16 else 8_000
        // N69 hdr (4KB) + app.so (13KB) + ELF tables (5KB) + wf_bg (56KB) + preview (29KB) + date/batt/wday (11KB)
        val baseBytes = 120_000 + timeBytes + stepsBytes
        val perFrameBytes = gifW.coerceIn(4, 172) * gifH.coerceIn(4, 320) + 255 * 4 + 8
        return baseBytes + extraFrames * perFrameBytes
    }

    /** Estimates the final N69 `.bin` size in KB for UI readout. */
    fun estimateBinarySizeKb(
        gifFrames: Int,
        gifW: Int = 172,
        gifH: Int = 320,
        timeW: Int = 28,
        timeH: Int = 58,
        hideSteps: Boolean = true,
    ): Int = (estimateBinarySizeBytes(gifFrames, gifW, gifH, timeW, timeH, hideSteps) + 512) / 1024

    /** Computes the maximum GIF frame count (2..12) that stays inside Band 9 Active's safe ~535 KB ceiling. */
    fun maxSafeGifFrames(
        gifW: Int = 172,
        gifH: Int = 320,
        timeW: Int = 28,
        timeH: Int = 58,
        hideSteps: Boolean = true,
    ): Int {
        var best = 2
        for (n in 2..MAX_GIF_FRAMES) {
            if (estimateBinarySizeBytes(n, gifW, gifH, timeW, timeH, hideSteps) <= MAX_SAFE_BIN_BYTES) {
                best = n
            }
        }
        return best
    }

    private val DUMMY_2X2_CF25: ByteArray = byteArrayOf(
        2, 0, 0, 0,                     // colorCount = 2
        0, 0, 0, 0,                     // pal[0] transparent
        0, 0, 0, 0xFF.toByte(),         // pal[1] opaque black
        0, 0, 0, 0,                     // 2x2 pixel indices
    )

    val SPRITE_SPECS: List<SpriteSpec> = spriteSpecs(32, 76, 0)

    private val POCKET_BOT_RECTS = listOf(
        Dial15LiveHook.AnimRect(42,  136, 20, 18, true),
        Dial15LiveHook.AnimRect(110, 136, 20, 18, true),
        Dial15LiveHook.AnimRect(44,  144, 16,  4, false),
        Dial15LiveHook.AnimRect(112, 144, 16,  4, false),
        Dial15LiveHook.AnimRect(76,  166, 20,  4, false),
    )

    private val DEFAULT_PET_RECTS = listOf(
        Dial15LiveHook.AnimRect(54,  134, 10,  8, false),
        Dial15LiveHook.AnimRect(108, 134, 10,  8, false),
        Dial15LiveHook.AnimRect(58,  138,  8,  6, false),
        Dial15LiveHook.AnimRect(106, 138,  8,  6, false),
        Dial15LiveHook.AnimRect(128, 128, 12, 10, true),
    )

    /**
     * Loads `assets/band9_engine_app.so` (Engine v4) and builds a complete, ready-to-upload N69 `.bin`
     * from the Watchface Studio's rendered bitmaps and theme configuration (including GIFs, Live Weather & Analog Hands).
     */
    fun buildFromStudioPack(
        context: Context,
        pack: RetroLcdGenerator.GeneratedPack,
        faceId: Int,
        displayTitle: String,
        dateDmy: Boolean = pack.dateDmy,
        stepsGoal: Int = 8000,
    ): ByteArray {
        val engineTemplate = context.assets.open(ENGINE_ASSET_NAME).use { it.readBytes() }
        val activeGifFrames = if (pack.gifFrameCount > 1) pack.gifFrameCount.coerceAtMost(MAX_GIF_FRAMES) else 0
        val vp = pack.gifViewport
        val specLayout = pack.layoutSpec
        val activeWxSize = if (pack.showWeather) specLayout.weatherSize else 0
        val specs = spriteSpecs(
            timeW = specLayout.timeW,
            timeH = specLayout.timeH,
            gifFrames = activeGifFrames,
            gifW = if (activeGifFrames > 1) vp.width else 172,
            gifH = if (activeGifFrames > 1) vp.height else 320,
            wxSize = activeWxSize,
            analogHands = pack.analogHands,
            hideTimeDigits = pack.hideTimeDigits,
            handW = specLayout.handW,
            handH = specLayout.handH,
        )
        val skipStepsSprites = (activeGifFrames > 1 || pack.analogHands) && pack.hideSteps && pack.hideKcal
        val encoded = specs.map { spec ->
            val isUnused2x2 = spec.width == 2 && spec.height == 2 && (
                spec.engineName.startsWith("wf_gif_") ||
                    spec.engineName.startsWith("wf_wx_") ||
                    spec.engineName.startsWith("wf_hand_") ||
                    spec.engineName.startsWith("wf_time_")
                )
            val isUnusedSteps = skipStepsSprites && (
                spec.engineName.startsWith("wf_steps_") ||
                    spec.engineName == "wf_lbl_steps" ||
                    spec.engineName == "wf_lbl_kcal"
                )
            if (isUnused2x2 || isUnusedSteps) {
                EncodedSprite(spec.engineName, 2, 2, DUMMY_2X2_CF25)
            } else {
                val rawBmp = pack.frames[spec.studioFrameKey]
                    ?: error("Sprite ausente no pack do Studio: ${spec.studioFrameKey}")
                val bmp = if (rawBmp.width == spec.width && rawBmp.height == spec.height) {
                    rawBmp
                } else {
                    Bitmap.createScaledBitmap(rawBmp, spec.width, spec.height, spec.engineName == "wf_preview")
                }
                val pixels = IntArray(spec.width * spec.height)
                bmp.getPixels(pixels, 0, spec.width, 0, 0, spec.width, spec.height)
                val blob = N69ElfFace.encodeIndexedCf25(
                    argbPixels = pixels,
                    maxColors = spec.maxColors,
                    padTo = 2,
                )
                EncodedSprite(spec.engineName, spec.width, spec.height, blob)
            }
        }
        return buildFromEncodedSprites(
            engineTemplate = engineTemplate,
            sprites = encoded,
            faceId = faceId,
            displayTitle = displayTitle,
            inkArgb = pack.liveInkArgb,
            animArgb = pack.animArgb,
            warnArgb = pack.warnArgb,
            layoutSpec = specLayout,
            wdayMode = pack.wdayMode,
            barMode = pack.barMode,
            animMode = pack.activeAnimMode,
            customAnimRects = pack.customAnimRects,
            blinkColon = pack.blinkColon,
            dateDmy = dateDmy,
            hideSteps = pack.hideSteps,
            hideKcal = pack.hideKcal,
            hideDate = pack.hideDate,
            hideLeadingZeros = pack.hideLeadingZeros,
            hideBattNum = pack.hideBattNum,
            hideBattIcon = pack.hideBattIcon,
            stepsGoal = stepsGoal,
            gifFrames = activeGifFrames,
            gifPeriodMs = if (activeGifFrames > 1) pack.gifPeriodMs else 0,
            gifX = if (activeGifFrames > 1) vp.x else 0,
            gifY = if (activeGifFrames > 1) vp.y else 0,
            showWeather = pack.showWeather,
            analogHands = pack.analogHands,
            analogShowSec = pack.analogShowSec,
            hideTimeDigits = pack.hideTimeDigits,
        )
    }

    /**
     * Pure JVM-testable clean-room N69 `.bin` builder (Engine v4, zero Android framework dependencies).
     */
    fun buildFromEncodedSprites(
        engineTemplate: ByteArray,
        sprites: List<EncodedSprite>,
        faceId: Int,
        displayTitle: String,
        inkArgb: Int,
        animArgb: Int = inkArgb,
        warnArgb: Int = 0xFFEF4444.toInt(),
        layout: WatchfaceThemes.LayoutMode = WatchfaceThemes.LayoutMode.CLASSIC_SPLIT,
        layoutSpec: WatchfaceThemes.ThemeLayoutSpec = layout.toSpec(),
        wdayMode: WatchfaceThemes.WdayMode = WatchfaceThemes.WdayMode.CASIO_RULER,
        barMode: WatchfaceThemes.BarMode = WatchfaceThemes.BarMode.SEC60,
        animMode: Int = 0,
        customAnimRects: List<Dial15LiveHook.AnimRect>? = null,
        blinkColon: Boolean = layoutSpec.showColon && !layoutSpec.forceStaticColon && barMode == WatchfaceThemes.BarMode.SEC60,
        dateDmy: Boolean = true,
        hideSteps: Boolean = false,
        hideKcal: Boolean = false,
        hideDate: Boolean = false,
        hideLeadingZeros: Boolean = true,
        hideBattNum: Boolean = layoutSpec.hideBattNum,
        hideBattIcon: Boolean = false,
        stepsGoal: Int = 8000,
        gifFrames: Int = 0,
        gifPeriodMs: Int = 0,
        gifX: Int = 0,
        gifY: Int = 0,
        showWeather: Boolean = false,
        analogHands: Boolean = layoutSpec.analogHands,
        analogShowSec: Boolean = layoutSpec.analogShowSec,
        hideTimeDigits: Boolean = layoutSpec.hideTimeDigits,
        versionStamp: String = defaultVersionStamp(),
    ): ByteArray {
        require(sprites.size == SPRITE_COUNT) {
            "Esperados $SPRITE_COUNT sprites para Engine v4, recebidos ${sprites.size}."
        }
        val safeFaceId = faceId.coerceIn(10, 99)
        val cleanTitle = displayTitle.trim()
            .replace(Regex("[^\\x20-\\x7E]"), "")
            .take(31)
            .ifBlank { "Studio $safeFaceId" }

        val appSo = patchEngineAppSo(
            template = engineTemplate,
            sprites = sprites,
            faceId = safeFaceId,
            title = cleanTitle,
            inkArgb = inkArgb,
            animArgb = animArgb,
            warnArgb = warnArgb,
            layout = layoutSpec,
            wdayMode = wdayMode,
            barMode = barMode,
            animMode = animMode,
            customAnimRects = customAnimRects,
            blinkColon = blinkColon,
            dateDmy = dateDmy,
            hideSteps = hideSteps,
            hideKcal = hideKcal,
            hideDate = hideDate,
            hideLeadingZeros = hideLeadingZeros,
            hideBattNum = hideBattNum,
            hideBattIcon = hideBattIcon,
            stepsGoal = stepsGoal,
            gifFrames = gifFrames,
            gifPeriodMs = gifPeriodMs,
            gifX = gifX,
            gifY = gifY,
            showWeather = showWeather,
            analogHands = analogHands,
            analogShowSec = analogShowSec,
            hideTimeDigits = hideTimeDigits,
        )
        val resSo = buildCleanResourceSo(sprites)
        return buildN69Container(appSo, resSo, safeFaceId, versionStamp)
    }

    /**
     * Patches the `WFB9` v4 configuration block (184 bytes = 0xB8) and `IDB9` 73-entry LVGL descriptor
     * table inside a copy of our compiled `band9_engine_app.so`.
     */
    internal fun patchEngineAppSo(
        template: ByteArray,
        sprites: List<EncodedSprite>,
        faceId: Int,
        title: String,
        inkArgb: Int,
        animArgb: Int,
        warnArgb: Int,
        layout: WatchfaceThemes.ThemeLayoutSpec,
        wdayMode: WatchfaceThemes.WdayMode,
        barMode: WatchfaceThemes.BarMode,
        animMode: Int,
        customAnimRects: List<Dial15LiveHook.AnimRect>?,
        blinkColon: Boolean,
        dateDmy: Boolean,
        hideSteps: Boolean,
        hideKcal: Boolean,
        hideDate: Boolean,
        hideLeadingZeros: Boolean,
        hideBattNum: Boolean,
        hideBattIcon: Boolean,
        stepsGoal: Int,
        gifFrames: Int = 0,
        gifPeriodMs: Int = 0,
        gifX: Int = 0,
        gifY: Int = 0,
        showWeather: Boolean = false,
        analogHands: Boolean = false,
        analogShowSec: Boolean = true,
        hideTimeDigits: Boolean = false,
    ): ByteArray {
        val out = template.copyOf()
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        // 1. Locate & patch WFB9 v4 wf_engine_cfg_t (0xB8 = 184 bytes, strictly 4-byte aligned)
        val cfgOff = findAlignedU32Pair(out, MAGIC_WFB9, ENGINE_VER)
        require(cfgOff >= 0 && cfgOff + 0xB8 <= out.size) {
            "Bloco de configuração WFB9 v4 não encontrado em band9_engine_app.so."
        }

        val amsBytes = String.format(Locale.ROOT, "dial_%02d", faceId).toByteArray(Charsets.US_ASCII)
        out.fill(0, cfgOff + 0x08, cfgOff + 0x18)
        System.arraycopy(amsBytes, 0, out, cfgOff + 0x08, minOf(amsBytes.size, 15))

        val titleBytes = title.toByteArray(Charsets.US_ASCII)
        out.fill(0, cfgOff + 0x18, cfgOff + 0x38)
        System.arraycopy(titleBytes, 0, out, cfgOff + 0x18, minOf(titleBytes.size, 31))

        bb.putShort(cfgOff + 0x38, Dial15LiveHook.argbToRgb565(inkArgb).toShort())
        bb.putShort(cfgOff + 0x3A, Dial15LiveHook.argbToRgb565(animArgb).toShort())
        bb.putShort(cfgOff + 0x3C, Dial15LiveHook.argbToRgb565(warnArgb).toShort())
        bb.putShort(cfgOff + 0x3E, stepsGoal.coerceIn(500, 60000).toShort())

        for (i in 0 until 4) bb.putShort(cfgOff + 0x40 + i * 2, layout.timeY[i].toShort())
        for (i in 0 until 4) bb.putShort(cfgOff + 0x48 + i * 2, layout.dateYArr[i].toShort())
        bb.putShort(cfgOff + 0x50, layout.battY.toShort())
        bb.putShort(cfgOff + 0x52, layout.battIconY.toShort())
        bb.putShort(cfgOff + 0x54, layout.stepsY.toShort())
        bb.putShort(cfgOff + 0x56, layout.stepsLblY.toShort())
        bb.putShort(cfgOff + 0x58, layout.kcalY.toShort())
        bb.putShort(cfgOff + 0x5A, layout.kcalLblY.toShort())
        val activeWdayY = if (wdayMode == WatchfaceThemes.WdayMode.PTBR_SPRITE) layout.wdaySpriteY else layout.wdayY
        bb.putShort(cfgOff + 0x5C, activeWdayY.toShort())
        bb.putShort(cfgOff + 0x5E, layout.secY.toShort())
        bb.putShort(cfgOff + 0x60, layout.ind24Y.toShort())
        bb.putShort(cfgOff + 0x62, layout.barY.toShort())
        bb.putShort(cfgOff + 0x64, layout.colonY0.toShort())
        bb.putShort(cfgOff + 0x66, layout.colonY1.toShort())
        bb.putShort(cfgOff + 0x68, layout.warnY.toShort())
        val safeGifFrames = if (gifFrames > 1) gifFrames.coerceIn(2, MAX_GIF_FRAMES) else 0
        val safeGifPeriod = if (safeGifFrames > 1) gifPeriodMs.coerceIn(60, 2000) else 0
        bb.putShort(cfgOff + 0x6A, safeGifPeriod.toShort())

        for (i in 0 until 4) out[cfgOff + 0x6C + i] = (layout.timeX[i] and 0xFF).toByte()
        for (i in 0 until 4) out[cfgOff + 0x70 + i] = (layout.dateX[i] and 0xFF).toByte()
        for (i in 0 until 3) out[cfgOff + 0x74 + i] = (layout.battX[i] and 0xFF).toByte()
        out[cfgOff + 0x77] = (layout.battIconX and 0xFF).toByte()
        out[cfgOff + 0x78] = (layout.stepsX and 0xFF).toByte()
        out[cfgOff + 0x79] = (layout.stepsLblX and 0xFF).toByte()
        out[cfgOff + 0x7A] = (layout.kcalX and 0xFF).toByte()
        out[cfgOff + 0x7B] = (layout.kcalLblX and 0xFF).toByte()
        val activeWdayX = if (wdayMode == WatchfaceThemes.WdayMode.PTBR_SPRITE) layout.wdaySpriteX else layout.wdayX
        out[cfgOff + 0x7C] = (activeWdayX and 0xFF).toByte()
        out[cfgOff + 0x7D] = (layout.secX and 0xFF).toByte()
        out[cfgOff + 0x7E] = (layout.ind24X and 0xFF).toByte()
        out[cfgOff + 0x7F] = (layout.barX and 0xFF).toByte()
        out[cfgOff + 0x80] = (layout.barW and 0xFF).toByte()
        out[cfgOff + 0x81] = (layout.barH and 0xFF).toByte()
        out[cfgOff + 0x82] = layout.barDx.toByte()
        out[cfgOff + 0x83] = layout.barDy.toByte()
        out[cfgOff + 0x84] = (layout.barCount.coerceIn(0, 15) and 0xFF).toByte()
        out[cfgOff + 0x85] = (layout.colonX and 0xFF).toByte()
        out[cfgOff + 0x86] = (layout.colonW and 0xFF).toByte()
        out[cfgOff + 0x87] = (layout.colonH and 0xFF).toByte()
        out[cfgOff + 0x88] = (layout.warnX and 0xFF).toByte()
        out[cfgOff + 0x89] = (layout.warnW and 0xFF).toByte()
        out[cfgOff + 0x8A] = (layout.warnH and 0xFF).toByte()

        var flags = 0
        if (blinkColon && layout.showColon) flags = flags or FLAG_COLON
        if (hideSteps) flags = flags or FLAG_HIDE_STEPS
        if (hideKcal) flags = flags or FLAG_HIDE_KCAL
        if (dateDmy) flags = flags or FLAG_DATE_DMY
        if (hideLeadingZeros) flags = flags or FLAG_HIDE_LEAD_ZEROS
        if (hideDate) flags = flags or FLAG_HIDE_DATE
        if (hideBattNum) flags = flags or FLAG_HIDE_BATT_NUM
        if (hideBattIcon) flags = flags or FLAG_HIDE_BATT_ICON
        out[cfgOff + 0x8B] = (flags and 0xFF).toByte()
        out[cfgOff + 0x8C] = (wdayMode.wireCode and 0xFF).toByte()
        out[cfgOff + 0x8D] = (barMode.wireCode and 0xFF).toByte()
        out[cfgOff + 0x8E] = (animMode and 0xFF).toByte()
        out[cfgOff + 0x8F] = (safeGifFrames and 0xFF).toByte()

        val rects = when {
            customAnimRects != null && customAnimRects.size == 5 -> customAnimRects
            animMode == 1 -> POCKET_BOT_RECTS
            else -> DEFAULT_PET_RECTS
        }
        for (i in 0 until 5) {
            val r = rects[i]
            val x = r.x.coerceIn(0, 171)
            val y = r.y.coerceIn(0, 319)
            val w = r.w.coerceIn(1, 172)
            val hFlags = (r.h.coerceIn(1, 127) and 0x7F) or (if (r.useAnimColor) 0x80 else 0)
            val packed = x or (y shl 8) or (w shl 16) or (hFlags shl 24)
            bb.putInt(cfgOff + 0x90 + i * 4, packed)
        }
        // In GIF mode (anim_mode == 0), anim_rects[0] stores the cropped GIF overlay origin (gifX, gifY)
        if (safeGifFrames > 1) {
            val packedPos = (gifX.coerceIn(0, 170) and 0xFFFF) or ((gifY.coerceIn(0, 318) and 0xFFFF) shl 16)
            bb.putInt(cfgOff + 0x90, packedPos)
        }

        // Engine v4 extension (+0xA4..+0xB7): Live Weather Icon & Real Rotating Analog Hands
        bb.putShort(cfgOff + 0xA4, layout.weatherY.coerceIn(0, 300).toShort())
        bb.putShort(cfgOff + 0xA6, layout.analogCy.coerceIn(0, 319).toShort())
        out[cfgOff + 0xA8] = (layout.weatherX.coerceIn(0, 156) and 0xFF).toByte()
        out[cfgOff + 0xA9] = (layout.analogCx.coerceIn(0, 171) and 0xFF).toByte()
        var flags2 = 0
        if (showWeather) flags2 = flags2 or FLAG2_SHOW_WEATHER
        if (analogHands) flags2 = flags2 or FLAG2_ANALOG_HANDS
        if (analogHands && analogShowSec) flags2 = flags2 or FLAG2_ANALOG_SEC
        if (hideTimeDigits) flags2 = flags2 or FLAG2_HIDE_TIME
        out[cfgOff + 0xAA] = (flags2 and 0xFF).toByte()
        out[cfgOff + 0xAB] = 0
        for (i in 0 until 3) out[cfgOff + 0xAC + i] = (layout.handPx.getOrElse(i) { 4 }.coerceIn(0, 64) and 0xFF).toByte()
        out[cfgOff + 0xAF] = 0
        for (i in 0 until 3) out[cfgOff + 0xB0 + i] = (layout.handPy.getOrElse(i) { 48 }.coerceIn(0, 120) and 0xFF).toByte()
        out[cfgOff + 0xB3] = 0
        bb.putInt(cfgOff + 0xB4, 0)

        // 2. Locate & patch IDB9 lv_img_dsc_t table (73 x 12 bytes, with dynamic w x h per sprite!)
        val idbOff = findAlignedU32Pair(out, MAGIC_IDB9, sprites.size)
        require(idbOff >= 0 && idbOff + 8 + sprites.size * 12 <= out.size) {
            "Tabela de descritores IDB9 ($SPRITE_COUNT sprites) não encontrada em band9_engine_app.so."
        }
        val dscBase = idbOff + 8
        for (i in sprites.indices) {
            val sp = sprites[i]
            val hdr = 25 or (sp.width shl 10) or (sp.height shl 21)
            bb.putInt(dscBase + i * 12, hdr)
            bb.putInt(dscBase + i * 12 + 4, sp.cf25Blob.size)
        }

        return out
    }

    /**
     * Generates a byte-exact clean-room ELF32 `ET_DYN` `resource.so` matching the
     * Actions/Xiaomi N69 dynamic loader ABI:
     * - 3 Program Headers (`PT_LOAD` R align=4, `PT_LOAD` RW align=4, `PT_DYNAMIC` align=4)
     * - Valid SysV `DT_HASH`, `.dynsym`, `.dynstr`, `.rel.dyn` (`R_ARM_ABS32` only)
     * - Exports `<name>_map` (`.rodata`) and `<name>` (`lv_img_dsc_t` in `.data.rel.ro`)
     */
    internal fun buildCleanResourceSo(sprites: List<EncodedSprite>): ByteArray {
        val n = sprites.size
        val nsyms = 1 + 2 * n

        // 1. Build .dynstr
        val dynstr = ByteArrayOutputStream()
        dynstr.write(0)
        val strOff = HashMap<String, Int>(2 * n + 2)
        fun addStr(s: String): Int = strOff.getOrPut(s) {
            val pos = dynstr.size()
            dynstr.write(s.toByteArray(Charsets.US_ASCII))
            dynstr.write(0)
            pos
        }
        for (sp in sprites) {
            addStr(sp.name)
            addStr("${sp.name}_map")
        }
        val dynstrBytes = dynstr.toByteArray()

        // 2. Build SysV .hash (nbucket=67, nchain=nsyms)
        val nbucket = 67
        val buckets = IntArray(nbucket)
        val chains = IntArray(nsyms)
        val symNames = Array(nsyms) { idx ->
            when {
                idx == 0 -> ""
                idx <= n -> "${sprites[idx - 1].name}_map"
                else -> sprites[idx - 1 - n].name
            }
        }
        for (idx in 1 until nsyms) {
            val h = (elfSysVHash(symNames[idx]).toLong() and 0xFFFFFFFFL) % nbucket.toLong()
            val b = h.toInt()
            chains[idx] = buckets[b]
            buckets[b] = idx
        }
        val hashBuf = ByteBuffer.allocate((2 + nbucket + nsyms) * 4).order(ByteOrder.LITTLE_ENDIAN)
        hashBuf.putInt(nbucket)
        hashBuf.putInt(nsyms)
        for (v in buckets) hashBuf.putInt(v)
        for (v in chains) hashBuf.putInt(v)
        val hashBytes = hashBuf.array()

        // 3. Layout PH[0] (R)
        val ehdrSz = 52
        val phdrSz = 32 * 3
        val hashOff = ehdrSz + phdrSz                 // 0x94
        val dynsymOff = hashOff + hashBytes.size
        val dynsymSz = nsyms * 16
        val dynstrOff = dynsymOff + dynsymSz
        val dynstrSz = dynstrBytes.size
        val reldynOff = align4(dynstrOff + dynstrSz)
        val reldynSz = n * 8
        val rodataOff = align4(reldynOff + reldynSz)

        val rodata = ByteArrayOutputStream()
        val mapVaddrs = IntArray(n)
        for (i in 0 until n) {
            while ((rodata.size() and 3) != 0) rodata.write(0)
            mapVaddrs[i] = rodataOff + rodata.size()
            rodata.write(sprites[i].cf25Blob)
        }
        while ((rodata.size() and 3) != 0) rodata.write(0)
        val rodataBytes = rodata.toByteArray()

        // 4. Layout PH[1] (RW) — exact file_off == vaddr, 4-byte aligned
        val datarelOff = rodataOff + rodataBytes.size
        val datarelSz = n * 12
        val dynamicOff = datarelOff + datarelSz
        val dynPairs = intArrayOf(
            4,  hashOff,      // DT_HASH
            5,  dynstrOff,    // DT_STRTAB
            6,  dynsymOff,    // DT_SYMTAB
            10, dynstrSz,     // DT_STRSZ
            11, 16,           // DT_SYMENT
            17, reldynOff,    // DT_REL
            18, reldynSz,     // DT_RELSZ
            19, 8,            // DT_RELENT
            0,  0,            // DT_NULL
        )
        val dynamicSz = dynPairs.size * 4
        val gotOff = dynamicOff + dynamicSz
        val gotSz = 12
        val rwEnd = gotOff + gotSz

        // 5. Build .data.rel.ro + .rel.dyn
        val datarelBuf = ByteBuffer.allocate(datarelSz).order(ByteOrder.LITTLE_ENDIAN)
        val reldynBuf = ByteBuffer.allocate(reldynSz).order(ByteOrder.LITTLE_ENDIAN)
        val dscVaddrs = IntArray(n)
        for (i in 0 until n) {
            val sp = sprites[i]
            val dscVa = datarelOff + i * 12
            dscVaddrs[i] = dscVa
            val hdr = 25 or (sp.width shl 10) or (sp.height shl 21)
            datarelBuf.putInt(hdr)
            datarelBuf.putInt(sp.cf25Blob.size)
            datarelBuf.putInt(0)
            val symIdx = 1 + i
            reldynBuf.putInt(dscVa + 8)
            reldynBuf.putInt((symIdx shl 8) or 2) // R_ARM_ABS32
        }

        // 6. Build .dynsym (shndx: 5=.rodata, 6=.data.rel.ro)
        val dynsymBuf = ByteBuffer.allocate(dynsymSz).order(ByteOrder.LITTLE_ENDIAN)
        dynsymBuf.position(16) // STN_UNDEF (16 zero bytes)
        for (i in 0 until n) {
            val sp = sprites[i]
            dynsymBuf.putInt(strOff.getValue("${sp.name}_map"))
            dynsymBuf.putInt(mapVaddrs[i])
            dynsymBuf.putInt(sp.cf25Blob.size)
            dynsymBuf.put(0x11.toByte()) // STB_GLOBAL | STT_OBJECT
            dynsymBuf.put(0)
            dynsymBuf.putShort(5)        // .rodata
        }
        for (i in 0 until n) {
            val sp = sprites[i]
            dynsymBuf.putInt(strOff.getValue(sp.name))
            dynsymBuf.putInt(dscVaddrs[i])
            dynsymBuf.putInt(12)
            dynsymBuf.put(0x11.toByte())
            dynsymBuf.put(0)
            dynsymBuf.putShort(6)        // .data.rel.ro
        }

        // 7. Build .shstrtab & Section Headers
        val shstr = ByteArrayOutputStream()
        shstr.write(0)
        val shNames = HashMap<String, Int>()
        val secList = listOf(".hash", ".dynsym", ".dynstr", ".rel.dyn", ".rodata", ".data.rel.ro", ".dynamic", ".got", ".shstrtab")
        for (sn in secList) {
            shNames[sn] = shstr.size()
            shstr.write(sn.toByteArray(Charsets.US_ASCII))
            shstr.write(0)
        }
        val shstrBytes = shstr.toByteArray()
        val shstrOff = rwEnd
        val shdrOff = align4(shstrOff + shstrBytes.size)
        val shCount = 10

        val out = ByteArray(shdrOff + shCount * 40)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        // ELF32 Header
        out[0] = 0x7F; out[1] = 'E'.code.toByte(); out[2] = 'L'.code.toByte(); out[3] = 'F'.code.toByte()
        out[4] = 1; out[5] = 1; out[6] = 1
        bb.putShort(16, 3)            // ET_DYN
        bb.putShort(18, 40)           // EM_ARM
        bb.putInt(20, 1)              // EV_CURRENT
        bb.putInt(24, 0)              // e_entry
        bb.putInt(28, ehdrSz)         // e_phoff
        bb.putInt(32, shdrOff)        // e_shoff
        bb.putInt(36, 0x05000400)     // e_flags (EABI5 + HardFP)
        bb.putShort(40, 52)           // e_ehsize
        bb.putShort(42, 32)           // e_phentsize
        bb.putShort(44, 3)            // e_phnum
        bb.putShort(46, 40)           // e_shentsize
        bb.putShort(48, shCount.toShort())
        bb.putShort(50, 9)            // e_shstrndx = .shstrtab

        // Program Headers (all p_align = 4)
        fun putPhdr(idx: Int, type: Int, off: Int, va: Int, fsz: Int, msz: Int, fl: Int) {
            val p = ehdrSz + idx * 32
            bb.putInt(p, type)
            bb.putInt(p + 4, off)
            bb.putInt(p + 8, va)
            bb.putInt(p + 12, va)
            bb.putInt(p + 16, fsz)
            bb.putInt(p + 20, msz)
            bb.putInt(p + 24, fl)
            bb.putInt(p + 28, 4)
        }
        putPhdr(0, 1, 0,          0,          datarelOff,          datarelOff,          4)
        putPhdr(1, 1, datarelOff, datarelOff, rwEnd - datarelOff,  rwEnd - datarelOff,  6)
        putPhdr(2, 2, dynamicOff, dynamicOff, dynamicSz,           dynamicSz,           6)

        // Section contents
        System.arraycopy(hashBytes, 0, out, hashOff, hashBytes.size)
        System.arraycopy(dynsymBuf.array(), 0, out, dynsymOff, dynsymSz)
        System.arraycopy(dynstrBytes, 0, out, dynstrOff, dynstrSz)
        System.arraycopy(reldynBuf.array(), 0, out, reldynOff, reldynSz)
        System.arraycopy(rodataBytes, 0, out, rodataOff, rodataBytes.size)
        System.arraycopy(datarelBuf.array(), 0, out, datarelOff, datarelSz)
        for (i in dynPairs.indices) bb.putInt(dynamicOff + i * 4, dynPairs[i])
        bb.putInt(gotOff, dynamicOff)
        System.arraycopy(shstrBytes, 0, out, shstrOff, shstrBytes.size)

        // Section Headers
        fun putShdr(idx: Int, name: Int, type: Int, flags: Int, addr: Int, off: Int, sz: Int, link: Int, info: Int, align: Int, es: Int) {
            val p = shdrOff + idx * 40
            bb.putInt(p, name); bb.putInt(p + 4, type); bb.putInt(p + 8, flags)
            bb.putInt(p + 12, addr); bb.putInt(p + 16, off); bb.putInt(p + 20, sz)
            bb.putInt(p + 24, link); bb.putInt(p + 28, info); bb.putInt(p + 32, align); bb.putInt(p + 36, es)
        }
        putShdr(1, shNames.getValue(".hash"),        5,  2, hashOff,    hashOff,    hashBytes.size,   2, 0, 4, 4)
        putShdr(2, shNames.getValue(".dynsym"),      11, 2, dynsymOff,  dynsymOff,  dynsymSz,         3, 1, 4, 16)
        putShdr(3, shNames.getValue(".dynstr"),      3,  2, dynstrOff,  dynstrOff,  dynstrSz,         0, 0, 1, 0)
        putShdr(4, shNames.getValue(".rel.dyn"),     9,  2, reldynOff,  reldynOff,  reldynSz,         2, 0, 4, 8)
        putShdr(5, shNames.getValue(".rodata"),      1,  2, rodataOff,  rodataOff,  rodataBytes.size, 0, 0, 4, 0)
        putShdr(6, shNames.getValue(".data.rel.ro"), 1,  3, datarelOff, datarelOff, datarelSz,        0, 0, 4, 0)
        putShdr(7, shNames.getValue(".dynamic"),     6,  3, dynamicOff, dynamicOff, dynamicSz,        3, 0, 4, 8)
        putShdr(8, shNames.getValue(".got"),         1,  3, gotOff,     gotOff,     gotSz,            0, 0, 4, 4)
        putShdr(9, shNames.getValue(".shstrtab"),    3,  0, 0,          shstrOff,   shstrBytes.size,  0, 0, 1, 0)

        return out
    }

    /**
     * Packages `app.so` + `resource.so` into a complete Band 9 Active N69 container:
     * 4096B header + app.so + resource.so + 128B `A5 A5 A5 A5` version footer.
     */
    internal fun buildN69Container(
        appSo: ByteArray,
        resSo: ByteArray,
        faceId: Int,
        versionStamp: String = defaultVersionStamp(),
    ): ByteArray {
        val headerSize = 0x1000
        val footerSize = 0x80
        val out = ByteArray(headerSize + appSo.size + resSo.size + footerSize)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        // Header metadata
        bb.putInt(0x00, MAGIC_N69)
        bb.putInt(0x04, headerSize)
        bb.putInt(0x08, footerSize)

        val containerName = String.format(Locale.ROOT, "N69_id_%d_%04X_band9_engine_v1.bin", faceId, faceId)
            .toByteArray(Charsets.US_ASCII)
        System.arraycopy(containerName, 0, out, 0x0C, minOf(containerName.size, 47))

        val author = "band9studio".toByteArray(Charsets.US_ASCII)
        System.arraycopy(author, 0, out, 0x3C, author.size)

        val verBytes = versionStamp.toByteArray(Charsets.US_ASCII)
        val verLen = minOf(verBytes.size, 23)
        System.arraycopy(verBytes, 0, out, 0x4C, verLen)

        bb.putInt(0x64, 1)
        bb.putInt(0x68, -1)
        bb.putInt(0x6C, appSo.size + resSo.size)
        bb.putInt(0x70, 2)
        bb.putInt(0x74, faceId)
        bb.putInt(0x78, -1)
        bb.putShort(0x7C, (-1).toShort())
        bb.putShort(0x7E, 0)
        bb.putInt(0x80, 0x14)

        // Entry 0: app.so
        bb.putInt(0x100, Dial15LiveHook.crc16Xmodem(appSo))
        bb.putInt(0x104, headerSize)
        bb.putInt(0x108, appSo.size)
        val appName = "app.so".toByteArray(Charsets.US_ASCII)
        System.arraycopy(appName, 0, out, 0x10C, appName.size)

        // Entry 1: resource.so
        val resOff = headerSize + appSo.size
        bb.putInt(0x14C, Dial15LiveHook.crc16Xmodem(resSo))
        bb.putInt(0x150, resOff)
        bb.putInt(0x154, resSo.size)
        val resName = "resource.so".toByteArray(Charsets.US_ASCII)
        System.arraycopy(resName, 0, out, 0x158, resName.size)

        // Payloads
        System.arraycopy(appSo, 0, out, headerSize, appSo.size)
        System.arraycopy(resSo, 0, out, resOff, resSo.size)

        // 128-byte A5 A5 A5 A5 version footer
        val footOff = resOff + resSo.size
        for (i in 0 until 4) out[footOff + i] = 0xA5.toByte()
        System.arraycopy(verBytes, 0, out, footOff + 4, verLen)

        return out
    }

    private fun align4(v: Int): Int = (v + 3) and 3.inv()

    private fun elfSysVHash(name: String): Int {
        var h = 0
        for (ch in name) {
            h = (h shl 4) + (ch.code and 0xFF)
            val g = h and 0xF0000000.toInt()
            if (g != 0) h = h xor (g ushr 24)
            h = h and g.inv()
        }
        return h
    }

    private fun findAlignedU32(buf: ByteArray, value: Int): Int {
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        var off = 0
        while (off + 4 <= buf.size) {
            if (bb.getInt(off) == value) return off
            off += 4
        }
        return -1
    }

    private fun findAlignedU32Pair(buf: ByteArray, v0: Int, v1: Int): Int {
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        var off = 0
        while (off + 8 <= buf.size) {
            if (bb.getInt(off) == v0 && bb.getInt(off + 4) == v1) return off
            off += 4
        }
        return -1
    }

    private fun defaultVersionStamp(): String =
        "ver-" + SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.ROOT).format(Date())
}
