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
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.pimentel.band9uploader.features.AppPrefs
import com.pimentel.band9uploader.features.ConfigBackup
import com.pimentel.band9uploader.n69.N69ElfFace
import com.pimentel.band9uploader.n69.RetroLcdGenerator
import com.pimentel.band9uploader.n69.WatchfaceThemes
import com.pimentel.band9uploader.protocol.Band9BleClient
import com.pimentel.band9uploader.service.Band9CompanionService
import java.io.File
import java.util.concurrent.Executors

/**
 * On-device Watchface Studio for Xiaomi Smart Band 9 Active (dial15_nine layout).
 * Renders live previews, compiles valid N69 .bin files in pure Kotlin, and pushes directly via BLE.
 */
class WatchfaceStudioActivity : AppCompatActivity(), Band9CompanionService.UiObserver {

    companion object {
        const val BASE_FILENAME = "dial15_base.bin"
        fun baseFile(context: Context): File = File(context.filesDir, BASE_FILENAME)
    }

    private val worker = Executors.newSingleThreadExecutor()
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
            // Pocket Bot blinks briefly (700ms blink every ~2.6s); other animated themes pulse smoothly every 1s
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
    private lateinit var ivStudioPreview: ImageView
    private lateinit var cardStudioBase: MaterialCardView
    private lateinit var tvStudioBaseHint: TextView
    private lateinit var btnImportBase: MaterialButton
    private lateinit var tvStudioLayoutTag: TextView
    private lateinit var chipGroupThemes: ChipGroup
    private lateinit var chipGroupPresets: ChipGroup
    private lateinit var swStudioLiveArm: MaterialSwitch
    private lateinit var swStudioAnim: MaterialSwitch
    private lateinit var swStudioGhosts: MaterialSwitch
    private lateinit var btnStudioPhoto: MaterialButton
    private lateinit var btnStudioSaveFav: MaterialButton
    private lateinit var btnStudioClearPhoto: MaterialButton
    private lateinit var tvStudioFavHeader: TextView
    private lateinit var hsvStudioFavorites: View
    private lateinit var chipGroupFavorites: ChipGroup
    private lateinit var etStudioTitle: TextInputEditText
    private lateinit var etStudioSubtitle: TextInputEditText
    private lateinit var btnStudioBuildAndSend: MaterialButton
    private lateinit var btnStudioExport: MaterialButton
    private lateinit var studioProgress: LinearProgressIndicator
    private lateinit var tvStudioStatus: TextView

    private var selectedTheme = WatchfaceThemes.ThemeStyle.RETRO_LCD
    private var selectedPalette = WatchfaceThemes.ThemeStyle.RETRO_LCD.palettes.first()
    private var userEditedTitle = false
    private var userEditedSubtitle = false
    private var programmaticTextUpdate = false
    private var customPhoto: Bitmap? = null
    private var lastPack: RetroLcdGenerator.GeneratedPack? = null
    private var cachedBaseFace: N69ElfFace? = null
    private var pendingExportBytes: ByteArray? = null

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

