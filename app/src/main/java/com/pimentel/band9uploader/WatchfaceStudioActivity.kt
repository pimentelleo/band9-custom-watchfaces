package com.pimentel.band9uploader

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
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
import com.pimentel.band9uploader.features.ConfigBackup
import com.pimentel.band9uploader.n69.GifFrameExtractor
import com.pimentel.band9uploader.n69.N69CleanRoomBuilder
import com.pimentel.band9uploader.n69.PhotoLayoutConfig
import com.pimentel.band9uploader.n69.RetroLcdGenerator
import com.pimentel.band9uploader.n69.WatchfaceThemes
import com.pimentel.band9uploader.protocol.Band9BleClient
import com.pimentel.band9uploader.service.Band9CompanionService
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

    private lateinit var cardStudioPhotoEditor: View
    private lateinit var cardStudioBehavior: View
    private lateinit var cardStudioText: View
    private lateinit var tvPhotoEditorHeading: TextView
    private lateinit var boxStudioGifControls: View
    private lateinit var tvGifEstimate: TextView
    private lateinit var tvGifSourceInfo: TextView
    private lateinit var chipGroupGifFrames: ChipGroup
    private lateinit var tvGifSpeedVal: TextView
    private lateinit var sliderGifSpeed: Slider
    private lateinit var chipGroupPhotoFit: ChipGroup
    private lateinit var chipGroupPhotoPresets: ChipGroup
    private lateinit var chipGroupPhotoClockStyle: ChipGroup
    private lateinit var chipGroupPhotoInk: ChipGroup
    private lateinit var chipGroupPhotoScrim: ChipGroup
    private lateinit var tvPhotoClockYVal: TextView
    private lateinit var sliderPhotoClockY: Slider
    private lateinit var tvPhotoClockXVal: TextView
    private lateinit var sliderPhotoClockX: Slider
    private lateinit var swPhotoDate: MaterialSwitch
    private lateinit var swPhotoWday: MaterialSwitch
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
    private lateinit var boxPhotoStepsSliders: View
    private lateinit var tvPhotoStepsYVal: TextView
    private lateinit var sliderPhotoStepsY: Slider
    private lateinit var boxPhotoStepsX: View
    private lateinit var tvPhotoStepsXVal: TextView
    private lateinit var sliderPhotoStepsX: Slider

    private lateinit var swStudioLiveArm: MaterialSwitch
    private lateinit var swStudioAnim: MaterialSwitch
    private lateinit var swStudioStepsKcal: MaterialSwitch
    private lateinit var swStudioGhosts: MaterialSwitch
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
    private var customPhoto: Bitmap? = null
    private var rawPhotoSource: Bitmap? = null
    private var decodedGif: GifFrameExtractor.DecodedGif? = null
    private var customGifFrames: List<Bitmap> = emptyList()
    private var gifTargetFrames: Int = GifFrameExtractor.DEFAULT_BAND_GIF_FRAMES
    private var gifPeriodMs: Int = 180
    private var photoLayout = PhotoLayoutConfig()
    private var lastPack: RetroLcdGenerator.GeneratedPack? = null
    private var pendingExportBytes: ByteArray? = null

    private val isGifActive: Boolean get() = customGifFrames.size > 1
    private val hasCustomMedia: Boolean get() = isGifActive || customPhoto != null

    private sealed class GalleryEntry {
        data class ThemeItem(val theme: WatchfaceThemes.ThemeStyle) : GalleryEntry()
        data class FavoriteItem(
            val fav: ConfigBackup.StudioFavorite,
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

    private val exportBinLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val bytes = pendingExportBytes
        pendingExportBytes = null
        if (uri != null && bytes != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                tvStudioStatus.text = "✓ Watchface exportada (${bytes.size} bytes)!"
                toast("Arquivo .bin salvo com sucesso ✓")
            } catch (e: Exception) {
                toast("Erro ao salvar: ${e.message}")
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
        bindViews()
        applyEdgeToEdgeInsets()
        setupGallery()
        setupCategoryChips()
        setupPhotoEditorControls()
        setupListeners()
        updateEngineBadge()
        tabStudioThemes.text = "Temas (${WatchfaceThemes.ThemeStyle.entries.size})"
        selectTab(0)
        selectTheme(selectedTheme, resetPalette = true)

        bindService(Intent(this, Band9CompanionService::class.java), serviceConn, Context.BIND_AUTO_CREATE)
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

        cardStudioPhotoEditor = findViewById(R.id.cardStudioPhotoEditor)
        cardStudioBehavior = findViewById(R.id.cardStudioBehavior)
        cardStudioText = findViewById(R.id.cardStudioText)
        tvPhotoEditorHeading = findViewById(R.id.tvPhotoEditorHeading)
        boxStudioGifControls = findViewById(R.id.boxStudioGifControls)
        tvGifEstimate = findViewById(R.id.tvGifEstimate)
        tvGifSourceInfo = findViewById(R.id.tvGifSourceInfo)
        chipGroupGifFrames = findViewById(R.id.chipGroupGifFrames)
        tvGifSpeedVal = findViewById(R.id.tvGifSpeedVal)
        sliderGifSpeed = findViewById(R.id.sliderGifSpeed)
        chipGroupPhotoFit = findViewById(R.id.chipGroupPhotoFit)
        chipGroupPhotoPresets = findViewById(R.id.chipGroupPhotoPresets)
        chipGroupPhotoClockStyle = findViewById(R.id.chipGroupPhotoClockStyle)
        chipGroupPhotoInk = findViewById(R.id.chipGroupPhotoInk)
        chipGroupPhotoScrim = findViewById(R.id.chipGroupPhotoScrim)
        tvPhotoClockYVal = findViewById(R.id.tvPhotoClockYVal)
        sliderPhotoClockY = findViewById(R.id.sliderPhotoClockY)
        tvPhotoClockXVal = findViewById(R.id.tvPhotoClockXVal)
        sliderPhotoClockX = findViewById(R.id.sliderPhotoClockX)
        swPhotoDate = findViewById(R.id.swPhotoDate)
        swPhotoWday = findViewById(R.id.swPhotoWday)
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
        boxPhotoStepsSliders = findViewById(R.id.boxPhotoStepsSliders)
        tvPhotoStepsYVal = findViewById(R.id.tvPhotoStepsYVal)
        sliderPhotoStepsY = findViewById(R.id.sliderPhotoStepsY)
        boxPhotoStepsX = findViewById(R.id.boxPhotoStepsX)
        tvPhotoStepsXVal = findViewById(R.id.tvPhotoStepsXVal)
        sliderPhotoStepsX = findViewById(R.id.sliderPhotoStepsX)

        swStudioLiveArm = findViewById(R.id.swStudioLiveArm)
        swStudioAnim = findViewById(R.id.swStudioAnim)
        swStudioStepsKcal = findViewById(R.id.swStudioStepsKcal)
        swStudioGhosts = findViewById(R.id.swStudioGhosts)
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
        val favCount = ConfigBackup.decodeFavorites(prefs.studioFavoritesRaw).size
        WatchfaceThemes.ThemeCategory.entries.forEach { cat ->
            val count = when (cat) {
                WatchfaceThemes.ThemeCategory.FAVORITES -> favCount
                else -> WatchfaceThemes.ThemeStyle.entries.count { it.matchesCategory(cat) }
            }
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = cat
                text = if (cat == WatchfaceThemes.ThemeCategory.ALL) "${cat.label} ($count)"
                else if (count > 0) "${cat.label} ($count)" else cat.label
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

    private fun updateFavoriteCategoryChipLabel() {
        val favCount = ConfigBackup.decodeFavorites(prefs.studioFavoritesRaw).size
        for (i in 0 until chipGroupCategories.childCount) {
            val chip = chipGroupCategories.getChildAt(i) as? Chip ?: continue
            if (chip.tag == WatchfaceThemes.ThemeCategory.FAVORITES) {
                chip.text = if (favCount > 0) "★ Favoritos ($favCount)" else "★ Favoritos"
            }
        }
    }

    private fun refreshGalleryItems() {
        val entries: List<GalleryEntry> = if (selectedCategory == WatchfaceThemes.ThemeCategory.FAVORITES) {
            ConfigBackup.decodeFavorites(prefs.studioFavoritesRaw).mapNotNull { fav ->
                val theme = WatchfaceThemes.ThemeStyle.entries.firstOrNull { it.name == fav.themeName } ?: return@mapNotNull null
                val pal = theme.palettes.firstOrNull { it.id == fav.paletteId } ?: theme.palettes.first()
                GalleryEntry.FavoriteItem(fav, theme, pal)
            }
        } else {
            WatchfaceThemes.ThemeStyle.entries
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
        swStudioLiveArm.visibility = if (theme.isCasioChronoStyle && !hasCustomMedia) View.VISIBLE else View.GONE
        swStudioAnim.visibility = if (theme.animMode != 0 && !hasCustomMedia) View.VISIBLE else View.GONE
        if (theme.animMode != 0) {
            swStudioAnim.text = theme.animLabel.ifBlank {
                if (theme.animMode == 1) "Animação nativa ARM (piscar olhos + sorriso)"
                else "Animação nativa ARM (pulo do pet + coração)"
            }
        }
        if (!userEditedTitle) etStudioTitle.setText(theme.defaultTitle)
        if (!userEditedSubtitle) etStudioSubtitle.setText(theme.defaultSubtitle)
        programmaticTextUpdate = false

        rebuildPaletteChips(theme)
        galleryAdapter.notifyDataSetChanged()
        renderLivePreview()
    }

    private fun stepVisibleTheme(delta: Int) {
        val visibleThemes = if (selectedCategory == WatchfaceThemes.ThemeCategory.FAVORITES) {
            WatchfaceThemes.ThemeStyle.entries
        } else {
            WatchfaceThemes.ThemeStyle.entries.filter { it.matchesCategory(selectedCategory) }
                .ifEmpty { WatchfaceThemes.ThemeStyle.entries }
        }
        val curIdx = visibleThemes.indexOf(selectedTheme).let { if (it < 0) 0 else it }
        val nextIdx = (curIdx + delta + visibleThemes.size) % visibleThemes.size
        selectTheme(visibleThemes[nextIdx], resetPalette = true)
        if (selectedCategory != WatchfaceThemes.ThemeCategory.FAVORITES) {
            rvStudioThemes.smoothScrollToPosition(nextIdx)
        }
    }

    private fun rebuildPaletteChips(theme: WatchfaceThemes.ThemeStyle) {
        tvStudioColorsHeading.text = "PALETAS DE ${theme.displayName.uppercase()} (${theme.palettes.size})"
        tabStudioColors.text = "Cores (${theme.palettes.size})"
        chipGroupPresets.removeAllViews()
        theme.palettes.forEach { pal ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = pal.displayName
                isCheckable = true
                isChecked = pal.id == selectedPalette.id
                setOnClickListener {
                    selectedPalette = pal
                    if (hasCustomMedia && photoLayout.inkStyle != PhotoLayoutConfig.InkStyle.THEME) {
                        photoLayout = photoLayout.copy(inkStyle = PhotoLayoutConfig.InkStyle.THEME)
                        hydratePhotoEditorControls()
                    }
                    renderLivePreview()
                }
            }
            chipGroupPresets.addView(chip)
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
        btnStudioClearPhoto.setOnClickListener {
            clearCustomMedia()
            selectTheme(selectedTheme, resetPalette = false)
        }

        swStudioLiveArm.setOnCheckedChangeListener { _, _ -> if (!programmaticTextUpdate) renderLivePreview() }
        swStudioAnim.setOnCheckedChangeListener { _, _ -> if (!programmaticTextUpdate) renderLivePreview() }
        swStudioStepsKcal.setOnCheckedChangeListener { _, _ -> if (!programmaticTextUpdate) renderLivePreview() }
        swStudioGhosts.setOnCheckedChangeListener { _, _ -> if (!programmaticTextUpdate) renderLivePreview() }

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
        decodedGif = null
        customGifFrames = emptyList()
        btnStudioClearPhoto.visibility = View.GONE
        syncPhotoEditorVisibility()
    }

    private fun currentGifViewport(): GifFrameExtractor.GifViewport {
        val gif = decodedGif ?: return GifFrameExtractor.GifViewport(0, 0, 172, 320)
        return GifFrameExtractor.computeViewport(gif.sourceWidth, gif.sourceHeight, photoLayout.fitMode)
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
            customGifFrames = GifFrameExtractor.renderBandFrames(gif, gifTargetFrames, photoLayout.fitMode)
        }
        rebuildGifFrameChips(maxAllowed)
        hydratePhotoEditorControls()
    }

    private fun refitCustomMedia() {
        val gif = decodedGif
        if (gif != null && gif.isAnimated) {
            val maxAllowed = currentMaxSafeGifFrames()
            gifTargetFrames = gifTargetFrames.coerceIn(2, maxAllowed)
            customGifFrames = GifFrameExtractor.renderBandFrames(gif, gifTargetFrames, photoLayout.fitMode)
            customPhoto = null
            rebuildGifFrameChips(maxAllowed)
        } else {
            val raw = rawPhotoSource ?: return
            val framed = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
            GifFrameExtractor.renderFramedBitmap(Canvas(framed), raw, 172, 320, photoLayout.fitMode)
            customPhoto = framed
            customGifFrames = emptyList()
        }
    }

    private fun loadPhotoFromUri(uri: Uri) {
        tvStudioStatus.text = "Carregando mídia da galeria..."
        worker.execute {
            try {
                val rawBytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Não foi possível abrir o arquivo selecionado.")

                if (GifFrameExtractor.isGif(rawBytes)) {
                    val gif = GifFrameExtractor.decode(rawBytes, maxCapturedFrames = 24, maxEdgePx = 344)
                    if (gif.isAnimated) {
                        val vp = GifFrameExtractor.computeViewport(gif.sourceWidth, gif.sourceHeight, photoLayout.fitMode)
                        val safeCap = N69CleanRoomBuilder.maxSafeGifFrames(
                            gifW = vp.width,
                            gifH = vp.height,
                            timeW = photoLayout.clockStyle.digitW,
                            timeH = photoLayout.clockStyle.digitH,
                            hideSteps = !photoLayout.showSteps,
                        )
                        val maxAllowed = minOf(safeCap, gif.frames.size).coerceAtLeast(2)
                        val defaultFrames = minOf(GifFrameExtractor.DEFAULT_BAND_GIF_FRAMES, maxAllowed).coerceAtLeast(2)
                        val defaultPeriod = gif.suggestedPeriodMs(defaultFrames)
                        val rendered = GifFrameExtractor.renderBandFrames(gif, defaultFrames, photoLayout.fitMode)
                        runOnUiThread {
                            if (isDestroyed) return@runOnUiThread
                            decodedGif = gif
                            rawPhotoSource = null
                            customPhoto = null
                            gifTargetFrames = rendered.size
                            gifPeriodMs = defaultPeriod
                            customGifFrames = rendered
                            btnStudioClearPhoto.visibility = View.VISIBLE
                            rebuildGifFrameChips(maxAllowed)
                            syncPhotoEditorVisibility()
                            hydratePhotoEditorControls()
                            selectTab(2)
                            renderLivePreview()
                            tvStudioStatus.text = "✓ GIF carregado (${gif.sourceFrameCount} quadros → ${rendered.size}q na Band 9)"
                        }
                        return@execute
                    }
                }

                // Static photo (PNG/JPEG/WebP/HEIC or single-frame GIF) with EXIF-aware ImageDecoder
                val source = ImageDecoder.createSource(contentResolver, uri)
                val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width.coerceAtLeast(1)
                    val h = info.size.height.coerceAtLeast(1)
                    val longest = maxOf(w, h)
                    if (longest > 640) {
                        val scale = 640f / longest
                        decoder.setTargetSize((w * scale).toInt().coerceAtLeast(172), (h * scale).toInt().coerceAtLeast(172))
                    }
                }
                val framed = Bitmap.createBitmap(172, 320, Bitmap.Config.ARGB_8888)
                GifFrameExtractor.renderFramedBitmap(Canvas(framed), decoded, 172, 320, photoLayout.fitMode)

                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    decodedGif = null
                    customGifFrames = emptyList()
                    rawPhotoSource = decoded
                    customPhoto = framed
                    btnStudioClearPhoto.visibility = View.VISIBLE
                    syncPhotoEditorVisibility()
                    hydratePhotoEditorControls()
                    selectTab(2)
                    renderLivePreview()
                    tvStudioStatus.text = "✓ Foto carregada. Use os sliders para ajustar as posições."
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvStudioStatus.text = "Erro ao carregar mídia: ${e.message}"
                    toast("Erro ao carregar mídia: ${e.message}")
                }
            }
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
                text = "$count q"
                isCheckable = true
                isChecked = count == gifTargetFrames
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    val gif = decodedGif ?: return@setOnClickListener
                    gifTargetFrames = count
                    customGifFrames = GifFrameExtractor.renderBandFrames(gif, count, photoLayout.fitMode)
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
        tvGifSpeedVal.text = String.format(Locale.forLanguageTag("pt-BR"), "%d ms (%.1f fps)", gifPeriodMs, fps)
        tvGifEstimate.text = String.format(Locale.forLanguageTag("pt-BR"), "%dq · %.1f fps · ~%d KB", frames, fps, estKb)
        val gif = decodedGif
        if (gif != null) {
            val hint = if (maxSafe < 12 && photoLayout.fitMode == PhotoLayoutConfig.FitMode.FILL) {
                "use Palco 12q ou Inteiro para até 12q"
            } else {
                "pausa automática com tela apagada"
            }
            tvGifSourceInfo.text = "Área ${vp.width}×${vp.height} · máx. seguro ${maxSafe}q (≤535 KB) · $hint"
        }
    }

    private fun syncPhotoEditorVisibility() {
        val isMedia = hasCustomMedia
        cardStudioPhotoEditor.visibility = if (isMedia) View.VISIBLE else View.GONE
        boxStudioGifControls.visibility = if (isGifActive) View.VISIBLE else View.GONE
        cardStudioBehavior.visibility = if (isMedia) View.GONE else View.VISIBLE
        cardStudioText.visibility = if (isMedia) View.GONE else View.VISIBLE
        tvPhotoEditorHeading.text = if (isGifActive) {
            "EDITOR DE GIF · POSIÇÕES (172×320)"
        } else {
            "EDITOR DE FOTO · POSIÇÕES (172×320)"
        }
        tabStudioAdjust.text = when {
            isGifActive -> "GIF & Pos."
            isMedia -> "Foto & Pos."
            else -> "Ajustes"
        }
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
        chipGroupPhotoFit.removeAllViews()
        PhotoLayoutConfig.FitMode.entries.forEach { fit ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = fit
                text = fit.label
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

        sliderGifSpeed.addOnChangeListener { _, v, fromUser ->
            gifPeriodMs = v.toInt().coerceIn(GifFrameExtractor.MIN_PERIOD_MS, GifFrameExtractor.MAX_PERIOD_MS)
            updateGifReadout()
            if (!hydratingPhotoControls && fromUser && isGifActive) {
                lastPack = lastPack?.copy(gifPeriodMs = gifPeriodMs)
                tvStudioPowerBadge.text = "🎞 ${customGifFrames.size}q · $gifPeriodMs ms"
                startAnimPreviewIfActive()
            }
        }

        chipGroupPhotoPresets.removeAllViews()
        PhotoLayoutConfig.Preset.entries.forEach { preset ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = preset.label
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
                text = st.label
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
                text = ink.label
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    photoLayout = photoLayout.copy(inkStyle = ink)
                    renderLivePreview()
                }
            }
            chipGroupPhotoInk.addView(chip)
        }

        chipGroupPhotoScrim.removeAllViews()
        PhotoLayoutConfig.ScrimStyle.entries.forEach { sc ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = sc
                text = sc.label
                isCheckable = true
                setOnClickListener {
                    if (hydratingPhotoControls) return@setOnClickListener
                    photoLayout = photoLayout.copy(scrimStyle = sc)
                    renderLivePreview()
                }
            }
            chipGroupPhotoScrim.addView(chip)
        }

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
        hydratePhotoEditorControls()
    }

    private fun hydratePhotoEditorControls() {
        hydratingPhotoControls = true
        try {
            val pl = photoLayout
            for (i in 0 until chipGroupPhotoFit.childCount) {
                val c = chipGroupPhotoFit.getChildAt(i) as? Chip ?: continue
                c.isChecked = c.tag == pl.fitMode
            }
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
            for (i in 0 until chipGroupPhotoScrim.childCount) {
                val c = chipGroupPhotoScrim.getChildAt(i) as? Chip ?: continue
                c.isChecked = c.tag == pl.scrimStyle
            }

            setSliderRangeAndValue(sliderPhotoClockY, 8, pl.maxClockY(), pl.resolvedClockY())
            tvPhotoClockYVal.text = "${sliderPhotoClockY.value.toInt()} px"
            setSliderRangeAndValue(sliderPhotoClockX, 6, pl.maxClockX(), pl.resolvedClockX())
            tvPhotoClockXVal.text = "${sliderPhotoClockX.value.toInt()} px"

            swPhotoDate.isChecked = pl.showDate
            swPhotoWday.isChecked = pl.showWday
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
        badgeStudioBase.text = "✓ Engine ARM v3"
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
            uploading -> "Enviando ${s?.uploadPercent ?: 0}%..."
            !bleReady -> "Conecte na Band 9 (Início)"
            else -> "Enviar para Band 9"
        }
        if (uploading) {
            val svc = s!!
            studioProgress.progress = svc.uploadPercent.coerceIn(0, 100)
            tvStudioStatus.text = "Enviando ${svc.uploadPercent}% · ${svc.uploadDetail}"
        }
    }

    private fun currentConfig(singleFrameOnly: Boolean = false): RetroLcdGenerator.Config {
        val gifList = if (isGifActive && !singleFrameOnly) customGifFrames else emptyList()
        val photoBmp = when {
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
            stepsGoal = prefs.dailyStepsGoal,
            customPhoto = photoBmp,
            customGifFrames = gifList,
            gifPeriodMs = gifPeriodMs,
            gifViewport = currentGifViewport(),
            photoLayout = photoLayout,
        )
    }

    private fun scheduleDebouncedPreview() {
        previewHandler.removeCallbacks(debouncedPreviewRunnable)
        previewHandler.postDelayed(debouncedPreviewRunnable, 120L)
    }

    private fun renderLivePreview(singleFrameOnly: Boolean = false) {
        previewHandler.removeCallbacks(animPreviewTick)
        val cfg = currentConfig(singleFrameOnly = singleFrameOnly)
        val pack = RetroLcdGenerator.generate(cfg)
        lastPack = if (singleFrameOnly) null else pack

        // Sync sticky stage metadata & live power badge
        tvStudioActiveTheme.text = when {
            isGifActive -> "GIF (${selectedTheme.displayName})"
            customPhoto != null -> "Foto (${selectedTheme.displayName})"
            else -> selectedTheme.displayName
        }
        tvStudioActivePalette.text = when {
            isGifActive -> "${customGifFrames.size} quadros · ${photoLayout.inkStyle.label} · ${photoLayout.scrimStyle.label}"
            customPhoto != null -> "255 cores · ${photoLayout.inkStyle.label} · ${photoLayout.scrimStyle.label}"
            else -> selectedPalette.displayName
        }
        tvStudioLayoutTag.text = if (isGifActive) "GIF · ${photoLayout.clockStyle.label}" else pack.layoutSpec.label

        val isFastTimer = pack.activeAnimMode != 0 ||
            pack.barMode == WatchfaceThemes.BarMode.SEC60 ||
            pack.wdayMode == WatchfaceThemes.WdayMode.CASIO_RULER ||
            pack.blinkColon
        when {
            isGifActive -> {
                tvStudioPowerBadge.text = "🎞 ${customGifFrames.size}q · $gifPeriodMs ms"
                tvStudioPowerBadge.setTextColor(ContextCompat.getColor(this, R.color.brand_brass))
            }
            isFastTimer -> {
                tvStudioPowerBadge.text = "● 500 ms Live"
                tvStudioPowerBadge.setTextColor(ContextCompat.getColor(this, R.color.brand_brass))
            }
            else -> {
                tvStudioPowerBadge.text = "⚡ 1 Hz Eco"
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
        val title = etStudioTitle.text?.toString()?.trim().orEmpty().ifBlank { selectedTheme.defaultTitle }
        val subtitle = etStudioSubtitle.text?.toString()?.trim().orEmpty().ifBlank { selectedTheme.defaultSubtitle }
        val fav = ConfigBackup.StudioFavorite(
            id = "${selectedTheme.name}:${selectedPalette.id}:${title.take(12)}",
            themeName = selectedTheme.name,
            paletteId = selectedPalette.id,
            title = title,
            subtitle = subtitle,
            liveArm = swStudioLiveArm.isChecked,
            anim = swStudioAnim.isChecked,
            ghosts = swStudioGhosts.isChecked,
        )
        val current = ConfigBackup.decodeFavorites(prefs.studioFavoritesRaw).toMutableList()
        current.removeAll { it.id == fav.id }
        current.add(0, fav)
        prefs.studioFavoritesRaw = ConfigBackup.encodeFavorites(current.take(16))
        updateFavoriteCategoryChipLabel()
        if (selectedCategory == WatchfaceThemes.ThemeCategory.FAVORITES) refreshGalleryItems()
        toast("Favorito '${selectedTheme.displayName} · ${selectedPalette.displayName}' salvo ★")
    }

    private fun applyFavorite(
        fav: ConfigBackup.StudioFavorite,
        theme: WatchfaceThemes.ThemeStyle,
        pal: WatchfaceThemes.ColorPalette,
    ) {
        selectedTheme = theme
        selectedPalette = pal
        programmaticTextUpdate = true
        userEditedTitle = fav.title != theme.defaultTitle
        userEditedSubtitle = fav.subtitle != theme.defaultSubtitle
        etStudioTitle.setText(fav.title.ifBlank { theme.defaultTitle })
        etStudioSubtitle.setText(fav.subtitle.ifBlank { theme.defaultSubtitle })
        swStudioLiveArm.isChecked = fav.liveArm
        swStudioAnim.isChecked = fav.anim && theme.animMode != 0
        swStudioGhosts.isChecked = fav.ghosts
        swStudioStepsKcal.visibility = if (theme.layoutSpec.hasStepsArea && !hasCustomMedia) View.VISIBLE else View.GONE
        swStudioStepsKcal.isChecked = theme.layoutSpec.hasStepsArea && !theme.defaultHideStepsKcal
        swStudioGhosts.isEnabled = theme.supportsGhosts
        swStudioLiveArm.visibility = if (theme.isCasioChronoStyle && !hasCustomMedia) View.VISIBLE else View.GONE
        swStudioAnim.visibility = if (theme.animMode != 0 && !hasCustomMedia) View.VISIBLE else View.GONE
        programmaticTextUpdate = false

        rebuildPaletteChips(theme)
        galleryAdapter.notifyDataSetChanged()
        renderLivePreview()
    }

    private fun pickCarouselSafeFaceId(): Long {
        val used = service?.installedWatchfaces.orEmpty().mapNotNull { it.id.toIntOrNull() }.toSet()
        val available = (80..99).filter { it !in used }
        return (if (available.isNotEmpty()) available.random() else (80..99).random()).toLong()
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
                    displayName = theme.displayName
                    isSelected = !hasCustomMedia && selectedTheme == theme
                    cacheKey = "theme:${theme.name}"
                    when {
                        theme.animMode != 0 -> {
                            badgeText = "✦ ANIM"
                            badgeColor = ContextCompat.getColor(this@WatchfaceStudioActivity, R.color.brand_brass)
                        }
                        theme.isDefaultEco1Hz -> {
                            badgeText = "⚡ 1HZ ECO"
                            badgeColor = ContextCompat.getColor(this@WatchfaceStudioActivity, R.color.brand_mint)
                        }
                        else -> {
                            badgeText = "60S LIVE"
                            badgeColor = ContextCompat.getColor(this@WatchfaceStudioActivity, R.color.text_muted)
                        }
                    }
                    holder.card.setOnClickListener {
                        if (hasCustomMedia) {
                            clearCustomMedia()
                            swStudioStepsKcal.isEnabled = true
                        }
                        selectTheme(theme, resetPalette = true)
                    }
                    holder.card.setOnLongClickListener(null)
                }
                is GalleryEntry.FavoriteItem -> {
                    theme = entry.theme
                    pal = entry.palette
                    displayName = entry.fav.title.ifBlank { theme.displayName }
                    badgeText = "★ ${pal.displayName}"
                    badgeColor = ContextCompat.getColor(this@WatchfaceStudioActivity, R.color.brand_brass)
                    isSelected = !hasCustomMedia && selectedTheme == theme && selectedPalette.id == pal.id
                    cacheKey = "fav:${entry.fav.id}"
                    holder.card.setOnClickListener {
                        if (hasCustomMedia) {
                            clearCustomMedia()
                            swStudioStepsKcal.isEnabled = true
                        }
                        applyFavorite(entry.fav, theme, pal)
                    }
                    holder.card.setOnLongClickListener {
                        val remaining = ConfigBackup.decodeFavorites(prefs.studioFavoritesRaw)
                            .filterNot { it.id == entry.fav.id }
                        prefs.studioFavoritesRaw = ConfigBackup.encodeFavorites(remaining)
                        updateFavoriteCategoryChipLabel()
                        refreshGalleryItems()
                        toast("Favorito removido.")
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

            // Serve crisp thumbnail from LRU cache or render asynchronously on thumbExecutor
            val cached = thumbCache.get(cacheKey)
            if (cached != null) {
                holder.thumb.setImageDrawable(BitmapDrawable(resources, cached).apply { isFilterBitmap = false })
            } else {
                holder.thumb.setImageDrawable(null)
                val cfg = when (entry) {
                    is GalleryEntry.ThemeItem -> RetroLcdGenerator.Config(
                        theme = theme,
                        palette = pal,
                        title = theme.defaultTitle,
                        subtitle = theme.defaultSubtitle,
                        showGhosts = theme.supportsGhosts,
                        liveArmMode = theme.isCasioChronoStyle,
                        enableAnimation = theme.animMode != 0,
                        showStepsKcal = !theme.defaultHideStepsKcal,
                    )
                    is GalleryEntry.FavoriteItem -> RetroLcdGenerator.Config(
                        theme = theme,
                        palette = pal,
                        title = entry.fav.title.ifBlank { theme.defaultTitle },
                        subtitle = entry.fav.subtitle.ifBlank { theme.defaultSubtitle },
                        showGhosts = entry.fav.ghosts,
                        liveArmMode = entry.fav.liveArm,
                        enableAnimation = entry.fav.anim && theme.animMode != 0,
                        showStepsKcal = !theme.defaultHideStepsKcal,
                    )
                }
                thumbExecutor.execute {
                    val bmp = try {
                        val full = RetroLcdGenerator.generate(cfg).preview
                        Bitmap.createScaledBitmap(full, 86, 160, false)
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

    private fun buildAndUpload() {
        val svc = service ?: return
        if (!svc.bleClient.isAuthenticated) {
            toast("Conecte na Band 9 Active primeiro.")
            return
        }
        val cfg = currentConfig(singleFrameOnly = false)
        val cachedPack = lastPack?.takeIf { !isGifActive || (it.gifFrameCount == customGifFrames.size && it.gifPeriodMs == gifPeriodMs) }
        val faceId = pickCarouselSafeFaceId().toInt()
        val faceName = when {
            isGifActive -> "GIF Studio"
            customPhoto != null -> "Foto Studio"
            else -> etStudioTitle.text?.toString()?.trim()?.take(20).orEmpty().ifBlank { cfg.theme.defaultTitle }
        }
        val gifCount = if (isGifActive) customGifFrames.size else 0

        btnStudioBuildAndSend.isEnabled = false
        tvStudioStatus.text = if (gifCount > 1) {
            "Compilando GIF ($gifCount quadros) com Engine ARM v3..."
        } else {
            "Compilando watchface com Engine ARMv8-M v3..."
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
                    dateDmy = true,
                    stepsGoal = prefs.dailyStepsGoal,
                )
                runOnUiThread {
                    val kb = (binBytes.size + 512) / 1024
                    if (binBytes.size > N69CleanRoomBuilder.MAX_SAFE_BIN_BYTES) {
                        tvStudioStatus.text = "⚠ Arquivo com ${kb} KB excede o limite seguro da Band 9 (~535 KB). Reduza quadros ou use Palco 12q / Inteiro."
                        toast("Arquivo (${kb} KB) acima do limite seguro de ~535 KB da Band 9 Active.")
                        updateActionButtons()
                        return@runOnUiThread
                    }
                    val tag = if (pack.gifFrameCount > 1) "${pack.gifFrameCount}q GIF" else "Engine ARM v3"
                    tvStudioStatus.text = "Compilado (${kb} KB, ID=$faceId, $tag). Enviando via BLE..."
                    svc.bleClient.startWatchfaceUpload(faceId.toString(), binBytes)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvStudioStatus.text = "Erro ao compilar: ${e.message}"
                    updateActionButtons()
                }
            }
        }
    }

    private fun buildAndExport() {
        val cfg = currentConfig(singleFrameOnly = false)
        val cachedPack = lastPack?.takeIf { !isGifActive || (it.gifFrameCount == customGifFrames.size && it.gifPeriodMs == gifPeriodMs) }
        val faceId = pickCarouselSafeFaceId().toInt()
        val gifCount = if (isGifActive) customGifFrames.size else 0
        val slug = when {
            gifCount > 1 -> "gif_${gifCount}q"
            customPhoto != null -> "foto"
            else -> (etStudioTitle.text?.toString()?.trim()?.lowercase() ?: cfg.theme.name.lowercase())
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .ifBlank { "watchface" }
        }
        val displayTitle = when {
            gifCount > 1 -> "GIF Studio"
            customPhoto != null -> "Foto Studio"
            else -> etStudioTitle.text?.toString()?.trim()?.take(20).orEmpty().ifBlank { cfg.theme.defaultTitle }
        }

        tvStudioStatus.text = if (gifCount > 1) {
            "Compilando GIF ($gifCount quadros) .bin..."
        } else {
            "Compilando .bin com Engine ARMv8-M v3..."
        }
        worker.execute {
            try {
                val pack = cachedPack ?: RetroLcdGenerator.generate(cfg)
                val binBytes = N69CleanRoomBuilder.buildFromStudioPack(
                    context = applicationContext,
                    pack = pack,
                    faceId = faceId,
                    displayTitle = displayTitle,
                    dateDmy = true,
                    stepsGoal = prefs.dailyStepsGoal,
                )
                runOnUiThread {
                    pendingExportBytes = binBytes
                    exportBinLauncher.launch("band9_${slug}_${faceId}.bin")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvStudioStatus.text = "Erro ao compilar: ${e.message}"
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
        tvStudioStatus.text = "Enviando $percent% · $detail"
    }

    override fun onUploadFinished(success: Boolean, message: String) {
        studioProgress.progress = if (success) 100 else 0
        tvStudioStatus.text = if (success) "✓ $message" else "✗ $message"
        toast(message)
        updateActionButtons()
    }
}
