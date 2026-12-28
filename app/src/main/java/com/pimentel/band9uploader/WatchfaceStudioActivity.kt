package com.pimentel.band9uploader

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.pimentel.band9uploader.features.AppPrefs
import com.pimentel.band9uploader.features.ChronoDialogs
import com.pimentel.band9uploader.features.GifSearchDialog
import com.pimentel.band9uploader.features.StudioLibrary
import com.pimentel.band9uploader.features.UiLocalizer
import com.pimentel.band9uploader.n69.GifFrameExtractor
import com.pimentel.band9uploader.n69.N69CleanRoomBuilder
import com.pimentel.band9uploader.n69.PhotoLayoutConfig
import com.pimentel.band9uploader.n69.RetroLcdGenerator
import com.pimentel.band9uploader.n69.WatchfaceThemes
import com.pimentel.band9uploader.protocol.Band9BleClient
import com.pimentel.band9uploader.service.Band9CompanionService
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Watchface Studio 2.0 for Xiaomi Smart Band 9 Active (Clean-Room ARMv8-M Engine v2).
 * Features a sticky live preview stage, 3-tab Chrono Atelier editor (Visual Theme Gallery with
 * category filters & async thumbnail cache, Palette selector, Engine/Text settings), and sticky footer.
 */
class WatchfaceStudioActivity : AppCompatActivity(), Band9CompanionService.UiObserver {

    private val worker = Executors.newSingleThreadExecutor()
    private val thumbExecutor = Executors.newFixedThreadPool(2)
    private val thumbCache = LruCache<String, Bitmap>(64)

    private val previewHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val debouncedPreviewRunnable = Runnable { renderLivePreview(singleFrameOnly = false) }
    private val fastDragPreviewRunnable = Runnable { renderLivePreview(singleFrameOnly = true) }
    private val mediaDragPreviewRunnable = Runnable {
        renderLivePreview(singleFrameOnly = true, liveCropFromSource = true)
    }
    private val mediaCommitRunnable = Runnable {
        refitCustomMedia()
        hydratePhotoEditorControls()
        renderLivePreview(singleFrameOnly = false)
    }
    private var previewDrawables: List<BitmapDrawable> = emptyList()
    private var previewFrameIdx = 0
    private var previewIsGifLoop = false
    private val animPreviewTick = object : Runnable {
        override fun run() {
            val frames = previewDrawables
            if (frames.size < 2) return
            previewFrameIdx = (previewFrameIdx + 1) % frames.size
            ivStudioPreview.setImageDrawable(frames[previewFrameIdx])
            val delayMs = if (previewIsGifLoop) {
                gifPeriodMs.coerceIn(GifFrameExtractor.MIN_PERIOD_MS, GifFrameExtractor.MAX_PERIOD_MS).toLong()
            } else if (selectedTheme.animMode == 1) {
                if (previewFrameIdx == 1) 650L else 2_200L
            } else {
                950L
            }
            previewHandler.postDelayed(this, delayMs)
        }
    }

    private lateinit var prefs: AppPrefs
    private var service: Band9CompanionService? = null
    private var serviceBound = false

    private lateinit var badgeStudioBase: TextView
    private lateinit var studioPreviewStage: View
    private lateinit var ivStudioPreview: ImageView
    private lateinit var tvStudioActiveTheme: TextView
    private lateinit var tvStudioActivePalette: TextView
    private lateinit var tvStudioLayoutTag: TextView
    private lateinit var tvStudioPowerBadge: TextView
    private lateinit var btnStudioPrev: MaterialButton
    private lateinit var btnStudioNext: MaterialButton
    private lateinit var btnStudioSaveFav: MaterialButton
    private lateinit var btnStudioPhoto: MaterialButton
    private lateinit var btnStudioSearchGif: MaterialButton
    private lateinit var btnStudioClearPhoto: MaterialButton

    private lateinit var tabStudioThemes: TextView
    private lateinit var tabStudioColors: TextView
    private lateinit var tabStudioAdjust: TextView
    private lateinit var panelStudioThemes: View
    private lateinit var panelStudioColors: View
    private lateinit var panelStudioAdjust: View

    private lateinit var chipGroupCategories: ChipGroup
    private lateinit var rvStudioThemes: RecyclerView
    private lateinit var tvStudioEmptyFavs: TextView
    private lateinit var tvStudioColorsHeading: TextView
    private lateinit var chipGroupPresets: ChipGroup
    private lateinit var btnStudioImportFont: MaterialButton
    private lateinit var btnStudioClearFont: MaterialButton
    private lateinit var tvStudioCustomFontInfo: TextView
    private lateinit var chipGroupDigitFonts: ChipGroup
    private lateinit var btnStudioCustomColor: MaterialButton
    private lateinit var chipGroupDigitColors: ChipGroup
    private lateinit var chipGroupDigitEffect: ChipGroup

    private lateinit var cardStudioPhotoEditor: View
    private lateinit var cardStudioBehavior: View
    private lateinit var cardStudioText: View
    private lateinit var tvPhotoEditorHeading: TextView
    private lateinit var btnPhotoOpenFonts: MaterialButton
    private lateinit var boxStudioGifControls: View
    private lateinit var tvGifEstimate: TextView
    private lateinit var tvGifSourceInfo: TextView
    private lateinit var chipGroupGifFrames: ChipGroup
    private lateinit var tvGifSpeedVal: TextView
    private lateinit var sliderGifSpeed: Slider
    private lateinit var chipGroupPhotoFit: ChipGroup
    private lateinit var chipGroupPhotoBackdrop: ChipGroup
    private lateinit var btnPhotoResetZoom: MaterialButton
    private lateinit var tvPhotoZoomVal: TextView
    private lateinit var sliderPhotoZoom: Slider
    private lateinit var tvPhotoPanXVal: TextView
    private lateinit var sliderPhotoPanX: Slider
    private lateinit var tvPhotoPanYVal: TextView
    private lateinit var sliderPhotoPanY: Slider
    private lateinit var chipGroupPhotoPresets: ChipGroup
    private lateinit var chipGroupPhotoClockStyle: ChipGroup
    private lateinit var chipGroupPhotoInk: ChipGroup
    private lateinit var chipGroupPhotoEffect: ChipGroup
    private lateinit var chipGroupPhotoScrim: ChipGroup
    private lateinit var tvPhotoClockYVal: TextView
    private lateinit var sliderPhotoClockY: Slider
    private lateinit var tvPhotoClockXVal: TextView
    private lateinit var sliderPhotoClockX: Slider
    private lateinit var swPhotoDate: MaterialSwitch
    private lateinit var swPhotoWday: MaterialSwitch
    private lateinit var swPhotoDateMdy: MaterialSwitch
    private lateinit var boxPhotoDateSliders: View
    private lateinit var tvPhotoDateYVal: TextView
    private lateinit var sliderPhotoDateY: Slider
    private lateinit var tvPhotoDateXVal: TextView
    private lateinit var sliderPhotoDateX: Slider
    private lateinit var swPhotoBatt: MaterialSwitch
    private lateinit var swPhotoBattPct: MaterialSwitch
    private lateinit var boxPhotoBattSliders: View
    private lateinit var tvPhotoBattYVal: TextView
    private lateinit var sliderPhotoBattY: Slider
    private lateinit var tvPhotoBattXVal: TextView
    private lateinit var sliderPhotoBattX: Slider
    private lateinit var swPhotoSteps: MaterialSwitch
    private lateinit var swPhotoKcal: MaterialSwitch
    private lateinit var swPhotoWeather: MaterialSwitch
    private lateinit var boxPhotoWeatherControls: View
    private lateinit var chipGroupPhotoWeatherStyle: ChipGroup
    private lateinit var chipGroupPhotoWeatherColor: ChipGroup
    private lateinit var chipGroupPhotoWeatherSize: ChipGroup
    private lateinit var chipGroupPhotoWeatherPosMode: ChipGroup
    private lateinit var boxPhotoWeatherSliders: View
    private lateinit var tvPhotoWeatherYVal: TextView
    private lateinit var sliderPhotoWeatherY: Slider
    private lateinit var tvPhotoWeatherXVal: TextView
    private lateinit var sliderPhotoWeatherX: Slider
    private lateinit var boxPhotoStepsSliders: View
    private lateinit var tvPhotoStepsYVal: TextView
    private lateinit var sliderPhotoStepsY: Slider
    private lateinit var boxPhotoStepsX: View
    private lateinit var tvPhotoStepsXVal: TextView
    private lateinit var sliderPhotoStepsX: Slider
    private lateinit var chipGroupPhotoBarMode: ChipGroup
    private lateinit var boxPhotoBarSliders: View
    private lateinit var tvPhotoBarYVal: TextView
    private lateinit var sliderPhotoBarY: Slider
    private lateinit var tvPhotoBarXVal: TextView
    private lateinit var sliderPhotoBarX: Slider
    private lateinit var etPhotoCaption: TextInputEditText
    private lateinit var boxPhotoCaptionY: View
    private lateinit var tvPhotoCaptionYVal: TextView
    private lateinit var sliderPhotoCaptionY: Slider

    private lateinit var swStudioLiveArm: MaterialSwitch
    private lateinit var swStudioAnim: MaterialSwitch
    private lateinit var swStudioStepsKcal: MaterialSwitch
    private lateinit var swStudioWeather: MaterialSwitch
    private lateinit var boxStudioWeatherStyle: View
    private lateinit var chipGroupStudioWeatherStyle: ChipGroup
    private lateinit var chipGroupStudioWeatherColor: ChipGroup
    private lateinit var swStudioGhosts: MaterialSwitch
    private lateinit var swStudioDateMdy: MaterialSwitch
    private lateinit var etStudioTitle: TextInputEditText
    private lateinit var etStudioSubtitle: TextInputEditText

    private lateinit var btnStudioBuildAndSend: MaterialButton
    private lateinit var btnStudioExport: MaterialButton
    private lateinit var studioProgress: LinearProgressIndicator
    private lateinit var tvStudioStatus: TextView

    private lateinit var galleryAdapter: ThemeGalleryAdapter

    private var activeTab = 0 // 0=Temas, 1=Cores, 2=Ajustes
    private var selectedCategory = WatchfaceThemes.ThemeCategory.ALL
    private var selectedTheme = WatchfaceThemes.ThemeStyle.CHRONO_ATELIER
    private var selectedPalette = WatchfaceThemes.ThemeStyle.CHRONO_ATELIER.palettes.first()
    private var userEditedTitle = false
    private var userEditedSubtitle = false
    private var programmaticTextUpdate = false
    private var hydratingPhotoControls = false
    private var digitStyleOverride: WatchfaceThemes.DigitStyle? = null
    private var customTypeface: Typeface? = null
    private var customFontFile: File? = null
    private var customFontName: String? = null
    private var customInkArgbOverride: Int? = null
    private var digitEffectOverride: PhotoLayoutConfig.TextEffect? = null
    private var themeWeatherStyle: WatchfaceThemes.WeatherIconStyle = WatchfaceThemes.WeatherIconStyle.AUTO
    private var themeWeatherColor: WatchfaceThemes.WeatherColorMode = WatchfaceThemes.WeatherColorMode.COLORFUL
    private var dateDmy: Boolean = true
    private var customPhoto: Bitmap? = null
    private var rawPhotoSource: Bitmap? = null
    private var rawGifBytes: ByteArray? = null
    private var decodedGif: GifFrameExtractor.DecodedGif? = null
    private var customGifFrames: List<Bitmap> = emptyList()
    private var gifTargetFrames: Int = GifFrameExtractor.DEFAULT_BAND_GIF_FRAMES
    private var gifPeriodMs: Int = 180
    private var photoLayout = PhotoLayoutConfig()
    private var savedWatchfaces: List<StudioLibrary.SavedWatchface> = emptyList()
    private var activeSavedId: String? = null
    private var activeSavedName: String? = null
    private var lastPack: RetroLcdGenerator.GeneratedPack? = null
    private var pendingExportBytes: ByteArray? = null

    private val isGifActive: Boolean get() = customGifFrames.size > 1
    private val hasCustomMedia: Boolean get() = isGifActive || customPhoto != null

    private sealed class GalleryEntry {
        data class ThemeItem(val theme: WatchfaceThemes.ThemeStyle) : GalleryEntry()
        data class SavedItem(
            val saved: StudioLibrary.SavedWatchface,
            val theme: WatchfaceThemes.ThemeStyle,
            val palette: WatchfaceThemes.ColorPalette,
        ) : GalleryEntry()
    }

