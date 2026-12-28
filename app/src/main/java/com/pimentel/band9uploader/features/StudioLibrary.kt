package com.pimentel.band9uploader.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Typeface
import com.pimentel.band9uploader.n69.GifFrameExtractor
import com.pimentel.band9uploader.n69.N69CleanRoomBuilder
import com.pimentel.band9uploader.n69.PhotoLayoutConfig
import com.pimentel.band9uploader.n69.RetroLcdGenerator
import com.pimentel.band9uploader.n69.WatchfaceThemes
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Persistent on-device Watchface Studio gallery library (`filesDir/studio_library/<id>/`).
 *
 * Saves complete custom watchfaces — Themes, Photos, and animated GIFs — including their
 * original media (`media.gif` / `media.png`), imported `.ttf`/`.otf` font, crisp `thumb.png`,
 * and every layout/zoom/pan/backdrop/color/outline setting so users can swap watchfaces onto
 * the Band 9 Active's limited flash memory in one tap.
 *
 * Core JSON codec (`encodeMeta` / `decodeMeta`) is pure Kotlin for direct JVM unit testing.
 */
object StudioLibrary {

    private const val DIR_NAME = "studio_library"
    private const val META_FILE = "meta.json"
    private const val THUMB_FILE = "thumb.png"

    enum class Kind(val wire: String, val badge: String) {
        THEME("THEME", "★ SALVO"),
        PHOTO("PHOTO", "🖼 FOTO"),
        GIF("GIF", "🎞 GIF"),
    }

    data class SavedWatchface(
        val id: String,
        val name: String,
        val kind: Kind,
        val createdAtMs: Long,
        val themeName: String,
        val paletteId: String,
        val title: String = "",
        val subtitle: String = "",
        val liveArm: Boolean = true,
        val anim: Boolean = false,
        val ghosts: Boolean = true,
        val showStepsKcal: Boolean = true,
        val showWeather: Boolean = false,
        val weatherStyle: String = WatchfaceThemes.WeatherIconStyle.AUTO.name,
        val weatherColor: String = WatchfaceThemes.WeatherColorMode.COLORFUL.name,
        val dateDmy: Boolean = true,
        val fontOverride: String = "",
        val customFontFileName: String = "",
        val customFontDisplayName: String = "",
        val inkOverride: Int = 0,
        val effectOverride: String = "",
        val mediaFileName: String = "",
        val gifTargetFrames: Int = 8,
        val gifPeriodMs: Int = 180,
        val photoLayout: PhotoLayoutConfig = PhotoLayoutConfig(),
    )

    private fun rootDir(context: Context): File =
        File(context.applicationContext.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    private fun entryDir(context: Context, id: String): File {
        val safeId = sanitizeId(id)
        return File(rootDir(context), safeId)
    }

    internal fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64).ifBlank { "wf_${System.currentTimeMillis()}" }

    fun newId(): String = "wf_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"

    fun thumbFile(context: Context, id: String): File = File(entryDir(context, id), THUMB_FILE)

    fun mediaFile(context: Context, item: SavedWatchface): File? =
        item.mediaFileName.takeIf { it.isNotBlank() }?.let { File(entryDir(context, item.id), it) }

    fun fontFile(context: Context, item: SavedWatchface): File? =
        item.customFontFileName.takeIf { it.isNotBlank() }?.let { File(entryDir(context, item.id), it) }

    /** Lists all saved watchfaces sorted newest-first. */
    fun list(context: Context): List<SavedWatchface> {
        val root = rootDir(context)
        val dirs = root.listFiles { f -> f.isDirectory } ?: return emptyList()
        val items = ArrayList<SavedWatchface>(dirs.size)
        for (dir in dirs) {
            val meta = File(dir, META_FILE)
            if (!meta.isFile) continue
            try {
                decodeMeta(meta.readText(Charsets.UTF_8))?.let { items.add(it) }
            } catch (_: Exception) {
                // Skip corrupted entries rather than failing the whole gallery
            }
        }
        items.sortByDescending { it.createdAtMs }
        return items
    }

