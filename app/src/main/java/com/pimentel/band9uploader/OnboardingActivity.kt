package com.pimentel.band9uploader

import android.Manifest
import android.bluetooth.BluetoothAdapter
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
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelUuid
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ProgressBar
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
 * 5-step guided onboarding wizard:
 * 1. Welcome & BLE permissions
 * 2. Companion Watch association / BLE device selection
 * 3. Auth Key input (1-tap paste + guide) & live Band 9 Active handshake test
 * 4. Notification Access, App Filter (with 1-tap common apps), Music & Calls
 * 5. Open-Meteo Weather city (zero GPS) & completion summary
 */
class OnboardingActivity : AppCompatActivity(), Band9CompanionService.UiObserver {

    private lateinit var prefs: AppPrefs
    private var service: Band9CompanionService? = null
    private var serviceBound = false
    private val bgExecutor = Executors.newSingleThreadExecutor()

    private var step = 0
    private val stepTitles = listOf(
        "Permissões Bluetooth",
        "Encontrar Band 9 Active",
        "Chave de Autenticação",
        "Notificações & Música",
        "Clima & Finalizar",
    )

    private lateinit var tvObStep: TextView
    private lateinit var tvObTitle: TextView
    private lateinit var obProgress: ProgressBar
    private lateinit var btnObSkip: View
    private lateinit var btnObBack: Button
    private lateinit var btnObNext: Button
    private lateinit var stepContainers: List<View>

    // Step 0
    private lateinit var tvObBlePermStatus: TextView
    private lateinit var btnObGrantBle: Button

    // Step 1
    private lateinit var btnObCompanion: Button
    private lateinit var btnObScan: Button
    private lateinit var etObMac: EditText
    private lateinit var tvObMacStatus: TextView

    // Step 2
    private lateinit var etObAuthKey: EditText
    private lateinit var btnObPasteKey: Button
    private lateinit var btnObKeyHelp: Button
    private lateinit var tvObKeyValidation: TextView
    private lateinit var btnObTestConnect: Button
    private lateinit var tvObTestResult: TextView

    // Step 3
    private lateinit var tvObNotifStatus: TextView
    private lateinit var btnObOpenNotifAccess: Button
    private lateinit var btnObPickApps: Button
    private lateinit var cbObMusic: CheckBox
    private lateinit var cbObCalls: CheckBox
    private lateinit var btnObCallPerm: Button

