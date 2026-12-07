package com.pimentel.band9uploader

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import com.google.android.material.textfield.TextInputEditText
import com.pimentel.band9uploader.features.AppPrefs
import com.pimentel.band9uploader.features.ConfigBackup
import com.pimentel.band9uploader.n69.N69CleanRoomBuilder
import com.pimentel.band9uploader.n69.RetroLcdGenerator
import com.pimentel.band9uploader.n69.WatchfaceThemes
import com.pimentel.band9uploader.protocol.Band9BleClient
import com.pimentel.band9uploader.service.Band9CompanionService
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
    private val debouncedPreviewRunnable = Runnable { renderLivePreview() }
    private var animPreviewToggle = false
    private var animDrawable0: BitmapDrawable? = null
    private var animDrawable1: BitmapDrawable? = null
    private val animPreviewTick = object : Runnable {
        override fun run() {
            val d0 = animDrawable0 ?: return
            val d1 = animDrawable1 ?: return
            animPreviewToggle = !animPreviewToggle
            ivStudioPreview.setImageDrawable(if (animPreviewToggle) d1 else d0)
            val delayMs = if (selectedTheme.animMode == 1) {
                if (animPreviewToggle) 650L else 2_200L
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
    private var customPhoto: Bitmap? = null
    private var lastPack: RetroLcdGenerator.GeneratedPack? = null
    private var pendingExportBytes: ByteArray? = null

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
        setupListeners()
        updateEngineBadge()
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
        val hasSteps = theme.layoutSpec.hasStepsArea && customPhoto == null
        swStudioStepsKcal.visibility = if (hasSteps) View.VISIBLE else View.GONE
        swStudioStepsKcal.isChecked = hasSteps && !theme.defaultHideStepsKcal
        swStudioLiveArm.visibility = if (theme.isCasioChronoStyle && customPhoto == null) View.VISIBLE else View.GONE
        swStudioAnim.visibility = if (theme.animMode != 0 && customPhoto == null) View.VISIBLE else View.GONE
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
            customPhoto = null
            btnStudioClearPhoto.visibility = View.GONE
            swStudioStepsKcal.isEnabled = true
            swStudioLiveArm.visibility = if (selectedTheme.isCasioChronoStyle) View.VISIBLE else View.GONE
            swStudioAnim.visibility = if (selectedTheme.animMode != 0) View.VISIBLE else View.GONE
            renderLivePreview()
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

    private fun loadPhotoFromUri(uri: Uri) {
        try {
            val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: error("Imagem inválida.")
            customPhoto = bmp
            btnStudioClearPhoto.visibility = View.VISIBLE
            swStudioStepsKcal.isEnabled = false
            swStudioLiveArm.visibility = View.GONE
            swStudioAnim.visibility = View.GONE
            renderLivePreview()
        } catch (e: Exception) {
            toast("Erro ao carregar foto: ${e.message}")
        }
    }

    private fun updateEngineBadge() {
        badgeStudioBase.text = "✓ Engine ARM v2"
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

    private fun currentConfig(): RetroLcdGenerator.Config = RetroLcdGenerator.Config(
        theme = selectedTheme,
        palette = selectedPalette,
        title = etStudioTitle.text?.toString().orEmpty(),
        subtitle = etStudioSubtitle.text?.toString().orEmpty(),
        showGhosts = swStudioGhosts.isChecked,
        liveArmMode = swStudioLiveArm.isChecked && customPhoto == null,
        enableAnimation = swStudioAnim.isChecked && customPhoto == null,
        showStepsKcal = swStudioStepsKcal.isChecked && customPhoto == null,
        stepsGoal = prefs.dailyStepsGoal,
        customPhoto = customPhoto,
    )

    private fun scheduleDebouncedPreview() {
        previewHandler.removeCallbacks(debouncedPreviewRunnable)
        previewHandler.postDelayed(debouncedPreviewRunnable, 120L)
    }

    private fun renderLivePreview() {
        previewHandler.removeCallbacks(animPreviewTick)
        val cfg = currentConfig()
        val pack = RetroLcdGenerator.generate(cfg)
        lastPack = pack

        // Sync sticky stage metadata & live power badge
        tvStudioActiveTheme.text = if (customPhoto != null) "Foto da Galeria" else selectedTheme.displayName
        tvStudioActivePalette.text = if (customPhoto != null) "255 cores · Doc translúcido" else selectedPalette.displayName
        tvStudioLayoutTag.text = pack.layoutSpec.label

        val isFastTimer = pack.activeAnimMode != 0 ||
            pack.barMode == WatchfaceThemes.BarMode.SEC60 ||
            pack.wdayMode == WatchfaceThemes.WdayMode.CASIO_RULER ||
            pack.blinkColon
        if (isFastTimer) {
            tvStudioPowerBadge.text = "● 500 ms Live"
            tvStudioPowerBadge.setTextColor(ContextCompat.getColor(this, R.color.brand_brass))
        } else {
            tvStudioPowerBadge.text = "⚡ 1 Hz Eco"
            tvStudioPowerBadge.setTextColor(ContextCompat.getColor(this, R.color.brand_mint))
        }

        val d0 = BitmapDrawable(resources, pack.preview).apply { isFilterBitmap = false }
        val d1 = pack.previewAlt?.let { alt ->
            BitmapDrawable(resources, alt).apply { isFilterBitmap = false }
        }
        animDrawable0 = d0
        animDrawable1 = d1
        animPreviewToggle = false
        ivStudioPreview.setImageDrawable(d0)
        startAnimPreviewIfActive()
    }

    private fun startAnimPreviewIfActive() {
        previewHandler.removeCallbacks(animPreviewTick)
        if (animDrawable0 != null && animDrawable1 != null) {
            previewHandler.postDelayed(animPreviewTick, 900L)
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
        swStudioStepsKcal.visibility = if (theme.layoutSpec.hasStepsArea && customPhoto == null) View.VISIBLE else View.GONE
        swStudioStepsKcal.isChecked = theme.layoutSpec.hasStepsArea && !theme.defaultHideStepsKcal
        swStudioGhosts.isEnabled = theme.supportsGhosts
        swStudioLiveArm.visibility = if (theme.isCasioChronoStyle && customPhoto == null) View.VISIBLE else View.GONE
        swStudioAnim.visibility = if (theme.animMode != 0 && customPhoto == null) View.VISIBLE else View.GONE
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
                    isSelected = customPhoto == null && selectedTheme == theme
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
                        if (customPhoto != null) {
                            customPhoto = null
                            btnStudioClearPhoto.visibility = View.GONE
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
                    isSelected = customPhoto == null && selectedTheme == theme && selectedPalette.id == pal.id
                    cacheKey = "fav:${entry.fav.id}"
                    holder.card.setOnClickListener {
                        if (customPhoto != null) {
                            customPhoto = null
                            btnStudioClearPhoto.visibility = View.GONE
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
        val cfg = currentConfig()
        val pack = lastPack ?: RetroLcdGenerator.generate(cfg)
        val faceId = pickCarouselSafeFaceId().toInt()
        val faceName = etStudioTitle.text?.toString()?.trim()?.take(20).orEmpty().ifBlank { cfg.theme.defaultTitle }

        btnStudioBuildAndSend.isEnabled = false
        tvStudioStatus.text = "Compilando watchface com Engine ARMv8-M própria..."
        studioProgress.progress = 5

        worker.execute {
            try {
                val binBytes = N69CleanRoomBuilder.buildFromStudioPack(
                    context = applicationContext,
                    pack = pack,
                    faceId = faceId,
                    displayTitle = faceName,
                    dateDmy = true,
                    stepsGoal = prefs.dailyStepsGoal,
                )
                runOnUiThread {
                    tvStudioStatus.text = "Compilado (${binBytes.size} B, ID=$faceId, Engine ARM v2). Enviando via BLE..."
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
        val cfg = currentConfig()
        val pack = lastPack ?: RetroLcdGenerator.generate(cfg)
        val faceId = pickCarouselSafeFaceId().toInt()
        val slug = (etStudioTitle.text?.toString()?.trim()?.lowercase() ?: cfg.theme.name.lowercase())
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "watchface" }
        val displayTitle = etStudioTitle.text?.toString()?.trim()?.take(20).orEmpty().ifBlank { cfg.theme.defaultTitle }

        tvStudioStatus.text = "Compilando .bin com Engine ARMv8-M própria..."
        worker.execute {
            try {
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
