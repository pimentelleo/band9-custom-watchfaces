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
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.pimentel.band9uploader.features.AppPickerDialog
import com.pimentel.band9uploader.features.AppPrefs
import com.pimentel.band9uploader.features.ChronoDialogs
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
    private val titleRes = listOf(
        R.string.ob_title_0,
        R.string.ob_title_1,
        R.string.ob_title_2,
        R.string.ob_title_3,
    )
    private val subtitleRes = listOf(
        R.string.ob_sub_0,
        R.string.ob_sub_1,
        R.string.ob_sub_2,
        R.string.ob_sub_3,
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
    private var devicePickerHandle: ChronoDialogs.DevicePickerHandle? = null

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
                ChronoDialogs.showMessage(
                    context = this,
                    title = getString(R.string.ob_perm_blocked_title),
                    message = getString(R.string.ob_perm_blocked_msg),
                    positiveLabel = getString(R.string.common_open_settings),
                    onPositive = { openAppSettings() },
                    negativeLabel = getString(R.string.common_not_now),
                )
            } else {
                toast(getString(R.string.ob_perm_pending_toast))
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
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)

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
        devicePickerHandle?.dismiss()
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
                toast(getString(R.string.ob_bt_first_toast))
                showStep(0)
                return@setOnClickListener
            }
            launchCompanionAssociation()
        }

        btnObScan.setOnClickListener {
            if (!hasBlePerms()) {
                toast(getString(R.string.ob_bt_first_toast))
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
                toast(getString(R.string.ob_clipboard_empty))
            } else {
                etObAuthKey.setText(pasted)
                if (isValidAuthKey(pasted)) {
                    prefs.authKey = pasted
                    toast(getString(R.string.ob_key_pasted_ok))
                } else {
                    toast(getString(R.string.ob_key_pasted_invalid))
                }
                refreshAllIndicators()
            }
        }

        btnObKeyHelp.setOnClickListener {
            ChronoDialogs.showAuthKeyGuide(this)
        }

        btnObTestConnect.setOnClickListener {
            val mac = etObMac.text?.toString()?.trim()?.uppercase(Locale.ROOT).orEmpty()
            val key = etObAuthKey.text?.toString()?.trim().orEmpty()
            if (!BluetoothAdapter.checkBluetoothAddress(mac)) {
                toast(getString(R.string.ob_pick_band_first))
                return@setOnClickListener
            }
            if (!isValidAuthKey(key)) {
                toast(getString(R.string.ob_enter_valid_key))
                return@setOnClickListener
            }
            prefs.mac = mac
            prefs.authKey = key
            prefs.backgroundServiceEnabled = true
            tvObTestResult.text = getString(R.string.ob_testing_connect)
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
                toast(getString(R.string.main_calls_already_granted))
            }
        }

        // Step 3 — Weather
        btnObSearchCity.setOnClickListener { searchWeatherCity() }
    }

    private fun showStep(index: Int) {
        step = index.coerceIn(0, stepContainers.lastIndex)
        tvObStep.text = getString(R.string.ob_step_fmt, step + 1, stepContainers.size)
        tvObTitle.text = getString(titleRes[step])
        tvObSubtitle.text = getString(subtitleRes[step])
        obProgress.progress = step + 1
        stepContainers.forEachIndexed { idx, v -> v.visibility = if (idx == step) View.VISIBLE else View.GONE }
        btnObBack.visibility = if (step == 0) View.INVISIBLE else View.VISIBLE
        btnObNext.text = getString(if (step == stepContainers.lastIndex) R.string.ob_btn_finish else R.string.common_continue)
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
            BadgeKind.OK -> 0xFF153021.toInt() to 0xFF5CE08C.toInt()
            BadgeKind.PENDING -> 0xFF332713.toInt() to 0xFFF5C156.toInt()
            BadgeKind.NEUTRAL -> 0xFF1D242C.toInt() to 0xFF8E9BA8.toInt()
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

        setBadge(badgePermBt, getString(if (btPermOk) R.string.ob_badge_granted else R.string.common_pending), if (btPermOk) BadgeKind.OK else BadgeKind.PENDING)
        setBadge(badgeBtRadio, getString(if (btRadioOk) R.string.ob_badge_on else R.string.common_off), if (btRadioOk) BadgeKind.OK else BadgeKind.PENDING)
        setBadge(badgePermNotif, getString(if (notifPermOk) R.string.ob_badge_granted else R.string.common_pending), if (notifPermOk) BadgeKind.OK else BadgeKind.PENDING)

        when {
            !btPermOk && !notifPermOk -> {
                btnObRequestMissingPerms.text = getString(R.string.ob_btn_grant_bt_notif)
                btnObRequestMissingPerms.isEnabled = true
            }
            !btPermOk -> {
                btnObRequestMissingPerms.text = getString(R.string.ob_btn_grant_bt)
                btnObRequestMissingPerms.isEnabled = true
            }
            !notifPermOk -> {
                btnObRequestMissingPerms.text = getString(R.string.ob_btn_grant_notif)
                btnObRequestMissingPerms.isEnabled = true
            }
            !btRadioOk -> {
                btnObRequestMissingPerms.text = getString(R.string.ob_btn_enable_bt)
                btnObRequestMissingPerms.isEnabled = true
            }
            else -> {
                btnObRequestMissingPerms.text = getString(R.string.ob_btn_all_perms_ok)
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
                macOk -> getString(R.string.ob_badge_selected)
                else -> getString(R.string.common_pending)
            },
            if (macOk) BadgeKind.OK else BadgeKind.PENDING,
        )
        btnObCompanion.text = getString(if (hasAssoc) R.string.ob_companion_done_btn else R.string.main_btn_companion_assoc)

        setBadge(badgeObKey, getString(if (keyOk) R.string.ob_badge_valid else R.string.common_pending), if (keyOk) BadgeKind.OK else BadgeKind.PENDING)
        btnObTestConnect.isEnabled = macOk && keyOk

        val s = service
        if (s != null) {
            when (s.connectionState) {
                Band9BleClient.State.READY -> {
                    val bat = if (s.batteryPercent >= 0) getString(R.string.ob_test_battery_tag, s.batteryPercent) else ""
                    val fw = if (s.firmwareVersion.isNotBlank()) " · FW ${s.firmwareVersion}" else ""
                    tvObTestResult.text = getString(R.string.ob_test_connected, bat, fw)
                    tvObTestResult.setTextColor(0xFF4ADE80.toInt())
                    cardObTest.strokeColor = 0xFF2D6A44.toInt()
                }
                Band9BleClient.State.CONNECTING -> {
                    tvObTestResult.text = getString(R.string.ob_test_connecting)
                    tvObTestResult.setTextColor(0xFFFBBF24.toInt())
                }
                Band9BleClient.State.AUTHENTICATING -> {
                    tvObTestResult.text = getString(R.string.ob_test_auth)
                    tvObTestResult.setTextColor(0xFFFBBF24.toInt())
                }
                else -> {
                    tvObTestResult.text = when {
                        s.stateDetail.isNotBlank() -> s.stateDetail
                        macOk && keyOk -> getString(R.string.ob_test_ready_hint)
                        else -> getString(R.string.ob_test_result_default)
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
            getString(if (notifListenerOk) R.string.ob_badge_active else R.string.common_pending),
            if (notifListenerOk) BadgeKind.OK else BadgeKind.PENDING,
        )
        btnObOpenNotifAccess.text = getString(if (notifListenerOk) R.string.ob_notif_access_active_btn else R.string.ob_btn_open_notif_access)
        btnObPickApps.text = getString(R.string.ob_pick_apps_count_btn, prefs.allowedPackages.size)

        val callsOk = callPermissions().all { hasPerm(it) }
        setBadge(
            badgeObCalls,
            getString(if (callsOk) R.string.ob_badge_active else R.string.common_optional),
            if (callsOk) BadgeKind.OK else BadgeKind.NEUTRAL,
        )
        btnObCallPerm.text = getString(if (callsOk) R.string.ob_calls_granted_btn else R.string.ob_btn_call_perm)

        // --- Step 3: Weather & Final Summary ---
        val weatherOk = prefs.hasWeatherCity()
        setBadge(
            badgeObWeather,
            if (weatherOk) "✓ ${prefs.weatherCity}" else getString(R.string.common_optional),
            if (weatherOk) BadgeKind.OK else BadgeKind.NEUTRAL,
        )
        tvObCityStatus.text = when {
            prefs.lastWeatherSummary.isNotBlank() -> "✓ ${prefs.lastWeatherSummary}"
            weatherOk -> getString(R.string.ob_city_saved, prefs.weatherCity)
            else -> getString(R.string.ob_city_status_default)
        }

        tvObSummary.text = buildString {
            append(getString(R.string.ob_summary_header)).append("\n")
            append(getString(R.string.ob_summary_perms, if (btPermOk && notifPermOk) "✓" else "○")).append("\n")
            append(getString(R.string.ob_summary_band, if (macOk) "✓" else "○", mac.ifBlank { getString(R.string.ob_summary_not_selected) })).append("\n")
            append(getString(R.string.ob_summary_key, if (keyOk) "✓" else "○", getString(if (keyOk) R.string.ob_summary_key_saved else R.string.ob_summary_key_pending))).append("\n")
            append(getString(R.string.ob_summary_companion, if (hasAssoc) "✓" else "○", getString(if (hasAssoc) R.string.ob_summary_companion_on else R.string.ob_summary_companion_auto))).append("\n")
            append(getString(R.string.ob_summary_notifs, if (notifListenerOk) "✓" else "○", prefs.allowedPackages.size)).append("\n")
            append(getString(R.string.ob_summary_calls, if (callsOk && prefs.callsEnabled) "✓" else "○", getString(if (callsOk && prefs.callsEnabled) R.string.ob_summary_companion_on else R.string.ob_summary_optional))).append("\n")
            append(getString(R.string.ob_summary_weather, if (weatherOk) "✓" else "○", if (weatherOk) prefs.weatherCity else getString(R.string.ob_summary_not_configured)))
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
        toast(getString(R.string.main_cdm_associated))
    }

    private fun sortedDevices(): List<Band9BleClient.DiscoveredDevice> =
        scannedDevices.values.sortedWith(
            compareByDescending<Band9BleClient.DiscoveredDevice> { it.isXiaomi }
                .thenByDescending { it.sourceTag == "Conectado agora" }
                .thenByDescending { it.sourceTag == "Pareado no Android" }
                .thenByDescending { it.rssi }
        )

    private fun showScanDialog() {
        devicePickerHandle?.dismiss()
        devicePickerHandle = ChronoDialogs.showDevicePicker(
            context = this,
            initialDevices = sortedDevices(),
            onSelect = { chosen ->
                etObMac.setText(chosen.address)
                prefs.mac = chosen.address
                service?.bleClient?.stopScan()
                refreshAllIndicators()
            },
            onRescan = { showAll ->
                scannedDevices.clear()
                service?.bleClient?.startScan(showAllBle = showAll)
            },
            onClose = { service?.bleClient?.stopScan() },
        )
    }

    private fun refreshScanList() {
        devicePickerHandle?.updateDevices(sortedDevices())
    }

    private fun searchWeatherCity() {
        val query = etObCity.text?.toString()?.trim().orEmpty()
        if (query.length < 2) {
            toast(getString(R.string.main_weather_enter_city))
            return
        }
        btnObSearchCity.isEnabled = false
        bgExecutor.execute {
            try {
                val cities = WeatherClient.searchCities(query)
                runOnUiThread {
                    btnObSearchCity.isEnabled = true
                    if (cities.isEmpty()) {
                        toast(getString(R.string.main_weather_no_city_found, query))
                        return@runOnUiThread
                    }
                    ChronoDialogs.showCityPicker(this, cities) { c ->
                        prefs.weatherCity = c.name
                        prefs.weatherLat = c.lat
                        prefs.weatherLon = c.lon
                        prefs.weatherEnabled = true
                        etObCity.setText(c.name)
                        service?.refreshWeatherNow(forceNetwork = true)
                        refreshAllIndicators()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    btnObSearchCity.isEnabled = true
                    toast(getString(R.string.main_weather_search_err, e.message ?: ""))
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
        if (devicePickerHandle?.isShowing == true) refreshScanList()
    }
}