    /**
     * One-time non-destructive migration of older `prefs.studioFavoritesRaw` entries into the new
     * file-backed Studio Library so users keep all previously saved favorites automatically.
     */
    fun migrateLegacyFavoritesIfNeeded(context: Context, prefs: AppPrefs) {
        val legacy = ConfigBackup.decodeFavorites(prefs.studioFavoritesRaw)
        if (legacy.isEmpty()) return
        val existingIds = list(context).map { it.id }.toSet()
        var seq = System.currentTimeMillis() - legacy.size * 1000L
        for (fav in legacy) {
            val id = sanitizeId("legacy_${fav.id}")
            if (id in existingIds) continue
            val theme = WatchfaceThemes.ThemeStyle.entries.firstOrNull { it.name == fav.themeName } ?: continue
            val pal = theme.palettes.firstOrNull { it.id == fav.paletteId } ?: theme.palettes.first()
            val item = SavedWatchface(
                id = id,
                name = fav.title.ifBlank { "${theme.displayName} · ${pal.displayName}" }.take(28),
                kind = Kind.THEME,
                createdAtMs = seq++,
                themeName = theme.name,
                paletteId = pal.id,
                title = fav.title,
                subtitle = fav.subtitle,
                liveArm = fav.liveArm,
                anim = fav.anim,
                ghosts = fav.ghosts,
                showStepsKcal = !theme.defaultHideStepsKcal,
                dateDmy = fav.dateDmy,
                fontOverride = fav.fontOverride,
                inkOverride = fav.inkOverride,
                effectOverride = fav.effectOverride,
            )
            val dir = entryDir(context, id).apply { mkdirs() }
            File(dir, META_FILE).writeText(encodeMeta(item), Charsets.UTF_8)
        }
        prefs.studioFavoritesRaw = ""
    }