    private val serviceConn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val s = (binder as Band9CompanionService.LocalBinder).service()
            service = s
            serviceBound = true
            s.addUiObserver(this@WatchfaceStudioActivity)
            updateActionButtons()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service?.removeUiObserver(this@WatchfaceStudioActivity)
            service = null
            serviceBound = false
        }
    }

    private val pickPhotoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) loadPhotoFromUri(uri)
    }

    private val pickFontLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadCustomFontFromUri(uri)
    }

    private val exportBinLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val bytes = pendingExportBytes
        pendingExportBytes = null
        if (uri != null && bytes != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                tvStudioStatus.text = getString(R.string.studio_exported_status, bytes.size)
                toast(getString(R.string.studio_exported_toast))
            } catch (e: Exception) {
                toast(getString(R.string.studio_save_err_toast, e.message ?: ""))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_watchface_studio)

        prefs = AppPrefs(this)
        StudioLibrary.migrateLegacyFavoritesIfNeeded(this, prefs)
        savedWatchfaces = StudioLibrary.list(this)
        bindViews()
        applyEdgeToEdgeInsets()
        setupGallery()
        setupCategoryChips()
        setupTypographyControls()
        setupPhotoEditorControls()
        setupListeners()
        updateEngineBadge()
        updateGalleryHeaderCounts()
        selectTab(0)
        selectTheme(selectedTheme, resetPalette = true)
        handleIncomingShareIntent(intent)

        bindService(Intent(this, Band9CompanionService::class.java), serviceConn, Context.BIND_AUTO_CREATE)
    }

    private fun handleIncomingShareIntent(incoming: Intent?) {
        if (incoming?.action != Intent.ACTION_SEND) return
        val uri = incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) ?: return
        loadPhotoFromUri(uri)
    }

    override fun onResume() {
        super.onResume()
        startAnimPreviewIfActive()
    }

    override fun onPause() {
        super.onPause()
        previewHandler.removeCallbacks(animPreviewTick)
    }

    override fun onDestroy() {
        super.onDestroy()
        previewHandler.removeCallbacks(debouncedPreviewRunnable)
        previewHandler.removeCallbacks(fastDragPreviewRunnable)
        previewHandler.removeCallbacks(mediaDragPreviewRunnable)
        previewHandler.removeCallbacks(mediaCommitRunnable)
        previewHandler.removeCallbacks(animPreviewTick)
        worker.shutdownNow()
        thumbExecutor.shutdownNow()
        if (serviceBound) {
            service?.removeUiObserver(this)
            unbindService(serviceConn)
            serviceBound = false
        }
    }

    private fun applyEdgeToEdgeInsets() {
        val header = findViewById<View>(R.id.studioHeader)
        val footer = findViewById<View>(R.id.studioFooter)
        val hTop = header.paddingTop
        val fBot = footer.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            header.setPadding(header.paddingLeft, hTop + bars.top, header.paddingRight, header.paddingBottom)
            footer.setPadding(footer.paddingLeft, footer.paddingTop, footer.paddingRight, fBot + maxOf(bars.bottom, ime.bottom))
            // Collapse sticky watch stage while keyboard is open so text inputs stay generously visible
            studioPreviewStage.visibility = if (ime.bottom > 0) View.GONE else View.VISIBLE
            insets
        }
    }

    private fun bindViews() {
        badgeStudioBase = findViewById(R.id.badgeStudioBase)
        studioPreviewStage = findViewById(R.id.studioPreviewStage)
        ivStudioPreview = findViewById(R.id.ivStudioPreview)
        tvStudioActiveTheme = findViewById(R.id.tvStudioActiveTheme)
        tvStudioActivePalette = findViewById(R.id.tvStudioActivePalette)
        tvStudioLayoutTag = findViewById(R.id.tvStudioLayoutTag)
        tvStudioPowerBadge = findViewById(R.id.tvStudioPowerBadge)
        btnStudioPrev = findViewById(R.id.btnStudioPrev)
        btnStudioNext = findViewById(R.id.btnStudioNext)
        btnStudioSaveFav = findViewById(R.id.btnStudioSaveFav)
        btnStudioPhoto = findViewById(R.id.btnStudioPhoto)
        btnStudioSearchGif = findViewById(R.id.btnStudioSearchGif)
        btnStudioClearPhoto = findViewById(R.id.btnStudioClearPhoto)

        tabStudioThemes = findViewById(R.id.tabStudioThemes)
        tabStudioColors = findViewById(R.id.tabStudioColors)
        tabStudioAdjust = findViewById(R.id.tabStudioAdjust)
        panelStudioThemes = findViewById(R.id.panelStudioThemes)
        panelStudioColors = findViewById(R.id.panelStudioColors)
        panelStudioAdjust = findViewById(R.id.panelStudioAdjust)

        chipGroupCategories = findViewById(R.id.chipGroupCategories)
        rvStudioThemes = findViewById(R.id.rvStudioThemes)
        tvStudioEmptyFavs = findViewById(R.id.tvStudioEmptyFavs)
        tvStudioColorsHeading = findViewById(R.id.tvStudioColorsHeading)
        chipGroupPresets = findViewById(R.id.chipGroupPresets)
        btnStudioImportFont = findViewById(R.id.btnStudioImportFont)
        btnStudioClearFont = findViewById(R.id.btnStudioClearFont)
        tvStudioCustomFontInfo = findViewById(R.id.tvStudioCustomFontInfo)
        chipGroupDigitFonts = findViewById(R.id.chipGroupDigitFonts)
        btnStudioCustomColor = findViewById(R.id.btnStudioCustomColor)
        chipGroupDigitColors = findViewById(R.id.chipGroupDigitColors)
        chipGroupDigitEffect = findViewById(R.id.chipGroupDigitEffect)

        cardStudioPhotoEditor = findViewById(R.id.cardStudioPhotoEditor)
        cardStudioBehavior = findViewById(R.id.cardStudioBehavior)
        cardStudioText = findViewById(R.id.cardStudioText)
        tvPhotoEditorHeading = findViewById(R.id.tvPhotoEditorHeading)
        btnPhotoOpenFonts = findViewById(R.id.btnPhotoOpenFonts)
        boxStudioGifControls = findViewById(R.id.boxStudioGifControls)
        tvGifEstimate = findViewById(R.id.tvGifEstimate)
        tvGifSourceInfo = findViewById(R.id.tvGifSourceInfo)
        chipGroupGifFrames = findViewById(R.id.chipGroupGifFrames)
        tvGifSpeedVal = findViewById(R.id.tvGifSpeedVal)
        sliderGifSpeed = findViewById(R.id.sliderGifSpeed)
        chipGroupPhotoFit = findViewById(R.id.chipGroupPhotoFit)
        chipGroupPhotoBackdrop = findViewById(R.id.chipGroupPhotoBackdrop)
        btnPhotoResetZoom = findViewById(R.id.btnPhotoResetZoom)
        tvPhotoZoomVal = findViewById(R.id.tvPhotoZoomVal)
        sliderPhotoZoom = findViewById(R.id.sliderPhotoZoom)
        tvPhotoPanXVal = findViewById(R.id.tvPhotoPanXVal)
        sliderPhotoPanX = findViewById(R.id.sliderPhotoPanX)
        tvPhotoPanYVal = findViewById(R.id.tvPhotoPanYVal)
        sliderPhotoPanY = findViewById(R.id.sliderPhotoPanY)
        chipGroupPhotoPresets = findViewById(R.id.chipGroupPhotoPresets)
        chipGroupPhotoClockStyle = findViewById(R.id.chipGroupPhotoClockStyle)
        chipGroupPhotoInk = findViewById(R.id.chipGroupPhotoInk)
        chipGroupPhotoEffect = findViewById(R.id.chipGroupPhotoEffect)
        chipGroupPhotoScrim = findViewById(R.id.chipGroupPhotoScrim)
        tvPhotoClockYVal = findViewById(R.id.tvPhotoClockYVal)
        sliderPhotoClockY = findViewById(R.id.sliderPhotoClockY)
        tvPhotoClockXVal = findViewById(R.id.tvPhotoClockXVal)
        sliderPhotoClockX = findViewById(R.id.sliderPhotoClockX)
        swPhotoDate = findViewById(R.id.swPhotoDate)
        swPhotoWday = findViewById(R.id.swPhotoWday)
        swPhotoDateMdy = findViewById(R.id.swPhotoDateMdy)
        boxPhotoDateSliders = findViewById(R.id.boxPhotoDateSliders)
        tvPhotoDateYVal = findViewById(R.id.tvPhotoDateYVal)
        sliderPhotoDateY = findViewById(R.id.sliderPhotoDateY)
        tvPhotoDateXVal = findViewById(R.id.tvPhotoDateXVal)
        sliderPhotoDateX = findViewById(R.id.sliderPhotoDateX)
        swPhotoBatt = findViewById(R.id.swPhotoBatt)
        swPhotoBattPct = findViewById(R.id.swPhotoBattPct)
        boxPhotoBattSliders = findViewById(R.id.boxPhotoBattSliders)
        tvPhotoBattYVal = findViewById(R.id.tvPhotoBattYVal)
        sliderPhotoBattY = findViewById(R.id.sliderPhotoBattY)
        tvPhotoBattXVal = findViewById(R.id.tvPhotoBattXVal)
        sliderPhotoBattX = findViewById(R.id.sliderPhotoBattX)
        swPhotoSteps = findViewById(R.id.swPhotoSteps)
        swPhotoKcal = findViewById(R.id.swPhotoKcal)
        swPhotoWeather = findViewById(R.id.swPhotoWeather)
        boxPhotoWeatherControls = findViewById(R.id.boxPhotoWeatherControls)
        chipGroupPhotoWeatherStyle = findViewById(R.id.chipGroupPhotoWeatherStyle)
        chipGroupPhotoWeatherColor = findViewById(R.id.chipGroupPhotoWeatherColor)
        chipGroupPhotoWeatherSize = findViewById(R.id.chipGroupPhotoWeatherSize)
        chipGroupPhotoWeatherPosMode = findViewById(R.id.chipGroupPhotoWeatherPosMode)
        boxPhotoWeatherSliders = findViewById(R.id.boxPhotoWeatherSliders)
        tvPhotoWeatherYVal = findViewById(R.id.tvPhotoWeatherYVal)
        sliderPhotoWeatherY = findViewById(R.id.sliderPhotoWeatherY)
        tvPhotoWeatherXVal = findViewById(R.id.tvPhotoWeatherXVal)
        sliderPhotoWeatherX = findViewById(R.id.sliderPhotoWeatherX)
        boxPhotoStepsSliders = findViewById(R.id.boxPhotoStepsSliders)
        tvPhotoStepsYVal = findViewById(R.id.tvPhotoStepsYVal)
        sliderPhotoStepsY = findViewById(R.id.sliderPhotoStepsY)
        boxPhotoStepsX = findViewById(R.id.boxPhotoStepsX)
        tvPhotoStepsXVal = findViewById(R.id.tvPhotoStepsXVal)
        sliderPhotoStepsX = findViewById(R.id.sliderPhotoStepsX)
        chipGroupPhotoBarMode = findViewById(R.id.chipGroupPhotoBarMode)
        boxPhotoBarSliders = findViewById(R.id.boxPhotoBarSliders)
        tvPhotoBarYVal = findViewById(R.id.tvPhotoBarYVal)
        sliderPhotoBarY = findViewById(R.id.sliderPhotoBarY)
        tvPhotoBarXVal = findViewById(R.id.tvPhotoBarXVal)
        sliderPhotoBarX = findViewById(R.id.sliderPhotoBarX)
        etPhotoCaption = findViewById(R.id.etPhotoCaption)
        boxPhotoCaptionY = findViewById(R.id.boxPhotoCaptionY)
        tvPhotoCaptionYVal = findViewById(R.id.tvPhotoCaptionYVal)
        sliderPhotoCaptionY = findViewById(R.id.sliderPhotoCaptionY)

        swStudioLiveArm = findViewById(R.id.swStudioLiveArm)
        swStudioAnim = findViewById(R.id.swStudioAnim)
        swStudioStepsKcal = findViewById(R.id.swStudioStepsKcal)
        swStudioWeather = findViewById(R.id.swStudioWeather)
        boxStudioWeatherStyle = findViewById(R.id.boxStudioWeatherStyle)
        chipGroupStudioWeatherStyle = findViewById(R.id.chipGroupStudioWeatherStyle)
        chipGroupStudioWeatherColor = findViewById(R.id.chipGroupStudioWeatherColor)
        swStudioGhosts = findViewById(R.id.swStudioGhosts)
        swStudioDateMdy = findViewById(R.id.swStudioDateMdy)
        etStudioTitle = findViewById(R.id.etStudioTitle)
        etStudioSubtitle = findViewById(R.id.etStudioSubtitle)

        btnStudioBuildAndSend = findViewById(R.id.btnStudioBuildAndSend)
        btnStudioExport = findViewById(R.id.btnStudioExport)
        studioProgress = findViewById(R.id.studioProgress)
        tvStudioStatus = findViewById(R.id.tvStudioStatus)
        findViewById<View>(R.id.btnStudioBack).setOnClickListener { finish() }
    }

    private fun setupGallery() {
        galleryAdapter = ThemeGalleryAdapter()
        rvStudioThemes.layoutManager = GridLayoutManager(this, 3)
        rvStudioThemes.adapter = galleryAdapter
        rvStudioThemes.itemAnimator = null
    }

    private fun setupCategoryChips() {
        chipGroupCategories.removeAllViews()
        val savedCount = savedWatchfaces.size
        WatchfaceThemes.ThemeCategory.entries.forEach { cat ->
            val count = when (cat) {
                WatchfaceThemes.ThemeCategory.ALL -> WatchfaceThemes.ThemeStyle.entries.size + savedCount
                WatchfaceThemes.ThemeCategory.FAVORITES -> savedCount
                else -> WatchfaceThemes.ThemeStyle.entries.count { it.matchesCategory(cat) }
            }
            val catLabel = UiLocalizer.themeCategoryLabel(this, cat)
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = cat
                text = if (count > 0) "$catLabel ($count)" else catLabel
                isCheckable = true
                isChecked = cat == selectedCategory
                setOnClickListener {
                    selectedCategory = cat
                    refreshGalleryItems()
                }
            }
            chipGroupCategories.addView(chip)
        }
        refreshGalleryItems()
    }

    private fun updateGalleryHeaderCounts() {
        val savedCount = savedWatchfaces.size
        val totalThemes = WatchfaceThemes.ThemeStyle.entries.size
        tabStudioThemes.text = getString(R.string.studio_tab_themes_count, totalThemes + savedCount)
        for (i in 0 until chipGroupCategories.childCount) {
            val chip = chipGroupCategories.getChildAt(i) as? Chip ?: continue
            when (chip.tag) {
                WatchfaceThemes.ThemeCategory.ALL -> {
                    chip.text = "${UiLocalizer.themeCategoryLabel(this, WatchfaceThemes.ThemeCategory.ALL)} (${totalThemes + savedCount})"
                }
                WatchfaceThemes.ThemeCategory.FAVORITES -> {
                    val favLbl = UiLocalizer.themeCategoryLabel(this, WatchfaceThemes.ThemeCategory.FAVORITES)
                    chip.text = if (savedCount > 0) "$favLbl ($savedCount)" else favLbl
                }
            }
        }
    }

    private fun buildSavedGalleryEntries(): List<GalleryEntry.SavedItem> =
        savedWatchfaces.map { saved ->
            val theme = WatchfaceThemes.ThemeStyle.entries.firstOrNull { it.name == saved.themeName }
                ?: WatchfaceThemes.ThemeStyle.CHRONO_ATELIER
            val pal = theme.palettes.firstOrNull { it.id == saved.paletteId } ?: theme.palettes.first()
            GalleryEntry.SavedItem(saved, theme, pal)
        }

    private fun refreshGalleryItems() {
        val entries: List<GalleryEntry> = when (selectedCategory) {
            WatchfaceThemes.ThemeCategory.FAVORITES -> buildSavedGalleryEntries()
            WatchfaceThemes.ThemeCategory.ALL -> buildList {
                addAll(buildSavedGalleryEntries())
                WatchfaceThemes.ThemeStyle.entries.forEach { add(GalleryEntry.ThemeItem(it)) }
            }
            else -> WatchfaceThemes.ThemeStyle.entries
                .filter { it.matchesCategory(selectedCategory) }
                .map { GalleryEntry.ThemeItem(it) }
        }
        galleryAdapter.submit(entries)
        val showEmpty = selectedCategory == WatchfaceThemes.ThemeCategory.FAVORITES && entries.isEmpty()
        tvStudioEmptyFavs.visibility = if (showEmpty) View.VISIBLE else View.GONE
        rvStudioThemes.visibility = if (showEmpty) View.GONE else View.VISIBLE
    }

    private fun selectTab(tabIndex: Int) {
        activeTab = tabIndex
        panelStudioThemes.visibility = if (tabIndex == 0) View.VISIBLE else View.GONE
        panelStudioColors.visibility = if (tabIndex == 1) View.VISIBLE else View.GONE
        panelStudioAdjust.visibility = if (tabIndex == 2) View.VISIBLE else View.GONE

        val tabs = listOf(tabStudioThemes, tabStudioColors, tabStudioAdjust)
        val mint = ContextCompat.getColor(this, R.color.brand_mint)
        val mintDim = ContextCompat.getColor(this, R.color.brand_mint_dim)
        val sec = ContextCompat.getColor(this, R.color.text_secondary)
        tabs.forEachIndexed { idx, tv ->
            val active = idx == tabIndex
            tv.setTextColor(if (active) mint else sec)
            tv.background = if (active) {
                GradientDrawable().apply {
                    cornerRadius = 20f
                    setColor(mintDim)
                }
            } else {
                null
            }
        }
    }

    private fun selectTheme(theme: WatchfaceThemes.ThemeStyle, resetPalette: Boolean = true) {
        selectedTheme = theme
        if (resetPalette) {
            selectedPalette = theme.palettes.first()
        }
        programmaticTextUpdate = true
        swStudioGhosts.isEnabled = theme.supportsGhosts
        val hasSteps = theme.layoutSpec.hasStepsArea && !hasCustomMedia
        swStudioStepsKcal.visibility = if (hasSteps) View.VISIBLE else View.GONE
        swStudioStepsKcal.isChecked = hasSteps && !theme.defaultHideStepsKcal
        swStudioWeather.visibility = if (!hasCustomMedia) View.VISIBLE else View.GONE
        swStudioWeather.isChecked = theme.defaultShowWeather
        boxStudioWeatherStyle.visibility = if (!hasCustomMedia && theme.defaultShowWeather) View.VISIBLE else View.GONE
        hydrateThemeWeatherChips()
        val isAnalog = theme.layoutSpec.analogHands
        swStudioLiveArm.visibility = if ((theme.isCasioChronoStyle || isAnalog) && !hasCustomMedia) View.VISIBLE else View.GONE
        if (isAnalog) {
            swStudioLiveArm.text = getString(R.string.studio_sw_analog_live)
            swStudioLiveArm.isChecked = true
        } else {
            swStudioLiveArm.text = getString(R.string.studio_sw_live_arm)
        }
        swStudioAnim.visibility = if (theme.animMode != 0 && !hasCustomMedia) View.VISIBLE else View.GONE
        if (theme.animMode != 0) {
            swStudioAnim.text = UiLocalizer.themeAnimLabel(this, theme)
        }
        if (!userEditedTitle) etStudioTitle.setText(theme.defaultTitle)
        if (!userEditedSubtitle) etStudioSubtitle.setText(theme.defaultSubtitle)
        programmaticTextUpdate = false

        rebuildPaletteChips(theme)
        galleryAdapter.notifyDataSetChanged()
        renderLivePreview()
    }

    private fun stepVisibleTheme(delta: Int) {
        if (selectedCategory == WatchfaceThemes.ThemeCategory.FAVORITES && savedWatchfaces.isNotEmpty()) {
            val curIdx = savedWatchfaces.indexOfFirst { it.id == activeSavedId }.let { if (it < 0) 0 else it }
            val nextIdx = (curIdx + delta + savedWatchfaces.size) % savedWatchfaces.size
            loadSavedWatchface(savedWatchfaces[nextIdx])
            rvStudioThemes.smoothScrollToPosition(nextIdx)
            return
        }
        val visibleThemes = if (selectedCategory == WatchfaceThemes.ThemeCategory.FAVORITES) {
            WatchfaceThemes.ThemeStyle.entries
        } else {
            WatchfaceThemes.ThemeStyle.entries.filter { it.matchesCategory(selectedCategory) }
                .ifEmpty { WatchfaceThemes.ThemeStyle.entries }
        }
        val curIdx = visibleThemes.indexOf(selectedTheme).let { if (it < 0) 0 else it }
        val nextIdx = (curIdx + delta + visibleThemes.size) % visibleThemes.size
        if (!hasCustomMedia) {
            activeSavedId = null
            activeSavedName = null
        }
        selectTheme(visibleThemes[nextIdx], resetPalette = true)
        if (selectedCategory != WatchfaceThemes.ThemeCategory.FAVORITES) {
            val offset = if (selectedCategory == WatchfaceThemes.ThemeCategory.ALL) savedWatchfaces.size else 0
            rvStudioThemes.smoothScrollToPosition(offset + nextIdx)
        }
    }

    private fun rebuildPaletteChips(theme: WatchfaceThemes.ThemeStyle) {
        tvStudioColorsHeading.text = getString(
            R.string.studio_palettes_of,
            UiLocalizer.themeDisplayName(this, theme).uppercase(),
            theme.palettes.size,
        )
        tabStudioColors.text = getString(R.string.studio_tab_style)
        chipGroupPresets.removeAllViews()
        theme.palettes.forEach { pal ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = pal.displayName
                isCheckable = true
                isChecked = pal.id == selectedPalette.id
                setOnClickListener {
                    selectedPalette = pal
                    if (hasCustomMedia) {
                        customInkArgbOverride = null
                        photoLayout = photoLayout.copy(inkStyle = PhotoLayoutConfig.InkStyle.THEME, customInkArgb = null)
                        if (photoLayout.backdropMode == PhotoLayoutConfig.BackdropMode.THEME) {
                            refitCustomMedia()
                        }
                        hydratePhotoEditorControls()
                    }
                    hydrateTypographyControls()
                    renderLivePreview()
                }
            }
            chipGroupPresets.addView(chip)
        }
    }

    private fun makeColorDotDrawable(argb: Int): GradientDrawable {
        val sz = (14 * resources.displayMetrics.density).toInt()
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(sz, sz)
            setColor(argb or 0xFF000000.toInt())
            setStroke((1f * resources.displayMetrics.density).toInt(), 0x88FFFFFF.toInt())
        }
    }

    private fun setupTypographyControls() {
        chipGroupDigitFonts.removeAllViews()
        // "Padrão" chip (uses selectedTheme.digitStyle)
        chipGroupDigitFonts.addView(Chip(this).apply {
            id = View.generateViewId()
            tag = "DEFAULT"
            text = getString(R.string.studio_font_theme_default)
            isCheckable = true
            setOnClickListener {
                if (hydratingPhotoControls) return@setOnClickListener
                customTypeface = null
                customFontFile = null
                customFontName = null
                digitStyleOverride = null
                hydrateTypographyControls()
                renderLivePreview()
            }
        })
        WatchfaceThemes.DigitStyle.entries.forEach { st ->
            chipGroupDigitFonts.addView(Chip(this).apply {
                id = View.generateViewId()
                tag = st
                text = st.displayName
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    customTypeface = null
                    customFontFile = null
                    customFontName = null
                    digitStyleOverride = st
                    hydrateTypographyControls()
                    renderLivePreview()
                }
            })
        }

        btnStudioImportFont.setOnClickListener {
            pickFontLauncher.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream", "*/*"))
        }
        btnStudioClearFont.setOnClickListener {
            customTypeface = null
            customFontFile = null
            customFontName = null
            hydrateTypographyControls()
            renderLivePreview()
        }

        chipGroupDigitColors.removeAllViews()
        chipGroupDigitColors.addView(Chip(this).apply {
            id = View.generateViewId()
            tag = "DEFAULT"
            text = getString(R.string.common_default)
            isCheckable = true
            setOnClickListener {
                if (hydratingPhotoControls) return@setOnClickListener
                customInkArgbOverride = null
                if (hasCustomMedia) {
                    photoLayout = photoLayout.copy(inkStyle = PhotoLayoutConfig.InkStyle.WHITE, customInkArgb = null)
                    hydratePhotoEditorControls()
                }
                hydrateTypographyControls()
                renderLivePreview()
            }
        })
        PhotoLayoutConfig.ColorSwatch.entries.forEach { sw ->
            chipGroupDigitColors.addView(Chip(this).apply {
                id = View.generateViewId()
                tag = sw.argb
                text = UiLocalizer.colorSwatchLabel(this@WatchfaceStudioActivity, sw)
                chipIcon = makeColorDotDrawable(sw.argb)
                isChipIconVisible = true
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    customInkArgbOverride = sw.argb
                    if (hasCustomMedia) {
                        val inkMode = when (sw) {
                            PhotoLayoutConfig.ColorSwatch.WHITE -> PhotoLayoutConfig.InkStyle.WHITE
                            PhotoLayoutConfig.ColorSwatch.DARK -> PhotoLayoutConfig.InkStyle.DARK
                            else -> PhotoLayoutConfig.InkStyle.CUSTOM
                        }
                        photoLayout = photoLayout.copy(
                            inkStyle = inkMode,
                            customInkArgb = if (inkMode == PhotoLayoutConfig.InkStyle.CUSTOM) sw.argb else null,
                        )
                        hydratePhotoEditorControls()
                    }
                    hydrateTypographyControls()
                    renderLivePreview()
                }
            })
        }

        btnStudioCustomColor.setOnClickListener {
            val initial = customInkArgbOverride
                ?: if (hasCustomMedia) photoLayout.resolveColors(selectedPalette).ink else selectedPalette.ink
            ChronoDialogs.showColorPicker(this, initial) { picked ->
                customInkArgbOverride = picked
                if (hasCustomMedia) {
                    photoLayout = photoLayout.copy(inkStyle = PhotoLayoutConfig.InkStyle.CUSTOM, customInkArgb = picked)
                    hydratePhotoEditorControls()
                }
                hydrateTypographyControls()
                renderLivePreview()
            }
        }

        chipGroupDigitEffect.removeAllViews()
        chipGroupDigitEffect.addView(Chip(this).apply {
            id = View.generateViewId()
            tag = "DEFAULT"
            text = getString(R.string.common_default)
            isCheckable = true
            setOnClickListener {
                if (hydratingPhotoControls) return@setOnClickListener
                digitEffectOverride = null
                if (hasCustomMedia) {
                    photoLayout = photoLayout.copy(textEffect = PhotoLayoutConfig.TextEffect.SHADOW)
                    hydratePhotoEditorControls()
                }
                hydrateTypographyControls()
                renderLivePreview()
            }
        })
        PhotoLayoutConfig.TextEffect.entries.forEach { eff ->
            chipGroupDigitEffect.addView(Chip(this).apply {
                id = View.generateViewId()
                tag = eff
                text = UiLocalizer.textEffectLabel(this@WatchfaceStudioActivity, eff)
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    digitEffectOverride = eff
                    if (hasCustomMedia) {
                        photoLayout = photoLayout.copy(textEffect = eff)
                        hydratePhotoEditorControls()
                    }
                    hydrateTypographyControls()
                    renderLivePreview()
                }
            })
        }
        hydrateTypographyControls()
    }

    private fun hydrateTypographyControls() {
        val prevHydrating = hydratingPhotoControls
        hydratingPhotoControls = true
        try {
            val hasCustomTf = customTypeface != null
            btnStudioClearFont.visibility = if (hasCustomTf) View.VISIBLE else View.GONE
            tvStudioCustomFontInfo.visibility = if (hasCustomTf) View.VISIBLE else View.GONE
            if (hasCustomTf) {
                tvStudioCustomFontInfo.text = getString(R.string.studio_custom_font_active, customFontName ?: "font.ttf")
            }
            for (i in 0 until chipGroupDigitFonts.childCount) {
                val c = chipGroupDigitFonts.getChildAt(i) as? Chip ?: continue
                c.isChecked = if (hasCustomTf) {
                    false
                } else if (digitStyleOverride == null) {
                    c.tag == "DEFAULT"
                } else {
                    c.tag == digitStyleOverride
                }
            }

            val activeInk = customInkArgbOverride
            var matchedSwatch = false
            for (i in 0 until chipGroupDigitColors.childCount) {
                val c = chipGroupDigitColors.getChildAt(i) as? Chip ?: continue
                val checked = if (activeInk == null) c.tag == "DEFAULT" else c.tag == activeInk
                c.isChecked = checked
                if (checked && activeInk != null) matchedSwatch = true
            }
            btnStudioCustomColor.text = if (activeInk != null && !matchedSwatch) {
                String.format(Locale.ROOT, "#%06X", activeInk and 0xFFFFFF)
            } else {
                getString(R.string.studio_btn_custom_color)
            }

            val activeEff = digitEffectOverride ?: if (hasCustomMedia) photoLayout.textEffect else null
            for (i in 0 until chipGroupDigitEffect.childCount) {
                val c = chipGroupDigitEffect.getChildAt(i) as? Chip ?: continue
                c.isChecked = if (activeEff == null) c.tag == "DEFAULT" else c.tag == activeEff
            }
        } finally {
            hydratingPhotoControls = prevHydrating
        }
    }

    private fun loadCustomFontFromUri(uri: Uri) {
        tvStudioStatus.text = getString(R.string.studio_importing_font)
        worker.execute {
            try {
                val displayName = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "custom_font.ttf"

                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error(getString(R.string.studio_font_read_err))
                if (bytes.size < 128 || bytes.size > 12 * 1024 * 1024) {
                    error(getString(R.string.studio_font_invalid_size, bytes.size))
                }
                val ext = if (displayName.lowercase(Locale.ROOT).endsWith(".otf")) ".otf" else ".ttf"
                val outFile = File(cacheDir, "studio_imported_font$ext")
                outFile.writeBytes(bytes)
                val tf = Typeface.createFromFile(outFile)
                if (tf == Typeface.DEFAULT) {
                    error(getString(R.string.studio_font_invalid_fmt))
                }
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    customTypeface = tf
                    customFontFile = outFile
                    customFontName = displayName
                    digitStyleOverride = null
                    hydrateTypographyControls()
                    renderLivePreview()
                    tvStudioStatus.text = getString(R.string.studio_font_applied, displayName)
                    toast(getString(R.string.studio_font_loaded_toast, displayName))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvStudioStatus.text = getString(R.string.studio_font_import_err, e.message ?: "")
                    toast(getString(R.string.studio_font_err_toast, e.message ?: ""))
                }
            }
        }
    }

    private fun setupListeners() {
        tabStudioThemes.setOnClickListener { selectTab(0) }
        tabStudioColors.setOnClickListener { selectTab(1) }
        tabStudioAdjust.setOnClickListener { selectTab(2) }

        btnStudioPrev.setOnClickListener { stepVisibleTheme(-1) }
        btnStudioNext.setOnClickListener { stepVisibleTheme(1) }
        btnStudioSaveFav.setOnClickListener { saveCurrentAsFavorite() }
        btnStudioPhoto.setOnClickListener { pickPhotoLauncher.launch("image/*") }
        btnStudioSearchGif.setOnClickListener {
            GifSearchDialog.show(this, prefs) { bytes, label ->
                loadMediaBytes(bytes, label)
            }
        }
        btnStudioClearPhoto.setOnClickListener {
            clearCustomMedia()
            selectTheme(selectedTheme, resetPalette = false)
        }

        swStudioLiveArm.setOnCheckedChangeListener { _, _ -> if (!programmaticTextUpdate) renderLivePreview() }
        swStudioAnim.setOnCheckedChangeListener { _, _ -> if (!programmaticTextUpdate) renderLivePreview() }
        swStudioStepsKcal.setOnCheckedChangeListener { _, _ -> if (!programmaticTextUpdate) renderLivePreview() }
        swStudioWeather.setOnCheckedChangeListener { _, checked ->
            boxStudioWeatherStyle.visibility = if (checked && !hasCustomMedia) View.VISIBLE else View.GONE
            if (!programmaticTextUpdate) renderLivePreview()
        }
        setupThemeWeatherChips()
        swStudioGhosts.setOnCheckedChangeListener { _, _ -> if (!programmaticTextUpdate) renderLivePreview() }
        swStudioDateMdy.setOnCheckedChangeListener { _, checked ->
            if (!programmaticTextUpdate) {
                dateDmy = !checked
                photoLayout = photoLayout.copy(dateDmy = dateDmy)
                renderLivePreview()
            }
        }

        etStudioTitle.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!programmaticTextUpdate) {
                    userEditedTitle = true
                    scheduleDebouncedPreview()
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        etStudioSubtitle.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!programmaticTextUpdate) {
                    userEditedSubtitle = true
                    scheduleDebouncedPreview()
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnStudioBuildAndSend.setOnClickListener { buildAndUpload() }
        btnStudioExport.setOnClickListener { buildAndExport() }
    }

    private fun clearCustomMedia() {
        customPhoto = null
        rawPhotoSource = null
        rawGifBytes = null
        decodedGif = null
        customGifFrames = emptyList()
        activeSavedId = null
        activeSavedName = null
        btnStudioClearPhoto.visibility = View.GONE
        syncPhotoEditorVisibility()
    }

    private fun currentBackdropArgb(): Int? = photoLayout.resolveExplicitBackdropArgb(selectedPalette)

    private fun currentGifViewport(): GifFrameExtractor.GifViewport {
        val gif = decodedGif ?: return GifFrameExtractor.GifViewport(0, 0, 172, 320)
        return GifFrameExtractor.computeViewport(
            srcW = gif.sourceWidth,
            srcH = gif.sourceHeight,
            fitMode = photoLayout.fitMode,
            zoom = photoLayout.resolvedZoom(),
            panX = photoLayout.resolvedPanX(),
            panY = photoLayout.resolvedPanY(),
        )
    }

    private fun currentMaxSafeGifFrames(): Int {
        val gif = decodedGif ?: return GifFrameExtractor.MAX_BAND_GIF_FRAMES
        val vp = currentGifViewport()
        val safeCap = N69CleanRoomBuilder.maxSafeGifFrames(
            gifW = vp.width,
            gifH = vp.height,
            timeW = photoLayout.clockStyle.digitW,
            timeH = photoLayout.clockStyle.digitH,
            hideSteps = !photoLayout.showSteps,
        )
        return minOf(safeCap, gif.frames.size).coerceAtLeast(2)
    }

    private fun syncGifFrameCapAndRender(preferMaxFrames: Boolean = false) {
        val gif = decodedGif
        if (gif == null || !gif.isAnimated) return
        val maxAllowed = currentMaxSafeGifFrames()
        val desired = if (preferMaxFrames) maxAllowed else gifTargetFrames.coerceIn(2, maxAllowed)
        val changed = desired != gifTargetFrames || customGifFrames.size != desired
        gifTargetFrames = desired
        if (changed) {
            customGifFrames = GifFrameExtractor.renderBandFrames(
                gif,
                gifTargetFrames,
                photoLayout.fitMode,
                zoom = photoLayout.resolvedZoom(),
                panX = photoLayout.resolvedPanX(),
                panY = photoLayout.resolvedPanY(),
                backdropArgb = currentBackdropArgb(),
            )
        }
        rebuildGifFrameChips(maxAllowed)
        hydratePhotoEditorControls()
    }

    private fun refitCustomMedia() {
        val gif = decodedGif
        val zoom = photoLayout.resolvedZoom()
        val panX = photoLayout.resolvedPanX()
        val panY = photoLayout.resolvedPanY()
        val backdrop = currentBackdropArgb()
        if (gif != null && gif.isAnimated) {
            val maxAllowed = currentMaxSafeGifFrames()
            gifTargetFrames = gifTargetFrames.coerceIn(2, maxAllowed)
            customGifFrames = GifFrameExtractor.renderBandFrames(
                gif,
                gifTargetFrames,
                photoLayout.fitMode,
                zoom = zoom,
                panX = panX,
                panY = panY,
                backdropArgb = backdrop,
            )
            customPhoto = null
            rebuildGifFrameChips(maxAllowed)
        } else {
            val raw = rawPhotoSource ?: return
            val framed = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
            GifFrameExtractor.renderFramedBitmap(
                Canvas(framed), raw, 172, 320, photoLayout.fitMode,
                zoom = zoom, panX = panX, panY = panY, backdropArgb = backdrop,
            )
            customPhoto = framed
            customGifFrames = emptyList()
        }
    }

    private fun loadPhotoFromUri(uri: Uri) {
        tvStudioStatus.text = getString(R.string.studio_loading_media)
        worker.execute {
            try {
                val rawBytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error(getString(R.string.studio_media_open_err))
                processMediaBytesOnWorker(rawBytes, sourceUri = uri, sourceLabel = null)
            } catch (e: Exception) {
                runOnUiThread {
                    val err = getString(R.string.studio_media_load_err, e.message ?: "")
                    tvStudioStatus.text = err
                    toast(err)
                }
            }
        }
    }

    private fun loadMediaBytes(rawBytes: ByteArray, label: String) {
        tvStudioStatus.text = getString(R.string.studio_media_proc, label)
        worker.execute {
            try {
                processMediaBytesOnWorker(rawBytes, sourceUri = null, sourceLabel = label)
            } catch (e: Exception) {
                runOnUiThread {
                    tvStudioStatus.text = getString(R.string.studio_media_load_err, e.message ?: "")
                    toast(getString(R.string.studio_media_proc_err, e.message ?: ""))
                }
            }
        }
    }

    private fun processMediaBytesOnWorker(rawBytes: ByteArray, sourceUri: Uri?, sourceLabel: String?) {
        val paletteSnap = selectedPalette
        if (GifFrameExtractor.isGif(rawBytes)) {
            val gif = GifFrameExtractor.decode(rawBytes, maxCapturedFrames = 24, maxEdgePx = 420)
            if (gif.isAnimated) {
                val resetLayout = photoLayout.copy(mediaZoom = 1.0f, mediaPanX = 0, mediaPanY = 0)
                val vp = GifFrameExtractor.computeViewport(gif.sourceWidth, gif.sourceHeight, resetLayout.fitMode)
                val safeCap = N69CleanRoomBuilder.maxSafeGifFrames(
                    gifW = vp.width,
                    gifH = vp.height,
                    timeW = resetLayout.clockStyle.digitW,
                    timeH = resetLayout.clockStyle.digitH,
                    hideSteps = !resetLayout.showSteps,
                )
                val maxAllowed = minOf(safeCap, gif.frames.size).coerceAtLeast(2)
                val defaultFrames = minOf(GifFrameExtractor.DEFAULT_BAND_GIF_FRAMES, maxAllowed).coerceAtLeast(2)
                val defaultPeriod = gif.suggestedPeriodMs(defaultFrames)
                val rendered = GifFrameExtractor.renderBandFrames(
                    gif,
                    defaultFrames,
                    resetLayout.fitMode,
                    backdropArgb = resetLayout.resolveExplicitBackdropArgb(paletteSnap),
                )
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    photoLayout = resetLayout
                    rawGifBytes = rawBytes
                    decodedGif = gif
                    rawPhotoSource = null
                    customPhoto = null
                    activeSavedId = null
                    activeSavedName = null
                    gifTargetFrames = rendered.size
                    gifPeriodMs = defaultPeriod
                    customGifFrames = rendered
                    btnStudioClearPhoto.visibility = View.VISIBLE
                    rebuildGifFrameChips(maxAllowed)
                    syncPhotoEditorVisibility()
                    hydratePhotoEditorControls()
                    hydrateTypographyControls()
                    selectTab(2)
                    renderLivePreview()
                    val titlePrefix = sourceLabel?.take(20)?.takeIf { it.isNotBlank() }?.let { "'$it'" } ?: "GIF"
                    tvStudioStatus.text = getString(R.string.studio_gif_loaded, titlePrefix, gif.sourceFrameCount, rendered.size)
                }
                return
            }
        }

        // Static photo (PNG/JPEG/WebP/HEIC or single-frame GIF) with EXIF-aware ImageDecoder (up to 960px for crisp 2.5x zoom)
        val source = if (sourceUri != null) {
            ImageDecoder.createSource(contentResolver, sourceUri)
        } else {
            ImageDecoder.createSource(ByteBuffer.wrap(rawBytes))
        }
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width.coerceAtLeast(1)
            val h = info.size.height.coerceAtLeast(1)
            val longest = maxOf(w, h)
            if (longest > 960) {
                val scale = 960f / longest
                decoder.setTargetSize((w * scale).toInt().coerceAtLeast(172), (h * scale).toInt().coerceAtLeast(172))
            }
        }
        val resetLayout = photoLayout.copy(mediaZoom = 1.0f, mediaPanX = 0, mediaPanY = 0)
        val framed = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
        GifFrameExtractor.renderFramedBitmap(
            Canvas(framed),
            decoded,
            172,
            320,
            resetLayout.fitMode,
            backdropArgb = resetLayout.resolveExplicitBackdropArgb(paletteSnap),
        )

        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            photoLayout = resetLayout
            rawGifBytes = null
            decodedGif = null
            customGifFrames = emptyList()
            rawPhotoSource = decoded
            customPhoto = framed
            activeSavedId = null
            activeSavedName = null
            btnStudioClearPhoto.visibility = View.VISIBLE
            syncPhotoEditorVisibility()
            hydratePhotoEditorControls()
            hydrateTypographyControls()
            selectTab(2)
            renderLivePreview()
            tvStudioStatus.text = getString(R.string.studio_image_loaded)
        }
    }

    private fun rebuildGifFrameChips(maxAllowedFrames: Int) {
        chipGroupGifFrames.removeAllViews()
        val maxAvail = maxAllowedFrames.coerceIn(2, N69CleanRoomBuilder.MAX_GIF_FRAMES)
        val candidates = listOf(4, 6, 8, 10, 12).filter { it <= maxAvail }.toMutableList()
        if (candidates.isEmpty() || (maxAvail in 2..11 && maxAvail !in candidates && maxAvail > (candidates.lastOrNull() ?: 0))) {
            candidates.add(maxAvail)
        }
        candidates.distinct().sorted().forEach { count ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = count
                text = getString(R.string.studio_chip_frames, count)
                isCheckable = true
                isChecked = count == gifTargetFrames
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    val gif = decodedGif ?: return@setOnClickListener
                    gifTargetFrames = count
                    customGifFrames = GifFrameExtractor.renderBandFrames(
                        gif,
                        count,
                        photoLayout.fitMode,
                        zoom = photoLayout.resolvedZoom(),
                        panX = photoLayout.resolvedPanX(),
                        panY = photoLayout.resolvedPanY(),
                        backdropArgb = currentBackdropArgb(),
                    )
                    hydratePhotoEditorControls()
                    renderLivePreview()
                }
            }
            chipGroupGifFrames.addView(chip)
        }
    }

    private fun updateGifReadout() {
        val frames = customGifFrames.size.coerceAtLeast(2)
        val vp = currentGifViewport()
        val fps = 1000.0 / gifPeriodMs.coerceIn(GifFrameExtractor.MIN_PERIOD_MS, GifFrameExtractor.MAX_PERIOD_MS)
        val estKb = N69CleanRoomBuilder.estimateBinarySizeKb(
            gifFrames = frames,
            gifW = vp.width,
            gifH = vp.height,
            timeW = photoLayout.clockStyle.digitW,
            timeH = photoLayout.clockStyle.digitH,
            hideSteps = !photoLayout.showSteps,
        )
        val maxSafe = currentMaxSafeGifFrames()
        tvGifSpeedVal.text = getString(R.string.studio_gif_speed_fmt, gifPeriodMs, fps)
        tvGifEstimate.text = getString(R.string.studio_gif_est_fmt, frames, fps, estKb)
        val gif = decodedGif
        if (gif != null) {
            val hint = if (maxSafe < 12 && photoLayout.fitMode == PhotoLayoutConfig.FitMode.FILL) {
                getString(R.string.studio_gif_hint_stage)
            } else {
                getString(R.string.studio_gif_hint_pause)
            }
            tvGifSourceInfo.text = getString(R.string.studio_gif_source_info, vp.width, vp.height, maxSafe, hint)
        }
    }

    private fun syncPhotoEditorVisibility() {
        val isMedia = hasCustomMedia
        cardStudioPhotoEditor.visibility = if (isMedia) View.VISIBLE else View.GONE
        boxStudioGifControls.visibility = if (isGifActive) View.VISIBLE else View.GONE
        cardStudioBehavior.visibility = if (isMedia) View.GONE else View.VISIBLE
        cardStudioText.visibility = if (isMedia) View.GONE else View.VISIBLE
        tvPhotoEditorHeading.text = getString(
            if (isGifActive) R.string.studio_gif_editor_heading else R.string.studio_photo_editor_heading
        )
        tabStudioAdjust.text = getString(
            when {
                isGifActive -> R.string.studio_tab_gif_pos
                isMedia -> R.string.studio_tab_photo_pos
                else -> R.string.studio_tab_adjust
            }
        )
    }

    private fun setSliderRangeAndValue(slider: Slider, minVal: Int, maxVal: Int, value: Int) {
        val step = slider.stepSize.takeIf { it > 0f } ?: 1f
        val safeMin = minVal.toFloat()
        val safeMax = (maxVal - ((maxVal - minVal) % step.toInt())).coerceAtLeast(minVal + step.toInt()).toFloat()
        val clamped = value.toFloat().coerceIn(safeMin, safeMax)
        val snapped = safeMin + kotlin.math.round((clamped - safeMin) / step) * step
        val finalVal = snapped.coerceIn(safeMin, safeMax)
        // Always adjust value safely before shrinking/expanding bounds so Material Slider never throws
        if (slider.value > safeMax) slider.value = slider.valueFrom
        if (safeMin > slider.valueTo) {
            slider.valueTo = safeMax
            slider.valueFrom = safeMin
        } else {
            slider.valueFrom = safeMin
            slider.valueTo = safeMax
        }
        slider.value = finalVal
    }

    private fun setupPhotoEditorControls() {
        btnPhotoOpenFonts.setOnClickListener { selectTab(1) }

        fun scheduleFastPreview() {
            previewHandler.removeCallbacks(fastDragPreviewRunnable)
            previewHandler.removeCallbacks(debouncedPreviewRunnable)
            if (isGifActive) {
                // Instant 1-frame drag feedback (<8ms), then full multi-frame GIF rebuild once finger pauses
                previewHandler.postDelayed(fastDragPreviewRunnable, 24L)
                previewHandler.postDelayed(debouncedPreviewRunnable, 220L)
            } else {
                previewHandler.postDelayed(debouncedPreviewRunnable, 28L)
            }
        }

        fun scheduleMediaCropPreview() {
            previewHandler.removeCallbacks(mediaDragPreviewRunnable)
            previewHandler.removeCallbacks(mediaCommitRunnable)
            if (isGifActive) {
                previewHandler.postDelayed(mediaDragPreviewRunnable, 24L)
                previewHandler.postDelayed(mediaCommitRunnable, 240L)
            } else {
                previewHandler.postDelayed(mediaCommitRunnable, 24L)
            }
        }

        btnPhotoResetZoom.setOnClickListener {
            photoLayout = photoLayout.copy(mediaZoom = 1.0f, mediaPanX = 0, mediaPanY = 0)
            refitCustomMedia()
            hydratePhotoEditorControls()
            renderLivePreview()
        }

        sliderPhotoZoom.addOnChangeListener { _, v, fromUser ->
            tvPhotoZoomVal.text = String.format(Locale.getDefault(), "%.1f×", v)
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(mediaZoom = v)
                scheduleMediaCropPreview()
            }
        }
        sliderPhotoPanX.addOnChangeListener { _, v, fromUser ->
            tvPhotoPanXVal.text = "${v.toInt()}%"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(mediaPanX = v.toInt())
                scheduleMediaCropPreview()
            }
        }
        sliderPhotoPanY.addOnChangeListener { _, v, fromUser ->
            tvPhotoPanYVal.text = "${v.toInt()}%"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(mediaPanY = v.toInt())
                scheduleMediaCropPreview()
            }
        }

        chipGroupPhotoFit.removeAllViews()
        PhotoLayoutConfig.FitMode.entries.forEach { fit ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = fit
                text = UiLocalizer.fitModeLabel(this@WatchfaceStudioActivity, fit)
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    val updated = if (fit == PhotoLayoutConfig.FitMode.STAGE && photoLayout.clockStyle == PhotoLayoutConfig.ClockStyle.HORIZONTAL && photoLayout.clockY < 196) {
                        photoLayout.copy(fitMode = fit, clockY = 214)
                    } else {
                        photoLayout.copy(fitMode = fit)
                    }
                    photoLayout = updated
                    if (isGifActive && fit == PhotoLayoutConfig.FitMode.STAGE) {
                        gifTargetFrames = currentMaxSafeGifFrames()
                    }
                    refitCustomMedia()
                    hydratePhotoEditorControls()
                    renderLivePreview()
                }
            }
            chipGroupPhotoFit.addView(chip)
        }

        chipGroupPhotoBackdrop.removeAllViews()
        PhotoLayoutConfig.BackdropMode.entries.forEach { bm ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = bm
                text = UiLocalizer.backdropModeLabel(this@WatchfaceStudioActivity, bm)
                when (bm) {
                    PhotoLayoutConfig.BackdropMode.BLACK -> {
                        chipIcon = makeColorDotDrawable(0xFF000000.toInt())
                        isChipIconVisible = true
                    }
                    PhotoLayoutConfig.BackdropMode.WHITE -> {
                        chipIcon = makeColorDotDrawable(0xFFFFFFFF.toInt())
                        isChipIconVisible = true
                    }
                    else -> Unit
                }
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    if (bm == PhotoLayoutConfig.BackdropMode.CUSTOM) {
                        val initial = photoLayout.customBackdropArgb ?: 0xFF000000.toInt()
                        ChronoDialogs.showColorPicker(
                            this@WatchfaceStudioActivity,
                            initial,
                            title = getString(R.string.studio_backdrop_color_title),
                        ) { picked ->
                            photoLayout = photoLayout.copy(backdropMode = bm, customBackdropArgb = picked)
                            refitCustomMedia()
                            hydratePhotoEditorControls()
                            renderLivePreview()
                        }
                    } else {
                        photoLayout = photoLayout.copy(backdropMode = bm)
                        refitCustomMedia()
                        hydratePhotoEditorControls()
                        renderLivePreview()
                    }
                }
            }
            chipGroupPhotoBackdrop.addView(chip)
        }

        sliderGifSpeed.addOnChangeListener { _, v, fromUser ->
            gifPeriodMs = v.toInt().coerceIn(GifFrameExtractor.MIN_PERIOD_MS, GifFrameExtractor.MAX_PERIOD_MS)
            updateGifReadout()
            if (!hydratingPhotoControls && fromUser && isGifActive) {
                lastPack = lastPack?.copy(gifPeriodMs = gifPeriodMs)
                tvStudioPowerBadge.text = getString(R.string.studio_gif_power_badge, customGifFrames.size, gifPeriodMs)
                startAnimPreviewIfActive()
            }
        }

        chipGroupPhotoPresets.removeAllViews()
        PhotoLayoutConfig.Preset.entries.forEach { preset ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = UiLocalizer.photoPresetLabel(this@WatchfaceStudioActivity, preset)
                isCheckable = false
                setOnClickListener {
                    photoLayout = PhotoLayoutConfig.forPreset(preset, photoLayout)
                    if (isGifActive) syncGifFrameCapAndRender() else hydratePhotoEditorControls()
                    renderLivePreview()
                }
            }
            chipGroupPhotoPresets.addView(chip)
        }

        chipGroupPhotoClockStyle.removeAllViews()
        PhotoLayoutConfig.ClockStyle.entries.forEach { st ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = st
                text = UiLocalizer.clockStyleLabel(this@WatchfaceStudioActivity, st)
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    val centeredX = (172 - st.blockW) / 2
                    photoLayout = photoLayout.copy(clockStyle = st, clockX = centeredX)
                    if (isGifActive) syncGifFrameCapAndRender() else hydratePhotoEditorControls()
                    renderLivePreview()
                }
            }
            chipGroupPhotoClockStyle.addView(chip)
        }

        chipGroupPhotoInk.removeAllViews()
        PhotoLayoutConfig.InkStyle.entries.forEach { ink ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = ink
                text = UiLocalizer.inkStyleLabel(this@WatchfaceStudioActivity, ink)
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    if (ink == PhotoLayoutConfig.InkStyle.CUSTOM) {
                        val initial = customInkArgbOverride ?: photoLayout.resolveColors(selectedPalette).ink
                        ChronoDialogs.showColorPicker(this@WatchfaceStudioActivity, initial) { picked ->
                            customInkArgbOverride = picked
                            photoLayout = photoLayout.copy(inkStyle = ink, customInkArgb = picked)
                            hydratePhotoEditorControls()
                            hydrateTypographyControls()
                            renderLivePreview()
                        }
                    } else {
                        customInkArgbOverride = when (ink) {
                            PhotoLayoutConfig.InkStyle.WHITE -> PhotoLayoutConfig.ColorSwatch.WHITE.argb
                            PhotoLayoutConfig.InkStyle.DARK -> PhotoLayoutConfig.ColorSwatch.DARK.argb
                            else -> null
                        }
                        photoLayout = photoLayout.copy(inkStyle = ink, customInkArgb = null)
                        hydrateTypographyControls()
                        renderLivePreview()
                    }
                }
            }
            chipGroupPhotoInk.addView(chip)
        }

        chipGroupPhotoEffect.removeAllViews()
        PhotoLayoutConfig.TextEffect.entries.forEach { eff ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = eff
                text = UiLocalizer.textEffectLabel(this@WatchfaceStudioActivity, eff)
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    digitEffectOverride = eff
                    photoLayout = photoLayout.copy(textEffect = eff)
                    hydrateTypographyControls()
                    renderLivePreview()
                }
            }
            chipGroupPhotoEffect.addView(chip)
        }

        chipGroupPhotoScrim.removeAllViews()
        PhotoLayoutConfig.ScrimStyle.entries.forEach { sc ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = sc
                text = UiLocalizer.scrimStyleLabel(this@WatchfaceStudioActivity, sc)
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    photoLayout = photoLayout.copy(scrimStyle = sc)
                    renderLivePreview()
                }
            }
            chipGroupPhotoScrim.addView(chip)
        }

        chipGroupPhotoBarMode.removeAllViews()
        PhotoLayoutConfig.PhotoBarMode.entries.forEach { bm ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = bm
                text = UiLocalizer.photoBarModeLabel(this@WatchfaceStudioActivity, bm)
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    photoLayout = photoLayout.copy(barMode = bm)
                    hydratePhotoEditorControls()
                    renderLivePreview()
                }
            }
            chipGroupPhotoBarMode.addView(chip)
        }

        sliderPhotoBarY.addOnChangeListener { _, v, fromUser ->
            tvPhotoBarYVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(barY = v.toInt())
                scheduleFastPreview()
            }
        }
        sliderPhotoBarX.addOnChangeListener { _, v, fromUser ->
            tvPhotoBarXVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(barX = v.toInt())
                scheduleFastPreview()
            }
        }
        etPhotoCaption.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!hydratingPhotoControls) {
                    val txt = s?.toString().orEmpty()
                    photoLayout = photoLayout.copy(captionText = txt)
                    boxPhotoCaptionY.visibility = if (txt.isNotBlank()) View.VISIBLE else View.GONE
                    scheduleFastPreview()
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        sliderPhotoCaptionY.addOnChangeListener { _, v, fromUser ->
            tvPhotoCaptionYVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(captionY = v.toInt())
                scheduleFastPreview()
            }
        }

        swPhotoDateMdy.setOnCheckedChangeListener { _, checked ->
            if (hydratingPhotoControls) return@setOnCheckedChangeListener
            dateDmy = !checked
            photoLayout = photoLayout.copy(dateDmy = dateDmy)
            programmaticTextUpdate = true
            swStudioDateMdy.isChecked = checked
            programmaticTextUpdate = false
            renderLivePreview()
        }

        sliderPhotoClockY.addOnChangeListener { _, v, fromUser ->
            tvPhotoClockYVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(clockY = v.toInt())
                scheduleFastPreview()
            }
        }
        sliderPhotoClockX.addOnChangeListener { _, v, fromUser ->
            tvPhotoClockXVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(clockX = v.toInt())
                scheduleFastPreview()
            }
        }
        sliderPhotoDateY.addOnChangeListener { _, v, fromUser ->
            tvPhotoDateYVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(dateY = v.toInt())
                scheduleFastPreview()
            }
        }
        sliderPhotoDateX.addOnChangeListener { _, v, fromUser ->
            tvPhotoDateXVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(dateX = v.toInt())
                scheduleFastPreview()
            }
        }
        sliderPhotoBattY.addOnChangeListener { _, v, fromUser ->
            tvPhotoBattYVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(battY = v.toInt())
                scheduleFastPreview()
            }
        }
        sliderPhotoBattX.addOnChangeListener { _, v, fromUser ->
            tvPhotoBattXVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(battX = v.toInt())
                scheduleFastPreview()
            }
        }
        sliderPhotoStepsY.addOnChangeListener { _, v, fromUser ->
            tvPhotoStepsYVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(stepsY = v.toInt())
                scheduleFastPreview()
            }
        }
        sliderPhotoStepsX.addOnChangeListener { _, v, fromUser ->
            tvPhotoStepsXVal.text = "${v.toInt()} px"
            if (!hydratingPhotoControls && fromUser) {
                photoLayout = photoLayout.copy(stepsX = v.toInt())
                scheduleFastPreview()
            }
        }

        swPhotoDate.setOnCheckedChangeListener { _, checked ->
            if (hydratingPhotoControls) return@setOnCheckedChangeListener
            photoLayout = photoLayout.copy(showDate = checked)
            hydratePhotoEditorControls()
            renderLivePreview()
        }
        swPhotoWday.setOnCheckedChangeListener { _, checked ->
            if (hydratingPhotoControls) return@setOnCheckedChangeListener
            photoLayout = photoLayout.copy(showWday = checked)
            hydratePhotoEditorControls()
            renderLivePreview()
        }
        swPhotoBatt.setOnCheckedChangeListener { _, checked ->
            if (hydratingPhotoControls) return@setOnCheckedChangeListener
            photoLayout = photoLayout.copy(showBattery = checked)
            hydratePhotoEditorControls()
            renderLivePreview()
        }
        swPhotoBattPct.setOnCheckedChangeListener { _, checked ->
            if (hydratingPhotoControls) return@setOnCheckedChangeListener
            val adjustedX = if (checked) photoLayout.battX.coerceAtMost(98) else photoLayout.battX
            photoLayout = photoLayout.copy(showBattPercent = checked, battX = adjustedX)
            hydratePhotoEditorControls()
            renderLivePreview()
        }
        swPhotoSteps.setOnCheckedChangeListener { _, checked ->
            if (hydratingPhotoControls) return@setOnCheckedChangeListener
            photoLayout = photoLayout.copy(showSteps = checked, showKcal = if (checked) photoLayout.showKcal else false)
            if (isGifActive) syncGifFrameCapAndRender() else hydratePhotoEditorControls()
            renderLivePreview()
        }
        swPhotoKcal.setOnCheckedChangeListener { _, checked ->
            if (hydratingPhotoControls) return@setOnCheckedChangeListener
            photoLayout = photoLayout.copy(showKcal = checked)
            hydratePhotoEditorControls()
            renderLivePreview()
        }
        swPhotoWeather.setOnCheckedChangeListener { _, checked ->
            if (hydratingPhotoControls) return@setOnCheckedChangeListener
            photoLayout = photoLayout.copy(showWeather = checked)
            hydratePhotoEditorControls()
            renderLivePreview()
        }

        // Photo/GIF Weather icon style chips (Auto matching font + manual styles)
        chipGroupPhotoWeatherStyle.removeAllViews()
        WatchfaceThemes.WeatherIconStyle.entries.forEach { ws ->
            chipGroupPhotoWeatherStyle.addView(Chip(this).apply {
                id = View.generateViewId()
                tag = ws
                text = UiLocalizer.weatherIconStyleLabel(this@WatchfaceStudioActivity, ws)
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    photoLayout = photoLayout.copy(weatherIconStyle = ws)
                    renderLivePreview()
                }
            })
        }

        // Photo/GIF Weather color mode chips (Colorful vs Match Clock Ink)
        chipGroupPhotoWeatherColor.removeAllViews()
        WatchfaceThemes.WeatherColorMode.entries.forEach { wc ->
            chipGroupPhotoWeatherColor.addView(Chip(this).apply {
                id = View.generateViewId()
                tag = wc
                text = UiLocalizer.weatherColorModeLabel(this@WatchfaceStudioActivity, wc)
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    photoLayout = photoLayout.copy(weatherColorMode = wc)
                    renderLivePreview()
                }
            })
        }

        // Photo/GIF Weather size chips (S 20px / M 24px / L 32px)
        chipGroupPhotoWeatherSize.removeAllViews()
        WatchfaceThemes.WeatherSizePreset.entries.forEach { sz ->
            chipGroupPhotoWeatherSize.addView(Chip(this).apply {
                id = View.generateViewId()
                tag = sz
                text = UiLocalizer.weatherSizePresetLabel(this@WatchfaceStudioActivity, sz)
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    photoLayout = photoLayout.copy(weatherSize = sz)
                    hydratePhotoEditorControls()
                    renderLivePreview()
                }
            })
        }

        // Photo/GIF Weather position mode chips: Auto (near clock) vs Manual (X / Y sliders)
        chipGroupPhotoWeatherPosMode.removeAllViews()
        listOf(
            true to getString(R.string.studio_weather_pos_auto_full),
            false to getString(R.string.studio_weather_pos_manual_full),
        ).forEach { (isAuto, lbl) ->
            chipGroupPhotoWeatherPosMode.addView(Chip(this).apply {
                id = View.generateViewId()
                tag = isAuto
                text = lbl
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    if (isAuto) {
                        photoLayout = photoLayout.copy(weatherAutoPos = true)
                    } else {
                        // Seed manual sliders from the smart auto spot so fine-tuning starts right where it was!
                        val (ax, ay) = photoLayout.resolvedWeatherPos()
                        photoLayout = photoLayout.copy(weatherAutoPos = false, weatherX = ax, weatherY = ay)
                    }
                    hydratePhotoEditorControls()
                    renderLivePreview()
                }
            })
        }

        sliderPhotoWeatherY.addOnChangeListener { _, v, fromUser ->
            if (!fromUser || hydratingPhotoControls) return@addOnChangeListener
            tvPhotoWeatherYVal.text = "${v.toInt()} px"
            photoLayout = photoLayout.copy(weatherAutoPos = false, weatherY = v.toInt())
            scheduleFastPreview()
        }
        sliderPhotoWeatherX.addOnChangeListener { _, v, fromUser ->
            if (!fromUser || hydratingPhotoControls) return@addOnChangeListener
            tvPhotoWeatherXVal.text = "${v.toInt()} px"
            photoLayout = photoLayout.copy(weatherAutoPos = false, weatherX = v.toInt())
            scheduleFastPreview()
        }
        hydratePhotoEditorControls()
    }

    private fun setupThemeWeatherChips() {
        chipGroupStudioWeatherStyle.removeAllViews()
        WatchfaceThemes.WeatherIconStyle.entries.forEach { ws ->
            chipGroupStudioWeatherStyle.addView(Chip(this).apply {
                id = View.generateViewId()
                tag = ws
                text = UiLocalizer.weatherIconStyleLabel(this@WatchfaceStudioActivity, ws)
                isCheckable = true
                setOnClickListener {
                    if (programmaticTextUpdate) return@setOnClickListener
                    themeWeatherStyle = ws
                    renderLivePreview()
                }
            })
        }
        chipGroupStudioWeatherColor.removeAllViews()
        WatchfaceThemes.WeatherColorMode.entries.forEach { wc ->
            chipGroupStudioWeatherColor.addView(Chip(this).apply {
                id = View.generateViewId()
                tag = wc
                text = UiLocalizer.weatherColorModeLabel(this@WatchfaceStudioActivity, wc)
                isCheckable = true
                setOnClickListener {
                    if (programmaticTextUpdate) return@setOnClickListener
                    themeWeatherColor = wc
                    renderLivePreview()
                }
            })
        }
        hydrateThemeWeatherChips()
    }

    private fun hydrateThemeWeatherChips() {
        for (i in 0 until chipGroupStudioWeatherStyle.childCount) {
            val c = chipGroupStudioWeatherStyle.getChildAt(i) as? Chip ?: continue
            c.isChecked = c.tag == themeWeatherStyle
        }
        for (i in 0 until chipGroupStudioWeatherColor.childCount) {
            val c = chipGroupStudioWeatherColor.getChildAt(i) as? Chip ?: continue
            c.isChecked = c.tag == themeWeatherColor
        }
    }

    private fun hydratePhotoEditorControls() {
        hydratingPhotoControls = true
        try {
            val pl = photoLayout
            for (i in 0 until chipGroupPhotoFit.childCount) {
                val c = chipGroupPhotoFit.getChildAt(i) as? Chip ?: continue
                c.isChecked = c.tag == pl.fitMode
            }
            for (i in 0 until chipGroupPhotoBackdrop.childCount) {
                val c = chipGroupPhotoBackdrop.getChildAt(i) as? Chip ?: continue
                val bm = c.tag as? PhotoLayoutConfig.BackdropMode ?: continue
                c.isChecked = bm == pl.backdropMode
                if (bm == PhotoLayoutConfig.BackdropMode.CUSTOM) {
                    val col = pl.customBackdropArgb
                    if (pl.backdropMode == PhotoLayoutConfig.BackdropMode.CUSTOM && col != null) {
                        c.text = String.format(Locale.ROOT, "#%06X", col and 0xFFFFFF)
                        c.chipIcon = makeColorDotDrawable(col)
                        c.isChipIconVisible = true
                    } else {
                        c.text = bm.label
                        c.isChipIconVisible = false
                    }
                }
            }
            val zVal = (kotlin.math.round(pl.resolvedZoom() * 10f) / 10f).coerceIn(0.5f, 2.5f)
            sliderPhotoZoom.value = zVal
            tvPhotoZoomVal.text = String.format(Locale.forLanguageTag("pt-BR"), "%.1f×", zVal)
            setSliderRangeAndValue(sliderPhotoPanX, -100, 100, pl.resolvedPanX())
            tvPhotoPanXVal.text = "${sliderPhotoPanX.value.toInt()}%"
            setSliderRangeAndValue(sliderPhotoPanY, -100, 100, pl.resolvedPanY())
            tvPhotoPanYVal.text = "${sliderPhotoPanY.value.toInt()}%"
            if (isGifActive) {
                for (i in 0 until chipGroupGifFrames.childCount) {
                    val c = chipGroupGifFrames.getChildAt(i) as? Chip ?: continue
                    c.isChecked = c.tag == gifTargetFrames
                }
                setSliderRangeAndValue(sliderGifSpeed, GifFrameExtractor.MIN_PERIOD_MS, GifFrameExtractor.MAX_PERIOD_MS, gifPeriodMs)
                updateGifReadout()
            }
            for (i in 0 until chipGroupPhotoClockStyle.childCount) {
                val c = chipGroupPhotoClockStyle.getChildAt(i) as? Chip ?: continue
                c.isChecked = c.tag == pl.clockStyle
            }
            for (i in 0 until chipGroupPhotoInk.childCount) {
                val c = chipGroupPhotoInk.getChildAt(i) as? Chip ?: continue
                c.isChecked = c.tag == pl.inkStyle
            }
            for (i in 0 until chipGroupPhotoEffect.childCount) {
                val c = chipGroupPhotoEffect.getChildAt(i) as? Chip ?: continue
                c.isChecked = c.tag == pl.textEffect
            }
            for (i in 0 until chipGroupPhotoScrim.childCount) {
                val c = chipGroupPhotoScrim.getChildAt(i) as? Chip ?: continue
                c.isChecked = c.tag == pl.scrimStyle
            }
            for (i in 0 until chipGroupPhotoBarMode.childCount) {
                val c = chipGroupPhotoBarMode.getChildAt(i) as? Chip ?: continue
                c.isChecked = c.tag == pl.barMode
            }
            boxPhotoBarSliders.visibility = if (pl.barMode != PhotoLayoutConfig.PhotoBarMode.OFF) View.VISIBLE else View.GONE
            setSliderRangeAndValue(sliderPhotoBarY, 6, 308, pl.resolvedBarY())
            tvPhotoBarYVal.text = "${sliderPhotoBarY.value.toInt()} px"
            setSliderRangeAndValue(sliderPhotoBarX, 6, pl.maxBarX(), pl.resolvedBarX())
            tvPhotoBarXVal.text = "${sliderPhotoBarX.value.toInt()} px"

            if (etPhotoCaption.text?.toString() != pl.captionText) {
                etPhotoCaption.setText(pl.captionText)
            }
            boxPhotoCaptionY.visibility = if (pl.captionText.isNotBlank()) View.VISIBLE else View.GONE
            setSliderRangeAndValue(sliderPhotoCaptionY, 6, 306, pl.resolvedCaptionY())
            tvPhotoCaptionYVal.text = "${sliderPhotoCaptionY.value.toInt()} px"

            setSliderRangeAndValue(sliderPhotoClockY, 8, pl.maxClockY(), pl.resolvedClockY())
            tvPhotoClockYVal.text = "${sliderPhotoClockY.value.toInt()} px"
            setSliderRangeAndValue(sliderPhotoClockX, 6, pl.maxClockX(), pl.resolvedClockX())
            tvPhotoClockXVal.text = "${sliderPhotoClockX.value.toInt()} px"

            swPhotoDate.isChecked = pl.showDate
            swPhotoWday.isChecked = pl.showWday
            swPhotoDateMdy.isChecked = !dateDmy
            swPhotoDateMdy.visibility = if (pl.showDate) View.VISIBLE else View.GONE
            boxPhotoDateSliders.visibility = if (pl.showDate || pl.showWday) View.VISIBLE else View.GONE
            setSliderRangeAndValue(sliderPhotoDateY, 6, 298, pl.resolvedDateY())
            tvPhotoDateYVal.text = "${sliderPhotoDateY.value.toInt()} px"
            setSliderRangeAndValue(sliderPhotoDateX, 6, pl.maxDateX(), pl.resolvedDateX())
            tvPhotoDateXVal.text = "${sliderPhotoDateX.value.toInt()} px"

            swPhotoBatt.isChecked = pl.showBattery
            swPhotoBattPct.isChecked = pl.showBattPercent
            swPhotoBattPct.visibility = if (pl.showBattery) View.VISIBLE else View.GONE
            boxPhotoBattSliders.visibility = if (pl.showBattery) View.VISIBLE else View.GONE
            setSliderRangeAndValue(sliderPhotoBattY, 6, 298, pl.resolvedBattY())
            tvPhotoBattYVal.text = "${sliderPhotoBattY.value.toInt()} px"
            setSliderRangeAndValue(sliderPhotoBattX, 6, pl.maxBattX(), pl.resolvedBattX())
            tvPhotoBattXVal.text = "${sliderPhotoBattX.value.toInt()} px"

            swPhotoSteps.isChecked = pl.showSteps
            swPhotoKcal.isChecked = pl.showKcal
            swPhotoWeather.isChecked = pl.showWeather
            boxPhotoWeatherControls.visibility = if (pl.showWeather) View.VISIBLE else View.GONE
            if (pl.showWeather) {
                for (i in 0 until chipGroupPhotoWeatherStyle.childCount) {
                    val c = chipGroupPhotoWeatherStyle.getChildAt(i) as? Chip ?: continue
                    c.isChecked = c.tag == pl.weatherIconStyle
                }
                for (i in 0 until chipGroupPhotoWeatherColor.childCount) {
                    val c = chipGroupPhotoWeatherColor.getChildAt(i) as? Chip ?: continue
                    c.isChecked = c.tag == pl.weatherColorMode
                }
                for (i in 0 until chipGroupPhotoWeatherSize.childCount) {
                    val c = chipGroupPhotoWeatherSize.getChildAt(i) as? Chip ?: continue
                    c.isChecked = c.tag == pl.weatherSize
                }
                for (i in 0 until chipGroupPhotoWeatherPosMode.childCount) {
                    val c = chipGroupPhotoWeatherPosMode.getChildAt(i) as? Chip ?: continue
                    c.isChecked = c.tag == pl.weatherAutoPos
                }
                boxPhotoWeatherSliders.visibility = if (pl.weatherAutoPos) View.GONE else View.VISIBLE
                val (wx, wy) = pl.resolvedWeatherPos()
                setSliderRangeAndValue(sliderPhotoWeatherY, 6, pl.maxWeatherY(), wy)
                tvPhotoWeatherYVal.text = "${sliderPhotoWeatherY.value.toInt()} px"
                setSliderRangeAndValue(sliderPhotoWeatherX, 6, pl.maxWeatherX(), wx)
                tvPhotoWeatherXVal.text = "${sliderPhotoWeatherX.value.toInt()} px"
            }
            swPhotoKcal.visibility = if (pl.showSteps) View.VISIBLE else View.GONE
            boxPhotoStepsSliders.visibility = if (pl.showSteps) View.VISIBLE else View.GONE
            boxPhotoStepsX.visibility = if (pl.showSteps && !pl.showKcal) View.VISIBLE else View.GONE
            setSliderRangeAndValue(sliderPhotoStepsY, 6, 266, pl.resolvedStepsY())
            tvPhotoStepsYVal.text = "${sliderPhotoStepsY.value.toInt()} px"
            if (!pl.showKcal) {
                setSliderRangeAndValue(sliderPhotoStepsX, 6, pl.maxStepsX(), pl.resolvedStepsX())
                tvPhotoStepsXVal.text = "${sliderPhotoStepsX.value.toInt()} px"
            }
        } finally {
            hydratingPhotoControls = false
        }
    }

    private fun updateEngineBadge() {
        badgeStudioBase.text = getString(R.string.studio_badge_engine)
        badgeStudioBase.setTextColor(0xFF4ADE80.toInt())
        badgeStudioBase.background = GradientDrawable().apply {
            cornerRadius = 24f
            setColor(0xFF1A3424.toInt())
        }
        updateActionButtons()
    }

    private fun updateActionButtons() {
        val s = service
        val bleReady = s?.connectionState == Band9BleClient.State.READY
        val uploading = s?.uploadInProgress == true
        btnStudioExport.isEnabled = !uploading
        btnStudioBuildAndSend.isEnabled = bleReady && !uploading
        btnStudioBuildAndSend.text = when {
            uploading -> getString(R.string.main_btn_uploading_pct, s?.uploadPercent ?: 0)
            !bleReady -> getString(R.string.studio_btn_connect_home)
            else -> getString(R.string.studio_btn_build_send)
        }
        if (uploading) {
            val svc = s!!
            studioProgress.progress = svc.uploadPercent.coerceIn(0, 100)
            tvStudioStatus.text = getString(R.string.main_progress_detail, svc.uploadPercent, svc.uploadDetail)
        }
    }

    private fun currentConfig(
        singleFrameOnly: Boolean = false,
        liveCropFromSource: Boolean = false,
    ): RetroLcdGenerator.Config {
        val gifList = if (isGifActive && !singleFrameOnly) customGifFrames else emptyList()
        val photoBmp = when {
            isGifActive && singleFrameOnly && liveCropFromSource -> {
                val gif = decodedGif
                if (gif != null && gif.frames.isNotEmpty()) {
                    val sampled = gif.sampleFrames(gifTargetFrames)
                    val rf = sampled[previewFrameIdx.coerceIn(0, sampled.lastIndex)]
                    val src = Bitmap.createBitmap(rf.argb, rf.width, rf.height, Bitmap.Config.ARGB_8888)
                    val out = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
                    GifFrameExtractor.renderFramedBitmap(
                        Canvas(out), src, 172, 320, photoLayout.fitMode,
                        zoom = photoLayout.resolvedZoom(),
                        panX = photoLayout.resolvedPanX(),
                        panY = photoLayout.resolvedPanY(),
                        backdropArgb = currentBackdropArgb(),
                    )
                    src.recycle()
                    out
                } else {
                    customGifFrames[previewFrameIdx.coerceIn(0, customGifFrames.lastIndex)]
                }
            }
            isGifActive && singleFrameOnly -> customGifFrames[previewFrameIdx.coerceIn(0, customGifFrames.lastIndex)]
            isGifActive -> null
            else -> customPhoto
        }
        return RetroLcdGenerator.Config(
            theme = selectedTheme,
            palette = selectedPalette,
            title = etStudioTitle.text?.toString().orEmpty(),
            subtitle = etStudioSubtitle.text?.toString().orEmpty(),
            showGhosts = swStudioGhosts.isChecked,
            liveArmMode = swStudioLiveArm.isChecked && !hasCustomMedia,
            enableAnimation = swStudioAnim.isChecked && !hasCustomMedia,
            showStepsKcal = swStudioStepsKcal.isChecked && !hasCustomMedia,
            showWeather = if (hasCustomMedia) photoLayout.showWeather else swStudioWeather.isChecked,
            weatherIconStyle = if (hasCustomMedia) photoLayout.weatherIconStyle else themeWeatherStyle,
            weatherColorMode = if (hasCustomMedia) photoLayout.weatherColorMode else themeWeatherColor,
            stepsGoal = prefs.dailyStepsGoal,
            dateDmy = dateDmy,
            digitStyleOverride = digitStyleOverride,
            customTypeface = customTypeface,
            customInkArgbOverride = customInkArgbOverride,
            digitEffectOverride = digitEffectOverride,
            customPhoto = photoBmp,
            customGifFrames = gifList,
            gifPeriodMs = gifPeriodMs,
            gifViewport = currentGifViewport(),
            photoLayout = photoLayout.copy(dateDmy = dateDmy),
        )
    }

    private fun scheduleDebouncedPreview() {
        previewHandler.removeCallbacks(debouncedPreviewRunnable)
        previewHandler.postDelayed(debouncedPreviewRunnable, 120L)
    }

    private fun renderLivePreview(
        singleFrameOnly: Boolean = false,
        liveCropFromSource: Boolean = false,
    ) {
        previewHandler.removeCallbacks(animPreviewTick)
        val cfg = currentConfig(singleFrameOnly = singleFrameOnly, liveCropFromSource = liveCropFromSource)
        val pack = RetroLcdGenerator.generate(cfg)
        lastPack = if (singleFrameOnly) null else pack

        // Sync sticky stage metadata & live power badge
        val themeDisp = UiLocalizer.themeDisplayName(this, selectedTheme)
        val activeFontLabel = when {
            customTypeface != null -> customFontName?.substringBeforeLast('.')?.take(14) ?: "TTF"
            digitStyleOverride != null -> digitStyleOverride!!.displayName
            else -> themeDisp
        }
        tvStudioActiveTheme.text = when {
            !activeSavedName.isNullOrBlank() -> "★ $activeSavedName"
            isGifActive -> "GIF · $activeFontLabel"
            customPhoto != null -> getString(R.string.studio_photo_prefix, activeFontLabel)
            else -> themeDisp
        }
        val effLbl = UiLocalizer.textEffectLabel(this, photoLayout.textEffect)
        val scrimLbl = UiLocalizer.scrimStyleLabel(this, photoLayout.scrimStyle)
        tvStudioActivePalette.text = when {
            isGifActive -> "${getString(R.string.studio_chip_frames, customGifFrames.size)} · $effLbl · $scrimLbl"
            customPhoto != null -> getString(R.string.studio_photo_255_colors, effLbl, scrimLbl)
            else -> buildString {
                append(selectedPalette.displayName)
                if (customTypeface != null) append(" · TTF")
                else if (digitStyleOverride != null) append(" · ${digitStyleOverride!!.displayName}")
            }
        }
        tvStudioLayoutTag.text = if (isGifActive) {
            "GIF · ${UiLocalizer.clockStyleLabel(this, photoLayout.clockStyle)}"
        } else {
            UiLocalizer.layoutModeLabel(this, selectedTheme.layoutMode)
        }

        val isFastTimer = pack.activeAnimMode != 0 ||
            pack.barMode == WatchfaceThemes.BarMode.SEC60 ||
            pack.wdayMode == WatchfaceThemes.WdayMode.CASIO_RULER ||
            pack.blinkColon ||
            pack.analogShowSec
        when {
            isGifActive -> {
                tvStudioPowerBadge.text = getString(R.string.studio_gif_power_badge, customGifFrames.size, gifPeriodMs)
                tvStudioPowerBadge.setTextColor(ContextCompat.getColor(this, R.color.brand_brass))
            }
            isFastTimer -> {
                tvStudioPowerBadge.text = getString(R.string.studio_power_live)
                tvStudioPowerBadge.setTextColor(ContextCompat.getColor(this, R.color.brand_brass))
            }
            else -> {
                tvStudioPowerBadge.text = getString(R.string.studio_power_eco)
                tvStudioPowerBadge.setTextColor(ContextCompat.getColor(this, R.color.brand_mint))
            }
        }

        if (pack.previewFrames.size > 1) {
            previewDrawables = pack.previewFrames.map { bmp ->
                BitmapDrawable(resources, bmp).apply { isFilterBitmap = false }
            }
            previewIsGifLoop = true
            previewFrameIdx = previewFrameIdx.coerceIn(0, previewDrawables.lastIndex)
            ivStudioPreview.setImageDrawable(previewDrawables[previewFrameIdx])
            startAnimPreviewIfActive()
        } else {
            val d0 = BitmapDrawable(resources, pack.preview).apply { isFilterBitmap = false }
            val d1 = pack.previewAlt?.let { alt ->
                BitmapDrawable(resources, alt).apply { isFilterBitmap = false }
            }
            previewDrawables = if (d1 != null) listOf(d0, d1) else listOf(d0)
            previewIsGifLoop = false
            previewFrameIdx = 0
            ivStudioPreview.setImageDrawable(d0)
            startAnimPreviewIfActive()
        }
    }

    private fun startAnimPreviewIfActive() {
        previewHandler.removeCallbacks(animPreviewTick)
        if (previewDrawables.size > 1) {
            val delay = if (previewIsGifLoop) {
                gifPeriodMs.coerceIn(GifFrameExtractor.MIN_PERIOD_MS, GifFrameExtractor.MAX_PERIOD_MS).toLong()
            } else {
                900L
            }
            previewHandler.postDelayed(animPreviewTick, delay)
        }
    }

    private fun saveCurrentAsFavorite() {
        flushPendingMediaCrop()
        val kind = when {
            isGifActive -> StudioLibrary.Kind.GIF
            customPhoto != null -> StudioLibrary.Kind.PHOTO
            else -> StudioLibrary.Kind.THEME
        }
        val title = etStudioTitle.text?.toString()?.trim().orEmpty().ifBlank { selectedTheme.defaultTitle }
        val subtitle = etStudioSubtitle.text?.toString()?.trim().orEmpty().ifBlank { selectedTheme.defaultSubtitle }
        val defaultName = activeSavedName?.takeIf { it.isNotBlank() } ?: when (kind) {
            StudioLibrary.Kind.GIF -> photoLayout.captionText.trim().ifBlank { getString(R.string.studio_default_gif_name, customGifFrames.size) }
            StudioLibrary.Kind.PHOTO -> photoLayout.captionText.trim().ifBlank { getString(R.string.studio_default_photo_name) }
            StudioLibrary.Kind.THEME -> title.ifBlank { UiLocalizer.themeDisplayName(this, selectedTheme) }
        }
        val hint = when (kind) {
            StudioLibrary.Kind.GIF -> getString(R.string.studio_save_hint_gif, customGifFrames.size, gifPeriodMs)
            StudioLibrary.Kind.PHOTO -> getString(R.string.studio_save_hint_photo)
            StudioLibrary.Kind.THEME -> getString(R.string.studio_save_hint_theme)
        }
        val existingId = activeSavedId
        val canOverwrite = existingId != null && savedWatchfaces.any { it.id == existingId }

        fun persist(targetId: String, chosenName: String) {
            val cfg = currentConfig(singleFrameOnly = false)
            val packSnap = lastPack?.takeIf { !isGifActive || (it.gifFrameCount == customGifFrames.size && it.gifPeriodMs == gifPeriodMs) }
            val gifBytesSnap = rawGifBytes
            val photoSnap = rawPhotoSource ?: customPhoto
            val fontFileSnap = customFontFile
            val existing = savedWatchfaces.firstOrNull { it.id == targetId }

            val item = StudioLibrary.SavedWatchface(
                id = targetId,
                name = chosenName.trim().take(28).ifBlank { defaultName },
                kind = kind,
                createdAtMs = System.currentTimeMillis(),
                themeName = selectedTheme.name,
                paletteId = selectedPalette.id,
                title = title,
                subtitle = subtitle,
                liveArm = swStudioLiveArm.isChecked,
                anim = swStudioAnim.isChecked,
                ghosts = swStudioGhosts.isChecked,
                showStepsKcal = swStudioStepsKcal.isChecked,
                showWeather = swStudioWeather.isChecked,
                weatherStyle = themeWeatherStyle.name,
                weatherColor = themeWeatherColor.name,
                dateDmy = dateDmy,
                fontOverride = digitStyleOverride?.name.orEmpty(),
                customFontFileName = existing?.customFontFileName.orEmpty(),
                customFontDisplayName = customFontName.orEmpty(),
                inkOverride = customInkArgbOverride ?: 0,
                effectOverride = digitEffectOverride?.name.orEmpty(),
                mediaFileName = existing?.mediaFileName.orEmpty(),
                gifTargetFrames = gifTargetFrames,
                gifPeriodMs = gifPeriodMs,
                photoLayout = photoLayout.copy(dateDmy = dateDmy),
            )

            tvStudioStatus.text = getString(R.string.studio_saving_item, item.name)
            worker.execute {
                try {
                    val previewBmp = (packSnap ?: RetroLcdGenerator.generate(cfg)).preview
                    val saved = StudioLibrary.save(
                        context = applicationContext,
                        item = item,
                        previewBitmap = previewBmp,
                        rawGifBytes = if (kind == StudioLibrary.Kind.GIF) gifBytesSnap else null,
                        rawPhotoBitmap = if (kind == StudioLibrary.Kind.PHOTO) photoSnap else null,
                        customFontSourceFile = if (customTypeface != null) fontFileSnap else null,
                    )
                    val refreshed = StudioLibrary.list(applicationContext)
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        savedWatchfaces = refreshed
                        activeSavedId = saved.id
                        activeSavedName = saved.name
                        thumbCache.evictAll()
                        updateGalleryHeaderCounts()
                        refreshGalleryItems()
                        tvStudioStatus.text = getString(R.string.studio_saved_item_status, saved.name)
                        toast(getString(R.string.studio_saved_item_toast, saved.name))
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        tvStudioStatus.text = getString(R.string.studio_save_gallery_err, e.message ?: "")
                        toast(getString(R.string.studio_save_err_toast, e.message ?: ""))
                    }
                }
            }
        }

        ChronoDialogs.showSaveWatchfaceDialog(
            context = this,
            defaultName = defaultName,
            canOverwrite = canOverwrite,
            subtitleHint = hint,
            onSaveNew = { name -> persist(StudioLibrary.newId(), name) },
            onOverwrite = { name -> persist(existingId ?: StudioLibrary.newId(), name) },
        )
    }

    private fun loadSavedWatchface(saved: StudioLibrary.SavedWatchface) {
        val theme = WatchfaceThemes.ThemeStyle.entries.firstOrNull { it.name == saved.themeName }
            ?: WatchfaceThemes.ThemeStyle.CHRONO_ATELIER
        val pal = theme.palettes.firstOrNull { it.id == saved.paletteId } ?: theme.palettes.first()

        tvStudioStatus.text = getString(R.string.studio_loading_saved, saved.name)
        worker.execute {
            try {
                // 1. Optional persisted .ttf / .otf font
                val fontFile = StudioLibrary.fontFile(applicationContext, saved)?.takeIf { it.isFile }
                val loadedTf = fontFile?.let {
                    try {
                        Typeface.createFromFile(it).takeIf { tf -> tf != Typeface.DEFAULT }
                    } catch (_: Exception) {
                        null
                    }
                }

                // 2. Optional persisted GIF or Photo media
                val pl = saved.photoLayout.copy(dateDmy = saved.dateDmy)
                val backdrop = pl.resolveExplicitBackdropArgb(pal)
                var loadedGifBytes: ByteArray? = null
                var loadedGif: GifFrameExtractor.DecodedGif? = null
                var loadedGifFrames: List<Bitmap> = emptyList()
                var loadedRawPhoto: Bitmap? = null
                var loadedPhoto: Bitmap? = null
                var maxAllowedFrames = GifFrameExtractor.MAX_BAND_GIF_FRAMES

                val mediaF = StudioLibrary.mediaFile(applicationContext, saved)?.takeIf { it.isFile }
                when (saved.kind) {
                    StudioLibrary.Kind.GIF -> {
                        if (mediaF != null) {
                            val bytes = mediaF.readBytes()
                            val gif = GifFrameExtractor.decode(bytes, maxCapturedFrames = 24, maxEdgePx = 420)
                            val vp = GifFrameExtractor.computeViewport(
                                gif.sourceWidth, gif.sourceHeight, pl.fitMode,
                                zoom = pl.resolvedZoom(), panX = pl.resolvedPanX(), panY = pl.resolvedPanY(),
                            )
                            val safeCap = N69CleanRoomBuilder.maxSafeGifFrames(
                                gifW = vp.width, gifH = vp.height,
                                timeW = pl.clockStyle.digitW, timeH = pl.clockStyle.digitH,
                                hideSteps = !pl.showSteps,
                            )
                            maxAllowedFrames = minOf(safeCap, gif.frames.size).coerceAtLeast(2)
                            val count = saved.gifTargetFrames.coerceIn(2, maxAllowedFrames)
                            loadedGifBytes = bytes
                            loadedGif = gif
                            loadedGifFrames = GifFrameExtractor.renderBandFrames(
                                gif, count, pl.fitMode,
                                zoom = pl.resolvedZoom(), panX = pl.resolvedPanX(), panY = pl.resolvedPanY(),
                                backdropArgb = backdrop,
                            )
                        }
                    }
                    StudioLibrary.Kind.PHOTO -> {
                        if (mediaF != null) {
                            val raw = BitmapFactory.decodeFile(mediaF.absolutePath)
                            if (raw != null) {
                                val framed = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
                                GifFrameExtractor.renderFramedBitmap(
                                    Canvas(framed), raw, 172, 320, pl.fitMode,
                                    zoom = pl.resolvedZoom(), panX = pl.resolvedPanX(), panY = pl.resolvedPanY(),
                                    backdropArgb = backdrop,
                                )
                                loadedRawPhoto = raw
                                loadedPhoto = framed
                            }
                        }
                    }
                    StudioLibrary.Kind.THEME -> Unit
                }

                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    selectedTheme = theme
                    selectedPalette = pal
                    photoLayout = pl
                    dateDmy = saved.dateDmy
                    digitStyleOverride = if (loadedTf == null) {
                        WatchfaceThemes.DigitStyle.entries.firstOrNull { it.name == saved.fontOverride }
                    } else {
                        null
                    }
                    customTypeface = loadedTf
                    customFontFile = if (loadedTf != null) fontFile else null
                    customFontName = if (loadedTf != null) saved.customFontDisplayName.ifBlank { fontFile?.name } else null
                    customInkArgbOverride = if (saved.inkOverride != 0) saved.inkOverride else null
                    digitEffectOverride = PhotoLayoutConfig.TextEffect.entries.firstOrNull { it.name == saved.effectOverride }

                    rawGifBytes = loadedGifBytes
                    decodedGif = loadedGif
                    customGifFrames = loadedGifFrames
                    gifTargetFrames = if (loadedGifFrames.size > 1) loadedGifFrames.size else saved.gifTargetFrames
                    gifPeriodMs = saved.gifPeriodMs.coerceIn(GifFrameExtractor.MIN_PERIOD_MS, GifFrameExtractor.MAX_PERIOD_MS)
                    rawPhotoSource = loadedRawPhoto
                    customPhoto = loadedPhoto
                    activeSavedId = saved.id
                    activeSavedName = saved.name

                    btnStudioClearPhoto.visibility = if (hasCustomMedia) View.VISIBLE else View.GONE
                    if (isGifActive) rebuildGifFrameChips(maxAllowedFrames)

                    programmaticTextUpdate = true
                    userEditedTitle = saved.title.isNotBlank() && saved.title != theme.defaultTitle
                    userEditedSubtitle = saved.subtitle.isNotBlank() && saved.subtitle != theme.defaultSubtitle
                    etStudioTitle.setText(saved.title.ifBlank { theme.defaultTitle })
                    etStudioSubtitle.setText(saved.subtitle.ifBlank { theme.defaultSubtitle })
                    swStudioLiveArm.isChecked = saved.liveArm
                    swStudioAnim.isChecked = saved.anim && theme.animMode != 0
                    swStudioGhosts.isChecked = saved.ghosts
                    swStudioDateMdy.isChecked = !dateDmy
                    swStudioStepsKcal.visibility = if (theme.layoutSpec.hasStepsArea && !hasCustomMedia) View.VISIBLE else View.GONE
                    swStudioStepsKcal.isChecked = saved.showStepsKcal && theme.layoutSpec.hasStepsArea
                    swStudioWeather.visibility = if (!hasCustomMedia) View.VISIBLE else View.GONE
                    swStudioWeather.isChecked = saved.showWeather
                    themeWeatherStyle = WatchfaceThemes.WeatherIconStyle.entries.firstOrNull { it.name == saved.weatherStyle }
                        ?: WatchfaceThemes.WeatherIconStyle.AUTO
                    themeWeatherColor = WatchfaceThemes.WeatherColorMode.entries.firstOrNull { it.name == saved.weatherColor }
                        ?: WatchfaceThemes.WeatherColorMode.COLORFUL
                    boxStudioWeatherStyle.visibility = if (!hasCustomMedia && saved.showWeather) View.VISIBLE else View.GONE
                    hydrateThemeWeatherChips()
                    swStudioGhosts.isEnabled = theme.supportsGhosts
                    swStudioLiveArm.visibility = if ((theme.isCasioChronoStyle || theme.layoutSpec.analogHands) && !hasCustomMedia) View.VISIBLE else View.GONE
                    swStudioAnim.visibility = if (theme.animMode != 0 && !hasCustomMedia) View.VISIBLE else View.GONE
                    programmaticTextUpdate = false

                    syncPhotoEditorVisibility()
                    rebuildPaletteChips(theme)
                    hydratePhotoEditorControls()
                    hydrateTypographyControls()
                    galleryAdapter.notifyDataSetChanged()
                    renderLivePreview()
                    tvStudioStatus.text = getString(R.string.studio_loaded_saved, saved.name)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvStudioStatus.text = getString(R.string.studio_open_saved_err, saved.name, e.message ?: "")
                    toast(getString(R.string.studio_open_saved_toast, e.message ?: ""))
                }
            }
        }
    }

    private fun pickCarouselSafeFaceId(): Long {
        val reserved = com.pimentel.band9uploader.features.WatchfaceRotation.DYNAMIC_SLOT_FACE_ID.toInt()
        val used = service?.installedWatchfaces.orEmpty().mapNotNull { it.id.toIntOrNull() }.toSet() + reserved
        val available = (80..99).filter { it !in used }
        return (if (available.isNotEmpty()) available.random() else (80..99).filter { it != reserved }.random()).toLong()
    }

    // ---- Visual 3-Column Theme Gallery Adapter with Async LRU Thumbnail Cache ----
    private inner class ThemeGalleryAdapter : RecyclerView.Adapter<ThemeGalleryAdapter.VH>() {

        private var items: List<GalleryEntry> = emptyList()

        fun submit(newItems: List<GalleryEntry>) {
            items = newItems
            notifyDataSetChanged()
        }

        inner class VH(view: View) : RecyclerView.ViewHolder(view) {
            val card: MaterialCardView = view.findViewById(R.id.cardThemeItem)
            val thumb: ImageView = view.findViewById(R.id.ivThemeThumb)
            val name: TextView = view.findViewById(R.id.tvThemeName)
            val badge: TextView = view.findViewById(R.id.tvThemeSubBadge)
            var boundKey: String = ""
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_studio_theme_card, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val entry = items[position]
            val theme: WatchfaceThemes.ThemeStyle
            val pal: WatchfaceThemes.ColorPalette
            val displayName: String
            val badgeText: String
            val badgeColor: Int
            val isSelected: Boolean
            val cacheKey: String

            when (entry) {
                is GalleryEntry.ThemeItem -> {
                    theme = entry.theme
                    pal = theme.palettes.first()
                    displayName = UiLocalizer.themeDisplayName(this@WatchfaceStudioActivity, theme)
                    isSelected = activeSavedId == null && !hasCustomMedia && selectedTheme == theme
                    cacheKey = "theme:${theme.name}"
                    when {
                        theme.animMode != 0 -> {
                            badgeText = getString(R.string.studio_badge_anim)
                            badgeColor = ContextCompat.getColor(this@WatchfaceStudioActivity, R.color.brand_brass)
                        }
                        theme.isDefaultEco1Hz -> {
                            badgeText = getString(R.string.studio_badge_eco)
                            badgeColor = ContextCompat.getColor(this@WatchfaceStudioActivity, R.color.brand_mint)
                        }
                        else -> {
                            badgeText = getString(R.string.studio_badge_live)
                            badgeColor = ContextCompat.getColor(this@WatchfaceStudioActivity, R.color.text_muted)
                        }
                    }
                    holder.card.setOnClickListener {
                        activeSavedId = null
                        activeSavedName = null
                        if (hasCustomMedia) {
                            clearCustomMedia()
                            swStudioStepsKcal.isEnabled = true
                        }
                        selectTheme(theme, resetPalette = true)
                    }
                    holder.card.setOnLongClickListener(null)
                }
                is GalleryEntry.SavedItem -> {
                    val saved = entry.saved
                    theme = entry.theme
                    pal = entry.palette
                    displayName = saved.name
                    badgeText = when (saved.kind) {
                        StudioLibrary.Kind.GIF -> getString(R.string.studio_badge_saved_gif, saved.gifTargetFrames)
                        StudioLibrary.Kind.PHOTO -> getString(R.string.studio_badge_saved_photo)
                        StudioLibrary.Kind.THEME -> getString(R.string.studio_badge_saved_theme)
                    }
                    badgeColor = ContextCompat.getColor(
                        this@WatchfaceStudioActivity,
                        if (saved.kind == StudioLibrary.Kind.GIF) R.color.brand_brass else R.color.brand_mint,
                    )
                    isSelected = activeSavedId == saved.id
                    cacheKey = "saved:${saved.id}:${saved.createdAtMs}"
                    holder.card.setOnClickListener {
                        loadSavedWatchface(saved)
                    }
                    holder.card.setOnLongClickListener {
                        ChronoDialogs.showSavedWatchfaceActions(
                            context = this@WatchfaceStudioActivity,
                            currentName = saved.name,
                            onRename = { newName ->
                                StudioLibrary.rename(applicationContext, saved.id, newName)
                                if (activeSavedId == saved.id) activeSavedName = newName
                                savedWatchfaces = StudioLibrary.list(applicationContext)
                                refreshGalleryItems()
                                toast(getString(R.string.studio_renamed_toast, newName))
                            },
                            onDelete = {
                                StudioLibrary.delete(applicationContext, saved.id)
                                if (activeSavedId == saved.id) {
                                    activeSavedId = null
                                    activeSavedName = null
                                }
                                thumbCache.remove(cacheKey)
                                savedWatchfaces = StudioLibrary.list(applicationContext)
                                updateGalleryHeaderCounts()
                                refreshGalleryItems()
                                toast(getString(R.string.studio_deleted_toast, saved.name))
                            },
                        )
                        true
                    }
                }
            }

            holder.boundKey = cacheKey
            holder.name.text = displayName
            holder.badge.text = badgeText
            holder.badge.setTextColor(badgeColor)

            // Active selection Chrono Atelier mint border
            val ctx = this@WatchfaceStudioActivity
            holder.card.strokeColor = ContextCompat.getColor(
                ctx,
                if (isSelected) R.color.brand_mint else R.color.stroke_subtle,
            )
            holder.card.strokeWidth = if (isSelected) (2f * resources.displayMetrics.density).toInt() else (1f * resources.displayMetrics.density).toInt()
            holder.card.setCardBackgroundColor(
                ContextCompat.getColor(ctx, if (isSelected) R.color.brand_mint_dim else R.color.bg_surface),
            )

            // Serve crisp thumbnail from LRU cache or load/render asynchronously on thumbExecutor
            val cached = thumbCache.get(cacheKey)
            if (cached != null) {
                holder.thumb.setImageDrawable(BitmapDrawable(resources, cached).apply { isFilterBitmap = false })
            } else {
                holder.thumb.setImageDrawable(null)
                thumbExecutor.execute {
                    val bmp = try {
                        when (entry) {
                            is GalleryEntry.ThemeItem -> {
                                val cfg = RetroLcdGenerator.Config(
                                    theme = theme,
                                    palette = pal,
                                    title = theme.defaultTitle,
                                    subtitle = theme.defaultSubtitle,
                                    showGhosts = theme.supportsGhosts,
                                    liveArmMode = theme.isCasioChronoStyle || theme.layoutSpec.analogHands,
                                    enableAnimation = theme.animMode != 0,
                                    showStepsKcal = !theme.defaultHideStepsKcal,
                                    showWeather = theme.defaultShowWeather,
                                )
                                val full = RetroLcdGenerator.generate(cfg).preview
                                Bitmap.createScaledBitmap(full, 86, 160, false)
                            }
                            is GalleryEntry.SavedItem -> {
                                val tf = StudioLibrary.thumbFile(applicationContext, entry.saved.id)
                                if (tf.isFile) {
                                    BitmapFactory.decodeFile(tf.absolutePath)
                                } else {
                                    val cfg = RetroLcdGenerator.Config(
                                        theme = theme,
                                        palette = pal,
                                        title = entry.saved.title.ifBlank { theme.defaultTitle },
                                        subtitle = entry.saved.subtitle.ifBlank { theme.defaultSubtitle },
                                        showGhosts = entry.saved.ghosts,
                                        liveArmMode = entry.saved.liveArm,
                                        enableAnimation = entry.saved.anim && theme.animMode != 0,
                                        showStepsKcal = entry.saved.showStepsKcal,
                                        showWeather = entry.saved.showWeather,
                                        weatherIconStyle = WatchfaceThemes.WeatherIconStyle.entries.firstOrNull { it.name == entry.saved.weatherStyle }
                                            ?: WatchfaceThemes.WeatherIconStyle.AUTO,
                                        weatherColorMode = WatchfaceThemes.WeatherColorMode.entries.firstOrNull { it.name == entry.saved.weatherColor }
                                            ?: WatchfaceThemes.WeatherColorMode.COLORFUL,
                                        dateDmy = entry.saved.dateDmy,
                                        digitStyleOverride = WatchfaceThemes.DigitStyle.entries.firstOrNull { it.name == entry.saved.fontOverride },
                                        customInkArgbOverride = if (entry.saved.inkOverride != 0) entry.saved.inkOverride else null,
                                        digitEffectOverride = PhotoLayoutConfig.TextEffect.entries.firstOrNull { it.name == entry.saved.effectOverride },
                                    )
                                    val full = RetroLcdGenerator.generate(cfg).preview
                                    Bitmap.createScaledBitmap(full, 86, 160, false)
                                }
                            }
                        }
                    } catch (_: Exception) {
                        null
                    } ?: return@execute
                    thumbCache.put(cacheKey, bmp)
                    runOnUiThread {
                        if (holder.boundKey == cacheKey && !isDestroyed) {
                            holder.thumb.setImageDrawable(BitmapDrawable(resources, bmp).apply { isFilterBitmap = false })
                        }
                    }
                }
            }
        }
    }

    private fun flushPendingMediaCrop() {
        previewHandler.removeCallbacks(mediaDragPreviewRunnable)
        previewHandler.removeCallbacks(mediaCommitRunnable)
        if (hasCustomMedia && lastPack == null) {
            refitCustomMedia()
        }
    }

    private fun buildAndUpload() {
        val svc = service ?: return
        if (!svc.bleClient.isAuthenticated) {
            toast(getString(R.string.common_connect_band_first))
            return
        }
        flushPendingMediaCrop()
        val cfg = currentConfig(singleFrameOnly = false)
        val cachedPack = lastPack?.takeIf { !isGifActive || (it.gifFrameCount == customGifFrames.size && it.gifPeriodMs == gifPeriodMs) }
        val faceId = pickCarouselSafeFaceId().toInt()
        val faceName = activeSavedName?.trim()?.take(20)?.takeIf { it.isNotBlank() } ?: when {
            isGifActive -> "GIF Studio"
            customPhoto != null -> getString(R.string.studio_photo_studio_name)
            else -> etStudioTitle.text?.toString()?.trim()?.take(20).orEmpty().ifBlank { cfg.theme.defaultTitle }
        }
        val gifCount = if (isGifActive) customGifFrames.size else 0

        btnStudioBuildAndSend.isEnabled = false
        tvStudioStatus.text = if (gifCount > 1) {
            getString(R.string.studio_compiling_gif, gifCount)
        } else {
            getString(R.string.studio_compiling_wf)
        }
        studioProgress.progress = 5

        worker.execute {
            try {
                val pack = cachedPack ?: RetroLcdGenerator.generate(cfg)
                val binBytes = N69CleanRoomBuilder.buildFromStudioPack(
                    context = applicationContext,
                    pack = pack,
                    faceId = faceId,
                    displayTitle = faceName,
                    dateDmy = pack.dateDmy,
                    stepsGoal = prefs.dailyStepsGoal,
                )
                runOnUiThread {
                    val kb = (binBytes.size + 512) / 1024
                    if (binBytes.size > N69CleanRoomBuilder.MAX_SAFE_BIN_BYTES) {
                        tvStudioStatus.text = getString(R.string.studio_size_exceeded_status, kb)
                        toast(getString(R.string.studio_size_exceeded_toast, kb))
                        updateActionButtons()
                        return@runOnUiThread
                    }
                    val tag = if (pack.gifFrameCount > 1) "${getString(R.string.studio_chip_frames, pack.gifFrameCount)} GIF" else "ARM Engine v4"
                    tvStudioStatus.text = getString(R.string.studio_compiled_sending, kb, faceId.toString(), tag)
                    svc.bleClient.startWatchfaceUpload(faceId.toString(), binBytes)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvStudioStatus.text = getString(R.string.studio_compile_err, e.message ?: "")
                    updateActionButtons()
                }
            }
        }
    }

    private fun buildAndExport() {
        flushPendingMediaCrop()
        val cfg = currentConfig(singleFrameOnly = false)
        val cachedPack = lastPack?.takeIf { !isGifActive || (it.gifFrameCount == customGifFrames.size && it.gifPeriodMs == gifPeriodMs) }
        val faceId = pickCarouselSafeFaceId().toInt()
        val gifCount = if (isGifActive) customGifFrames.size else 0
        val slug = when {
            gifCount > 1 -> "gif_${gifCount}f"
            customPhoto != null -> "photo"
            else -> (etStudioTitle.text?.toString()?.trim()?.lowercase() ?: cfg.theme.name.lowercase())
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .ifBlank { "watchface" }
        }
        val displayTitle = activeSavedName?.trim()?.take(20)?.takeIf { it.isNotBlank() } ?: when {
            gifCount > 1 -> "GIF Studio"
            customPhoto != null -> getString(R.string.studio_photo_studio_name)
            else -> etStudioTitle.text?.toString()?.trim()?.take(20).orEmpty().ifBlank { cfg.theme.defaultTitle }
        }

        tvStudioStatus.text = if (gifCount > 1) {
            getString(R.string.studio_exporting_gif, gifCount)
        } else {
            getString(R.string.studio_exporting_wf)
        }
        worker.execute {
            try {
                val pack = cachedPack ?: RetroLcdGenerator.generate(cfg)
                val binBytes = N69CleanRoomBuilder.buildFromStudioPack(
                    context = applicationContext,
                    pack = pack,
                    faceId = faceId,
                    displayTitle = displayTitle,
                    dateDmy = pack.dateDmy,
                    stepsGoal = prefs.dailyStepsGoal,
                )
                runOnUiThread {
                    pendingExportBytes = binBytes
                    exportBinLauncher.launch("band9_${slug}_${faceId}.bin")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvStudioStatus.text = getString(R.string.studio_compile_err, e.message ?: "")
                }
            }
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    // ---- Band9CompanionService.UiObserver ----
    override fun onServiceStateChanged() = updateActionButtons()
    override fun onLogAppended(line: String) {}
    override fun onDeviceFound(device: Band9BleClient.DiscoveredDevice) {}

    override fun onUploadProgress(percent: Int, detail: String) {
        studioProgress.progress = percent.coerceIn(0, 100)
        tvStudioStatus.text = getString(R.string.main_progress_detail, percent, detail)
    }

    override fun onUploadFinished(success: Boolean, message: String) {
        studioProgress.progress = if (success) 100 else 0
        tvStudioStatus.text = if (success) "✓ $message" else "✗ $message"
        toast(message)
        updateActionButtons()
    }
}
