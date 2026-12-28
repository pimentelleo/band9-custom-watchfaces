package com.pimentel.band9uploader.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pimentel.band9uploader.MainActivity
import com.pimentel.band9uploader.R
import com.pimentel.band9uploader.features.AppPrefs
import com.pimentel.band9uploader.features.CalendarSyncManager
import com.pimentel.band9uploader.features.CallMonitor
import com.pimentel.band9uploader.features.CoarseLocationHelper
import com.pimentel.band9uploader.features.MediaBridge
import com.pimentel.band9uploader.features.PcBridgeClient
import com.pimentel.band9uploader.features.PhoneFinder
import com.pimentel.band9uploader.features.StudioLibrary
import com.pimentel.band9uploader.features.VoipCallMuteParser
import com.pimentel.band9uploader.features.WatchfaceRotation
import com.pimentel.band9uploader.features.WatchfaceRotationManager
import com.pimentel.band9uploader.features.WeatherClient
import com.pimentel.band9uploader.protocol.Band9BleClient
import com.pimentel.band9uploader.protocol.XiaomiProto
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Ultra-low-power ForegroundService (connectedDevice) that owns the single BLE connection
 * and event-driven bridges (notifications, calls, music, time, find-phone, weather).
 *
 * Battery guarantees:
 * - ZERO WakeLocks
 * - ZERO AlarmManager 64-second wake loops
 * - ZERO GPS polling (Open-Meteo fixed city, manual or >=3h interval)
 * - ZERO continuous health polling (on-demand only)
 * - Reconnection delegated to Bluetooth hardware via autoConnect=true
 */
class Band9CompanionService : Service(), Band9BleClient.Listener {

    interface UiObserver {
        fun onServiceStateChanged()
        fun onLogAppended(line: String)
        fun onDeviceFound(device: Band9BleClient.DiscoveredDevice)
        fun onUploadProgress(percent: Int, detail: String)
        fun onUploadFinished(success: Boolean, message: String)
    }

    companion object {
        private const val CHANNEL_STATUS = "band9_status"
        private const val CHANNEL_FIND = "band9_find_phone"
        private const val NOTIF_ID_STATUS = 1001
        private const val NOTIF_ID_FIND = 1002
        const val ACTION_DISCONNECT_STOP = "com.pimentel.band9uploader.ACTION_DISCONNECT_STOP"
        const val ACTION_STOP_FIND = "com.pimentel.band9uploader.ACTION_STOP_FIND"
        const val ACTION_KEEP_FOREGROUND = "com.pimentel.band9uploader.ACTION_KEEP_FOREGROUND"
        const val ACTION_RESTORE_PASSIVE = "com.pimentel.band9uploader.ACTION_RESTORE_PASSIVE"
        const val ACTION_CONNECT_FROM_PRESENCE = "com.pimentel.band9uploader.ACTION_CONNECT_FROM_PRESENCE"
        const val ACTION_AUTO_RECONNECT_BOOT = "com.pimentel.band9uploader.ACTION_AUTO_RECONNECT_BOOT"
        const val ACTION_CALENDAR_SCHEDULED_SYNC = "com.pimentel.band9uploader.ACTION_CALENDAR_SCHEDULED_SYNC"
        const val ACTION_WATCHFACE_ROTATION_TICK = "com.pimentel.band9uploader.ACTION_WATCHFACE_ROTATION_TICK"
        const val EXTRA_MAC = "extra_mac"

        @Volatile
        var instance: Band9CompanionService? = null
            private set
    }