    // Step 4
    private lateinit var etObCity: EditText
    private lateinit var btnObSearchCity: Button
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
            s.uiObserver = this@OnboardingActivity
            updateLiveConnectionStatus()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service?.uiObserver = null
            service = null
            serviceBound = false
        }
    }

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshAllStepIndicators()
        service?.refreshPermissionsDependentBridges()
    }

    private val companionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val info = result.data?.getParcelableExtra(CompanionDeviceManager.EXTRA_ASSOCIATION, AssociationInfo::class.java)
            if (info != null) onCompanionAssociated(info) else refreshAllStepIndicators()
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
        refreshAllStepIndicators()
    }

    override fun onDestroy() {
        super.onDestroy()
        scanDialog?.dismiss()
        bgExecutor.shutdownNow()
        if (serviceBound) {
            service?.uiObserver = null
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
        obProgress = findViewById(R.id.obProgress)
        btnObSkip = findViewById(R.id.btnObSkip)
        btnObBack = findViewById(R.id.btnObBack)
        btnObNext = findViewById(R.id.btnObNext)

        stepContainers = listOf(
            findViewById(R.id.stepWelcome),
            findViewById(R.id.stepDevice),
            findViewById(R.id.stepAuth),
            findViewById(R.id.stepNotifs),
            findViewById(R.id.stepWeatherFinish),
        )

        tvObBlePermStatus = findViewById(R.id.tvObBlePermStatus)
        btnObGrantBle = findViewById(R.id.btnObGrantBle)

        btnObCompanion = findViewById(R.id.btnObCompanion)
        btnObScan = findViewById(R.id.btnObScan)
        etObMac = findViewById(R.id.etObMac)
        tvObMacStatus = findViewById(R.id.tvObMacStatus)

        etObAuthKey = findViewById(R.id.etObAuthKey)
        btnObPasteKey = findViewById(R.id.btnObPasteKey)
        btnObKeyHelp = findViewById(R.id.btnObKeyHelp)
        tvObKeyValidation = findViewById(R.id.tvObKeyValidation)
        btnObTestConnect = findViewById(R.id.btnObTestConnect)
        tvObTestResult = findViewById(R.id.tvObTestResult)

        tvObNotifStatus = findViewById(R.id.tvObNotifStatus)
        btnObOpenNotifAccess = findViewById(R.id.btnObOpenNotifAccess)
        btnObPickApps = findViewById(R.id.btnObPickApps)
        cbObMusic = findViewById(R.id.cbObMusic)
        cbObCalls = findViewById(R.id.cbObCalls)
        btnObCallPerm = findViewById(R.id.btnObCallPerm)

        etObCity = findViewById(R.id.etObCity)
        btnObSearchCity = findViewById(R.id.btnObSearchCity)
        tvObCityStatus = findViewById(R.id.tvObCityStatus)
        tvObSummary = findViewById(R.id.tvObSummary)
    }

    private fun hydrateSavedValues() {
        etObMac.setText(prefs.mac)
        etObAuthKey.setText(prefs.authKey)
        cbObMusic.isChecked = prefs.musicEnabled
        cbObCalls.isChecked = prefs.callsEnabled
        etObCity.setText(prefs.weatherCity)
    }

    private fun wireListeners() {
        btnObSkip.setOnClickListener { completeOnboarding() }

        btnObBack.setOnClickListener {
            if (step > 0) showStep(step - 1)
        }

        btnObNext.setOnClickListener {
            persistCurrentStep()
            if (step < stepContainers.lastIndex) {
                showStep(step + 1)
            } else {
                completeOnboarding()
            }
        }

        // Step 0
        btnObGrantBle.setOnClickListener {
            permLauncher.launch(
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.POST_NOTIFICATIONS,
                )
            )
        }

        // Step 1
        btnObCompanion.setOnClickListener {
            if (!hasBlePerms()) {
                toast("Conceda as permissões Bluetooth primeiro.")
                showStep(0)
                return@setOnClickListener
            }
            launchCompanionAssociation()
        }

        btnObScan.setOnClickListener {
            if (!hasBlePerms()) {
                toast("Conceda as permissões Bluetooth primeiro.")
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
            if (BluetoothAdapter.checkBluetoothAddress(mac)) {
                prefs.mac = mac
            }
            refreshAllStepIndicators()
        })

        // Step 2
        etObAuthKey.addTextChangedListener(simpleWatcher {
            validateAndSaveAuthKey(it)
        })

        btnObPasteKey.setOnClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            val pasted = cm?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
            if (pasted.isBlank()) {
                toast("Área de transferência vazia.")
            } else {
                etObAuthKey.setText(pasted)
                validateAndSaveAuthKey(pasted)
            }
        }

        btnObKeyHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Como obter sua Auth Key")
                .setMessage(
                    "1. Se você usa o Notify for Xiaomi:\n" +
                        "   Menu lateral → Configurações → Auth Key (código de 32 caracteres).\n\n" +
                        "2. Pelo PC (conta Xiaomi):\n" +
                        "   Use o Xiaomi-cloud-tokens-extractor (login por QR Code) e copie o BLE KEY da Band 9 Active.\n\n" +
                        "Importante: não despareie a pulseira dentro do Mi Fitness, senão a chave muda."
                )
                .setPositiveButton("Entendi", null)
                .show()
        }

        btnObTestConnect.setOnClickListener {
            val mac = etObMac.text.toString().trim().uppercase(Locale.ROOT)
            val key = etObAuthKey.text.toString().trim()
            if (!BluetoothAdapter.checkBluetoothAddress(mac)) {
                toast("Selecione o MAC da Band 9 Active no passo anterior.")
                return@setOnClickListener
            }
            if (!validateAndSaveAuthKey(key)) {
                toast("Informe uma Auth Key válida (32 hex).")
                return@setOnClickListener
            }
            prefs.mac = mac
            prefs.authKey = key
            prefs.backgroundServiceEnabled = true
            tvObTestResult.text = "Conectando e autenticando na Band 9 Active..."
            service?.startForegroundAndConnect(mac, key)
        }

        // Step 3
        btnObOpenNotifAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        btnObPickApps.setOnClickListener {
            AppPickerDialog.show(this, prefs) {
                prefs.notificationsEnabled = true
                refreshAllStepIndicators()
            }
        }

        cbObMusic.setOnCheckedChangeListener { _, checked -> prefs.musicEnabled = checked }
        cbObCalls.setOnCheckedChangeListener { _, checked -> prefs.callsEnabled = checked }

        btnObCallPerm.setOnClickListener {
            permLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_PHONE_STATE,
                    Manifest.permission.READ_CALL_LOG,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.ANSWER_PHONE_CALLS,
                )
            )
        }

        // Step 4
        btnObSearchCity.setOnClickListener { searchWeatherCity() }
    }

    private fun showStep(index: Int) {
        step = index.coerceIn(0, stepContainers.lastIndex)
        tvObStep.text = "PASSO ${step + 1} DE ${stepContainers.size}"
        tvObTitle.text = stepTitles[step]
        obProgress.progress = step + 1
        stepContainers.forEachIndexed { idx, v -> v.visibility = if (idx == step) View.VISIBLE else View.GONE }
        btnObBack.visibility = if (step == 0) View.INVISIBLE else View.VISIBLE
        btnObNext.text = if (step == stepContainers.lastIndex) "Concluir" else "Continuar"
        refreshAllStepIndicators()
    }

    private fun persistCurrentStep() {
        val mac = etObMac.text.toString().trim().uppercase(Locale.ROOT)
        if (BluetoothAdapter.checkBluetoothAddress(mac)) prefs.mac = mac
        val key = etObAuthKey.text.toString().trim()
        if (runCatching { XiaomiCrypto.parseAuthKey(key) }.isSuccess) prefs.authKey = key
        prefs.musicEnabled = cbObMusic.isChecked
        prefs.callsEnabled = cbObCalls.isChecked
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

    private fun validateAndSaveAuthKey(raw: String): Boolean {
        return try {
            XiaomiCrypto.parseAuthKey(raw)
            prefs.authKey = raw.trim()
            tvObKeyValidation.text = "✓ Auth Key válida (32 hex) e salva!"
            tvObKeyValidation.setTextColor(0xFF9CA989.toInt())
            true
        } catch (e: Exception) {
            tvObKeyValidation.text = "⚠ ${e.message}"
            tvObKeyValidation.setTextColor(0xFFCEAB52.toInt())
            false
        }
    }

    private fun refreshAllStepIndicators() {
        // Step 0
        val bleOk = hasBlePerms()
        tvObBlePermStatus.text = if (bleOk) {
            "✓ Permissões Bluetooth & Notificações concedidas!"
        } else {
            "⚠ Toque abaixo para liberar Bluetooth (sem GPS) e notificações."
        }
        tvObBlePermStatus.setTextColor(if (bleOk) 0xFF9CA989.toInt() else 0xFFCEAB52.toInt())

        // Step 1
        val cdm = getSystemService(CompanionDeviceManager::class.java)
        val hasAssoc = cdm?.myAssociations?.isNotEmpty() == true
        btnObCompanion.text = if (hasAssoc) {
            "✓ Companion Watch associado (Android 16)"
        } else {
            "Associar como Companion Watch (Recomendado)"
        }
        val mac = etObMac.text.toString().trim().uppercase(Locale.ROOT)
        tvObMacStatus.text = if (BluetoothAdapter.checkBluetoothAddress(mac)) {
            "✓ Band selecionada: $mac"
        } else {
            "Nenhuma Band selecionada ainda."
        }

        // Step 2
        if (etObAuthKey.text.isNotEmpty()) validateAndSaveAuthKey(etObAuthKey.text.toString())
        updateLiveConnectionStatus()

        // Step 3
        val notifOk = Band9NotificationListener.isEnabled(this)
        tvObNotifStatus.text = if (notifOk) {
            "✓ Acesso a Notificações & Música: ATIVO"
        } else {
            "⚠ Acesso a Notificações: DESATIVADO (toque abaixo e ative 'Band 9 Companion')"
        }
        tvObNotifStatus.setTextColor(if (notifOk) 0xFF9CA989.toInt() else 0xFFCEAB52.toInt())
        btnObPickApps.text = "Escolher apps para notificar (${prefs.allowedPackages.size} selecionados)"
        val callOk = hasPerm(Manifest.permission.READ_PHONE_STATE) && hasPerm(Manifest.permission.ANSWER_PHONE_CALLS)
        btnObCallPerm.text = if (callOk) "✓ Permissões de Chamadas concedidas" else "Conceder permissões de Chamadas / Contatos"

        // Step 4
        tvObCityStatus.text = when {
            prefs.lastWeatherSummary.isNotBlank() -> "✓ ${prefs.lastWeatherSummary}"
            prefs.hasWeatherCity() -> "✓ Cidade configurada: ${prefs.weatherCity}"
            else -> "Opcional — você pode configurar depois."
        }
        tvObSummary.text = buildString {
            append("RESUMO DA CONFIGURAÇÃO\n")
            append("• Band MAC: ${prefs.mac.ifBlank { "(pendente)" }}\n")
            append("• Auth Key: ${if (runCatching { XiaomiCrypto.parseAuthKey(prefs.authKey) }.isSuccess) "✓ salva" else "(pendente)"}\n")
            append("• Companion OS: ${if (hasAssoc) "✓ ativo" else "modo autoConnect"}\n")
            append("• Notificações: ${if (notifOk) "✓ ${prefs.allowedPackages.size} apps" else "desativado"}\n")
            append("• Música: ${if (prefs.musicEnabled && notifOk) "✓ ativo" else "pendente"}\n")
            append("• Chamadas: ${if (prefs.callsEnabled && callOk) "✓ ativo" else "opcional"}\n")
            append("• Clima: ${if (prefs.hasWeatherCity()) "✓ ${prefs.weatherCity}" else "não configurado"}")
        }
    }

    private fun updateLiveConnectionStatus() {
        val s = service ?: return
        tvObTestResult.text = when (s.connectionState) {
            Band9BleClient.State.READY -> {
                val bat = if (s.batteryPercent >= 0) " · Bateria ${s.batteryPercent}%" else ""
                val fw = if (s.firmwareVersion.isNotBlank()) " · FW ${s.firmwareVersion}" else ""
                "✓ Conectada e autenticada com sucesso!$bat$fw"
            }
            Band9BleClient.State.CONNECTING -> "Conectando na Band 9 Active..."
            Band9BleClient.State.AUTHENTICATING -> "Autenticando com sua Auth Key..."
            Band9BleClient.State.WAITING_RECONNECT -> "Aguardando Band 9 Active por perto..."
            Band9BleClient.State.UPLOADING -> "Transferência em andamento..."
            Band9BleClient.State.DISCONNECTED -> if (s.stateDetail.isNotBlank()) "Status: ${s.stateDetail}" else "Pronto para testar conexão."
        }
    }

    private fun launchCompanionAssociation() {
        val cdm = getSystemService(CompanionDeviceManager::class.java) ?: return
        val bleFilter = BluetoothLeDeviceFilter.Builder()
            .setScanFilter(ScanFilter.Builder().setServiceUuid(ParcelUuid(Band9BleClient.SERVICE_UUID)).build())
            .build()
        val request = AssociationRequest.Builder()
            .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_WATCH)
            .addDeviceFilter(bleFilter)
            .addDeviceFilter(BluetoothLeDeviceFilter.Builder().build())
            .build()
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
                    toast("Companion: $error")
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
        refreshAllStepIndicators()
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
                    refreshAllStepIndicators()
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
        val query = etObCity.text.toString().trim()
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
                            refreshAllStepIndicators()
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

    private fun hasPerm(p: String): Boolean =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun hasBlePerms(): Boolean =
        hasPerm(Manifest.permission.BLUETOOTH_SCAN) && hasPerm(Manifest.permission.BLUETOOTH_CONNECT)

    private fun simpleWatcher(onChanged: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = onChanged(s?.toString().orEmpty())
        override fun afterTextChanged(s: Editable?) {}
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ---- Band9CompanionService.UiObserver ----
    override fun onServiceStateChanged() = refreshAllStepIndicators()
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
