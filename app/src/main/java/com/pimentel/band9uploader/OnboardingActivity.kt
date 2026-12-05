package com.pimentel.band9uploader

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelUuid
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.pimentel.band9uploader.features.AppPickerDialog
import com.pimentel.band9uploader.features.AppPrefs
import com.pimentel.band9uploader.features.WeatherClient
import com.pimentel.band9uploader.protocol.Band9BleClient
import com.pimentel.band9uploader.protocol.XiaomiCrypto
import com.pimentel.band9uploader.service.Band9CompanionService
import com.pimentel.band9uploader.service.Band9NotificationListener
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Polished 4-step Material 3 onboarding wizard with individual live permission badges,
 * Android Settings fallback for permanently denied permissions, and real BLE handshake testing.
 */
class OnboardingActivity : AppCompatActivity(), Band9CompanionService.UiObserver {

    private lateinit var prefs: AppPrefs
    private var service: Band9CompanionService? = null
    private var serviceBound = false
    private val bgExecutor = Executors.newSingleThreadExecutor()

    private var step = 0
    private val titles = listOf(
        "Permissões essenciais",
        "Conectar Band 9 Active",
        "Notificações, Música & Chamadas",
        "Clima & Tudo pronto",
    )
    private val subtitles = listOf(
        "Veja exatamente o que está liberado antes de conectar.",
        "Selecione sua pulseira, cole a Auth Key e valide a conexão.",
        "Escolha quais apps avisar no pulso e libere o controle de mídia.",
        "Clima sem GPS via Open-Meteo e resumo da configuração.",
    )

    // Header / Footer
    private lateinit var tvObStep: TextView
    private lateinit var tvObTitle: TextView
    private lateinit var tvObSubtitle: TextView
    private lateinit var obProgress: LinearProgressIndicator
    private lateinit var btnObSkip: View
    private lateinit var btnObBack: MaterialButton
    private lateinit var btnObNext: MaterialButton
    private lateinit var stepContainers: List<View>

    // Step 0 — Permissions
    private lateinit var badgePermBt: TextView
    private lateinit var badgeBtRadio: TextView
    private lateinit var badgePermNotif: TextView
    private lateinit var btnObRequestMissingPerms: MaterialButton

    // Step 1 — Band + Auth Key + Test
    private lateinit var badgeObDevice: TextView
    private lateinit var btnObCompanion: MaterialButton
    private lateinit var btnObScan: MaterialButton
    private lateinit var etObMac: TextInputEditText
    private lateinit var badgeObKey: TextView
    private lateinit var etObAuthKey: TextInputEditText
    private lateinit var btnObPasteKey: MaterialButton
    private lateinit var btnObKeyHelp: MaterialButton
    private lateinit var cardObTest: MaterialCardView
    private lateinit var btnObTestConnect: MaterialButton
    private lateinit var tvObTestResult: TextView

    // Step 2 — Notifications, Music & Calls
    private lateinit var badgeObNotifAccess: TextView
    private lateinit var btnObOpenNotifAccess: MaterialButton
    private lateinit var btnObPickApps: MaterialButton
    private lateinit var swObMusic: MaterialSwitch
    private lateinit var badgeObCalls: TextView
    private lateinit var swObCalls: MaterialSwitch
    private lateinit var btnObCallPerm: MaterialButton

    // Step 3 — Weather & Finish
    private lateinit var badgeObWeather: TextView
    private lateinit var etObCity: TextInputEditText
    private lateinit var btnObSearchCity: MaterialButton
    private lateinit var tvObCityStatus: TextView
    private lateinit var tvObSummary: TextView

    private val scannedDevices = LinkedHashMap<String, Band9BleClient.DiscoveredDevice>()
    private var scanDialog: AlertDialog? = null
    private var scanAdapter: ArrayAdapter<String>? = null
    private var displayedMacs: List<String> = emptyList()