    inner class LocalBinder : Binder() {
        fun service(): Band9CompanionService = this@Band9CompanionService
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val weatherExecutor = Executors.newSingleThreadExecutor()
    private val pcBridgeExecutor = Executors.newSingleThreadExecutor()
    private val rotationExecutor = Executors.newSingleThreadExecutor()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private class PendingDynamicSwap(
        val studioId: String,
        val studioName: String,
        val decision: WatchfaceRotation.SwitchDecision,
        val config: WatchfaceRotation.Config,
        val binBytes: ByteArray,
        var retriedAfterEvict: Boolean = false,
    )

    @Volatile
    private var pendingDynamicSwap: PendingDynamicSwap? = null
    @Volatile
    private var dynamicCompileInFlight: Boolean = false
    var lastRotationStatusNote: String = ""
        private set

    lateinit var prefs: AppPrefs
        private set
    lateinit var bleClient: Band9BleClient
        private set
    private lateinit var mediaBridge: MediaBridge
    private lateinit var callMonitor: CallMonitor
    private lateinit var phoneFinder: PhoneFinder
    private lateinit var calendarSyncManager: CalendarSyncManager
    private var lastSyncedCalendarEvents: List<XiaomiProto.CalendarEventItem>? = null

    private val uiObservers = CopyOnWriteArraySet<UiObserver>()

    fun addUiObserver(observer: UiObserver) {
        uiObservers.add(observer)
    }

    fun removeUiObserver(observer: UiObserver) {
        uiObservers.remove(observer)
    }

    // Cached live state for instant UI hydration when Activity opens
    var connectionState: Band9BleClient.State = Band9BleClient.State.DISCONNECTED
        private set
    var stateDetail: String = ""
        private set
    var uploadInProgress: Boolean = false
        private set
    var uploadPercent: Int = 0
        private set
    var uploadDetail: String = ""
        private set
    var lastUploadMessage: String = ""
        private set
    private var lastNotifiedUploadBucket: Int = -1
    var batteryPercent: Int = -1
        private set
    var batteryChargeStatus: Int = 0
        private set
    var firmwareVersion: String = ""
        private set
    var deviceModel: String = ""
        private set
    var lastFitness: XiaomiProto.BasicFitnessData? = null
        private set
    var installedAlarms: List<XiaomiProto.BandAlarm> = emptyList()
        private set
    var maxAlarms: Int = 10
        private set
    var displayItems: List<XiaomiProto.BandAppItem> = emptyList()
        private set
    var wristScreenConfig: XiaomiProto.WristScreenConfig? = null
        private set
    var bandNotificationSetting: XiaomiProto.NotificationSettingConfig? = null
        private set
    @Volatile
    var bandIsWearing: Boolean? = null
        private set
    var bandReportedDndSync: Boolean? = null
        private set
    var cameraRemoteEnabled: Boolean? = null
        private set
    var heartRateConfig: XiaomiProto.HeartRateConfig? = null
        private set
    var spo2Config: XiaomiProto.Spo2Config? = null
        private set
    var stressConfig: XiaomiProto.StressConfig? = null
        private set
    var standingReminderConfig: XiaomiProto.StandingReminderConfig? = null
        private set
    var installedWatchfaces: List<XiaomiProto.InstalledWatchface> = emptyList()
        private set
    var lastMedia: MediaBridge.MediaSnapshot? = null
        private set
    var activeVoipCall: VoipCallMuteParser.ActiveCall? = null
        private set
    private var notifVoipCall: VoipCallMuteParser.ActiveCall? = null
    private var currentAudioMode: Int = android.media.AudioManager.MODE_NORMAL
    private var audioModeMonitorRegistered: Boolean = false
    private val audioModeListener = android.media.AudioManager.OnModeChangedListener { mode ->
        currentAudioMode = mode
        if (prefs.callMuteEnabled && VoipCallMuteParser.isVoiceCallAudioMode(mode)) {
            Band9NotificationListener.instance?.rescanActiveVoipCalls()
        }
        reconcileActiveVoipCall(forcePush = false)
    }
    private var optimisticVoipMuted: Boolean? = null
    private var lastVoipControlMs: Long = 0L
    private var lastLoggedVoipSig: String = ""
    @Volatile
    var lastPcStatus: PcBridgeClient.PcStatus? = null
        private set
    @Volatile
    var pcNotificationStreamConnected: Boolean = false
        private set
    @Volatile
    private var lastPcStatusAtMs: Long = 0L
    @Volatile
    private var lastMacRediscoverMs: Long = 0L
    private val pcNotifStreamActive = AtomicBoolean(false)
    private val pcNotifSocketRef = AtomicReference<Socket?>(null)
    @Volatile
    private var pcNotifThread: Thread? = null
    private val recentPcNotifIds = ArrayDeque<Long>()
    private var wifiCallbackRegistered = false
    private val wifiNetworkCallback = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) {
            mainHandler.post { reconcilePcNotificationStream() }
        }
        override fun onLost(network: android.net.Network) {
            mainHandler.post { reconcilePcNotificationStream() }
        }
    }
    var cachedWeather: XiaomiProto.WeatherSnapshot? = null
        private set

    private val logLines = ArrayDeque<String>()
    private var weatherInFlight = false
    private var lastWeatherBlePushMs = 0L
    private var expectingManualConnect = false
    private var receiversRegistered = false
    private var dndReceiverRegistered = false
    private var lastSyncedPhoneDnd: Boolean? = null
    private var lastWatchTriggeredDndMs = 0L

    private val dndReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED) return
            if (!prefs.dndSyncEnabled || !bleClient.isAuthenticated) return
            val phoneDnd = isPhoneInDnd()
            if (System.currentTimeMillis() - lastWatchTriggeredDndMs < 1_500L) {
                lastSyncedPhoneDnd = phoneDnd
                notifyUiState()
                return
            }
            if (lastSyncedPhoneDnd != phoneDnd) {
                lastSyncedPhoneDnd = phoneDnd
                bleClient.syncPhoneDndToBand(phoneDnd)
            }
            notifyUiState()
        }
    }

    fun isPhoneInDnd(): Boolean {
        val nm = getSystemService(NotificationManager::class.java) ?: return false
        return nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    fun hasDndPolicyAccess(): Boolean {
        val nm = getSystemService(NotificationManager::class.java) ?: return false
        return nm.isNotificationPolicyAccessGranted
    }

    private fun startDndObserverIfNeeded() {
        if (!prefs.dndSyncEnabled || !bleClient.isAuthenticated) {
            stopDndObserver()
            return
        }
        if (!dndReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                dndReceiver,
                IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            dndReceiverRegistered = true
        }
    }

    private fun stopDndObserver() {
        if (!dndReceiverRegistered) return
        try {
            unregisterReceiver(dndReceiver)
        } catch (_: Exception) {
        }
        dndReceiverRegistered = false
        lastSyncedPhoneDnd = null
    }

    fun setDndSyncPreference(enabled: Boolean) {
        prefs.dndSyncEnabled = enabled
        if (bleClient.isAuthenticated) {
            val phoneDnd = isPhoneInDnd()
            if (enabled) {
                startDndObserverIfNeeded()
                lastSyncedPhoneDnd = phoneDnd
            } else {
                stopDndObserver()
            }
            bleClient.setDndSyncEnabled(enabled, phoneDnd)
        }
        notifyUiState()
    }

    fun setNotifyOnlyWhenWornPreference(enabled: Boolean) {
        prefs.notifyOnlyWhenWorn = enabled
        if (bleClient.isAuthenticated) {
            bleClient.setNotifyOnlyWhenWorn(enabled, bandNotificationSetting)
        }
        notifyUiState()
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> {
                    if (bleClient.isAuthenticated) bleClient.syncTime()
                    WatchfaceRotationManager.rescheduleNextAlarm(this@Band9CompanionService, prefs)
                    evaluateWatchfaceRotation(forceNow = false)
                }
                Intent.ACTION_DATE_CHANGED -> {
                    WatchfaceRotationManager.rescheduleNextAlarm(this@Band9CompanionService, prefs)
                    evaluateWatchfaceRotation(forceNow = false)
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    when (state) {
                        BluetoothAdapter.STATE_ON -> {
                            if (!bleClient.onBluetoothEnabled()) {
                                restorePassiveConnectionIfWanted("Bluetooth religado")
                            }
                        }
                        BluetoothAdapter.STATE_TURNING_OFF,
                        BluetoothAdapter.STATE_OFF -> bleClient.onBluetoothDisabled()
                    }
                }
                android.bluetooth.BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val state = intent.getIntExtra(
                        android.bluetooth.BluetoothDevice.EXTRA_BOND_STATE,
                        android.bluetooth.BluetoothDevice.BOND_NONE,
                    )
                    if (state == android.bluetooth.BluetoothDevice.BOND_BONDED) {
                        onLog("Pareamento Bluetooth HID concluído ✓ — abra a câmera do celular e teste o disparo na pulseira!")
                    }
                    notifyUiState()
                }
                android.media.AudioManager.ACTION_MICROPHONE_MUTE_CHANGED -> {
                    if (prefs.callMuteEnabled && bleClient.isAuthenticated) {
                        optimisticVoipMuted = null
                        reconcileActiveVoipCall(forcePush = true)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = AppPrefs(this)
        createNotificationChannels()

        bleClient = Band9BleClient(applicationContext, this)
        bleClient.iconCacheEpoch = prefs.iconCacheEpoch
        phoneFinder = PhoneFinder(this)
        mediaBridge = MediaBridge(
            context = this,
            onStateChanged = { snap ->
                // While a Teams/Discord call is active, keep the watch Music screen locked to Mic Mute controls
                if (activeVoipCall != null && prefs.callMuteEnabled) return@MediaBridge
                lastMedia = snap
                if (prefs.musicEnabled && bleClient.isAuthenticated) {
                    bleClient.syncMediaInfo(snap)
                }
                notifyUiState()
            },
            onLog = { onLog(it) },
        )
        callMonitor = CallMonitor(
            context = this,
            onIncomingCall = { name, number ->
                if (prefs.callsEnabled && bleClient.isAuthenticated) {
                    bleClient.sendIncomingCall(name, number)
                }
            },
            onCallEnded = {
                if (prefs.callsEnabled && bleClient.isAuthenticated) {
                    bleClient.sendCallEnded()
                }
            },
            onLog = { onLog(it) },
        )
        calendarSyncManager = CalendarSyncManager(
            context = this,
            onEventsChanged = {
                if (prefs.calendarEnabled && bleClient.isAuthenticated) {
                    syncCalendarNow(force = false)
                }
            },
        )

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(android.media.AudioManager.ACTION_MICROPHONE_MUTE_CHANGED)
        }
        ContextCompat.registerReceiver(this, systemReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiversRegistered = true
        // MediaBridge and CallMonitor are NOT started here — they start ONLY while BLE is READY!
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT_STOP -> {
                prefs.wantConnected = false
                prefs.backgroundRecoveries = 0
                prefs.lastConnectedAtMs = 0L
                expectingManualConnect = false
                phoneFinder.stop()
                bleClient.disconnect()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP_FIND -> {
                phoneFinder.stop()
                cancelFindNotification()
                return START_STICKY
            }
            ACTION_KEEP_FOREGROUND -> {
                promoteForegroundIfAllowed()
                return START_STICKY
            }
            ACTION_CONNECT_FROM_PRESENCE -> {
                if (!prefs.wantConnected || !prefs.backgroundServiceEnabled) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                promoteForegroundIfAllowed()
                val mac = intent.getStringExtra(EXTRA_MAC).orEmpty().ifBlank { prefs.mac }
                onCompanionDevicePresent(mac)
                return START_STICKY
            }
            ACTION_AUTO_RECONNECT_BOOT, ACTION_RESTORE_PASSIVE -> {
                if (!prefs.wantConnected || !prefs.backgroundServiceEnabled || prefs.mac.isBlank() || prefs.authKey.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                promoteForegroundIfAllowed()
                val mac = intent.getStringExtra(EXTRA_MAC).orEmpty().ifBlank { prefs.mac }
                restorePassiveConnectionIfWanted(
                    if (intent.action == ACTION_AUTO_RECONNECT_BOOT) "Boot/Update" else "Auto-restauração do serviço",
                    overrideMac = mac,
                )
                return START_STICKY
            }
            ACTION_CALENDAR_SCHEDULED_SYNC -> {
                // Re-arm next day's inexact windows and sync if connected
                CalendarSyncManager.rescheduleDailySlots(this, prefs)
                if (prefs.calendarEnabled && bleClient.isAuthenticated) {
                    onLog("Calendário: sincronização agendada disparada.")
                    syncCalendarNow(force = true)
                }
                return START_STICKY
            }
            ACTION_WATCHFACE_ROTATION_TICK -> {
                WatchfaceRotationManager.rescheduleNextAlarm(this, prefs)
                if (bleClient.isAuthenticated && !uploadInProgress) {
                    evaluateWatchfaceRotation(forceNow = false)
                }
                return START_STICKY
            }
        }

        // intent == null means Android killed and recreated this START_STICKY service (e.g. LMK / overnight RAM cleanup)!
        if (prefs.backgroundServiceEnabled && prefs.wantConnected && prefs.mac.isNotBlank() && prefs.authKey.isNotBlank()) {
            promoteForegroundIfAllowed()
            restorePassiveConnectionIfWanted("START_STICKY (sistema recriou serviço)")
            return START_STICKY
        }
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (prefs.backgroundServiceEnabled && prefs.wantConnected) {
            promoteForegroundIfAllowed()
            if (connectionState == Band9BleClient.State.DISCONNECTED) {
                restorePassiveConnectionIfWanted("App fechado dos recentes")
            }
        }
    }

    private fun restorePassiveConnectionIfWanted(reason: String, overrideMac: String? = null) {
        if (!prefs.backgroundServiceEnabled || !prefs.wantConnected) return
        val mac = overrideMac?.takeIf { it.isNotBlank() } ?: prefs.mac
        if (mac.isBlank() || prefs.authKey.isBlank()) return
        if (connectionState != Band9BleClient.State.DISCONNECTED) return
        onLog("$reason: rearmando reconexão passiva (autoConnect=true) para $mac...")
        bleClient.connect(
            mac,
            prefs.authKey,
            autoReconnect = true,
            passiveAutoConnect = true,
            companionOsManaged = hasCompanionAssociationFor(mac),
        )
    }

    private fun hasCompanionAssociationFor(mac: String): Boolean {
        val cdm = getSystemService(CompanionDeviceManager::class.java) ?: return false
        return cdm.myAssociations.any {
            it.deviceMacAddress?.toString()?.equals(mac, ignoreCase = true) == true
        }
    }

    fun onCompanionDevicePresent(mac: String) {
        if (!prefs.wantConnected || !prefs.backgroundServiceEnabled) return
        bleClient.onCompanionInRange()
        if (bleClient.isAuthenticated || connectionState == Band9BleClient.State.CONNECTING || connectionState == Band9BleClient.State.AUTHENTICATING) {
            return
        }
        if (mac.isBlank() || prefs.authKey.isBlank()) return
        promoteForegroundIfAllowed()
        onLog("Companion OS: Band 9 Active detectada ($mac) — conectando...")
        bleClient.connect(
            mac,
            prefs.authKey,
            autoReconnect = prefs.backgroundServiceEnabled,
            passiveAutoConnect = false,
            companionOsManaged = hasCompanionAssociationFor(mac),
        )
    }

    fun onCompanionDeviceGone() {
        // Connected BLE devices stop advertising, so EVENT_BLE_DISAPPEARED while authenticated is expected.
        if (bleClient.isAuthenticated) return
        onLog("Companion OS: Band 9 Active fora de alcance (mantendo autoConnect passivo no chip BT).")
        bleClient.onCompanionOutOfRange()
        mediaBridge.stop()
        callMonitor.stop()
        calendarSyncManager.stop()
        stopAudioModeMonitor()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        phoneFinder.stop()
        mediaBridge.stop()
        callMonitor.stop()
        calendarSyncManager.stop()
        stopAudioModeMonitor()
        stopDndObserver()
        stopPcNotificationStream()
        unregisterWifiMonitor()
        if (receiversRegistered) {
            try {
                unregisterReceiver(systemReceiver)
            } catch (_: Exception) {
            }
            receiversRegistered = false
        }
        bleClient.release()
        weatherExecutor.shutdownNow()
        pcBridgeExecutor.shutdownNow()
        rotationExecutor.shutdownNow()
    }

    fun startForegroundAndConnect(mac: String, authKey: String) {
        prefs.mac = mac
        prefs.authKey = authKey
        prefs.wantConnected = true
        prefs.backgroundRecoveries = 0
        prefs.lastConnectedAtMs = 0L
        expectingManualConnect = true
        if (prefs.backgroundServiceEnabled) {
            val fgIntent = Intent(this, Band9CompanionService::class.java).setAction(ACTION_KEEP_FOREGROUND)
            ContextCompat.startForegroundService(this, fgIntent)
            promoteForegroundIfAllowed()
        }
        bleClient.connect(
            mac,
            authKey,
            autoReconnect = prefs.backgroundServiceEnabled,
            passiveAutoConnect = false,
            companionOsManaged = hasCompanionAssociationFor(mac),
        )
    }

    fun disconnectAndStopForeground() {
        prefs.wantConnected = false
        prefs.backgroundRecoveries = 0
        prefs.lastConnectedAtMs = 0L
        expectingManualConnect = false
        phoneFinder.stop()
        mediaBridge.stop()
        callMonitor.stop()
        calendarSyncManager.stop()
        stopAudioModeMonitor()
        stopDndObserver()
        bleClient.disconnect()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun startAudioModeMonitor() {
        val am = getSystemService(android.media.AudioManager::class.java) ?: return
        currentAudioMode = try {
            am.mode
        } catch (_: Exception) {
            android.media.AudioManager.MODE_NORMAL
        }
        if (!audioModeMonitorRegistered) {
            try {
                am.addOnModeChangedListener(mainExecutor, audioModeListener)
                audioModeMonitorRegistered = true
            } catch (e: Exception) {
                onLog("Aviso AudioManager.OnModeChangedListener: ${e.message}")
            }
        }
        reconcileActiveVoipCall(forcePush = false)
    }

    private fun stopAudioModeMonitor() {
        if (audioModeMonitorRegistered) {
            try {
                getSystemService(android.media.AudioManager::class.java)?.removeOnModeChangedListener(audioModeListener)
            } catch (_: Exception) {
            }
            audioModeMonitorRegistered = false
        }
        currentAudioMode = android.media.AudioManager.MODE_NORMAL
        notifVoipCall = null
        activeVoipCall = null
        optimisticVoipMuted = null
        lastLoggedVoipSig = ""
    }

    fun onNotificationListenerConnected() {
        mainHandler.post {
            if (bleClient.isAuthenticated) {
                if (prefs.callMuteEnabled) {
                    Band9NotificationListener.instance?.rescanActiveVoipCalls()
                }
                if (prefs.musicEnabled) {
                    mediaBridge.start()
                    if (activeVoipCall == null) mediaBridge.emitCurrent(force = true)
                }
            }
        }
    }

    fun onVoipCallStateChanged(call: VoipCallMuteParser.ActiveCall?) {
        mainHandler.post {
            notifVoipCall = call
            if (call != null && call.muteState != VoipCallMuteParser.MuteState.UNKNOWN) {
                optimisticVoipMuted = null
            }
            reconcileActiveVoipCall(forcePush = true)
        }
    }

    private fun reconcileActiveVoipCall(forcePush: Boolean) {
        val am = getSystemService(android.media.AudioManager::class.java)
        if (am != null && audioModeMonitorRegistered) {
            currentAudioMode = try { am.mode } catch (_: Exception) { currentAudioMode }
        }
        val sysMuted = am?.isMicrophoneMute == true
        val resolved = if (!prefs.callMuteEnabled) {
            null
        } else {
            VoipCallMuteParser.resolveActiveCall(
                notificationCall = notifVoipCall,
                audioMode = currentAudioMode,
                systemMicMuted = sysMuted,
            )
        }

        if (resolved == null) {
            val prev = activeVoipCall
            activeVoipCall = null
            optimisticVoipMuted = null
            lastLoggedVoipSig = ""
            if (prev != null) {
                onLog("Chamada ${prev.app.displayName} encerrada — controles de mídia restaurados.")
                if (bleClient.isAuthenticated) {
                    if (prefs.musicEnabled) {
                        mediaBridge.emitCurrent(force = true)
                    } else {
                        val idle = MediaBridge.MediaSnapshot(XiaomiProto.MEDIA_STATE_NONE, 0, "", "", "", 0, 0)
                        lastMedia = idle
                        bleClient.syncMediaInfo(idle)
                    }
                }
                notifyUiState()
            }
            return
        }

        activeVoipCall = resolved
        val modeName = VoipCallMuteParser.audioModeName(currentAudioMode)
        val sig = "${resolved.app.name}|$modeName|${resolved.actionTitles.joinToString(",")}"
        if (sig != lastLoggedVoipSig) {
            lastLoggedVoipSig = sig
            val srcDesc = if (resolved.actionTitles.isEmpty()) {
                "via AudioManager ($modeName)"
            } else {
                "ações: [${resolved.actionTitles.joinToString(", ")}] · áudio=$modeName"
            }
            onLog("Chamada ${resolved.app.displayName} ativa ($srcDesc)")
        }
        emitActiveVoipCallToWatch(force = forcePush)
    }

    /**
     * Real-device diagnostic test for Android 16 microphone mute + VoIP audio mode detection.
     * - During an active call: executes the exact watch Play/Pause toggle path.
     * - Outside a call: toggles `AudioManager.isMicrophoneMute` briefly and restores it, verifying
     *   whether Android 16 accepts programmatic mic mute from this foreground service.
     */
    fun testMicrophoneMuteCapability(): String {
        val am = getSystemService(android.media.AudioManager::class.java)
            ?: return getString(R.string.svc_audio_unavailable)
        val mode = try { am.mode } catch (_: Exception) { android.media.AudioManager.MODE_NORMAL }
        currentAudioMode = mode
        val modeName = VoipCallMuteParser.audioModeName(mode)
        val notifCall = Band9NotificationListener.instance?.rescanActiveVoipCalls()
        if (notifCall != null) notifVoipCall = notifCall

        val resolved = VoipCallMuteParser.resolveActiveCall(notifCall ?: notifVoipCall, mode, am.isMicrophoneMute)
        if (resolved != null) {
            activeVoipCall = resolved
            lastVoipControlMs = 0L // allow immediate manual test
            handleVoipMediaControl(resolved, XiaomiProto.MEDIA_CMD_PAUSE, null)
            val method = if (resolved.muteActionIndex != null) getString(R.string.svc_mic_method_notif) else "AudioManager"
            return getString(R.string.svc_mic_toggled, resolved.app.displayName, modeName, method)
        }

        val before = am.isMicrophoneMute
        return try {
            @Suppress("DEPRECATION")
            am.isMicrophoneMute = !before
            val toggled = am.isMicrophoneMute
            @Suppress("DEPRECATION")
            am.isMicrophoneMute = before
            val ok = (toggled != before)
            val msg = if (ok) {
                getString(R.string.svc_mic_test_ok, modeName)
            } else {
                getString(R.string.svc_mic_test_blocked, modeName)
            }
            onLog(msg)
            msg
        } catch (e: Exception) {
            val msg = getString(R.string.svc_mic_test_err, modeName, e.message ?: "")
            onLog(msg)
            msg
        }
    }

    private fun emitActiveVoipCallToWatch(force: Boolean) {
        val call = activeVoipCall ?: return
        val am = getSystemService(android.media.AudioManager::class.java)
        val effectiveMuted = VoipCallMuteParser.resolveEffectiveMuted(
            call = call,
            optimisticMuted = optimisticVoipMuted,
            systemMicMuted = am?.isMicrophoneMute == true,
        )
        val proj = VoipCallMuteParser.buildWatchMediaProjection(call, effectiveMuted)
        val volPct = currentVoiceCallVolumePercent(am)
        val snap = MediaBridge.MediaSnapshot(
            state = if (proj.isPlaying) XiaomiProto.MEDIA_STATE_PLAYING else XiaomiProto.MEDIA_STATE_PAUSED,
            volumePercent = volPct,
            playerName = proj.playerName,
            title = proj.title,
            artist = proj.artist,
            positionSec = 0,
            durationSec = 0,
        )
        if (!force && snap == lastMedia) return
        lastMedia = snap
        if (bleClient.isAuthenticated) {
            bleClient.syncMediaInfo(snap)
        }
        notifyUiState()
    }

    private fun currentVoiceCallVolumePercent(am: android.media.AudioManager?): Int {
        am ?: return 50
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_VOICE_CALL).coerceAtLeast(1)
        val cur = am.getStreamVolume(android.media.AudioManager.STREAM_VOICE_CALL)
        return ((cur * 100) / max).coerceIn(0, 100)
    }

    private fun handleVoipMediaControl(call: VoipCallMuteParser.ActiveCall, command: Int, requestedVolume: Int?) {
        val am = getSystemService(android.media.AudioManager::class.java)
        val listener = Band9NotificationListener.instance
        when (command) {
            XiaomiProto.MEDIA_CMD_PLAY,
            XiaomiProto.MEDIA_CMD_PAUSE,
            XiaomiProto.MEDIA_CMD_STOP -> {
                val now = System.currentTimeMillis()
                if (now - lastVoipControlMs < 350L) return
                lastVoipControlMs = now

                val curMuted = VoipCallMuteParser.resolveEffectiveMuted(
                    call = call,
                    optimisticMuted = optimisticVoipMuted,
                    systemMicMuted = am?.isMicrophoneMute == true,
                )
                val targetMuted = !curMuted
                val actionTriggered = if (call.muteActionIndex != null && listener != null) {
                    listener.triggerVoipCallAction(call.notificationKey, call.muteActionIndex)
                } else {
                    false
                }

                if (actionTriggered) {
                    optimisticVoipMuted = targetMuted
                    onLog("Pulseira → ${call.app.displayName}: ${if (targetMuted) "MIC MUTADO" else "MIC ATIVO"}")
                    emitActiveVoipCallToWatch(force = true)
                    // Confirm with a rescan in case the app silently updated its notification
                    mainHandler.postDelayed({ Band9NotificationListener.instance?.rescanActiveVoipCalls() }, 450L)
                } else if (am != null) {
                    try {
                        @Suppress("DEPRECATION")
                        am.isMicrophoneMute = targetMuted
                        val actual = am.isMicrophoneMute
                        optimisticVoipMuted = actual
                        if (actual == targetMuted) {
                            onLog("Pulseira → ${call.app.displayName} (AudioManager): ${if (actual) "MIC MUTADO" else "MIC ATIVO"}")
                        } else {
                            onLog("${call.app.displayName}: Android bloqueou mute em segundo plano (sem botão Mudo na notificação).")
                        }
                    } catch (e: Exception) {
                        onLog("Falha ao mutar microfone: ${e.message}")
                    }
                    emitActiveVoipCallToWatch(force = true)
                }
            }
            XiaomiProto.MEDIA_CMD_NEXT -> {
                val secIdx = call.secondaryActionIndex
                val spkIdx = call.speakerActionIndex
                if (secIdx != null && listener != null && listener.triggerVoipCallAction(call.notificationKey, secIdx)) {
                    val label = if (call.secondaryActionKind == VoipCallMuteParser.ActionKind.HAND) {
                        "Levantar/Abaixar mão"
                    } else {
                        "Ensurdecer/Ouvir"
                    }
                    onLog("Pulseira → ${call.app.displayName}: $label")
                    mainHandler.postDelayed({ Band9NotificationListener.instance?.rescanActiveVoipCalls() }, 450L)
                } else if (spkIdx != null && listener != null && listener.triggerVoipCallAction(call.notificationKey, spkIdx)) {
                    onLog("Pulseira → ${call.app.displayName}: Viva-voz")
                } else {
                    onLog("${call.app.displayName}: notificação não expôs ação Ensurdecer/Mão.")
                }
            }
            XiaomiProto.MEDIA_CMD_PREV -> {
                val spkIdx = call.speakerActionIndex
                if (spkIdx != null && listener != null && listener.triggerVoipCallAction(call.notificationKey, spkIdx)) {
                    onLog("Pulseira → ${call.app.displayName}: Viva-voz")
                } else {
                    listener?.rescanActiveVoipCalls()
                    emitActiveVoipCallToWatch(force = true)
                }
            }
            XiaomiProto.MEDIA_CMD_ADJUST_VOLUME -> {
                val targetPct = requestedVolume ?: return
                if (am != null) {
                    val stream = android.media.AudioManager.STREAM_VOICE_CALL
                    val maxVol = am.getStreamMaxVolume(stream).coerceAtLeast(1)
                    val targetVol = ((targetPct.coerceIn(0, 100) * maxVol) / 100.0).toInt().coerceIn(0, maxVol)
                    val curVol = am.getStreamVolume(stream)
                    if (targetVol != curVol) {
                        am.setStreamVolume(stream, targetVol, 0)
                    } else if (targetPct > currentVoiceCallVolumePercent(am)) {
                        am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_RAISE, 0)
                    } else {
                        am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_LOWER, 0)
                    }
                    mainHandler.postDelayed({ emitActiveVoipCallToWatch(force = true) }, 200L)
                }
            }
        }
    }

    fun refreshPermissionsDependentBridges() {
        if (bleClient.isAuthenticated) {
            if (prefs.musicEnabled) mediaBridge.start() else mediaBridge.stop()
            if (prefs.callsEnabled) callMonitor.start() else callMonitor.stop()
            if (prefs.calendarEnabled) calendarSyncManager.start() else calendarSyncManager.stop()
            if (prefs.callMuteEnabled) startAudioModeMonitor() else stopAudioModeMonitor()
        }
        CalendarSyncManager.rescheduleDailySlots(this, prefs)
    }

    fun syncCalendarNow(force: Boolean = true) {
        if (!prefs.calendarEnabled) {
            lastSyncedCalendarEvents = null
            if (bleClient.isAuthenticated) {
                bleClient.sendCalendarEvents(emptyList(), disabled = true)
            }
            prefs.lastCalendarSummary = getString(R.string.svc_cal_disabled)
            notifyUiState()
            return
        }
        if (!CalendarSyncManager.hasCalendarPermission(this)) {
            onLog("Calendário: conceda permissão de leitura da Agenda (READ_CALENDAR).")
            return
        }
        weatherExecutor.execute {
            val events = CalendarSyncManager.queryUpcomingEvents(this)
            if (!force && events == lastSyncedCalendarEvents) {
                return@execute
            }
            lastSyncedCalendarEvents = events
            val ts = timeFmt.format(Date())
            prefs.lastCalendarSummary = getString(R.string.svc_cal_synced, events.size, ts)
            mainHandler.post {
                if (bleClient.isAuthenticated) {
                    bleClient.sendCalendarEvents(events, disabled = false)
                } else {
                    onLog("Calendário lido (${events.size} eventos); será enviado ao conectar.")
                }
                notifyUiState()
            }
        }
    }

    fun forwardNotification(uid: Int, packageName: String, appName: String, title: String, body: String, whenMs: Long, key: String?) {
        if (!prefs.notificationsEnabled || !bleClient.isAuthenticated) return
        if (prefs.dndSyncEnabled && isPhoneInDnd()) return
        if (prefs.notifyOnlyWhenWorn && bandIsWearing == false) return
        bleClient.sendNotification(uid, packageName, appName, title, body, whenMs, key)
    }

    fun dismissNotificationOnWatch(uid: Int, packageName: String, key: String?) {
        if (!prefs.notificationsEnabled || !bleClient.isAuthenticated) return
        bleClient.dismissNotification(uid, packageName, key)
    }

    @Volatile
    private var activeNavWatchUid: Int? = null
    private var nextNavWatchUid: Int = 700_000

    /**
     * Sends a Google Maps turn-by-turn alert to the Band 9 Active, automatically dismissing the
     * previous turn card first so the band's notification shade never fills up during a trip.
     */
    fun forwardNavigationAlert(title: String, body: String, whenMs: Long) {
        if (!prefs.mapsNavigationEnabled || !bleClient.isAuthenticated) return
        val pkg = com.pimentel.band9uploader.features.GoogleMapsNavigationParser.GOOGLE_MAPS_PACKAGE
        val prev = activeNavWatchUid
        if (prev != null) {
            bleClient.dismissNotification(prev, pkg, "gmaps_nav_$prev")
        }
        val uid = nextNavWatchUid++
        if (nextNavWatchUid > 799_999) nextNavWatchUid = 700_000
        activeNavWatchUid = uid
        bleClient.sendNotification(
            uid = uid,
            packageName = pkg,
            appName = "Google Maps",
            title = title,
            text = body,
            whenMs = whenMs,
            key = "gmaps_nav_$uid",
        )
    }

    fun dismissNavigationOnWatch() {
        val prev = activeNavWatchUid ?: return
        activeNavWatchUid = null
        if (!bleClient.isAuthenticated) return
        bleClient.dismissNotification(
            prev,
            com.pimentel.band9uploader.features.GoogleMapsNavigationParser.GOOGLE_MAPS_PACKAGE,
            "gmaps_nav_$prev",
        )
    }

    fun refreshWeatherNow(forceNetwork: Boolean = true) {
        val useAutoLoc = prefs.weatherAutoLocation && CoarseLocationHelper.hasCoarsePermission(this)
        if (!prefs.hasWeatherCity() && !useAutoLoc) {
            onLog("Clima: escolha uma cidade ou ative a localização automática na aba Recursos.")
            return
        }
        val staleMs = maxOf(1, prefs.weatherAutoHours) * 3_600_000L
        val cached = cachedWeather
        if (!forceNetwork && cached != null && (System.currentTimeMillis() - prefs.lastWeatherFetchMs) < staleMs) {
            if (bleClient.isAuthenticated) {
                bleClient.sendWeather(cached.copy(pubTimeIso = XiaomiProto.formatIsoWithColonOffset()))
            }
            return
        }
        if (weatherInFlight) return
        weatherInFlight = true
        val model = WeatherClient.WeatherModel.fromPref(prefs.weatherModel)
        onLog(
            if (useAutoLoc) "Atualizando clima por localização aproximada (sem GPS · ${model.shortTag})..."
            else "Consultando Open-Meteo para ${prefs.weatherCity} (sem GPS · ${model.shortTag})..."
        )
        weatherExecutor.execute {
            try {
                var city = prefs.weatherCity
                var lat = prefs.weatherLat
                var lon = prefs.weatherLon
                if (useAutoLoc) {
                    val resolved = CoarseLocationHelper.resolveCurrentCity(this, prefs)
                    if (resolved != null) {
                        city = resolved.cityName
                        lat = resolved.lat
                        lon = resolved.lon
                        prefs.weatherCity = city
                        prefs.weatherLat = lat
                        prefs.weatherLon = lon
                        if (resolved.changedCity) {
                            mainHandler.post { onLog("Cidade detectada (Wi-Fi/rede): $city") }
                        }
                    }
                }
                if (city.isBlank() && lat == 0.0 && lon == 0.0) {
                    mainHandler.post {
                        weatherInFlight = false
                        onLog("Clima: não foi possível obter localização aproximada ainda; informe uma cidade.")
                    }
                    return@execute
                }
                val snap = WeatherClient.fetchWeather(city, lat, lon, model)
                cachedWeather = snap
                prefs.lastWeatherFetchMs = System.currentTimeMillis()
                prefs.lastWeatherSummary = "${snap.cityName}: ${snap.tempC}°C · ${WeatherClient.wmoDescriptionPt(snap.conditionCode)} (${snap.humidityPct}%) · ${model.shortTag}"
                mainHandler.post {
                    weatherInFlight = false
                    if (bleClient.isAuthenticated) {
                        bleClient.sendWeather(snap)
                    } else {
                        onLog("Clima atualizado localmente (${prefs.lastWeatherSummary}); será enviado ao conectar.")
                    }
                    notifyUiState()
                }
            } catch (e: Exception) {
                mainHandler.post {
                    weatherInFlight = false
                    onLog("Erro ao buscar clima: ${e.message}")
                }
            }
        }
    }

    fun getLogText(): String = logLines.joinToString("\n")
    fun clearLogs() = logLines.clear()

    // =========================================================================
    // Band9BleClient.Listener
    // =========================================================================
    override fun onLog(message: String) {
        val line = "[${timeFmt.format(Date())}] $message"
        logLines.addLast(line)
        while (logLines.size > 250) logLines.removeFirst()
        for (obs in uiObservers) obs.onLogAppended(line)
    }

    override fun onStateChanged(state: Band9BleClient.State, detail: String) {
        connectionState = state
        stateDetail = detail
        if (state == Band9BleClient.State.UPLOADING) {
            uploadInProgress = true
        } else if (state == Band9BleClient.State.DISCONNECTED || state == Band9BleClient.State.WAITING_RECONNECT) {
            uploadInProgress = false
            lastNotifiedUploadBucket = -1
            activeNavWatchUid = null
        }
        updateStatusNotification()
        notifyUiState()

        if (state == Band9BleClient.State.READY) {
            prefs.lastConnectedAtMs = System.currentTimeMillis()
            if (expectingManualConnect) {
                expectingManualConnect = false
            } else {
                prefs.backgroundRecoveries = prefs.backgroundRecoveries + 1
            }
            promoteForegroundIfAllowed()
            // Start event-driven OS bridges ONLY while connected!
            if (prefs.musicEnabled) mediaBridge.start()
            if (prefs.callsEnabled) callMonitor.start()
            if (prefs.calendarEnabled) calendarSyncManager.start()
            if (prefs.callMuteEnabled) startAudioModeMonitor()
            if (prefs.dndSyncEnabled) startDndObserverIfNeeded()
            // Single clean post-auth sync burst (event-driven, zero polling!)
            bleClient.syncTime()
            bleClient.requestBatteryAndInfo()
            bleClient.requestBasicFitness()
            bleClient.requestAlarms()
            bleClient.requestBandSettings()
            if (prefs.dndSyncEnabled) {
                val phoneDnd = isPhoneInDnd()
                lastSyncedPhoneDnd = phoneDnd
                bleClient.syncPhoneDndToBand(phoneDnd)
            }
            bleClient.requestWatchfaceList()
            if (prefs.callMuteEnabled) {
                Band9NotificationListener.instance?.rescanActiveVoipCalls()
            }
            if (prefs.musicEnabled && activeVoipCall == null) mediaBridge.emitCurrent(force = true)
            if (prefs.weatherEnabled && (prefs.hasWeatherCity() || prefs.weatherAutoLocation)) {
                refreshWeatherNow(forceNetwork = false)
            }
            if (prefs.calendarEnabled && CalendarSyncManager.hasCalendarPermission(this)) {
                syncCalendarNow(force = false)
            }
            CalendarSyncManager.rescheduleDailySlots(this, prefs)
            WatchfaceRotationManager.rescheduleNextAlarm(this, prefs)
            reconcilePcNotificationStream()
            notifyUiState()
        } else if (state == Band9BleClient.State.DISCONNECTED || state == Band9BleClient.State.WAITING_RECONNECT) {
            // Unregister OS listeners while disconnected so the phone sleeps with zero overhead,
            // while keeping the connectedDevice FGS + hardware autoConnect=true alive across WAITING_RECONNECT.
            mediaBridge.stop()
            callMonitor.stop()
            calendarSyncManager.stop()
            stopAudioModeMonitor()
            stopDndObserver()
            stopPcNotificationStream()
            unregisterWifiMonitor()
            bandIsWearing = null
            pendingDynamicSwap = null
            if (state == Band9BleClient.State.DISCONNECTED && detail.contains("Auth Key", ignoreCase = true)) {
                prefs.wantConnected = false
            }
        }
    }

    override fun onDeviceFound(device: Band9BleClient.DiscoveredDevice) {
        for (obs in uiObservers) obs.onDeviceFound(device)
    }

    override fun onBatteryUpdated(percent: Int, chargeStatus: Int) {
        batteryPercent = percent
        batteryChargeStatus = chargeStatus
        updateStatusNotification()
        notifyUiState()
    }

    override fun onDeviceInfoUpdated(firmware: String, model: String, serial: String) {
        firmwareVersion = firmware
        deviceModel = model
        notifyUiState()
    }

    override fun onFitnessUpdated(data: XiaomiProto.BasicFitnessData) {
        lastFitness = data
        notifyUiState()
    }

    override fun onAlarmsUpdated(alarms: List<XiaomiProto.BandAlarm>, maxAlarms: Int) {
        installedAlarms = alarms
        this.maxAlarms = maxAlarms
        notifyUiState()
    }

    override fun onDisplayItemsUpdated(items: List<XiaomiProto.BandAppItem>) {
        displayItems = items
        notifyUiState()
    }

    override fun onWristScreenUpdated(config: XiaomiProto.WristScreenConfig) {
        wristScreenConfig = config
        notifyUiState()
    }

    override fun onNotificationSettingUpdated(config: XiaomiProto.NotificationSettingConfig) {
        bandNotificationSetting = config
        if (config.onlyWear == XiaomiProto.OPT_ON || config.onlyWear == XiaomiProto.OPT_OFF) {
            prefs.notifyOnlyWhenWorn = (config.onlyWear == XiaomiProto.OPT_ON)
        }
        notifyUiState()
    }

    override fun onWearStatusUpdated(isWearing: Boolean) {
        bandIsWearing = isWearing
        notifyUiState()
    }

    override fun onDndSyncSettingUpdated(enabled: Boolean) {
        bandReportedDndSync = enabled
        prefs.dndSyncEnabled = enabled
        if (enabled && bleClient.isAuthenticated) {
            val phoneDnd = isPhoneInDnd()
            startDndObserverIfNeeded()
            if (lastSyncedPhoneDnd != phoneDnd) {
                lastSyncedPhoneDnd = phoneDnd
                bleClient.syncPhoneDndToBand(phoneDnd)
            }
        } else {
            stopDndObserver()
        }
        notifyUiState()
    }

    override fun onWatchDndStateChanged(dndOn: Boolean) {
        if (!prefs.dndSyncEnabled) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (!nm.isNotificationPolicyAccessGranted) {
            onLog("DND da pulseira mudou — conceda 'Permissão DND' para espelhar no celular.")
            return
        }
        try {
            lastWatchTriggeredDndMs = System.currentTimeMillis()
            lastSyncedPhoneDnd = dndOn
            nm.setInterruptionFilter(
                if (dndOn) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            onLog(if (dndOn) "DND sincronizado: Não Perturbe ATIVADO no celular ✓" else "DND sincronizado: Não Perturbe DESATIVADO no celular ✓")
            notifyUiState()
        } catch (e: SecurityException) {
            onLog("Aviso DND celular: ${e.message}")
        }
    }

    override fun onCameraRemoteUpdated(enabled: Boolean) {
        cameraRemoteEnabled = enabled
        notifyUiState()
    }

    override fun onHeartRateConfigUpdated(config: XiaomiProto.HeartRateConfig) {
        heartRateConfig = config
        notifyUiState()
    }

    override fun onSpo2ConfigUpdated(config: XiaomiProto.Spo2Config) {
        spo2Config = config
        notifyUiState()
    }

    override fun onStressConfigUpdated(config: XiaomiProto.StressConfig) {
        stressConfig = config
        notifyUiState()
    }

    override fun onStandingReminderUpdated(config: XiaomiProto.StandingReminderConfig) {
        standingReminderConfig = config
        notifyUiState()
    }

    override fun onWatchfacesUpdated(items: List<XiaomiProto.InstalledWatchface>) {
        installedWatchfaces = items
        if (items.isNotEmpty()) {
            prefs.setCachedWatchfaces(
                items.map { WatchfaceRotation.CachedFace(it.id, it.name.ifBlank { "Watchface ${it.id}" }) }
            )
            evaluateWatchfaceRotation(forceNow = false)
        }
        notifyUiState()
    }

    fun onWatchfaceRotationConfigChanged() {
        lastRotationStatusNote = ""
        WatchfaceRotationManager.rescheduleNextAlarm(this, prefs)
        notifyUiState()
    }

    /**
     * Evaluates automatic (or manual `forceNow=true`) watchface rotation supporting both:
     * - Watchfaces already installed on the band (instant ~50ms BLE switch)
     * - Watchfaces saved in [StudioLibrary] (`studio:<id>`), hot-swapped into Dynamic Slot ID 96
     *   with automatic `DUPLICATED` / `EXCEED_QUANTITY_LIMIT` / `LOW_STORAGE` recovery and full
     *   protection for ROM faces, 2FA (ID 78), user-pinned faces, and other rotation faces.
     */
    fun evaluateWatchfaceRotation(forceNow: Boolean): String? {
        val config = prefs.getWatchfaceRotationConfig()
        if (!forceNow && !config.enabled) return null
        if (!bleClient.isAuthenticated) {
            return if (forceNow) "Conecte a Band 9 Active para trocar a watchface." else null
        }
        if (uploadInProgress || pendingDynamicSwap != null || dynamicCompileInFlight) {
            return if (forceNow) "Aguarde a troca/envio de watchface em andamento terminar." else null
        }

        val liveFaces = installedWatchfaces
        val studioItems = StudioLibrary.list(this)
        val studioById = studioItems.associateBy { it.id }
        val availableRefs = buildSet {
            liveFaces.forEach { add(it.id) }
            studioItems.forEach { add(WatchfaceRotation.studioRef(it.id)) }
        }
        val currentActiveId = liveFaces.firstOrNull { it.isCurrent }?.id
        val state = prefs.getWatchfaceRotationState()
        val nowCal = java.util.Calendar.getInstance()
        val decision = WatchfaceRotation.evaluate(
            config = config,
            state = state,
            installedIds = availableRefs,
            currentActiveFaceId = currentActiveId,
            nowCal = nowCal,
            forceNow = forceNow,
        ) ?: return if (forceNow) getString(R.string.svc_rot_no_face) else null

        val studioId = WatchfaceRotation.extractStudioId(decision.targetFaceId)
        if (studioId == null) {
            // Instant switch between already-installed band watchfaces
            prefs.setWatchfaceRotationState(
                WatchfaceRotation.RuntimeState(
                    lastTriggerKey = decision.triggerKey,
                    lastPoolIndex = decision.nextPoolIndex,
                    lastAppliedFaceId = decision.targetFaceId,
                    lastAppliedAtMs = nowCal.timeInMillis,
                    lastDynamicStudioId = state.lastDynamicStudioId,
                )
            )
            lastRotationStatusNote = ""
            val faceName = liveFaces.firstOrNull { it.id == decision.targetFaceId }?.name?.takeIf { it.isNotBlank() }
                ?: prefs.getCachedWatchfaces().firstOrNull { it.id == decision.targetFaceId }?.name
                ?: "ID ${decision.targetFaceId}"

            val feedback = if (currentActiveId != decision.targetFaceId) {
                bleClient.activateWatchface(decision.targetFaceId)
                onLog("Rotação: ativando $faceName (ID=${decision.targetFaceId}) · ${decision.reason}")
                "→ $faceName ✓"
            } else {
                onLog("Rotação: $faceName já está ativa (${decision.reason})")
                getString(R.string.svc_rot_already_active, faceName)
            }
            WatchfaceRotationManager.rescheduleNextAlarm(this, prefs)
            notifyUiState()
            return feedback
        }

        // Studio Library face -> Dynamic Slot ID 96
        val saved = studioById[studioId]
            ?: return if (forceNow) getString(R.string.svc_rot_studio_missing) else null
        val bandSnapshots = liveFaces.map {
            WatchfaceRotation.BandFaceSnapshot(it.id, it.name, it.isCurrent, it.canRemove)
        }
        val initialPlan = WatchfaceRotation.planDynamicSlotSwap(
            targetStudioId = studioId,
            bandFaces = bandSnapshots,
            config = config,
            lastDynamicStudioId = state.lastDynamicStudioId,
            assumeBandFull = false,
        )

        return when (initialPlan) {
            is WatchfaceRotation.DynamicSwapPlan.AlreadyActive -> {
                prefs.setWatchfaceRotationState(
                    WatchfaceRotation.RuntimeState(
                        lastTriggerKey = decision.triggerKey,
                        lastPoolIndex = decision.nextPoolIndex,
                        lastAppliedFaceId = decision.targetFaceId,
                        lastAppliedAtMs = nowCal.timeInMillis,
                        lastDynamicStudioId = studioId,
                    )
                )
                lastRotationStatusNote = ""
                onLog("Rotação: '${saved.name}' já está ativa no Slot ${WatchfaceRotation.DYNAMIC_SLOT_FACE_ID} (${decision.reason})")
                WatchfaceRotationManager.rescheduleNextAlarm(this, prefs)
                notifyUiState()
                getString(R.string.svc_rot_studio_already_active, saved.name, WatchfaceRotation.DYNAMIC_SLOT_FACE_ID)
            }
            is WatchfaceRotation.DynamicSwapPlan.ActivateExistingSlot -> {
                prefs.setWatchfaceRotationState(
                    WatchfaceRotation.RuntimeState(
                        lastTriggerKey = decision.triggerKey,
                        lastPoolIndex = decision.nextPoolIndex,
                        lastAppliedFaceId = decision.targetFaceId,
                        lastAppliedAtMs = nowCal.timeInMillis,
                        lastDynamicStudioId = studioId,
                    )
                )
                lastRotationStatusNote = ""
                bleClient.activateWatchface(initialPlan.slotId)
                onLog("Rotação: ativando '${saved.name}' em cache no Slot ${initialPlan.slotId} · ${decision.reason}")
                WatchfaceRotationManager.rescheduleNextAlarm(this, prefs)
                notifyUiState()
                "Ativando '${saved.name}' (Slot ${initialPlan.slotId}) ✓"
            }
            is WatchfaceRotation.DynamicSwapPlan.Blocked -> {
                lastRotationStatusNote = initialPlan.reason
                onLog("Rotação pausada: ${initialPlan.reason}")
                notifyUiState()
                initialPlan.reason
            }
            is WatchfaceRotation.DynamicSwapPlan.UploadToSlot -> {
                if (!forceNow && batteryPercent in 1 until WatchfaceRotation.MIN_BATTERY_FOR_DYNAMIC_UPLOAD) {
                    val msg = getString(R.string.svc_rot_low_battery, batteryPercent)
                    lastRotationStatusNote = msg
                    onLog("Rotação: $msg")
                    notifyUiState()
                    return null
                }
                dynamicCompileInFlight = true
                lastRotationStatusNote = "Compilando '${saved.name}' para o Slot ${initialPlan.slotId}..."
                onLog("Rotação: compilando '${saved.name}' (Studio) para Slot ${initialPlan.slotId} · ${decision.reason}")
                notifyUiState()
                val slotInt = initialPlan.slotId.toInt()
                val stepsGoal = prefs.dailyStepsGoal
                rotationExecutor.execute {
                    try {
                        val binBytes = StudioLibrary.compileToN69(
                            context = applicationContext,
                            item = saved,
                            faceId = slotInt,
                            stepsGoal = stepsGoal,
                        )
                        mainHandler.post {
                            dynamicCompileInFlight = false
                            if (!bleClient.isAuthenticated || uploadInProgress) {
                                lastRotationStatusNote = ""
                                notifyUiState()
                                return@post
                            }
                            val freshSnaps = installedWatchfaces.map {
                                WatchfaceRotation.BandFaceSnapshot(it.id, it.name, it.isCurrent, it.canRemove)
                            }
                            val freshPlan = WatchfaceRotation.planDynamicSlotSwap(
                                targetStudioId = studioId,
                                bandFaces = freshSnaps,
                                config = config,
                                lastDynamicStudioId = prefs.watchfaceRotationLastDynamicStudioId,
                                assumeBandFull = false,
                            )
                            if (freshPlan is WatchfaceRotation.DynamicSwapPlan.UploadToSlot) {
                                val swap = PendingDynamicSwap(studioId, saved.name, decision, config, binBytes)
                                pendingDynamicSwap = swap
                                dispatchDynamicSwapPlan(swap, freshPlan)
                            } else if (freshPlan is WatchfaceRotation.DynamicSwapPlan.Blocked) {
                                lastRotationStatusNote = freshPlan.reason
                                onLog("Rotação pausada: ${freshPlan.reason}")
                                notifyUiState()
                            } else {
                                lastRotationStatusNote = ""
                                notifyUiState()
                            }
                        }
                    } catch (e: Exception) {
                        mainHandler.post {
                            dynamicCompileInFlight = false
                            lastRotationStatusNote = "Erro ao compilar '${saved.name}': ${e.message}"
                            onLog("Rotação: erro ao compilar '${saved.name}': ${e.message}")
                            notifyUiState()
                        }
                    }
                }
                "Compilando e enviando '${saved.name}' (Slot ${initialPlan.slotId})..."
            }
        }
    }

    private fun dispatchDynamicSwapPlan(
        swap: PendingDynamicSwap,
        plan: WatchfaceRotation.DynamicSwapPlan.UploadToSlot,
    ) {
        fun startUploadStep() {
            if (!bleClient.isAuthenticated || pendingDynamicSwap !== swap) return
            lastRotationStatusNote = "Enviando '${swap.studioName}' (${(swap.binBytes.size + 512) / 1024} KB) para Slot ${plan.slotId}..."
            notifyUiState()
            bleClient.startWatchfaceUpload(plan.slotId, swap.binBytes)
        }

        fun deleteThenUploadStep() {
            if (!bleClient.isAuthenticated || pendingDynamicSwap !== swap) return
            val delId = plan.deleteFaceId
            if (delId != null) {
                lastRotationStatusNote = "Liberando slot ID=$delId para '${swap.studioName}'..."
                onLog("Rotação: removendo slot ID=$delId antes de instalar '${swap.studioName}' no Slot ${plan.slotId}...")
                notifyUiState()
                bleClient.deleteWatchface(delId)
                mainHandler.postDelayed({ startUploadStep() }, 950L)
            } else {
                startUploadStep()
            }
        }

        val anchor = plan.anchorFaceId
        if (anchor != null) {
            lastRotationStatusNote = "Preparando Slot ${plan.slotId} para '${swap.studioName}'..."
            onLog("Rotação: alternando temporariamente para ID=$anchor antes de liberar slot...")
            notifyUiState()
            bleClient.activateWatchface(anchor)
            mainHandler.postDelayed({ deleteThenUploadStep() }, 750L)
        } else {
            deleteThenUploadStep()
        }
    }

    override fun onUploadProgress(percent: Int, detail: String) {
        uploadInProgress = true
        uploadPercent = percent.coerceIn(0, 100)
        uploadDetail = detail
        val bucket = uploadPercent / 10
        if (bucket != lastNotifiedUploadBucket) {
            lastNotifiedUploadBucket = bucket
            updateStatusNotification()
        }
        for (obs in uiObservers) obs.onUploadProgress(uploadPercent, detail)
    }

    override fun onUploadFinished(success: Boolean, message: String) {
        uploadInProgress = false
        uploadPercent = if (success) 100 else 0
        uploadDetail = ""
        lastUploadMessage = message
        lastNotifiedUploadBucket = -1

        val swap = pendingDynamicSwap
        if (swap != null) {
            if (success) {
                pendingDynamicSwap = null
                lastRotationStatusNote = ""
                prefs.setWatchfaceRotationState(
                    WatchfaceRotation.RuntimeState(
                        lastTriggerKey = swap.decision.triggerKey,
                        lastPoolIndex = swap.decision.nextPoolIndex,
                        lastAppliedFaceId = swap.decision.targetFaceId,
                        lastAppliedAtMs = System.currentTimeMillis(),
                        lastDynamicStudioId = swap.studioId,
                    )
                )
                onLog("Rotação: '${swap.studioName}' instalada e ativada no Slot ${WatchfaceRotation.DYNAMIC_SLOT_FACE_ID} ✓")
                WatchfaceRotationManager.rescheduleNextAlarm(this, prefs)
            } else if (!swap.retriedAfterEvict && bleClient.lastUploadPrepareStatus in intArrayOf(3, 7)) {
                val bandSnaps = installedWatchfaces.map {
                    WatchfaceRotation.BandFaceSnapshot(it.id, it.name, it.isCurrent, it.canRemove)
                }
                val retryPlan = WatchfaceRotation.planDynamicSlotSwap(
                    targetStudioId = swap.studioId,
                    bandFaces = bandSnaps,
                    config = swap.config,
                    lastDynamicStudioId = prefs.watchfaceRotationLastDynamicStudioId,
                    assumeBandFull = true,
                )
                if (retryPlan is WatchfaceRotation.DynamicSwapPlan.UploadToSlot) {
                    swap.retriedAfterEvict = true
                    onLog("Rotação: limite da pulseira atingido (status=${bleClient.lastUploadPrepareStatus}) — liberando slot ID=${retryPlan.deleteFaceId} e tentando novamente...")
                    updateStatusNotification()
                    dispatchDynamicSwapPlan(swap, retryPlan)
                    return
                } else if (retryPlan is WatchfaceRotation.DynamicSwapPlan.Blocked) {
                    pendingDynamicSwap = null
                    lastRotationStatusNote = retryPlan.reason
                    onLog("Rotação pausada: ${retryPlan.reason}")
                } else {
                    pendingDynamicSwap = null
                    lastRotationStatusNote = getString(R.string.svc_rot_dyn_failed, message)
                }
            } else {
                pendingDynamicSwap = null
                lastRotationStatusNote = getString(R.string.svc_rot_dyn_failed, message)
                onLog("Rotação: falha ao enviar '${swap.studioName}': $message")
            }
        }

        updateStatusNotification()
        for (obs in uiObservers) obs.onUploadFinished(success, message)
    }

    override fun onWatchFindPhone(start: Boolean) {
        if (start) {
            phoneFinder.start()
            showFindPhoneNotification()
        } else {
            phoneFinder.stop()
            cancelFindNotification()
        }
    }

    override fun onWatchSilentModeRequested() {
        val am = getSystemService(android.media.AudioManager::class.java) ?: return
        val muted = am.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL
        bleClient.sendPhoneSilentMode(muted)
    }

    override fun onWatchSilentModeSet(muted: Boolean) {
        val am = getSystemService(android.media.AudioManager::class.java) ?: return
        val nm = getSystemService(NotificationManager::class.java)
        try {
            if (muted) {
                val target = if (nm?.isNotificationPolicyAccessGranted == true) {
                    android.media.AudioManager.RINGER_MODE_SILENT
                } else {
                    android.media.AudioManager.RINGER_MODE_VIBRATE
                }
                am.ringerMode = target
            } else {
                am.ringerMode = android.media.AudioManager.RINGER_MODE_NORMAL
            }
            bleClient.sendPhoneSilentMode(am.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL)
        } catch (e: SecurityException) {
            onLog("Sem permissão de Não Perturbe do Android para silenciar celular.")
            bleClient.sendPhoneSilentMode(am.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL)
        }
    }

    private fun resolveLiveVoipCallNow(): VoipCallMuteParser.ActiveCall? {
        val am = getSystemService(android.media.AudioManager::class.java)
        val liveMode = try { am?.mode ?: currentAudioMode } catch (_: Exception) { currentAudioMode }
        currentAudioMode = liveMode
        val notif = notifVoipCall ?: Band9NotificationListener.instance?.rescanActiveVoipCalls()
        if (notif != null) notifVoipCall = notif
        val resolved = VoipCallMuteParser.resolveActiveCall(notif, liveMode, am?.isMicrophoneMute == true)
        activeVoipCall = resolved
        return resolved
    }

    private fun isOnWifiNetwork(): Boolean {
        return try {
            val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (_: Exception) {
            true
        }
    }

    private fun isPcBridgeConfigured(): Boolean =
        prefs.pcBridgeEnabled &&
            prefs.pcBridgeHost.isNotBlank() &&
            PcBridgeClient.normalizePin(prefs.pcBridgePin).length >= 6 &&
            isOnWifiNetwork()

    /** Called by MainActivity or Quick Settings Tile when toggling PC Bridge ON/OFF. */
    fun onPcBridgeToggled(enabled: Boolean) {
        mainHandler.post {
            if (!enabled) {
                lastPcStatus = null
                lastPcStatusAtMs = 0L
                stopPcNotificationStream()
                unregisterWifiMonitor()
                onLog("Controle do PC desativado — controles de mídia restaurados no celular.")
                if (bleClient.isAuthenticated) {
                    if (prefs.callMuteEnabled && resolveLiveVoipCallNow() != null) {
                        emitActiveVoipCallToWatch(force = true)
                    } else if (prefs.musicEnabled) {
                        mediaBridge.emitCurrent(force = true)
                    }
                }
                notifyUiState()
            } else {
                onLog("Controle do PC ativado (${PcBridgeClient.Mode.fromPref(prefs.pcBridgeMode).label}).")
                reconcilePcNotificationStream()
                if (bleClient.isAuthenticated && isPcBridgeConfigured()) {
                    handlePcBridgeInfoRequest { }
                }
                notifyUiState()
            }
            PcBridgeTileService.requestSync(this)
        }
    }

    /** Called by MainActivity when toggling Windows PC -> Band notification mirroring. */
    fun onPcNotificationsToggled(enabled: Boolean) {
        mainHandler.post {
            if (enabled) {
                onLog("Notificações do PC → pulseira ativadas (configure os apps no painel http://127.0.0.1:8942).")
            } else {
                onLog("Notificações do PC → pulseira desativadas.")
            }
            reconcilePcNotificationStream()
            notifyUiState()
        }
    }

    private fun registerWifiMonitorIfNeeded() {
        if (wifiCallbackRegistered) return
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        try {
            val req = android.net.NetworkRequest.Builder()
                .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(req, wifiNetworkCallback)
            wifiCallbackRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterWifiMonitor() {
        if (!wifiCallbackRegistered) return
        wifiCallbackRegistered = false
        try {
            getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(wifiNetworkCallback)
        } catch (_: Exception) {
        }
    }

    private fun reconcilePcNotificationStream() {
        val wantFeature = bleClient.isAuthenticated &&
            prefs.pcBridgeEnabled &&
            prefs.pcNotificationsEnabled &&
            prefs.pcBridgeHost.isNotBlank() &&
            PcBridgeClient.normalizePin(prefs.pcBridgePin).length >= 6

        if (!wantFeature) {
            stopPcNotificationStream()
            unregisterWifiMonitor()
            return
        }
        registerWifiMonitorIfNeeded()
        if (!isOnWifiNetwork()) {
            stopPcNotificationStream()
            return
        }
        if (pcNotifStreamActive.get()) return
        startPcNotificationStream()
    }

    private fun startPcNotificationStream() {
        if (!pcNotifStreamActive.compareAndSet(false, true)) return
        val worker = Thread({
            var backoffMs = 5_000L
            while (pcNotifStreamActive.get() && bleClient.isAuthenticated && prefs.pcBridgeEnabled && prefs.pcNotificationsEnabled) {
                if (!isOnWifiNetwork()) break
                var host = prefs.pcBridgeHost
                var port = prefs.pcBridgePort
                val pin = prefs.pcBridgePin
                if (host.isBlank() || PcBridgeClient.normalizePin(pin).length < 6) break

                var wasConnected = false
                val exit = PcBridgeClient.streamNotifications(
                    rawHost = host,
                    port = port,
                    pin = pin,
                    activeSocketRef = pcNotifSocketRef,
                    onConnected = {
                        wasConnected = true
                        backoffMs = 5_000L
                        pcNotificationStreamConnected = true
                        mainHandler.post {
                            onLog("Notificações do PC conectadas ($host:$port) ✓")
                            notifyUiState()
                        }
                    },
                    onNotification = { notif ->
                        mainHandler.post { forwardPcNotificationToWatch(notif) }
                    },
                )

                val hadConn = pcNotificationStreamConnected
                pcNotificationStreamConnected = false
                if (hadConn) mainHandler.post { notifyUiState() }

                if (!pcNotifStreamActive.get()) break
                if (exit is PcBridgeClient.StreamExit.Error && exit.unauthorized) {
                    mainHandler.post { onLog("Notificações do PC: PIN recusado pelo PC.") }
                    break
                }

                // If connection never succeeded, try stateless MAC rediscovery once before backing off
                if (!wasConnected && prefs.pcBridgeMac.isNotBlank() && isOnWifiNetwork()) {
                    val now = System.currentTimeMillis()
                    if (now - lastMacRediscoverMs >= 15_000L) {
                        lastMacRediscoverMs = now
                        val found = PcBridgeClient.rediscoverByMac(prefs.pcBridgeMac, timeoutMs = 550)
                        if (found != null && (found.ip != host || found.port != port)) {
                            prefs.pcBridgeHost = found.ip
                            prefs.pcBridgePort = found.port
                            if (found.host.isNotBlank()) prefs.pcBridgeName = found.host
                            mainHandler.post { onLog("PC ${found.host} mudou de IP → ${found.ip}:${found.port} ✓") }
                            continue
                        }
                    }
                }

                try {
                    Thread.sleep(backoffMs)
                } catch (_: InterruptedException) {
                    break
                }
                backoffMs = minOf(backoffMs * 2L, 120_000L)
            }
            pcNotifStreamActive.set(false)
            pcNotificationStreamConnected = false
            mainHandler.post { notifyUiState() }
        }, "Band9PcNotifySSE")
        worker.isDaemon = true
        pcNotifThread = worker
        worker.start()
    }

    private fun stopPcNotificationStream() {
        pcNotifStreamActive.set(false)
        pcNotificationStreamConnected = false
        try {
            pcNotifSocketRef.getAndSet(null)?.close()
        } catch (_: Exception) {
        }
        try {
            pcNotifThread?.interrupt()
        } catch (_: Exception) {
        }
        pcNotifThread = null
    }

    private fun forwardPcNotificationToWatch(notif: PcBridgeClient.PcNotification) {
        if (!bleClient.isAuthenticated || !prefs.pcBridgeEnabled || !prefs.pcNotificationsEnabled) return
        val bandPkg = PcBridgeClient.mapPcAppToBandPackage(notif.appId)
        val uid = 800_000 + ((notif.id and 0x7FFF_FFFFL) % 99_999L).toInt()
        if (notif.action == "remove") {
            recentPcNotifIds.remove(notif.id)
            bleClient.dismissNotification(uid, bandPkg, null)
            return
        }
        if (prefs.dndSyncEnabled && isPhoneInDnd()) return
        if (prefs.notifyOnlyWhenWorn && bandIsWearing == false) return
        if (notif.id > 0L) {
            if (recentPcNotifIds.contains(notif.id)) return
            recentPcNotifIds.addLast(notif.id)
            while (recentPcNotifIds.size > 64) recentPcNotifIds.removeFirst()
        }
        val appLabel = notif.appName.ifBlank { "PC" }.take(36)
        val cleanTitle = notif.title.take(80)
        val cleanBody = notif.body.take(240)
        val ts = if (notif.timestampMs > 0L) notif.timestampMs else System.currentTimeMillis()
        bleClient.sendNotification(
            uid = uid,
            packageName = bandPkg,
            appName = appLabel,
            title = cleanTitle,
            text = cleanBody,
            whenMs = ts,
            key = null,
        )
    }

    private fun learnPcIdentity(status: PcBridgeClient.PcStatus) {
        if (status.mac.isNotBlank() && prefs.pcBridgeMac != status.mac) {
            prefs.pcBridgeMac = status.mac
        }
        if (status.host.isNotBlank() && prefs.pcBridgeName != status.host) {
            prefs.pcBridgeName = status.host
            PcBridgeTileService.requestSync(this)
        }
    }

    /**
     * Stateless MAC-based auto-rediscovery: if the saved IP fails with a network/timeout error
     * (e.g. router changed PC DHCP IP) and we have a saved MAC, broadcasts once on Wi-Fi LAN,
     * updates the saved IP, and retries the command transparently in the same action.
     */
    private fun executePcRequestWithMacRediscovery(
        call: (host: String, port: Int, pin: String) -> PcBridgeClient.Result<PcBridgeClient.PcStatus>,
    ): PcBridgeClient.Result<PcBridgeClient.PcStatus> {
        val host = prefs.pcBridgeHost
        val port = prefs.pcBridgePort
        val pin = prefs.pcBridgePin
        val first = call(host, port, pin)
        if (first is PcBridgeClient.Result.Ok) {
            learnPcIdentity(first.value)
            return first
        }
        if (first is PcBridgeClient.Result.Error && first.unauthorized) {
            return first
        }
        val savedMac = prefs.pcBridgeMac
        val now = System.currentTimeMillis()
        if (savedMac.isBlank() || !isOnWifiNetwork() || now - lastMacRediscoverMs < 15_000L) {
            return first
        }
        lastMacRediscoverMs = now
        val found = PcBridgeClient.rediscoverByMac(savedMac, timeoutMs = 550) ?: return first
        if (found.ip == host && found.port == port) {
            return first
        }
        prefs.pcBridgeHost = found.ip
        prefs.pcBridgePort = found.port
        if (found.host.isNotBlank()) prefs.pcBridgeName = found.host
        onLog("PC ${found.host} mudou de IP → ${found.ip}:${found.port} (MAC $savedMac) ✓")
        val retried = call(found.ip, found.port, pin)
        if (retried is PcBridgeClient.Result.Ok) {
            learnPcIdentity(retried.value)
        }
        return retried
    }

    private fun pushPcStatusToWatch(status: PcBridgeClient.PcStatus, mode: PcBridgeClient.Mode) {
        lastPcStatus = status
        lastPcStatusAtMs = System.currentTimeMillis()
        learnPcIdentity(status)
        val snap = PcBridgeClient.buildWatchMediaSnapshot(status, mode)
        mainHandler.post {
            lastMedia = snap
            if (bleClient.isAuthenticated) {
                bleClient.syncMediaInfo(snap)
            }
            notifyUiState()
        }
    }

    /** Discovers Band 9 PC Bridge instances on the local Wi-Fi LAN via UDP port 8943. */
    fun discoverPcBridgeOnLan(onDone: (List<PcBridgeClient.DiscoveredPc>) -> Unit) {
        pcBridgeExecutor.execute {
            val found = PcBridgeClient.discoverOnLan()
            mainHandler.post { onDone(found) }
        }
    }

    /** Tests connectivity + PIN against the Windows PC Bridge and syncs its live state to the Band. */
    fun testPcBridgeConnection(
        host: String,
        port: Int,
        pin: String,
        toggleMic: Boolean = false,
        onDone: (PcBridgeClient.Result<PcBridgeClient.PcStatus>) -> Unit,
    ) {
        pcBridgeExecutor.execute {
            val res = if (toggleMic) {
                PcBridgeClient.toggleMic(host, port, pin, timeoutMs = 1_500)
            } else {
                PcBridgeClient.getStatus(host, port, pin, timeoutMs = 1_500)
            }
            if (res is PcBridgeClient.Result.Ok) {
                val mode = PcBridgeClient.Mode.fromPref(prefs.pcBridgeMode)
                pushPcStatusToWatch(res.value, mode)
                mainHandler.post { reconcilePcNotificationStream() }
                onLog("PC Bridge (${res.value.host}) OK ✓ · ${if (res.value.effectiveMuted) "MIC MUTADO" else "MIC ATIVO"} · Vol ${res.value.volumePercent}%")
            } else if (res is PcBridgeClient.Result.Error) {
                onLog("PC Bridge: ${res.reason}")
            }
            mainHandler.post { onDone(res) }
        }
    }

    private fun handlePcBridgeInfoRequest(fallbackToPhone: () -> Unit) {
        val mode = PcBridgeClient.Mode.fromPref(prefs.pcBridgeMode)
        pcBridgeExecutor.execute {
            when (val res = executePcRequestWithMacRediscovery { h, p, k -> PcBridgeClient.getStatus(h, p, k, timeoutMs = 650) }) {
                is PcBridgeClient.Result.Ok -> {
                    val st = res.value
                    if (mode != PcBridgeClient.Mode.AUTO || st.hasActivePcCall) {
                        pushPcStatusToWatch(st, mode)
                    } else {
                        mainHandler.post { fallbackToPhone() }
                    }
                }
                is PcBridgeClient.Result.Error -> {
                    if (res.unauthorized) onLog("PC Bridge: ${res.reason}")
                    mainHandler.post { fallbackToPhone() }
                }
            }
        }
    }

    private fun handlePcBridgeControl(command: Int, requestedVolume: Int?, fallbackToPhone: () -> Unit) {
        val mode = PcBridgeClient.Mode.fromPref(prefs.pcBridgeMode)
        pcBridgeExecutor.execute {
            val cached = lastPcStatus
            val freshCache = cached != null && (System.currentTimeMillis() - lastPcStatusAtMs) < 5_000L
            val curStatus = if (freshCache) {
                cached
            } else {
                when (val sRes = executePcRequestWithMacRediscovery { h, p, k -> PcBridgeClient.getStatus(h, p, k, timeoutMs = 650) }) {
                    is PcBridgeClient.Result.Ok -> sRes.value
                    is PcBridgeClient.Result.Error -> {
                        if (sRes.unauthorized) onLog("PC Bridge: ${sRes.reason}")
                        mainHandler.post { fallbackToPhone() }
                        return@execute
                    }
                }
            }

            if (mode == PcBridgeClient.Mode.AUTO && curStatus?.hasActivePcCall != true) {
                mainHandler.post { fallbackToPhone() }
                return@execute
            }

            val action = PcBridgeClient.resolveWatchAction(command, mode, curStatus)
            val actionResult: PcBridgeClient.Result<PcBridgeClient.PcStatus> = executePcRequestWithMacRediscovery { h, p, k ->
                when (action) {
                    PcBridgeClient.WatchAction.TOGGLE_MIC -> PcBridgeClient.toggleMic(h, p, k)
                    PcBridgeClient.WatchAction.MEDIA_PLAY_PAUSE -> PcBridgeClient.sendMediaKey(h, p, k, "play_pause")
                    PcBridgeClient.WatchAction.MEDIA_NEXT -> PcBridgeClient.sendMediaKey(h, p, k, "next")
                    PcBridgeClient.WatchAction.MEDIA_PREV -> PcBridgeClient.sendMediaKey(h, p, k, "prev")
                    PcBridgeClient.WatchAction.ADJUST_VOLUME -> {
                        val pct = requestedVolume ?: (curStatus?.volumePercent ?: 50)
                        PcBridgeClient.setVolume(h, p, k, pct)
                    }
                    PcBridgeClient.WatchAction.REFRESH_STATUS -> PcBridgeClient.getStatus(h, p, k)
                }
            }

            when (actionResult) {
                is PcBridgeClient.Result.Ok -> {
                    val st = actionResult.value
                    if (st.message.isNotBlank()) onLog("Pulseira → PC (${st.host}): ${st.message}")
                    pushPcStatusToWatch(st, mode)
                }
                is PcBridgeClient.Result.Error -> {
                    onLog("PC Bridge: ${actionResult.reason}")
                    mainHandler.post { fallbackToPhone() }
                }
            }
        }
    }

    override fun onWatchMediaInfoRequested() {
        if (prefs.callMuteEnabled) {
            if (resolveLiveVoipCallNow() != null) {
                emitActiveVoipCallToWatch(force = true)
                return
            }
        }
        if (isPcBridgeConfigured()) {
            handlePcBridgeInfoRequest {
                if (prefs.musicEnabled) mediaBridge.emitCurrent(force = true)
            }
            return
        }
        if (prefs.musicEnabled) mediaBridge.emitCurrent(force = true)
    }

    override fun onWatchMediaControl(command: Int, volume: Int?) {
        if (prefs.callMuteEnabled) {
            val call = resolveLiveVoipCallNow()
            if (call != null) {
                handleVoipMediaControl(call, command, volume)
                return
            }
        }
        if (isPcBridgeConfigured()) {
            handlePcBridgeControl(command, volume) {
                if (prefs.musicEnabled) mediaBridge.handleWatchControl(command, volume)
            }
            return
        }
        if (prefs.musicEnabled) mediaBridge.handleWatchControl(command, volume)
    }

    override fun onWatchCallAction(reject: Boolean) {
        if (prefs.callsEnabled) callMonitor.handleWatchCallAction(reject)
    }

    override fun onWatchDismissNotifications(uids: List<Int>, keys: List<String>) {
        Band9NotificationListener.instance?.dismissOnPhone(uids, keys)
    }

    override fun onWatchOpenNotification(uid: Int, packageName: String, key: String) {
        Band9NotificationListener.instance?.openOnPhone(uid, packageName, key)
    }

    override fun onWatchWeatherRequested() {
        if (prefs.weatherEnabled && (prefs.hasWeatherCity() || prefs.weatherAutoLocation)) {
            val now = System.currentTimeMillis()
            // Cooldown prevents watch from spamming repeated weather requests every second
            if (now - lastWeatherBlePushMs < 30_000L) return
            lastWeatherBlePushMs = now
            val ageMs = now - prefs.lastWeatherFetchMs
            refreshWeatherNow(forceNetwork = ageMs > 30 * 60_000L || cachedWeather == null)
        }
    }

    // =========================================================================
    // Notifications
    // =========================================================================
    private fun notifyUiState() {
        for (obs in uiObservers) obs.onServiceStateChanged()
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val statusCh = NotificationChannel(
            CHANNEL_STATUS,
            getString(R.string.svc_channel_status_name),
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            setShowBadge(false)
            description = getString(R.string.svc_channel_status_desc)
        }
        val findCh = NotificationChannel(
            CHANNEL_FIND,
            getString(R.string.svc_channel_find_name),
            NotificationManager.IMPORTANCE_HIGH,
        )
        nm.createNotificationChannel(statusCh)
        nm.createNotificationChannel(findCh)
    }

    private fun buildStatusNotification(): Notification {
        val openPi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPi = PendingIntent.getService(
            this, 1, Intent(this, Band9CompanionService::class.java).setAction(ACTION_DISCONNECT_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val statusText = when (connectionState) {
            Band9BleClient.State.READY -> {
                if (batteryPercent >= 0) getString(R.string.svc_status_connected_bat, batteryPercent)
                else getString(R.string.svc_status_connected_ready)
            }
            Band9BleClient.State.UPLOADING -> getString(R.string.svc_status_uploading, uploadPercent)
            Band9BleClient.State.CONNECTING, Band9BleClient.State.AUTHENTICATING -> getString(R.string.svc_status_connecting)
            Band9BleClient.State.WAITING_RECONNECT -> getString(R.string.svc_status_waiting)
            Band9BleClient.State.DISCONNECTED -> getString(R.string.main_status_disconnected)
        }
        return NotificationCompat.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_band)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openPi)
            .addAction(0, getString(R.string.common_disconnect), stopPi)
            .build()
    }

    private fun promoteForegroundIfAllowed() {
        if (!prefs.backgroundServiceEnabled) return
        try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIF_ID_STATUS, buildStatusNotification(), fgsType)
        } catch (e: Exception) {
            onLog("Aviso ForegroundService: ${e.message}")
        }
    }

    private fun updateStatusNotification() {
        if (!prefs.backgroundServiceEnabled) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID_STATUS, buildStatusNotification())
    }

    private fun showFindPhoneNotification() {
        val stopPi = PendingIntent.getService(
            this, 2, Intent(this, Band9CompanionService::class.java).setAction(ACTION_STOP_FIND),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, CHANNEL_FIND)
            .setSmallIcon(R.drawable.ic_stat_band)
            .setContentTitle(getString(R.string.svc_find_title))
            .setContentText(getString(R.string.svc_find_body))
            .setAutoCancel(true)
            .setContentIntent(stopPi)
            .addAction(0, getString(R.string.svc_find_stop), stopPi)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID_FIND, n)
    }

    private fun cancelFindNotification() {
        getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID_FIND)
    }
}
