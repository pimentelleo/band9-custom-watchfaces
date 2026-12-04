package com.pimentel.band9uploader

import android.Manifest
import android.app.TimePickerDialog
import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelUuid
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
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
import com.google.android.material.tabs.TabLayout
import com.pimentel.band9uploader.features.AppPrefs
import com.pimentel.band9uploader.features.WeatherClient
import com.pimentel.band9uploader.n69.N69Watchface
import com.pimentel.band9uploader.protocol.Band9BleClient
import com.pimentel.band9uploader.protocol.XiaomiProto
import com.pimentel.band9uploader.service.Band9CompanionService
import com.pimentel.band9uploader.service.Band9NotificationListener
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity(), Band9CompanionService.UiObserver {

    private lateinit var prefs: AppPrefs
    private var service: Band9CompanionService? = null
    private var serviceBound = false
    private val bgExecutor = Executors.newSingleThreadExecutor()

    // Header & tabs
    private lateinit var tvStatus: TextView
    private lateinit var tvBatteryBadge: TextView
    private lateinit var tabLayout: TabLayout
    private lateinit var tabViews: List<View>

    // Tab 0 — Home
    private lateinit var etMac: EditText
    private lateinit var etAuthKey: EditText
    private lateinit var cbBackground: CheckBox
    private lateinit var btnScan: Button
    private lateinit var btnConnect: Button
    private lateinit var btnDisconnect: Button
    private lateinit var btnCompanionAssociate: Button
    private lateinit var btnSyncFitness: Button
    private lateinit var tvFitnessStats: TextView
    private lateinit var btnSyncTime: Button
    private lateinit var btnFindBand: Button
    private lateinit var btnQuickWeather: Button
    private lateinit var btnRefreshBattery: Button
    private lateinit var tvMediaNow: TextView

    // Tab 1 — Features
    private lateinit var tvNotifPermStatus: TextView
    private lateinit var btnOpenNotifSettings: Button
    private lateinit var btnCallPerms: Button
    private lateinit var cbEnableNotifs: CheckBox
    private lateinit var btnPickApps: Button
    private lateinit var btnTestNotif: Button
    private lateinit var cbEnableCalls: CheckBox
    private lateinit var cbEnableMusic: CheckBox
    private lateinit var cbEnableWeather: CheckBox
    private lateinit var etWeatherCity: EditText
    private lateinit var btnSearchCity: Button
    private lateinit var tvWeatherSummary: TextView
    private lateinit var btnSendWeatherNow: Button
    private lateinit var btnAddAlarm: Button
    private lateinit var btnRefreshAlarms: Button
    private lateinit var containerAlarms: LinearLayout

    // Tab 2 — Watchfaces
    private lateinit var btnPickBin: Button
    private lateinit var tvBinInfo: TextView
    private lateinit var etFaceId: EditText
    private lateinit var btnRandomId: Button
    private lateinit var cbPatchId: CheckBox
    private lateinit var btnUpload: Button
    private lateinit var progressUpload: ProgressBar
    private lateinit var tvProgress: TextView
    private lateinit var btnRefreshFaces: Button
    private lateinit var containerFaces: LinearLayout

    // Tab 3 — Log
    private lateinit var tvLog: TextView
    private lateinit var scrollLog: ScrollView
    private lateinit var btnCopyLog: Button
    private lateinit var btnClearLog: Button

    private val scannedDevices = LinkedHashMap<String, Band9BleClient.DiscoveredDevice>()
    private var scanDialog: AlertDialog? = null
    private var scanDialogAdapter: ArrayAdapter<String>? = null
    private var displayedMacs: List<String> = emptyList()
    private var selectedWatchface: N69Watchface? = null

    private val serviceConn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val s = (binder as Band9CompanionService.LocalBinder).service()
            service = s
            serviceBound = true
            s.uiObserver = this@MainActivity
            tvLog.text = s.getLogText().let { if (it.isNotEmpty()) "$it\n" else "" }
            refreshAllUi()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service?.uiObserver = null
            service = null
            serviceBound = false
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val grantedCount = grants.values.count { it }
        toast("$grantedCount/${grants.size} permissões concedidas.")
        service?.refreshPermissionsDependentBridges()
        refreshPermissionStatus()
    }

    private val pickFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) loadWatchfaceFromUri(uri)
    }

    private val companionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val info = result.data?.getParcelableExtra(CompanionDeviceManager.EXTRA_ASSOCIATION, AssociationInfo::class.java)
            if (info != null) {
                onCompanionAssociated(info)
            } else {
                refreshCompanionStatus()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 15/16 Edge-to-Edge support
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        prefs = AppPrefs(this)

        bindViews()
        applyEdgeToEdgeInsets()
        setupTabs()
        hydrateSavedPrefs()
        setupListeners()
        refreshCompanionStatus()

        // Bind to Band9CompanionService (created on demand; stays alive only if user connects in bg mode)
        val svcIntent = Intent(this, Band9CompanionService::class.java)
        bindService(svcIntent, serviceConn, Context.BIND_AUTO_CREATE)
    }

    private fun applyEdgeToEdgeInsets() {
        val header = findViewById<View>(R.id.headerBar)
        val scroll = findViewById<View>(R.id.mainScroll)
        val headerTopOrig = header.paddingTop
        val scrollBottomOrig = scroll.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            header.setPadding(header.paddingLeft, headerTopOrig + bars.top, header.paddingRight, header.paddingBottom)
            scroll.setPadding(scroll.paddingLeft, scroll.paddingTop, scroll.paddingRight, scrollBottomOrig + bars.bottom)
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
        service?.refreshPermissionsDependentBridges()
        refreshAllUi()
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

    private fun bindViews() {
        tvStatus = findViewById(R.id.tvStatus)
        tvBatteryBadge = findViewById(R.id.tvBatteryBadge)
        tabLayout = findViewById(R.id.tabLayout)
        tabViews = listOf(
            findViewById(R.id.tabHome),
            findViewById(R.id.tabFeatures),
            findViewById(R.id.tabWatchfaces),
            findViewById(R.id.tabLog),
        )

        etMac = findViewById(R.id.etMac)
        etAuthKey = findViewById(R.id.etAuthKey)
        cbBackground = findViewById(R.id.cbBackground)
        btnScan = findViewById(R.id.btnScan)
        btnConnect = findViewById(R.id.btnConnect)
        btnDisconnect = findViewById(R.id.btnDisconnect)
        btnCompanionAssociate = findViewById(R.id.btnCompanionAssociate)
        btnSyncFitness = findViewById(R.id.btnSyncFitness)
        tvFitnessStats = findViewById(R.id.tvFitnessStats)
        btnSyncTime = findViewById(R.id.btnSyncTime)
        btnFindBand = findViewById(R.id.btnFindBand)
        btnQuickWeather = findViewById(R.id.btnQuickWeather)
        btnRefreshBattery = findViewById(R.id.btnRefreshBattery)
        tvMediaNow = findViewById(R.id.tvMediaNow)

        tvNotifPermStatus = findViewById(R.id.tvNotifPermStatus)
        btnOpenNotifSettings = findViewById(R.id.btnOpenNotifSettings)
        btnCallPerms = findViewById(R.id.btnCallPerms)
        cbEnableNotifs = findViewById(R.id.cbEnableNotifs)
        btnPickApps = findViewById(R.id.btnPickApps)
        btnTestNotif = findViewById(R.id.btnTestNotif)
        cbEnableCalls = findViewById(R.id.cbEnableCalls)
        cbEnableMusic = findViewById(R.id.cbEnableMusic)
        cbEnableWeather = findViewById(R.id.cbEnableWeather)
        etWeatherCity = findViewById(R.id.etWeatherCity)
        btnSearchCity = findViewById(R.id.btnSearchCity)
        tvWeatherSummary = findViewById(R.id.tvWeatherSummary)
        btnSendWeatherNow = findViewById(R.id.btnSendWeatherNow)
        btnAddAlarm = findViewById(R.id.btnAddAlarm)
        btnRefreshAlarms = findViewById(R.id.btnRefreshAlarms)
        containerAlarms = findViewById(R.id.containerAlarms)

        btnPickBin = findViewById(R.id.btnPickBin)
        tvBinInfo = findViewById(R.id.tvBinInfo)
        etFaceId = findViewById(R.id.etFaceId)
        btnRandomId = findViewById(R.id.btnRandomId)
        cbPatchId = findViewById(R.id.cbPatchId)
        btnUpload = findViewById(R.id.btnUpload)
        progressUpload = findViewById(R.id.progressUpload)
        tvProgress = findViewById(R.id.tvProgress)
        btnRefreshFaces = findViewById(R.id.btnRefreshFaces)
        containerFaces = findViewById(R.id.containerFaces)

        tvLog = findViewById(R.id.tvLog)
        scrollLog = findViewById(R.id.scrollLog)
        btnCopyLog = findViewById(R.id.btnCopyLog)
        btnClearLog = findViewById(R.id.btnClearLog)
    }

    private fun setupTabs() {
        listOf("Início", "Recursos", "Faces", "Log").forEach { title ->
            tabLayout.addTab(tabLayout.newTab().setText(title))
        }
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                tabViews.forEachIndexed { idx, v -> v.visibility = if (idx == tab.position) View.VISIBLE else View.GONE }
            }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
    }

    private fun hydrateSavedPrefs() {
        etMac.setText(prefs.mac)
        etAuthKey.setText(prefs.authKey)
        cbBackground.isChecked = prefs.backgroundServiceEnabled
        cbEnableNotifs.isChecked = prefs.notificationsEnabled
        cbEnableCalls.isChecked = prefs.callsEnabled
        cbEnableMusic.isChecked = prefs.musicEnabled
        cbEnableWeather.isChecked = prefs.weatherEnabled
        etWeatherCity.setText(prefs.weatherCity)
        updatePickAppsLabel()
        updateWeatherLabel()
    }

    private fun setupListeners() {
        // Tab 0 — Home
        cbBackground.setOnCheckedChangeListener { _, checked -> prefs.backgroundServiceEnabled = checked }

        btnScan.setOnClickListener {
            if (!ensureBlePermissions()) return@setOnClickListener
            val svc = service ?: return@setOnClickListener
            scannedDevices.clear()
            showScanDialog()
            svc.bleClient.startScan(showAllBle = false)
        }

        btnConnect.setOnClickListener {
            if (!ensureBlePermissions()) return@setOnClickListener
            val svc = service ?: return@setOnClickListener
            prefs.backgroundServiceEnabled = cbBackground.isChecked
            svc.startForegroundAndConnect(etMac.text.toString().trim(), etAuthKey.text.toString().trim())
        }

        btnDisconnect.setOnClickListener {
            service?.disconnectAndStopForeground()
        }

        btnCompanionAssociate.setOnClickListener {
            if (!ensureBlePermissions()) return@setOnClickListener
            associateCompanionWatch()
        }

        btnSyncFitness.setOnClickListener { service?.bleClient?.requestBasicFitness() }
        btnSyncTime.setOnClickListener { service?.bleClient?.syncTime() }
        btnFindBand.setOnClickListener { service?.bleClient?.findBand(true) }
        btnQuickWeather.setOnClickListener { service?.refreshWeatherNow(forceNetwork = true) }
        btnRefreshBattery.setOnClickListener { service?.bleClient?.requestBatteryAndInfo() }

        // Tab 1 — Features
        btnOpenNotifSettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        btnCallPerms.setOnClickListener { requestCallPermissions() }

        cbEnableNotifs.setOnCheckedChangeListener { _, checked -> prefs.notificationsEnabled = checked }
        cbEnableCalls.setOnCheckedChangeListener { _, checked ->
            prefs.callsEnabled = checked
            if (checked) requestCallPermissions()
        }
        cbEnableMusic.setOnCheckedChangeListener { _, checked ->
            prefs.musicEnabled = checked
            if (checked) service?.refreshPermissionsDependentBridges()
        }
        cbEnableWeather.setOnCheckedChangeListener { _, checked -> prefs.weatherEnabled = checked }

        btnPickApps.setOnClickListener { showAppFilterDialog() }

        btnTestNotif.setOnClickListener {
            val svc = service ?: return@setOnClickListener
            if (!svc.bleClient.isAuthenticated) {
                toast("Conecte na Band 9 Active primeiro.")
                return@setOnClickListener
            }
            svc.bleClient.sendNotification(
                uid = 9991,
                packageName = packageName,
                appName = "Band 9 Companion",
                title = "Teste de Notificação",
                text = "Se você leu isso no pulso, o filtro está funcionando!",
                whenMs = System.currentTimeMillis(),
                key = null,
            )
        }

        btnSearchCity.setOnClickListener { searchWeatherCity() }
        btnSendWeatherNow.setOnClickListener { service?.refreshWeatherNow(forceNetwork = true) }

        btnAddAlarm.setOnClickListener { showAddAlarmDialog() }
        btnRefreshAlarms.setOnClickListener { service?.bleClient?.requestAlarms() }

        // Tab 2 — Watchfaces
        btnPickBin.setOnClickListener { pickFileLauncher.launch(arrayOf("*/*")) }

        btnRandomId.setOnClickListener {
            etFaceId.setText((200_000L..999_999L).random().toString())
            cbPatchId.isChecked = true
        }

        btnUpload.setOnClickListener {
            val svc = service ?: return@setOnClickListener
            val wf = selectedWatchface ?: run {
                toast("Selecione um arquivo .bin primeiro.")
                return@setOnClickListener
            }
            val desiredId = etFaceId.text.toString().trim().toLongOrNull() ?: wf.faceId
            val bytesToSend = if (cbPatchId.isChecked && wf.format == N69Watchface.Format.N69_CDAB3412) {
                wf.withPatchedIdentity(desiredId)
            } else {
                wf.bytes
            }
            svc.bleClient.startWatchfaceUpload(desiredId.toString(), bytesToSend)
        }

        btnRefreshFaces.setOnClickListener { service?.bleClient?.requestWatchfaceList() }

        // Tab 3 — Log
        btnCopyLog.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Band9 Companion Log", tvLog.text.toString()))
            toast("Log copiado!")
        }
        btnClearLog.setOnClickListener {
            service?.clearLogs()
            tvLog.text = ""
        }
    }

    // =========================================================================
    // Dialogs — App Notification Filter, Weather City, New Alarm, BLE Scan
    // =========================================================================
    private fun showAppFilterDialog() {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = packageManager.queryIntentActivities(launcherIntent, 0)
        data class AppEntry(val label: String, val pkg: String)

        val allApps = resolved
            .mapNotNull { it.activityInfo?.packageName?.let { p -> AppEntry(it.loadLabel(packageManager).toString(), p) } }
            .filter { it.pkg != packageName }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }

        val selected = prefs.allowedPackages.toMutableSet()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 16, 32, 8)
        }
        val searchBox = EditText(this).apply { hint = "Filtrar por nome ou pacote..." }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 820)
        }
        val listLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listLayout)
        root.addView(searchBox)
        root.addView(scroll)

        fun renderList(query: String) {
            listLayout.removeAllViews()
            val q = query.trim().lowercase()
            val filtered = allApps
                .filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) }
                .sortedWith(compareByDescending<AppEntry> { selected.contains(it.pkg) }.thenBy { it.label.lowercase() })
            for (app in filtered) {
                val cb = CheckBox(this).apply {
                    text = "${app.label}\n${app.pkg}"
                    isChecked = selected.contains(app.pkg)
                    setOnCheckedChangeListener { _, isChecked ->
                        if (isChecked) selected.add(app.pkg) else selected.remove(app.pkg)
                    }
                }
                listLayout.addView(cb)
            }
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderList(s?.toString().orEmpty())
            override fun afterTextChanged(s: Editable?) {}
        })
        renderList("")

        AlertDialog.Builder(this)
            .setTitle("Apps permitidos (${allApps.size} encontrados)")
            .setView(root)
            .setPositiveButton("Salvar") { _, _ ->
                prefs.allowedPackages = selected
                updatePickAppsLabel()
                toast("${selected.size} apps salvos no filtro.")
            }
            .setNeutralButton("Limpar todos") { _, _ ->
                prefs.allowedPackages = emptySet()
                updatePickAppsLabel()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun searchWeatherCity() {
        val query = etWeatherCity.text.toString().trim()
        if (query.length < 2) {
            toast("Digite o nome da cidade.")
            return
        }
        btnSearchCity.isEnabled = false
        bgExecutor.execute {
            try {
                val cities = WeatherClient.searchCities(query)
                runOnUiThread {
                    btnSearchCity.isEnabled = true
                    if (cities.isEmpty()) {
                        toast("Nenhuma cidade encontrada para '$query'.")
                        return@runOnUiThread
                    }
                    val names = cities.map { it.displayName }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle("Selecione sua cidade")
                        .setItems(names) { _, which ->
                            val c = cities[which]
                            prefs.weatherCity = c.name
                            prefs.weatherLat = c.lat
                            prefs.weatherLon = c.lon
                            prefs.weatherEnabled = true
                            cbEnableWeather.isChecked = true
                            etWeatherCity.setText(c.name)
                            updateWeatherLabel()
                            service?.refreshWeatherNow(forceNetwork = true)
                        }
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    btnSearchCity.isEnabled = true
                    toast("Erro ao buscar cidade: ${e.message}")
                }
            }
        }
    }

    private fun showAddAlarmDialog() {
        val svc = service ?: return
        if (!svc.bleClient.isAuthenticated) {
            toast("Conecte na Band 9 Active primeiro.")
            return
        }
        TimePickerDialog(this, { _, hour, minute ->
            val modes = arrayOf("Uma vez", "Todos os dias", "Segunda a Sexta")
            val modeValues = intArrayOf(0, 1, 4)
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(40, 20, 40, 10)
            }
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, modes)
            }
            val etLabel = EditText(this).apply { hint = "Rótulo opcional (ex: Acordar)" }
            container.addView(spinner)
            container.addView(etLabel)

            AlertDialog.Builder(this)
                .setTitle("Novo Alarme %02d:%02d".format(hour, minute))
                .setView(container)
                .setPositiveButton("Salvar na Band") { _, _ ->
                    val mode = modeValues[spinner.selectedItemPosition]
                    val weekDays = if (mode == 4) 0x1F else 0
                    svc.bleClient.addAlarm(hour, minute, mode, weekDays, true, etLabel.text.toString().trim())
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }, 7, 0, true).show()
    }

    private fun sortedDevices(): List<Band9BleClient.DiscoveredDevice> =
        scannedDevices.values.sortedWith(
            compareByDescending<Band9BleClient.DiscoveredDevice> { it.isXiaomi }
                .thenByDescending { it.sourceTag == "Conectado agora" }
                .thenByDescending { it.sourceTag == "Pareado no Android" }
                .thenByDescending { it.rssi }
        )

    private fun refreshScanDialogList() {
        val adapter = scanDialogAdapter ?: return
        val sorted = sortedDevices()
        displayedMacs = sorted.map { it.address }
        adapter.clear()
        if (sorted.isEmpty()) {
            adapter.add("Procurando Band 9 Active...\n(Se conectada em outro app, desconecte primeiro)")
        } else {
            for (d in sorted) {
                val star = if (d.isXiaomi) "★ " else ""
                val rssiStr = if (d.rssi < -1) " · ${d.rssi} dBm" else ""
                adapter.add("$star${d.name}  [${d.sourceTag}]\n${d.address}$rssiStr")
            }
        }
        adapter.notifyDataSetChanged()
    }

    private fun showScanDialog() {
        scanDialog?.dismiss()
        val adapter = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf())
        scanDialogAdapter = adapter
        refreshScanDialogList()

        scanDialog = AlertDialog.Builder(this)
            .setTitle("Escolher Band 9 Active")
            .setAdapter(adapter) { _, which ->
                if (which in displayedMacs.indices) {
                    val chosenMac = displayedMacs[which]
                    etMac.setText(chosenMac)
                    prefs.mac = chosenMac
                    service?.bleClient?.stopScan()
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

    // =========================================================================
    // Watchface File Loading & Permissions
    // =========================================================================
    private fun loadWatchfaceFromUri(uri: Uri) {
        try {
            val name = queryFileName(uri) ?: "watchface.bin"
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Não foi possível ler o arquivo.")
            val wf = N69Watchface.parse(name, bytes)
            selectedWatchface = wf
            val fmt = when (wf.format) {
                N69Watchface.Format.N69_CDAB3412 -> "Band 9 Active N69 (CD AB 34 12) ✓"
                N69Watchface.Format.V2_5AA53412 -> "Xiaomi V2 (5A A5 34 12) ⚠"
                N69Watchface.Format.UNKNOWN -> "Formato desconhecido ⚠"
            }
            tvBinInfo.text = "$name (${bytes.size} bytes)\nFormato: $fmt\nNome interno: ${wf.embeddedName} · ID: ${wf.faceId}"
            etFaceId.setText(wf.faceId.toString())
            refreshAllUi()
        } catch (e: Exception) {
            toast("Erro ao abrir arquivo: ${e.message}")
        }
    }

    private fun queryFileName(uri: Uri): String? {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) return c.getString(idx)
        }
        return uri.lastPathSegment
    }

    private fun ensureBlePermissions(): Boolean {
        val needed = mutableListOf<String>()
        if (!hasPerm(Manifest.permission.BLUETOOTH_SCAN)) needed.add(Manifest.permission.BLUETOOTH_SCAN)
        if (!hasPerm(Manifest.permission.BLUETOOTH_CONNECT)) needed.add(Manifest.permission.BLUETOOTH_CONNECT)
        if (!hasPerm(Manifest.permission.POST_NOTIFICATIONS)) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
            return false
        }
        return true
    }

    private fun associateCompanionWatch() {
        val cdm = getSystemService(CompanionDeviceManager::class.java) ?: run {
            toast("CompanionDeviceManager indisponível neste aparelho.")
            return
        }
        val bleFilter = BluetoothLeDeviceFilter.Builder()
            .setScanFilter(ScanFilter.Builder().setServiceUuid(ParcelUuid(Band9BleClient.SERVICE_UUID)).build())
            .build()
        val request = AssociationRequest.Builder()
            .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_WATCH)
            .addDeviceFilter(bleFilter)
            .addDeviceFilter(BluetoothLeDeviceFilter.Builder().build())
            .build()

        service?.onLog("Abrindo pareamento nativo CompanionDeviceManager (WATCH)...")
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
                    service?.onLog("Companion falhou: $error")
                    toast("Companion: $error")
                }
            },
        )
    }

    private fun onCompanionAssociated(info: AssociationInfo) {
        val mac = info.deviceMacAddress?.toString()?.uppercase()
        if (!mac.isNullOrBlank()) {
            etMac.setText(mac)
            prefs.mac = mac
        }
        startObservingCompanionPresence(info)
        refreshCompanionStatus()
        toast("Band associada ao Android Companion ✓")
    }

    private fun startObservingCompanionPresence(info: AssociationInfo) {
        val cdm = getSystemService(CompanionDeviceManager::class.java) ?: return
        try {
            if (Build.VERSION.SDK_INT >= 36) {
                val req = ObservingDevicePresenceRequest.Builder()
                    .setAssociationId(info.id)
                    .build()
                cdm.startObservingDevicePresence(req)
                service?.onLog("Android 16: presença BLE ativa via ObservingDevicePresenceRequest (id=${info.id}).")
            } else {
                val mac = info.deviceMacAddress?.toString() ?: return
                @Suppress("DEPRECATION")
                cdm.startObservingDevicePresence(mac)
                service?.onLog("Companion: observação de presença ativa para $mac.")
            }
        } catch (e: Exception) {
            service?.onLog("Aviso presença Companion: ${e.message}")
        }
    }

    private fun refreshCompanionStatus() {
        val cdm = getSystemService(CompanionDeviceManager::class.java) ?: return
        val assocs = cdm.myAssociations
        if (assocs.isNotEmpty()) {
            val first = assocs.first()
            btnCompanionAssociate.text = "✓ Companion Watch ativo (${first.displayName ?: first.deviceMacAddress ?: "OK"})"
            startObservingCompanionPresence(first)
        } else {
            btnCompanionAssociate.text = "Associar como Companion Watch (Android 16)"
        }
    }

    private fun requestCallPermissions() {
        val perms = listOf(
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.ANSWER_PHONE_CALLS,
        )
        val missing = perms.filterNot { hasPerm(it) }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        } else {
            toast("Permissões de chamadas já concedidas ✓")
        }
    }

    private fun hasPerm(p: String): Boolean =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    // =========================================================================
    // UI Hydration
    // =========================================================================
    private fun refreshPermissionStatus() {
        val notifOk = Band9NotificationListener.isEnabled(this)
        val callOk = hasPerm(Manifest.permission.READ_PHONE_STATE)
        tvNotifPermStatus.text = buildString {
            append(if (notifOk) "✓ Acesso a Notificações & Música: ATIVO\n" else "⚠ Acesso a Notificações & Música: DESATIVADO (toque em Acesso Notif.)\n")
            append(if (callOk) "✓ Chamadas: ATIVO" else "○ Chamadas: opcional (toque em Perm. Chamadas)")
        }
    }

    private fun updatePickAppsLabel() {
        btnPickApps.text = "Escolher aplicativos (${prefs.allowedPackages.size})"
    }

    private fun updateWeatherLabel() {
        tvWeatherSummary.text = when {
            prefs.lastWeatherSummary.isNotBlank() -> prefs.lastWeatherSummary
            prefs.hasWeatherCity() -> "Cidade salva: ${prefs.weatherCity} (toque em Atualizar)"
            else -> "Nenhuma cidade definida."
        }
    }

    private fun refreshAllUi() {
        val s = service
        val state = s?.connectionState ?: Band9BleClient.State.DISCONNECTED
        val detail = s?.stateDetail.orEmpty()
        val ready = state == Band9BleClient.State.READY
        val busy = state == Band9BleClient.State.CONNECTING ||
            state == Band9BleClient.State.AUTHENTICATING ||
            state == Band9BleClient.State.UPLOADING

        val stateLabel = when (state) {
            Band9BleClient.State.DISCONNECTED -> "Desconectada"
            Band9BleClient.State.WAITING_RECONNECT -> "Aguardando pulseira (modo passivo)"
            Band9BleClient.State.CONNECTING -> "Conectando..."
            Band9BleClient.State.AUTHENTICATING -> "Autenticando..."
            Band9BleClient.State.READY -> "Conectada ✓"
            Band9BleClient.State.UPLOADING -> "Enviando watchface..."
        }
        val fwInfo = if (!s?.firmwareVersion.isNullOrBlank()) " · FW ${s?.firmwareVersion}" else ""
        tvStatus.text = "$stateLabel${if (detail.isNotBlank() && !ready) " · $detail" else ""}$fwInfo"

        val bat = s?.batteryPercent ?: -1
        val charge = if (s?.batteryChargeStatus == 1) " ⚡" else ""
        tvBatteryBadge.text = if (bat >= 0) "🔋 $bat%$charge" else "🔋 --%"

        btnConnect.isEnabled = state == Band9BleClient.State.DISCONNECTED || state == Band9BleClient.State.WAITING_RECONNECT
        btnDisconnect.isEnabled = state != Band9BleClient.State.DISCONNECTED
        btnScan.isEnabled = !busy
        btnSyncFitness.isEnabled = ready
        btnSyncTime.isEnabled = ready
        btnFindBand.isEnabled = ready
        btnQuickWeather.isEnabled = ready && prefs.hasWeatherCity()
        btnRefreshBattery.isEnabled = ready
        btnUpload.isEnabled = ready && selectedWatchface != null
        btnRefreshFaces.isEnabled = ready
        btnAddAlarm.isEnabled = ready
        btnRefreshAlarms.isEnabled = ready

        s?.lastFitness?.let { f ->
            tvFitnessStats.text = "Passos: ${f.steps}  ·  Kcal: ${f.calories}\nDistância: ${f.distanceMeters} m  ·  BPM: ${if (f.heartRate > 0) "${f.heartRate} bpm" else "--"}"
        }

        s?.lastMedia?.let { m ->
            tvMediaNow.text = if (m.state == XiaomiProto.MEDIA_STATE_NONE || m.title.isBlank()) {
                "Nenhuma música tocando agora (vol ${m.volumePercent}%)."
            } else {
                val icon = if (m.state == XiaomiProto.MEDIA_STATE_PLAYING) "▶" else "⏸"
                "$icon ${m.title}\n${m.artist.ifBlank { m.playerName }} · Vol ${m.volumePercent}%"
            }
        }

        updateWeatherLabel()
        renderAlarms(s?.installedAlarms.orEmpty())
        renderWatchfaces(s?.installedWatchfaces.orEmpty())
    }

    private fun renderAlarms(alarms: List<XiaomiProto.BandAlarm>) {
        containerAlarms.removeAllViews()
        if (alarms.isEmpty()) {
            containerAlarms.addView(TextView(this).apply {
                text = "Nenhum alarme listado (conecte e toque em Ler)."
                setTextColor(0xFF9CA989.toInt())
                textSize = 12f
            })
            return
        }
        for (a in alarms) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 6, 0, 6)
            }
            val modeText = when (a.mode) {
                0 -> "Uma vez"
                1 -> "Todos os dias"
                4 -> "Seg–Sex"
                else -> "Personalizado"
            }
            val cb = CheckBox(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = "%02d:%02d  %s%s".format(a.hour, a.minute, modeText, if (a.label.isNotBlank()) " · ${a.label}" else "")
                isChecked = a.enabled
                setTextColor(0xFFE6ECE2.toInt())
                setOnCheckedChangeListener { _, checked ->
                    service?.bleClient?.updateAlarm(a.copy(enabled = checked))
                }
            }
            val btnDel = Button(this).apply {
                text = "Del"
                setOnClickListener { service?.bleClient?.deleteAlarm(a.id) }
            }
            row.addView(cb)
            row.addView(btnDel)
            containerAlarms.addView(row)
        }
    }

    private fun renderWatchfaces(items: List<XiaomiProto.InstalledWatchface>) {
        containerFaces.removeAllViews()
        if (items.isEmpty()) {
            containerFaces.addView(TextView(this).apply {
                text = "Nenhuma watchface listada."
                setTextColor(0xFF9CA989.toInt())
                textSize = 12f
            })
            return
        }
        for (wf in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 6, 0, 6)
            }
            val info = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                val badge = if (wf.isCurrent) " ★ ATIVA" else ""
                text = "${wf.name.ifBlank { "(Sem nome)" }}$badge\nID: ${wf.id}"
                setTextColor(0xFFE6ECE2.toInt())
                textSize = 13f
            }
            val btnUse = Button(this).apply {
                text = "Usar"
                isEnabled = !wf.isCurrent
                setOnClickListener { service?.bleClient?.activateWatchface(wf.id) }
            }
            row.addView(info)
            row.addView(btnUse)
            if (wf.canRemove && !wf.isCurrent) {
                row.addView(Button(this).apply {
                    text = "Del"
                    setOnClickListener { service?.bleClient?.deleteWatchface(wf.id) }
                })
            }
            containerFaces.addView(row)
        }
    }

    // =========================================================================
    // Band9CompanionService.UiObserver
    // =========================================================================
    override fun onServiceStateChanged() = refreshAllUi()

    override fun onLogAppended(line: String) {
        tvLog.append("$line\n")
        scrollLog.post { scrollLog.fullScroll(View.FOCUS_DOWN) }
    }

    override fun onDeviceFound(device: Band9BleClient.DiscoveredDevice) {
        val prev = scannedDevices[device.address]
        val merged = if (prev == null) {
            device
        } else {
            val betterName = if (!device.name.startsWith("(") && !device.name.startsWith("Dispositivo ")) device.name else prev.name
            val betterTag = when {
                prev.sourceTag == "Conectado agora" || device.sourceTag == "Conectado agora" -> "Conectado agora"
                prev.sourceTag == "Pareado no Android" || device.sourceTag == "Pareado no Android" -> "Pareado no Android"
                prev.isXiaomi || device.isXiaomi -> "Xiaomi BLE"
                else -> device.sourceTag
            }
            val betterRssi = if (device.rssi < -1) device.rssi else prev.rssi
            Band9BleClient.DiscoveredDevice(betterName, device.address, betterRssi, prev.isXiaomi || device.isXiaomi, betterTag)
        }
        scannedDevices[device.address] = merged
        if (scanDialog?.isShowing == true) refreshScanDialogList()
    }

    override fun onUploadProgress(percent: Int, detail: String) {
        progressUpload.progress = percent.coerceIn(0, 100)
        tvProgress.text = "$percent% · $detail"
    }

    override fun onUploadFinished(success: Boolean, message: String) {
        tvProgress.text = message
        toast(message)
        refreshAllUi()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