    private val serviceConn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val s = (binder as Band9CompanionService.LocalBinder).service()
            service = s
            serviceBound = true
            s.addUiObserver(this@OnboardingActivity)
            refreshAllIndicators()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service?.removeUiObserver(this@OnboardingActivity)
            service = null
            serviceBound = false
        }
    }

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        refreshAllIndicators()
        service?.refreshPermissionsDependentBridges()
        val denied = results.filterValues { !it }.keys
        if (denied.isNotEmpty()) {
            val permanentlyDenied = denied.any { !shouldShowRequestPermissionRationale(it) }
            if (permanentlyDenied) {
                AlertDialog.Builder(this)
                    .setTitle("Permissão bloqueada pelo Android")
                    .setMessage("Como essa permissão foi recusada antes, o Android não mostra o popup novamente. Deseja abrir as Configurações do app para liberá-la?")
                    .setPositiveButton("Abrir Configurações") { _, _ -> openAppSettings() }
                    .setNegativeButton("Agora não", null)
                    .show()
            } else {
                toast("Alguma permissão ficou pendente — toque novamente se quiser liberar.")
            }
        }
    }

    private val enableBtLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshAllIndicators()
    }

    private val companionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val info = result.data?.getParcelableExtra(CompanionDeviceManager.EXTRA_ASSOCIATION, AssociationInfo::class.java)
            if (info != null) onCompanionAssociated(info) else refreshAllIndicators()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_onboarding)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        prefs = AppPrefs(this)
        bindViews()
        applyEdgeToEdgeInsets()
        hydrateSavedValues()
        wireListeners()
        showStep(0)

        bindService(Intent(this, Band9CompanionService::class.java), serviceConn, Context.BIND_AUTO_CREATE)
    }

    override fun onResume() {
        super.onResume()
        refreshAllIndicators()
    }

    override fun onDestroy() {
        super.onDestroy()
        scanDialog?.dismiss()
        bgExecutor.shutdownNow()
        if (serviceBound) {
            service?.removeUiObserver(this)
            unbindService(serviceConn)
            serviceBound = false
        }
    }

    private fun applyEdgeToEdgeInsets() {
        val header = findViewById<View>(R.id.obHeader)
        val footer = findViewById<View>(R.id.obFooter)
        val hTop = header.paddingTop
        val fBot = footer.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            header.setPadding(header.paddingLeft, hTop + bars.top, header.paddingRight, header.paddingBottom)
            footer.setPadding(footer.paddingLeft, footer.paddingTop, footer.paddingRight, fBot + bars.bottom)
            insets
        }
    }

    private fun bindViews() {
        tvObStep = findViewById(R.id.tvObStep)
        tvObTitle = findViewById(R.id.tvObTitle)
        tvObSubtitle = findViewById(R.id.tvObSubtitle)
        obProgress = findViewById(R.id.obProgress)
        btnObSkip = findViewById(R.id.btnObSkip)
        btnObBack = findViewById(R.id.btnObBack)
        btnObNext = findViewById(R.id.btnObNext)

        stepContainers = listOf(
            findViewById(R.id.stepPermissions),
            findViewById(R.id.stepBandConnect),
            findViewById(R.id.stepNotifs),
            findViewById(R.id.stepFinish),
        )

        badgePermBt = findViewById(R.id.badgePermBt)
        badgeBtRadio = findViewById(R.id.badgeBtRadio)
        badgePermNotif = findViewById(R.id.badgePermNotif)
        btnObRequestMissingPerms = findViewById(R.id.btnObRequestMissingPerms)

        badgeObDevice = findViewById(R.id.badgeObDevice)
        btnObCompanion = findViewById(R.id.btnObCompanion)
        btnObScan = findViewById(R.id.btnObScan)
        etObMac = findViewById(R.id.etObMac)
        badgeObKey = findViewById(R.id.badgeObKey)
        etObAuthKey = findViewById(R.id.etObAuthKey)
        btnObPasteKey = findViewById(R.id.btnObPasteKey)
        btnObKeyHelp = findViewById(R.id.btnObKeyHelp)
        cardObTest = findViewById(R.id.cardObTest)
        btnObTestConnect = findViewById(R.id.btnObTestConnect)
        tvObTestResult = findViewById(R.id.tvObTestResult)

        badgeObNotifAccess = findViewById(R.id.badgeObNotifAccess)
        btnObOpenNotifAccess = findViewById(R.id.btnObOpenNotifAccess)
        btnObPickApps = findViewById(R.id.btnObPickApps)
        swObMusic = findViewById(R.id.swObMusic)
        badgeObCalls = findViewById(R.id.badgeObCalls)
        swObCalls = findViewById(R.id.swObCalls)
        btnObCallPerm = findViewById(R.id.btnObCallPerm)

        badgeObWeather = findViewById(R.id.badgeObWeather)
        etObCity = findViewById(R.id.etObCity)
        btnObSearchCity = findViewById(R.id.btnObSearchCity)
        tvObCityStatus = findViewById(R.id.tvObCityStatus)
        tvObSummary = findViewById(R.id.tvObSummary)
    }

    private fun hydrateSavedValues() {
        etObMac.setText(prefs.mac)
        etObAuthKey.setText(prefs.authKey)
        swObMusic.isChecked = prefs.musicEnabled
        swObCalls.isChecked = prefs.callsEnabled
        etObCity.setText(prefs.weatherCity)
    }

    private fun wireListeners() {
        btnObSkip.setOnClickListener { completeOnboarding() }
        btnObBack.setOnClickListener { if (step > 0) showStep(step - 1) }
        btnObNext.setOnClickListener {
            persistCurrentStep()
            if (step < stepContainers.lastIndex) showStep(step + 1) else completeOnboarding()
        }

        // Step 0 — Smart permission/radio button
        btnObRequestMissingPerms.setOnClickListener {
            val missing = mutableListOf<String>()
            if (!hasPerm(Manifest.permission.BLUETOOTH_SCAN)) missing.add(Manifest.permission.BLUETOOTH_SCAN)
            if (!hasPerm(Manifest.permission.BLUETOOTH_CONNECT)) missing.add(Manifest.permission.BLUETOOTH_CONNECT)
            if (!hasPerm(Manifest.permission.POST_NOTIFICATIONS)) missing.add(Manifest.permission.POST_NOTIFICATIONS)

            when {
                missing.isNotEmpty() -> permLauncher.launch(missing.toTypedArray())
                !isBluetoothEnabled() -> enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                else -> showStep(1)
            }
        }

        // Step 1 — Band & Auth
        btnObCompanion.setOnClickListener {
            if (!hasBlePerms()) {
                toast("Libere as permissões Bluetooth no Passo 1 primeiro.")
                showStep(0)
                return@setOnClickListener
            }
            launchCompanionAssociation()
        }

        btnObScan.setOnClickListener {
            if (!hasBlePerms()) {
                toast("Libere as permissões Bluetooth no Passo 1 primeiro.")
                showStep(0)
                return@setOnClickListener
            }
            val svc = service ?: return@setOnClickListener
            scannedDevices.clear()
            showScanDialog()
            svc.bleClient.startScan(showAllBle = false)
        }

        etObMac.addTextChangedListener(simpleWatcher {
            val mac = it.trim().uppercase(Locale.ROOT)
            if (BluetoothAdapter.checkBluetoothAddress(mac)) prefs.mac = mac
            refreshAllIndicators()
        })

        etObAuthKey.addTextChangedListener(simpleWatcher {
            val trimmed = it.trim()
            if (isValidAuthKey(trimmed)) prefs.authKey = trimmed
            refreshAllIndicators()
        })

        btnObPasteKey.setOnClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            val pasted = cm?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
            if (pasted.isBlank()) {
                toast("Área de transferência vazia.")
            } else {
                etObAuthKey.setText(pasted)
                if (isValidAuthKey(pasted)) {
                    prefs.authKey = pasted
                    toast("Auth Key colada e validada ✓")
                } else {
                    toast("Texto colado não parece uma Auth Key de 32 hex.")
                }
                refreshAllIndicators()
            }
        }

        btnObKeyHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Como obter sua Auth Key")
                .setMessage(
                    "1. No Notify for Xiaomi:\n" +
                        "   Menu lateral → Configurações → Auth Key (32 caracteres hex).\n\n" +
                        "2. Pelo PC (conta Xiaomi):\n" +
                        "   Rode o Xiaomi-cloud-tokens-extractor (login por QR Code) e copie o BLE KEY da Band 9 Active.\n\n" +
                        "Não despareie dentro do Mi Fitness, senão a chave muda."
                )
                .setPositiveButton("Entendi", null)
                .show()
        }

        btnObTestConnect.setOnClickListener {
            val mac = etObMac.text?.toString()?.trim()?.uppercase(Locale.ROOT).orEmpty()
            val key = etObAuthKey.text?.toString()?.trim().orEmpty()
            if (!BluetoothAdapter.checkBluetoothAddress(mac)) {
                toast("Escolha a Band 9 Active primeiro.")
                return@setOnClickListener
            }
            if (!isValidAuthKey(key)) {
                toast("Informe uma Auth Key válida (32 hex).")
                return@setOnClickListener
            }
            prefs.mac = mac
            prefs.authKey = key
            prefs.backgroundServiceEnabled = true
            tvObTestResult.text = "Conectando e autenticando na Band 9 Active..."
            service?.startForegroundAndConnect(mac, key)
        }

        // Step 2 — Notifications, Music & Calls
        btnObOpenNotifAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        btnObPickApps.setOnClickListener {
            AppPickerDialog.show(this, prefs) {
                prefs.notificationsEnabled = true
                refreshAllIndicators()
            }
        }

        swObMusic.setOnCheckedChangeListener { _, checked -> prefs.musicEnabled = checked }
        swObCalls.setOnCheckedChangeListener { _, checked -> prefs.callsEnabled = checked }

        btnObCallPerm.setOnClickListener {
            val missing = callPermissions().filterNot { hasPerm(it) }
            if (missing.isNotEmpty()) {
                permLauncher.launch(missing.toTypedArray())
            } else {
                toast("Permissões de chamadas já concedidas ✓")
            }
        }

        // Step 3 — Weather
        btnObSearchCity.setOnClickListener { searchWeatherCity() }
    }

    private fun showStep(index: Int) {
        step = index.coerceIn(0, stepContainers.lastIndex)
        tvObStep.text = "PASSO ${step + 1} DE ${stepContainers.size}"
        tvObTitle.text = titles[step]
        tvObSubtitle.text = subtitles[step]
        obProgress.progress = step + 1
        stepContainers.forEachIndexed { idx, v -> v.visibility = if (idx == step) View.VISIBLE else View.GONE }
        btnObBack.visibility = if (step == 0) View.INVISIBLE else View.VISIBLE
        btnObNext.text = if (step == stepContainers.lastIndex) "Abrir painel" else "Continuar"
        refreshAllIndicators()
    }

    private fun persistCurrentStep() {
        val mac = etObMac.text?.toString()?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (BluetoothAdapter.checkBluetoothAddress(mac)) prefs.mac = mac
        val key = etObAuthKey.text?.toString()?.trim().orEmpty()
        if (isValidAuthKey(key)) prefs.authKey = key
        prefs.musicEnabled = swObMusic.isChecked
        prefs.callsEnabled = swObCalls.isChecked
    }

    private fun completeOnboarding() {
        persistCurrentStep()
        prefs.onboardingDone = true
        if (prefs.weatherEnabled && prefs.hasWeatherCity()) {
            service?.refreshWeatherNow(forceNetwork = false)
        }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    // =========================================================================
    // Individual Live Status Badges
    // =========================================================================
    private fun setBadge(tv: TextView, label: String, kind: BadgeKind) {
        val (bg, fg) = when (kind) {
            BadgeKind.OK -> 0xFF1A3424.toInt() to 0xFF4ADE80.toInt()
            BadgeKind.PENDING -> 0xFF362B16.toInt() to 0xFFFBBF24.toInt()
            BadgeKind.NEUTRAL -> 0xFF232931.toInt() to 0xFF9AA4AF.toInt()
        }
        tv.text = label
        tv.setTextColor(fg)
        tv.background = GradientDrawable().apply {
            cornerRadius = 24f
            setColor(bg)
        }
    }

    private enum class BadgeKind { OK, PENDING, NEUTRAL }

    private fun refreshAllIndicators() {
        // --- Step 0: Individual permission & Bluetooth radio status ---
        val btPermOk = hasBlePerms()
        val btRadioOk = isBluetoothEnabled()
        val notifPermOk = hasPerm(Manifest.permission.POST_NOTIFICATIONS)

        setBadge(badgePermBt, if (btPermOk) "✓ Concedida" else "Pendente", if (btPermOk) BadgeKind.OK else BadgeKind.PENDING)
        setBadge(badgeBtRadio, if (btRadioOk) "✓ Ligado" else "Desligado", if (btRadioOk) BadgeKind.OK else BadgeKind.PENDING)
        setBadge(badgePermNotif, if (notifPermOk) "✓ Concedida" else "Pendente", if (notifPermOk) BadgeKind.OK else BadgeKind.PENDING)

        when {
            !btPermOk && !notifPermOk -> {
                btnObRequestMissingPerms.text = "Conceder Bluetooth e Notificações"
                btnObRequestMissingPerms.isEnabled = true
            }
            !btPermOk -> {
                btnObRequestMissingPerms.text = "Conceder permissão Bluetooth"
                btnObRequestMissingPerms.isEnabled = true
            }
            !notifPermOk -> {
                btnObRequestMissingPerms.text = "Conceder permissão de Notificações"
                btnObRequestMissingPerms.isEnabled = true
            }
            !btRadioOk -> {
                btnObRequestMissingPerms.text = "Ativar Bluetooth agora"
                btnObRequestMissingPerms.isEnabled = true
            }
            else -> {
                btnObRequestMissingPerms.text = "✓ Todas as permissões liberadas — avançar"
                btnObRequestMissingPerms.isEnabled = true
            }
        }

        // --- Step 1: Device + Auth Key + Live Handshake ---
        val cdm = getSystemService(CompanionDeviceManager::class.java)
        val hasAssoc = cdm?.myAssociations?.isNotEmpty() == true
        val mac = etObMac.text?.toString()?.trim()?.uppercase(Locale.ROOT).orEmpty()
        val macOk = BluetoothAdapter.checkBluetoothAddress(mac)
        val key = etObAuthKey.text?.toString()?.trim().orEmpty()
        val keyOk = isValidAuthKey(key)

        setBadge(
            badgeObDevice,
            when {
                hasAssoc && macOk -> "✓ Companion"
                macOk -> "✓ Selecionada"
                else -> "Pendente"
            },
            if (macOk) BadgeKind.OK else BadgeKind.PENDING,
        )
        btnObCompanion.text = if (hasAssoc) "✓ Companion Watch associado (Android 16)" else "Associar Companion Watch (Android 16)"

        setBadge(badgeObKey, if (keyOk) "✓ Válida" else "Pendente", if (keyOk) BadgeKind.OK else BadgeKind.PENDING)
        btnObTestConnect.isEnabled = macOk && keyOk

        val s = service
        if (s != null) {
            when (s.connectionState) {
                Band9BleClient.State.READY -> {
                    val bat = if (s.batteryPercent >= 0) " · Bateria ${s.batteryPercent}%" else ""
                    val fw = if (s.firmwareVersion.isNotBlank()) " · FW ${s.firmwareVersion}" else ""
                    tvObTestResult.text = "✓ Conectada e autenticada!$bat$fw"
                    tvObTestResult.setTextColor(0xFF4ADE80.toInt())
                    cardObTest.strokeColor = 0xFF2D6A44.toInt()
                }
                Band9BleClient.State.CONNECTING -> {
                    tvObTestResult.text = "Conectando na Band 9 Active..."
                    tvObTestResult.setTextColor(0xFFFBBF24.toInt())
                }
                Band9BleClient.State.AUTHENTICATING -> {
                    tvObTestResult.text = "Validando Auth Key com a pulseira..."
                    tvObTestResult.setTextColor(0xFFFBBF24.toInt())
                }
                else -> {
                    tvObTestResult.text = when {
                        s.stateDetail.isNotBlank() -> s.stateDetail
                        macOk && keyOk -> "Pronto — toque acima para testar a conexão real."
                        else -> "Preencha o MAC e a Auth Key para testar a conexão."
                    }
                    tvObTestResult.setTextColor(0xFF9AA4AF.toInt())
                    cardObTest.strokeColor = 0xFF272E37.toInt()
                }
            }
        }

        // --- Step 2: Notification Access, Apps, Calls ---
        val notifListenerOk = Band9NotificationListener.isEnabled(this)
        setBadge(
            badgeObNotifAccess,
            if (notifListenerOk) "✓ Ativo" else "Pendente",
            if (notifListenerOk) BadgeKind.OK else BadgeKind.PENDING,
        )
        btnObOpenNotifAccess.text = if (notifListenerOk) "✓ Acesso a Notificações ativo" else "Abrir Acesso a Notificações"
        btnObPickApps.text = "Escolher aplicativos permitidos (${prefs.allowedPackages.size})"

        val callsOk = callPermissions().all { hasPerm(it) }
        setBadge(
            badgeObCalls,
            if (callsOk) "✓ Ativo" else "Opcional",
            if (callsOk) BadgeKind.OK else BadgeKind.NEUTRAL,
        )
        btnObCallPerm.text = if (callsOk) "✓ Permissões de Chamadas concedidas" else "Permitir Telefone & Contatos"

        // --- Step 3: Weather & Final Summary ---
        val weatherOk = prefs.hasWeatherCity()
        setBadge(
            badgeObWeather,
            if (weatherOk) "✓ ${prefs.weatherCity}" else "Opcional",
            if (weatherOk) BadgeKind.OK else BadgeKind.NEUTRAL,
        )
        tvObCityStatus.text = when {
            prefs.lastWeatherSummary.isNotBlank() -> "✓ ${prefs.lastWeatherSummary}"
            weatherOk -> "✓ Cidade salva: ${prefs.weatherCity}"
            else -> "Defina sua cidade uma vez — o app nunca liga o GPS em 2º plano."
        }

        tvObSummary.text = buildString {
            append("Resumo da configuração:\n")
            append("${if (btPermOk && notifPermOk) "✓" else "○"} Permissões Bluetooth e Notificações\n")
            append("${if (macOk) "✓" else "○"} Band 9 Active: ${mac.ifBlank { "não selecionada" }}\n")
            append("${if (keyOk) "✓" else "○"} Auth Key: ${if (keyOk) "salva com segurança" else "pendente"}\n")
            append("${if (hasAssoc) "✓" else "○"} Companion Watch (Android 16): ${if (hasAssoc) "ativo" else "modo autoConnect"}\n")
            append("${if (notifListenerOk) "✓" else "○"} Notificações (${prefs.allowedPackages.size} apps) & Música\n")
            append("${if (callsOk && prefs.callsEnabled) "✓" else "○"} Chamadas: ${if (callsOk && prefs.callsEnabled) "ativo" else "opcional"}\n")
            append("${if (weatherOk) "✓" else "○"} Clima: ${if (weatherOk) prefs.weatherCity else "não configurado"}")
        }
    }

    // =========================================================================
    // Companion, BLE Scan & Weather Helpers
    // =========================================================================
    private fun launchCompanionAssociation(fallbackBroad: Boolean = false) {
        val cdm = getSystemService(CompanionDeviceManager::class.java) ?: return
        val savedMac = etObMac.text?.toString()?.trim()?.uppercase(Locale.ROOT)
            ?.takeIf { BluetoothAdapter.checkBluetoothAddress(it) }
            ?: prefs.mac.takeIf { BluetoothAdapter.checkBluetoothAddress(it) }

        val builder = AssociationRequest.Builder()
            .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_WATCH)
        if (!fallbackBroad && !savedMac.isNullOrBlank()) {
            builder.addDeviceFilter(
                BluetoothLeDeviceFilter.Builder()
                    .setScanFilter(ScanFilter.Builder().setDeviceAddress(savedMac).build())
                    .build()
            )
            builder.addDeviceFilter(
                android.companion.BluetoothDeviceFilter.Builder()
                    .setAddress(savedMac)
                    .build()
            )
            builder.setSingleDevice(true)
        } else {
            val bleFilter = BluetoothLeDeviceFilter.Builder()
                .setScanFilter(ScanFilter.Builder().setServiceUuid(ParcelUuid(Band9BleClient.SERVICE_UUID)).build())
                .build()
            builder.addDeviceFilter(bleFilter)
            builder.addDeviceFilter(BluetoothLeDeviceFilter.Builder().build())
            builder.addDeviceFilter(android.companion.BluetoothDeviceFilter.Builder().build())
        }
        val request = builder.build()
        cdm.associate(
            request,
            mainExecutor,
            object : CompanionDeviceManager.Callback() {
                override fun onAssociationPending(intentSender: IntentSender) {
                    companionLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                }

                override fun onAssociationCreated(associationInfo: AssociationInfo) {
                    onCompanionAssociated(associationInfo)
                }

                override fun onFailure(error: CharSequence?) {
                    if (!fallbackBroad && !savedMac.isNullOrBlank()) {
                        launchCompanionAssociation(fallbackBroad = true)
                    } else {
                        toast("Companion: $error")
                    }
                }
            },
        )
    }

    private fun onCompanionAssociated(info: AssociationInfo) {
        val mac = info.deviceMacAddress?.toString()?.uppercase(Locale.ROOT)
        if (!mac.isNullOrBlank()) {
            etObMac.setText(mac)
            prefs.mac = mac
        }
        val cdm = getSystemService(CompanionDeviceManager::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 36) {
                cdm?.startObservingDevicePresence(
                    ObservingDevicePresenceRequest.Builder().setAssociationId(info.id).build()
                )
            } else if (!mac.isNullOrBlank()) {
                @Suppress("DEPRECATION")
                cdm?.startObservingDevicePresence(mac)
            }
        } catch (_: Exception) {
        }
        refreshAllIndicators()
        toast("Band associada ao Android Companion ✓")
    }

    private fun showScanDialog() {
        scanDialog?.dismiss()
        val adapter = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf())
        scanAdapter = adapter
        refreshScanList()

        scanDialog = AlertDialog.Builder(this)
            .setTitle("Escolher Band 9 Active")
            .setAdapter(adapter) { _, which ->
                if (which in displayedMacs.indices) {
                    val chosenMac = displayedMacs[which]
                    etObMac.setText(chosenMac)
                    prefs.mac = chosenMac
                    service?.bleClient?.stopScan()
                    refreshAllIndicators()
                }
            }
            .setNeutralButton("Mostrar todos BLE") { _, _ ->
                scannedDevices.clear()
                showScanDialog()
                service?.bleClient?.startScan(showAllBle = true)
            }
            .setNegativeButton("Fechar") { _, _ -> service?.bleClient?.stopScan() }
            .setOnCancelListener { service?.bleClient?.stopScan() }
            .show()
    }

    private fun refreshScanList() {
        val adapter = scanAdapter ?: return
        val sorted = scannedDevices.values.sortedWith(
            compareByDescending<Band9BleClient.DiscoveredDevice> { it.isXiaomi }
                .thenByDescending { it.sourceTag == "Conectado agora" }
                .thenByDescending { it.sourceTag == "Pareado no Android" }
                .thenByDescending { it.rssi }
        )
        displayedMacs = sorted.map { it.address }
        adapter.clear()
        if (sorted.isEmpty()) {
            adapter.add("Procurando Band 9 Active...")
        } else {
            for (d in sorted) {
                val star = if (d.isXiaomi) "★ " else ""
                val rssiStr = if (d.rssi < -1) " · ${d.rssi} dBm" else ""
                adapter.add("$star${d.name} [${d.sourceTag}]\n${d.address}$rssiStr")
            }
        }
        adapter.notifyDataSetChanged()
    }

    private fun searchWeatherCity() {
        val query = etObCity.text?.toString()?.trim().orEmpty()
        if (query.length < 2) {
            toast("Digite o nome da cidade.")
            return
        }
        btnObSearchCity.isEnabled = false
        bgExecutor.execute {
            try {
                val cities = WeatherClient.searchCities(query)
                runOnUiThread {
                    btnObSearchCity.isEnabled = true
                    if (cities.isEmpty()) {
                        toast("Nenhuma cidade encontrada.")
                        return@runOnUiThread
                    }
                    AlertDialog.Builder(this)
                        .setTitle("Selecione sua cidade")
                        .setItems(cities.map { it.displayName }.toTypedArray()) { _, which ->
                            val c = cities[which]
                            prefs.weatherCity = c.name
                            prefs.weatherLat = c.lat
                            prefs.weatherLon = c.lon
                            prefs.weatherEnabled = true
                            etObCity.setText(c.name)
                            service?.refreshWeatherNow(forceNetwork = true)
                            refreshAllIndicators()
                        }
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    btnObSearchCity.isEnabled = true
                    toast("Erro ao buscar cidade: ${e.message}")
                }
            }
        }
    }

    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private fun isBluetoothEnabled(): Boolean =
        getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

    private fun hasPerm(p: String): Boolean =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun hasBlePerms(): Boolean =
        hasPerm(Manifest.permission.BLUETOOTH_SCAN) && hasPerm(Manifest.permission.BLUETOOTH_CONNECT)

    private fun callPermissions(): List<String> = listOf(
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.ANSWER_PHONE_CALLS,
    )

    private fun isValidAuthKey(raw: String): Boolean =
        runCatching { XiaomiCrypto.parseAuthKey(raw) }.isSuccess

    private fun simpleWatcher(onChanged: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = onChanged(s?.toString().orEmpty())
        override fun afterTextChanged(s: Editable?) {}
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ---- Band9CompanionService.UiObserver ----
    override fun onServiceStateChanged() = refreshAllIndicators()
    override fun onLogAppended(line: String) {}
    override fun onUploadProgress(percent: Int, detail: String) {}
    override fun onUploadFinished(success: Boolean, message: String) {}

    override fun onDeviceFound(device: Band9BleClient.DiscoveredDevice) {
        val prev = scannedDevices[device.address]
        scannedDevices[device.address] = if (prev == null) device else device.copy(
            name = if (!device.name.startsWith("(") && !device.name.startsWith("Dispositivo ")) device.name else prev.name,
            isXiaomi = prev.isXiaomi || device.isXiaomi,
        )
        if (scanDialog?.isShowing == true) refreshScanList()
    }
}