    /** Saves or updates a complete watchface entry (meta + thumbnail + optional GIF/Photo + optional TTF/OTF). */
    fun save(
        context: Context,
        item: SavedWatchface,
        previewBitmap: Bitmap,
        rawGifBytes: ByteArray? = null,
        rawPhotoBitmap: Bitmap? = null,
        customFontSourceFile: File? = null,
    ): SavedWatchface {
        val safeId = sanitizeId(item.id)
        val dir = entryDir(context, safeId).apply { mkdirs() }

        // 1. Save crisp 86x160 gallery thumbnail
        val thumb = Bitmap.createScaledBitmap(previewBitmap, 86, 160, false)
        File(dir, THUMB_FILE).outputStream().use { out ->
            thumb.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        if (thumb !== previewBitmap) thumb.recycle()

        // 2. Save lossless source media (only for PHOTO / GIF; clean stale media when overwriting)
        var mediaName = item.mediaFileName
        when (item.kind) {
            Kind.GIF -> {
                if (rawGifBytes != null) {
                    File(dir, "media.png").delete()
                    File(dir, "media.gif").writeBytes(rawGifBytes)
                    mediaName = "media.gif"
                }
            }
            Kind.PHOTO -> {
                if (rawPhotoBitmap != null) {
                    File(dir, "media.gif").delete()
                    File(dir, "media.png").outputStream().use { out ->
                        rawPhotoBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    mediaName = "media.png"
                }
            }
            Kind.THEME -> {
                File(dir, "media.gif").delete()
                File(dir, "media.png").delete()
                mediaName = ""
            }
        }

        // 3. Persist imported .ttf / .otf font inside entry folder if active
        var fontFileName = item.customFontFileName
        if (customFontSourceFile != null && customFontSourceFile.isFile) {
            val ext = if (customFontSourceFile.name.lowercase(Locale.ROOT).endsWith(".otf")) ".otf" else ".ttf"
            val dstFont = File(dir, "font$ext")
            if (customFontSourceFile.absolutePath != dstFont.absolutePath) {
                File(dir, "font.ttf").delete()
                File(dir, "font.otf").delete()
                customFontSourceFile.copyTo(dstFont, overwrite = true)
            }
            fontFileName = dstFont.name
        } else if (item.customFontDisplayName.isBlank()) {
            File(dir, "font.ttf").delete()
            File(dir, "font.otf").delete()
            fontFileName = ""
        }

        val finalItem = item.copy(
            id = safeId,
            mediaFileName = mediaName,
            customFontFileName = fontFileName,
        )
        File(dir, META_FILE).writeText(encodeMeta(finalItem), Charsets.UTF_8)
        return finalItem
    }

    fun rename(context: Context, id: String, newName: String): SavedWatchface? {
        val dir = entryDir(context, id)
        val meta = File(dir, META_FILE)
        if (!meta.isFile) return null
        val cur = decodeMeta(meta.readText(Charsets.UTF_8)) ?: return null
        val updated = cur.copy(name = newName.trim().take(28).ifBlank { cur.name })
        meta.writeText(encodeMeta(updated), Charsets.UTF_8)
        return updated
    }

    fun delete(context: Context, id: String): Boolean {
        val dir = entryDir(context, id)
        return if (dir.exists()) dir.deleteRecursively() else false
    }

    /**
     * Headlessly compiles any saved Watchface Studio entry (Theme, Photo, or animated GIF) into a
     * ready-to-upload Band 9 Active N69 `.bin` payload for [faceId] — used by Dynamic Slot rotation.
     * Must be called on a background thread.
     */
    fun compileToN69(
        context: Context,
        item: SavedWatchface,
        faceId: Int,
        stepsGoal: Int = 8000,
    ): ByteArray {
        val theme = WatchfaceThemes.ThemeStyle.entries.firstOrNull { it.name == item.themeName }
            ?: WatchfaceThemes.ThemeStyle.CHRONO_ATELIER
        val pal = theme.palettes.firstOrNull { it.id == item.paletteId } ?: theme.palettes.first()
        val pl = item.photoLayout.copy(dateDmy = item.dateDmy)
        val backdrop = pl.resolveExplicitBackdropArgb(pal)

        val customTf = fontFile(context, item)?.takeIf { it.isFile }?.let { f ->
            try {
                Typeface.createFromFile(f).takeIf { it != Typeface.DEFAULT }
            } catch (_: Exception) {
                null
            }
        }

        val bitmapsToRecycle = ArrayList<Bitmap>()
        var customPhoto: Bitmap? = null
        var gifFrames: List<Bitmap> = emptyList()
        var gifViewport = GifFrameExtractor.GifViewport(0, 0, 172, 320)
        var gifPeriodMs = item.gifPeriodMs.coerceIn(GifFrameExtractor.MIN_PERIOD_MS, GifFrameExtractor.MAX_PERIOD_MS)

        try {
            val mediaF = mediaFile(context, item)?.takeIf { it.isFile }
            when (item.kind) {
                Kind.GIF -> {
                    require(mediaF != null) { "Arquivo GIF ausente para '${item.name}'." }
                    val bytes = mediaF.readBytes()
                    val gif = GifFrameExtractor.decode(bytes, maxCapturedFrames = 24, maxEdgePx = 420)
                    val vp = GifFrameExtractor.computeViewport(
                        gif.sourceWidth,
                        gif.sourceHeight,
                        pl.fitMode,
                        zoom = pl.resolvedZoom(),
                        panX = pl.resolvedPanX(),
                        panY = pl.resolvedPanY(),
                    )
                    val safeCap = N69CleanRoomBuilder.maxSafeGifFrames(
                        gifW = vp.width,
                        gifH = vp.height,
                        timeW = pl.clockStyle.digitW,
                        timeH = pl.clockStyle.digitH,
                        hideSteps = !pl.showSteps,
                    )
                    val maxFrames = minOf(safeCap, gif.frames.size).coerceAtLeast(2)
                    val count = item.gifTargetFrames.coerceIn(2, maxFrames)
                    val rendered = GifFrameExtractor.renderBandFrames(
                        gif,
                        count,
                        pl.fitMode,
                        zoom = pl.resolvedZoom(),
                        panX = pl.resolvedPanX(),
                        panY = pl.resolvedPanY(),
                        backdropArgb = backdrop,
                    )
                    bitmapsToRecycle.addAll(rendered)
                    gifFrames = rendered
                    gifViewport = vp
                }
                Kind.PHOTO -> {
                    require(mediaF != null) { "Imagem ausente para '${item.name}'." }
                    val raw = BitmapFactory.decodeFile(mediaF.absolutePath)
                        ?: throw IllegalStateException("Não foi possível decodificar a foto de '${item.name}'.")
                    bitmapsToRecycle.add(raw)
                    val framed = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
                    GifFrameExtractor.renderFramedBitmap(
                        Canvas(framed),
                        raw,
                        172,
                        320,
                        pl.fitMode,
                        zoom = pl.resolvedZoom(),
                        panX = pl.resolvedPanX(),
                        panY = pl.resolvedPanY(),
                        backdropArgb = backdrop,
                    )
                    bitmapsToRecycle.add(framed)
                    customPhoto = framed
                }
                Kind.THEME -> Unit
            }

            val hasMedia = gifFrames.isNotEmpty() || customPhoto != null
            val cfg = RetroLcdGenerator.Config(
                theme = theme,
                palette = pal,
                title = item.title.ifBlank { theme.defaultTitle },
                subtitle = item.subtitle.ifBlank { theme.defaultSubtitle },
                showGhosts = item.ghosts,
                liveArmMode = item.liveArm && !hasMedia,
                enableAnimation = item.anim && theme.animMode != 0 && !hasMedia,
                showStepsKcal = item.showStepsKcal && !hasMedia,
                showWeather = if (hasMedia) pl.showWeather else item.showWeather,
                weatherIconStyle = if (hasMedia) {
                    pl.weatherIconStyle
                } else {
                    WatchfaceThemes.WeatherIconStyle.entries.firstOrNull { it.name == item.weatherStyle }
                        ?: WatchfaceThemes.WeatherIconStyle.AUTO
                },
                weatherColorMode = if (hasMedia) {
                    pl.weatherColorMode
                } else {
                    WatchfaceThemes.WeatherColorMode.entries.firstOrNull { it.name == item.weatherColor }
                        ?: WatchfaceThemes.WeatherColorMode.COLORFUL
                },
                stepsGoal = stepsGoal,
                dateDmy = item.dateDmy,
                digitStyleOverride = if (customTf == null) {
                    WatchfaceThemes.DigitStyle.entries.firstOrNull { it.name == item.fontOverride }
                } else {
                    null
                },
                customTypeface = customTf,
                customInkArgbOverride = if (item.inkOverride != 0) item.inkOverride else null,
                digitEffectOverride = PhotoLayoutConfig.TextEffect.entries.firstOrNull { it.name == item.effectOverride },
                customPhoto = customPhoto,
                customGifFrames = gifFrames,
                gifPeriodMs = gifPeriodMs,
                gifViewport = gifViewport,
                photoLayout = pl,
            )

            val pack = RetroLcdGenerator.generate(cfg)
            val binBytes = N69CleanRoomBuilder.buildFromStudioPack(
                context = context.applicationContext,
                pack = pack,
                faceId = faceId,
                displayTitle = item.name.trim().take(20).ifBlank { theme.defaultTitle },
                dateDmy = pack.dateDmy,
                stepsGoal = stepsGoal,
            )
            require(binBytes.size <= N69CleanRoomBuilder.MAX_SAFE_BIN_BYTES) {
                "Watchface '${item.name}' (${(binBytes.size + 512) / 1024} KB) excede o limite seguro (~535 KB)."
            }
            return binBytes
        } finally {
            for (b in bitmapsToRecycle) {
                if (!b.isRecycled) b.recycle()
            }
        }
    }

    // =========================================================================
    // Pure-Kotlin JSON Codec (100% JVM unit-testable, zero dependencies)
    // =========================================================================
    fun encodeMeta(w: SavedWatchface): String = buildString {
        val pl = w.photoLayout
        append('{')
        append("\"v\":1,")
        append("\"id\":\"").append(esc(w.id)).append("\",")
        append("\"name\":\"").append(esc(w.name)).append("\",")
        append("\"kind\":\"").append(w.kind.wire).append("\",")
        append("\"createdAtMs\":").append(w.createdAtMs).append(',')
        append("\"theme\":\"").append(esc(w.themeName)).append("\",")
        append("\"palette\":\"").append(esc(w.paletteId)).append("\",")
        append("\"title\":\"").append(esc(w.title)).append("\",")
        append("\"subtitle\":\"").append(esc(w.subtitle)).append("\",")
        append("\"liveArm\":").append(w.liveArm).append(',')
        append("\"anim\":").append(w.anim).append(',')
        append("\"ghosts\":").append(w.ghosts).append(',')
        append("\"showStepsKcal\":").append(w.showStepsKcal).append(',')
        append("\"showWeather\":").append(w.showWeather).append(',')
        append("\"weatherStyle\":\"").append(esc(w.weatherStyle)).append("\",")
        append("\"weatherColor\":\"").append(esc(w.weatherColor)).append("\",")
        append("\"dateDmy\":").append(w.dateDmy).append(',')
        append("\"fontOverride\":\"").append(esc(w.fontOverride)).append("\",")
        append("\"customFontFile\":\"").append(esc(w.customFontFileName)).append("\",")
        append("\"customFontName\":\"").append(esc(w.customFontDisplayName)).append("\",")
        append("\"inkOverride\":").append(w.inkOverride).append(',')
        append("\"effectOverride\":\"").append(esc(w.effectOverride)).append("\",")
        append("\"mediaFile\":\"").append(esc(w.mediaFileName)).append("\",")
        append("\"gifFrames\":").append(w.gifTargetFrames).append(',')
        append("\"gifPeriodMs\":").append(w.gifPeriodMs).append(',')
        append("\"pl\":{")
        append("\"clockStyle\":\"").append(pl.clockStyle.name).append("\",")
        append("\"clockX\":").append(pl.clockX).append(',')
        append("\"clockY\":").append(pl.clockY).append(',')
        append("\"showDate\":").append(pl.showDate).append(',')
        append("\"showWday\":").append(pl.showWday).append(',')
        append("\"dateDmy\":").append(pl.dateDmy).append(',')
        append("\"dateX\":").append(pl.dateX).append(',')
        append("\"dateY\":").append(pl.dateY).append(',')
        append("\"showBattery\":").append(pl.showBattery).append(',')
        append("\"showBattPercent\":").append(pl.showBattPercent).append(',')
        append("\"battX\":").append(pl.battX).append(',')
        append("\"battY\":").append(pl.battY).append(',')
        append("\"showSteps\":").append(pl.showSteps).append(',')
        append("\"showKcal\":").append(pl.showKcal).append(',')
        append("\"showWeather\":").append(pl.showWeather).append(',')
        append("\"weatherAutoPos\":").append(pl.weatherAutoPos).append(',')
        append("\"weatherX\":").append(pl.weatherX).append(',')
        append("\"weatherY\":").append(pl.weatherY).append(',')
        append("\"weatherSize\":\"").append(pl.weatherSize.name).append("\",")
        append("\"weatherStyle\":\"").append(pl.weatherIconStyle.name).append("\",")
        append("\"weatherColor\":\"").append(pl.weatherColorMode.name).append("\",")
        append("\"stepsX\":").append(pl.stepsX).append(',')
        append("\"stepsY\":").append(pl.stepsY).append(',')
        append("\"barMode\":\"").append(pl.barMode.name).append("\",")
        append("\"barX\":").append(pl.barX).append(',')
        append("\"barY\":").append(pl.barY).append(',')
        append("\"captionText\":\"").append(esc(pl.captionText)).append("\",")
        append("\"captionY\":").append(pl.captionY).append(',')
        append("\"inkStyle\":\"").append(pl.inkStyle.name).append("\",")
        append("\"customInk\":").append(pl.customInkArgb ?: 0).append(',')
        append("\"textEffect\":\"").append(pl.textEffect.name).append("\",")
        append("\"scrimStyle\":\"").append(pl.scrimStyle.name).append("\",")
        append("\"fitMode\":\"").append(pl.fitMode.name).append("\",")
        append("\"backdropMode\":\"").append(pl.backdropMode.name).append("\",")
        append("\"customBackdrop\":").append(pl.customBackdropArgb ?: 0).append(',')
        append("\"zoom\":").append(String.format(Locale.ROOT, "%.2f", pl.mediaZoom)).append(',')
        append("\"panX\":").append(pl.mediaPanX).append(',')
        append("\"panY\":").append(pl.mediaPanY)
        append("}}")
    }

    fun decodeMeta(json: String): SavedWatchface? {
        val m = try {
            SimpleJsonReader(json).readAny() as? Map<*, *>
        } catch (_: Exception) {
            null
        } ?: return null

        val id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val theme = (m["theme"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val pal = (m["palette"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val kindStr = (m["kind"] as? String).orEmpty()
        val kind = Kind.entries.firstOrNull { it.wire == kindStr } ?: Kind.THEME
        val dateDmy = (m["dateDmy"] as? Boolean) ?: true

        val plMap = m["pl"] as? Map<*, *>
        val pl = if (plMap != null) {
            val customInkRaw = (plMap["customInk"] as? Number)?.toInt() ?: 0
            val customBackdropRaw = (plMap["customBackdrop"] as? Number)?.toInt() ?: 0
            PhotoLayoutConfig(
                clockStyle = enumOrDefault(plMap["clockStyle"] as? String, PhotoLayoutConfig.ClockStyle.HORIZONTAL),
                clockX = (plMap["clockX"] as? Number)?.toInt() ?: 16,
                clockY = (plMap["clockY"] as? Number)?.toInt() ?: 214,
                showDate = (plMap["showDate"] as? Boolean) ?: true,
                showWday = (plMap["showWday"] as? Boolean) ?: true,
                dateDmy = (plMap["dateDmy"] as? Boolean) ?: dateDmy,
                dateX = (plMap["dateX"] as? Number)?.toInt() ?: 16,
                dateY = (plMap["dateY"] as? Number)?.toInt() ?: 290,
                showBattery = (plMap["showBattery"] as? Boolean) ?: true,
                showBattPercent = (plMap["showBattPercent"] as? Boolean) ?: false,
                battX = (plMap["battX"] as? Number)?.toInt() ?: 134,
                battY = (plMap["battY"] as? Number)?.toInt() ?: 290,
                showSteps = (plMap["showSteps"] as? Boolean) ?: false,
                showKcal = (plMap["showKcal"] as? Boolean) ?: false,
                showWeather = (plMap["showWeather"] as? Boolean) ?: false,
                weatherAutoPos = (plMap["weatherAutoPos"] as? Boolean) ?: true,
                weatherX = (plMap["weatherX"] as? Number)?.toInt() ?: 108,
                weatherY = (plMap["weatherY"] as? Number)?.toInt() ?: 285,
                weatherSize = enumOrDefault(plMap["weatherSize"] as? String, WatchfaceThemes.WeatherSizePreset.MEDIUM),
                weatherIconStyle = enumOrDefault(plMap["weatherStyle"] as? String, WatchfaceThemes.WeatherIconStyle.AUTO),
                weatherColorMode = enumOrDefault(plMap["weatherColor"] as? String, WatchfaceThemes.WeatherColorMode.COLORFUL),
                stepsX = (plMap["stepsX"] as? Number)?.toInt() ?: 56,
                stepsY = (plMap["stepsY"] as? Number)?.toInt() ?: 148,
                barMode = enumOrDefault(plMap["barMode"] as? String, PhotoLayoutConfig.PhotoBarMode.OFF),
                barX = (plMap["barX"] as? Number)?.toInt() ?: 27,
                barY = (plMap["barY"] as? Number)?.toInt() ?: 276,
                captionText = (plMap["captionText"] as? String).orEmpty(),
                captionY = (plMap["captionY"] as? Number)?.toInt() ?: 14,
                inkStyle = enumOrDefault(plMap["inkStyle"] as? String, PhotoLayoutConfig.InkStyle.WHITE),
                customInkArgb = if (customInkRaw != 0) customInkRaw else null,
                textEffect = enumOrDefault(plMap["textEffect"] as? String, PhotoLayoutConfig.TextEffect.SHADOW),
                scrimStyle = enumOrDefault(plMap["scrimStyle"] as? String, PhotoLayoutConfig.ScrimStyle.GRADIENT),
                fitMode = enumOrDefault(plMap["fitMode"] as? String, PhotoLayoutConfig.FitMode.FILL),
                backdropMode = enumOrDefault(plMap["backdropMode"] as? String, PhotoLayoutConfig.BackdropMode.AUTO),
                customBackdropArgb = if (customBackdropRaw != 0) customBackdropRaw else null,
                mediaZoom = (plMap["zoom"] as? Number)?.toFloat() ?: 1.0f,
                mediaPanX = (plMap["panX"] as? Number)?.toInt() ?: 0,
                mediaPanY = (plMap["panY"] as? Number)?.toInt() ?: 0,
            )
        } else {
            PhotoLayoutConfig(dateDmy = dateDmy)
        }

        return SavedWatchface(
            id = id,
            name = (m["name"] as? String)?.ifBlank { "Meu Tema" } ?: "Meu Tema",
            kind = kind,
            createdAtMs = (m["createdAtMs"] as? Number)?.toLong() ?: 0L,
            themeName = theme,
            paletteId = pal,
            title = (m["title"] as? String).orEmpty(),
            subtitle = (m["subtitle"] as? String).orEmpty(),
            liveArm = (m["liveArm"] as? Boolean) ?: true,
            anim = (m["anim"] as? Boolean) ?: false,
            ghosts = (m["ghosts"] as? Boolean) ?: true,
            showStepsKcal = (m["showStepsKcal"] as? Boolean) ?: true,
            showWeather = (m["showWeather"] as? Boolean) ?: false,
            weatherStyle = (m["weatherStyle"] as? String)?.ifBlank { WatchfaceThemes.WeatherIconStyle.AUTO.name }
                ?: WatchfaceThemes.WeatherIconStyle.AUTO.name,
            weatherColor = (m["weatherColor"] as? String)?.ifBlank { WatchfaceThemes.WeatherColorMode.COLORFUL.name }
                ?: WatchfaceThemes.WeatherColorMode.COLORFUL.name,
            dateDmy = dateDmy,
            fontOverride = (m["fontOverride"] as? String).orEmpty(),
            customFontFileName = (m["customFontFile"] as? String).orEmpty(),
            customFontDisplayName = (m["customFontName"] as? String).orEmpty(),
            inkOverride = (m["inkOverride"] as? Number)?.toInt() ?: 0,
            effectOverride = (m["effectOverride"] as? String).orEmpty(),
            mediaFileName = (m["mediaFile"] as? String).orEmpty(),
            gifTargetFrames = (m["gifFrames"] as? Number)?.toInt() ?: 8,
            gifPeriodMs = (m["gifPeriodMs"] as? Number)?.toInt() ?: 180,
            photoLayout = pl,
        )
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private fun esc(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append(String.format(Locale.ROOT, "\\u%04x", ch.code)) else append(ch)
            }
        }
    }

    private class SimpleJsonReader(private val s: String) {
        private var pos = 0

        fun readAny(): Any? {
            skipWs()
            if (pos >= s.length) return null
            return when (s[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> { pos += 4; true }
                'f' -> { pos += 5; false }
                'n' -> { pos += 4; null }
                else -> readNumber()
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') { pos++; return map }
            while (pos < s.length) {
                skipWs()
                val k = readString()
                skipWs()
                if (pos < s.length && s[pos] == ':') pos++
                map[k] = readAny()
                skipWs()
                if (pos < s.length && s[pos] == ',') { pos++; continue }
                if (pos < s.length && s[pos] == '}') { pos++; break }
                break
            }
            return map
        }

        private fun readArray(): List<Any?> {
            pos++
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') { pos++; return list }
            while (pos < s.length) {
                list.add(readAny())
                skipWs()
                if (pos < s.length && s[pos] == ',') { pos++; continue }
                if (pos < s.length && s[pos] == ']') { pos++; break }
                break
            }
            return list
        }

        private fun readString(): String {
            if (pos >= s.length || s[pos] != '"') return ""
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                if (c == '"') break
                if (c == '\\' && pos < s.length) {
                    when (val e = s[pos++]) {
                        '"', '\\', '/' -> sb.append(e)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> if (pos + 4 <= s.length) {
                            sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
                            pos += 4
                        }
                        else -> sb.append(e)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun readNumber(): Number {
            val start = pos
            while (pos < s.length && s[pos] in "0123456789-+.eE") pos++
            val tok = s.substring(start, pos)
            return if (tok.contains('.') || tok.contains('e') || tok.contains('E')) {
                tok.toDoubleOrNull() ?: 0.0
            } else {
                tok.toLongOrNull() ?: 0L
            }
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }
    }
}