    private val pickBaseLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importBaseFromUri(uri)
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
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_watchface_studio)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        prefs = AppPrefs(this)
        bindViews()
        applyEdgeToEdgeInsets()
        setupPresetChips()
        rebuildFavoriteChips()
        setupListeners()
        loadCachedBaseIfPresent()
        renderLivePreview()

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
        if (serviceBound) {
            service?.removeUiObserver(this)
            unbindService(serviceConn)
            serviceBound = false
        }
    }

    private fun applyEdgeToEdgeInsets() {
        val header = findViewById<View>(R.id.studioHeader)
        val scroll = findViewById<View>(R.id.studioScroll)
        val hTop = header.paddingTop
        val sBot = scroll.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            header.setPadding(header.paddingLeft, hTop + bars.top, header.paddingRight, header.paddingBottom)
            scroll.setPadding(scroll.paddingLeft, scroll.paddingTop, scroll.paddingRight, sBot + bars.bottom)
            insets
        }
    }

    private fun bindViews() {
        badgeStudioBase = findViewById(R.id.badgeStudioBase)
        ivStudioPreview = findViewById(R.id.ivStudioPreview)
        cardStudioBase = findViewById(R.id.cardStudioBase)
        tvStudioBaseHint = findViewById(R.id.tvStudioBaseHint)
        btnImportBase = findViewById(R.id.btnImportBase)
        tvStudioLayoutTag = findViewById(R.id.tvStudioLayoutTag)
        chipGroupThemes = findViewById(R.id.chipGroupThemes)
        chipGroupPresets = findViewById(R.id.chipGroupPresets)
        swStudioLiveArm = findViewById(R.id.swStudioLiveArm)
        swStudioAnim = findViewById(R.id.swStudioAnim)
        swStudioGhosts = findViewById(R.id.swStudioGhosts)
        btnStudioPhoto = findViewById(R.id.btnStudioPhoto)
        btnStudioSaveFav = findViewById(R.id.btnStudioSaveFav)
        btnStudioClearPhoto = findViewById(R.id.btnStudioClearPhoto)
        tvStudioFavHeader = findViewById(R.id.tvStudioFavHeader)
        hsvStudioFavorites = findViewById(R.id.hsvStudioFavorites)
        chipGroupFavorites = findViewById(R.id.chipGroupFavorites)
        etStudioTitle = findViewById(R.id.etStudioTitle)
        etStudioSubtitle = findViewById(R.id.etStudioSubtitle)
        btnStudioBuildAndSend = findViewById(R.id.btnStudioBuildAndSend)
        btnStudioExport = findViewById(R.id.btnStudioExport)
        studioProgress = findViewById(R.id.studioProgress)
        tvStudioStatus = findViewById(R.id.tvStudioStatus)
        findViewById<View>(R.id.btnStudioBack).setOnClickListener { finish() }
    }

    private fun setupPresetChips() {
        chipGroupThemes.removeAllViews()
        WatchfaceThemes.ThemeStyle.entries.forEachIndexed { idx, theme ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = theme.displayName
                isCheckable = true
                isChecked = idx == 0
                setOnClickListener {
                    selectTheme(theme)
                }
            }
            chipGroupThemes.addView(chip)
        }
        rebuildPaletteChips(selectedTheme)
    }

    private fun selectTheme(theme: WatchfaceThemes.ThemeStyle) {
        selectedTheme = theme
        selectedPalette = theme.palettes.first()
        tvStudioLayoutTag.text = "Layout: ${theme.layoutMode.label}"
        swStudioGhosts.isEnabled = theme.supportsGhosts
        swStudioAnim.visibility = if (theme.animMode != 0) View.VISIBLE else View.GONE
        if (theme.animMode != 0) {
            swStudioAnim.text = theme.animLabel.ifBlank {
                if (theme.animMode == 1) "Animação nativa ARM (piscar olhos + sorriso)"
                else "Animação nativa ARM (pulo do pet + coração)"
            }
        }
        programmaticTextUpdate = true
        if (!userEditedTitle) etStudioTitle.setText(theme.defaultTitle)
        if (!userEditedSubtitle) etStudioSubtitle.setText(theme.defaultSubtitle)
        programmaticTextUpdate = false
        rebuildPaletteChips(theme)
        renderLivePreview()
    }

    private fun rebuildPaletteChips(theme: WatchfaceThemes.ThemeStyle) {
        chipGroupPresets.removeAllViews()
        theme.palettes.forEachIndexed { idx, pal ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = pal.displayName
                isCheckable = true
                isChecked = idx == 0
                setOnClickListener {
                    selectedPalette = pal
                    renderLivePreview()
                }
            }
            chipGroupPresets.addView(chip)
        }
    }

    private fun setupListeners() {
        btnImportBase.setOnClickListener { pickBaseLauncher.launch(arrayOf("*/*")) }
        swStudioLiveArm.setOnCheckedChangeListener { _, _ -> renderLivePreview() }
        swStudioAnim.setOnCheckedChangeListener { _, _ -> renderLivePreview() }
        swStudioGhosts.setOnCheckedChangeListener { _, _ -> renderLivePreview() }
        btnStudioPhoto.setOnClickListener { pickPhotoLauncher.launch("image/*") }
        btnStudioSaveFav.setOnClickListener { saveCurrentAsFavorite() }
        btnStudioClearPhoto.setOnClickListener {
            customPhoto = null
            btnStudioClearPhoto.visibility = View.GONE
            renderLivePreview()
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

    private fun loadCachedBaseIfPresent() {
        val f = baseFile(this)
        if (f.exists()) {
            try {
                val parsed = N69ElfFace.parse(f.readBytes())
                if (parsed.hasDial15Layout()) {
                    cachedBaseFace = parsed
                }
            } catch (_: Exception) {
            }
        }
        updateBaseBadge()
    }

    private fun importBaseFromUri(uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Não foi possível ler o arquivo.")
            val parsed = N69ElfFace.parse(bytes)
            require(parsed.hasDial15Layout()) {
                "Este arquivo não é da base dial15_nine (precisa conter dl15_bg / dl15_time / dl15_steps)."
            }
            baseFile(this).writeBytes(bytes)
            cachedBaseFace = parsed
            updateBaseBadge()
            toast("Base dial15_nine importada e salva no app ✓")
        } catch (e: Exception) {
            toast("Erro na base: ${e.message}")
        }
    }

    private fun loadPhotoFromUri(uri: Uri) {
        try {
            val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: error("Imagem inválida.")
            customPhoto = bmp
            btnStudioClearPhoto.visibility = View.VISIBLE
            renderLivePreview()
        } catch (e: Exception) {
            toast("Erro ao carregar foto: ${e.message}")
        }
    }

    private fun updateBaseBadge() {
        val ready = cachedBaseFace != null
        badgeStudioBase.text = if (ready) "✓ Base pronta" else "Sem base"
        badgeStudioBase.setTextColor(if (ready) 0xFF4ADE80.toInt() else 0xFFFBBF24.toInt())
        badgeStudioBase.background = GradientDrawable().apply {
            cornerRadius = 24f
            setColor(if (ready) 0xFF1A3424.toInt() else 0xFF362B16.toInt())
        }
        cardStudioBase.visibility = if (ready) View.GONE else View.VISIBLE
        updateActionButtons()
    }

    private fun updateActionButtons() {
        val hasBase = cachedBaseFace != null
        val s = service
        val bleReady = s?.connectionState == Band9BleClient.State.READY
        val uploading = s?.uploadInProgress == true
        btnStudioExport.isEnabled = hasBase && !uploading
        btnStudioBuildAndSend.isEnabled = hasBase && bleReady && !uploading
        btnStudioBuildAndSend.text = when {
            !hasBase -> "Importe a base dial15_nine acima primeiro"
            uploading -> "Enviando ${s?.uploadPercent ?: 0}%..."
            !bleReady -> "Conecte na Band 9 Active (aba Início) para enviar"
            else -> "Gerar .bin e Enviar para a Band 9 Active"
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
        val d0 = BitmapDrawable(resources, pack.preview).apply {
            isFilterBitmap = false // razor-sharp retro pixel art!
        }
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
        val trimmed = current.take(12)
        prefs.studioFavoritesRaw = ConfigBackup.encodeFavorites(trimmed)
        rebuildFavoriteChips()
        toast("Favorito '${selectedTheme.displayName} · ${selectedPalette.displayName}' salvo ★")
    }

    private fun rebuildFavoriteChips() {
        val favs = ConfigBackup.decodeFavorites(prefs.studioFavoritesRaw)
        val vis = if (favs.isEmpty()) View.GONE else View.VISIBLE
        tvStudioFavHeader.visibility = vis
        hsvStudioFavorites.visibility = vis
        chipGroupFavorites.removeAllViews()
        for (fav in favs) {
            val theme = WatchfaceThemes.ThemeStyle.entries.firstOrNull { it.name == fav.themeName } ?: continue
            val pal = theme.palettes.firstOrNull { it.id == fav.paletteId } ?: theme.palettes.first()
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = "★ ${fav.title.ifBlank { theme.displayName }} (${pal.displayName})"
                setOnClickListener { applyFavorite(fav, theme, pal) }
                setOnLongClickListener {
                    val remaining = ConfigBackup.decodeFavorites(prefs.studioFavoritesRaw).filterNot { it.id == fav.id }
                    prefs.studioFavoritesRaw = ConfigBackup.encodeFavorites(remaining)
                    rebuildFavoriteChips()
                    toast("Favorito removido.")
                    true
                }
            }
            chipGroupFavorites.addView(chip)
        }
    }

    private fun applyFavorite(
        fav: ConfigBackup.StudioFavorite,
        theme: WatchfaceThemes.ThemeStyle,
        pal: WatchfaceThemes.ColorPalette,
    ) {
        selectedTheme = theme
        selectedPalette = pal
        tvStudioLayoutTag.text = "Layout: ${theme.layoutMode.label}"
        swStudioGhosts.isEnabled = theme.supportsGhosts
        swStudioAnim.visibility = if (theme.animMode != 0) View.VISIBLE else View.GONE
        if (theme.animMode != 0) {
            swStudioAnim.text = theme.animLabel.ifBlank {
                if (theme.animMode == 1) "Animação nativa ARM (piscar olhos + sorriso)"
                else "Animação nativa ARM (pulo do pet + coração)"
            }
        }
        // Highlight matching theme chip
        val themeIdx = WatchfaceThemes.ThemeStyle.entries.indexOf(theme)
        (chipGroupThemes.getChildAt(themeIdx) as? Chip)?.isChecked = true
        rebuildPaletteChips(theme)
        val palIdx = theme.palettes.indexOf(pal).coerceAtLeast(0)
        (chipGroupPresets.getChildAt(palIdx) as? Chip)?.isChecked = true

        programmaticTextUpdate = true
        userEditedTitle = fav.title != theme.defaultTitle
        userEditedSubtitle = fav.subtitle != theme.defaultSubtitle
        etStudioTitle.setText(fav.title.ifBlank { theme.defaultTitle })
        etStudioSubtitle.setText(fav.subtitle.ifBlank { theme.defaultSubtitle })
        programmaticTextUpdate = false

        swStudioLiveArm.isChecked = fav.liveArm
        swStudioAnim.isChecked = fav.anim && theme.animMode != 0
        swStudioGhosts.isChecked = fav.ghosts
        renderLivePreview()
    }

    /**
     * Picks a clean 2-digit face ID (80..99) not currently installed on the band so
     * header 0x74, N69_id_<id>_... filename, and app.so "dial_<id>" stay 100% consistent
     * for the Band 9 Active on-watch carousel.
     */
    private fun pickCarouselSafeFaceId(): Long {
        val used = service?.installedWatchfaces.orEmpty().mapNotNull { it.id.toIntOrNull() }.toSet()
        val available = (80..99).filter { it !in used }
        return (if (available.isNotEmpty()) available.random() else (80..99).random()).toLong()
    }

    private fun buildAndUpload() {
        val base = cachedBaseFace ?: run {
            toast("Importe a base dial15_nine primeiro.")
            return
        }
        val svc = service ?: return
        if (!svc.bleClient.isAuthenticated) {
            toast("Conecte na Band 9 Active primeiro.")
            return
        }
        val cfg = currentConfig()
        val pack = lastPack ?: RetroLcdGenerator.generate(cfg)
        val faceId = pickCarouselSafeFaceId()
        val faceName = etStudioTitle.text?.toString()?.trim()?.take(20).orEmpty().ifBlank { cfg.theme.defaultTitle }

        btnStudioBuildAndSend.isEnabled = false
        tvStudioStatus.text = "Compilando watchface N69 (.bin) no celular..."
        studioProgress.progress = 5

        worker.execute {
            try {
                val binBytes = base.build(
                    replacements = pack.frames,
                    newFaceId = faceId,
                    newName = faceName,
                    enableLiveArmHook = cfg.liveArmMode && cfg.customPhoto == null,
                    liveInkArgb = pack.liveInkArgb,
                    layoutMode = pack.layoutMode,
                    animArgb = pack.animArgb,
                    animMode = pack.activeAnimMode,
                    customAnimRects = pack.customAnimRects,
                )
                runOnUiThread {
                    tvStudioStatus.text = "Compilado (${binBytes.size} B, ID=$faceId). Enviando via BLE..."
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
        val base = cachedBaseFace ?: run {
            toast("Importe a base dial15_nine primeiro.")
            return
        }
        val cfg = currentConfig()
        val pack = lastPack ?: RetroLcdGenerator.generate(cfg)
        val faceId = pickCarouselSafeFaceId()
        val slug = (etStudioTitle.text?.toString()?.trim()?.lowercase() ?: cfg.theme.name.lowercase())
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "watchface" }
        val displayTitle = etStudioTitle.text?.toString()?.trim()?.take(20).orEmpty().ifBlank { cfg.theme.defaultTitle }

        tvStudioStatus.text = "Compilando .bin para exportar..."
        worker.execute {
            try {
                val binBytes = base.build(
                    replacements = pack.frames,
                    newFaceId = faceId,
                    newName = displayTitle,
                    enableLiveArmHook = cfg.liveArmMode && cfg.customPhoto == null,
                    liveInkArgb = pack.liveInkArgb,
                    layoutMode = pack.layoutMode,
                    animArgb = pack.animArgb,
                    animMode = pack.activeAnimMode,
                    customAnimRects = pack.customAnimRects,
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
