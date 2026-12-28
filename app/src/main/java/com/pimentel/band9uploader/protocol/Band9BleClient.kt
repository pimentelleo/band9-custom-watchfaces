package com.pimentel.band9uploader.protocol

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import com.pimentel.band9uploader.features.MediaBridge
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID

/**
 * Ultra-lean BLE V2 client for Xiaomi Smart Band 9 Active (Service 0xFE95, RX 005e, TX 005f).
 *
 * Battery efficiency guarantees:
 * - Zero WakeLocks, zero AlarmManager Doze wakeups, zero polling loops.
 * - Uses connectGatt(..., autoConnect = true) for passive hardware-managed reconnection when out of range.
 * - Strictly event-driven GATT callbacks on a single HandlerThread.
 */
@SuppressLint("MissingPermission")
class Band9BleClient(
    private val context: Context,
    private val listener: Listener,
) {
    data class DiscoveredDevice(
        val name: String,
        val address: String,
        val rssi: Int,
        val isXiaomi: Boolean,
        val sourceTag: String,
    )

    interface Listener {
        fun onLog(message: String)
        fun onStateChanged(state: State, detail: String = "")
        fun onDeviceFound(device: DiscoveredDevice)
        fun onBatteryUpdated(percent: Int, chargeStatus: Int)
        fun onDeviceInfoUpdated(firmware: String, model: String, serial: String)
        fun onFitnessUpdated(data: XiaomiProto.BasicFitnessData)
        fun onAlarmsUpdated(alarms: List<XiaomiProto.BandAlarm>, maxAlarms: Int)
        fun onDisplayItemsUpdated(items: List<XiaomiProto.BandAppItem>)
        fun onWristScreenUpdated(config: XiaomiProto.WristScreenConfig)
        fun onNotificationSettingUpdated(config: XiaomiProto.NotificationSettingConfig)
        fun onWearStatusUpdated(isWearing: Boolean)
        fun onDndSyncSettingUpdated(enabled: Boolean)
        fun onWatchDndStateChanged(dndOn: Boolean)
        fun onCameraRemoteUpdated(enabled: Boolean)
        fun onHeartRateConfigUpdated(config: XiaomiProto.HeartRateConfig)
        fun onSpo2ConfigUpdated(config: XiaomiProto.Spo2Config)
        fun onStressConfigUpdated(config: XiaomiProto.StressConfig)
        fun onStandingReminderUpdated(config: XiaomiProto.StandingReminderConfig)
        fun onWatchfacesUpdated(items: List<XiaomiProto.InstalledWatchface>)
        fun onUploadProgress(percent: Int, detail: String)
        fun onUploadFinished(success: Boolean, message: String)
        fun onWatchFindPhone(start: Boolean)
        fun onWatchSilentModeRequested()
        fun onWatchSilentModeSet(muted: Boolean)
        fun onWatchMediaInfoRequested()
        fun onWatchMediaControl(command: Int, volume: Int?)
        fun onWatchCallAction(reject: Boolean)
        fun onWatchDismissNotifications(uids: List<Int>, keys: List<String>)
        fun onWatchOpenNotification(uid: Int, packageName: String, key: String)
        fun onWatchWeatherRequested()
    }

    enum class State {
        DISCONNECTED,
        WAITING_RECONNECT,
        CONNECTING,
        AUTHENTICATING,
        READY,
        UPLOADING,
    }

    companion object {
        private const val TAG = "Band9Ble"
        val SERVICE_UUID: UUID = UUID.fromString("0000fe95-0000-1000-8000-00805f9b34fb")
        val HID_SERVICE_UUID: UUID = UUID.fromString("00001812-0000-1000-8000-00805f9b34fb")
        val RX_UUID: UUID = UUID.fromString("0000005e-0000-1000-8000-00805f9b34fb")
        val TX_UUID: UUID = UUID.fromString("0000005f-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private const val DEFAULT_TX_WIN = 3
        private const val MAX_TX_WIN = 4
        private const val WRITE_TIMEOUT_MS = 4000L
        private const val HANDSHAKE_PHASE_TIMEOUT_MS = 12_000L
        private const val UPLOAD_WINDOW_RETRY_MS = 3_500L
        private const val MAX_UPLOAD_WINDOW_RETRIES = 5
        private const val UPLOAD_STALL_TIMEOUT_MS = 25_000L
        private const val MAX_WRITE_BUSY_RETRIES = 6
        private const val XIAOMI_MANUFACTURER_ID = 0x038F
        private const val HUAMI_MANUFACTURER_ID = 0x0157
        private val SERVICE_PARCEL_UUID = ParcelUuid(SERVICE_UUID)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bleThread = HandlerThread("Band9Ble").apply { start() }
    private val bleHandler = Handler(bleThread.looper)

    private val isDebuggable: Boolean by lazy {
        (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    }

    private val reconnectPolicy = BleReconnectPolicy()
    private var activeConnGen = 0L
    private var gatt: BluetoothGatt? = null
    private var rxChar: BluetoothGattCharacteristic? = null
    private var txChar: BluetoothGattCharacteristic? = null
    private var maxWriteChunk = 20

    private val streamDecoder = XiaomiPacketV2.StreamDecoder()
    private val gattWriteQueue = ArrayDeque<ByteArray>()
    private var gattWriteInFlight = false
    private var writeBusyRetries = 0
    private val writeRetryRunnable = Runnable { drainGattWriteQueue() }
    private val writeTimeoutRunnable = Runnable {
        if (gattWriteInFlight) {
            log("Timeout escrita GATT (4s); avançando fila.")
            gattWriteInFlight = false
            drainGattWriteQueue()
            maybeSendMoreUploadParts()
        }
    }

    private var activeHandshakePhase: String = ""
    private val handshakeWatchdogRunnable = Runnable {
        if (!isAuthenticated && gatt != null) {
            log("Timeout na etapa '$activeHandshakePhase' (${HANDSHAKE_PHASE_TIMEOUT_MS / 1000}s) — reiniciando GATT...")
            handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
        }
    }

    private val uploadStallRunnable = Runnable {
        if (pendingUploadBytes != null) {
            if (pendingUploadDataType == XiaomiProto.MASS_DATA_TYPE_APP_ICON) {
                log("Timeout no envio do ícone de notificação — cancelando silenciosamente.")
                clearUploadState()
            } else {
                log("Upload travado (sem progresso há ${UPLOAD_STALL_TIMEOUT_MS / 1000}s; pendentes=${sentDataFrames.keys}) — abortando.")
                finishUpload(false, "Tempo limite no envio da watchface (tente novamente).")
            }
        }
    }

    private var uploadWindowRetries = 0
    private val uploadWindowRetryRunnable = Runnable {
        if (pendingUploadBytes != null && sentDataFrames.isNotEmpty() && gattWriteQueue.isEmpty() && !gattWriteInFlight) {
            if (++uploadWindowRetries <= MAX_UPLOAD_WINDOW_RETRIES) {
                log("Sem ACK há ${UPLOAD_WINDOW_RETRY_MS / 1000.0}s — reenviando janela ${sentDataFrames.keys} (tentativa $uploadWindowRetries/$MAX_UPLOAD_WINDOW_RETRIES)...")
                for (frame in sentDataFrames.values) enqueueBleFrame(frame)
                armUploadWindowRetry()
            }
        }
    }

    private var pendingReconnectRunnable: Runnable? = null

    private var peerTxWin = DEFAULT_TX_WIN
    private var peerMaxPacketSize = 32_768

    private var seqCounter = 0
    private var targetMac: String? = null
    private var secretKey: ByteArray? = null
    private var keepReconnecting = false
    private var deferReconnectToCompanionOs = false
    private var phoneNonce: ByteArray? = null
    private var sessionKeys: XiaomiSessionKeys? = null
    @Volatile
    var isAuthenticated = false
        private set

    @Volatile
    var lastUploadPrepareStatus = 0
        private set

    @Volatile
    var hasHidGattService = false
        private set

    fun currentBondState(): Int {
        return try {
            val mac = targetMac ?: return BluetoothDevice.BOND_NONE
            bluetoothAdapter?.getRemoteDevice(mac)?.bondState ?: BluetoothDevice.BOND_NONE
        } catch (_: Exception) {
            BluetoothDevice.BOND_NONE
        }
    }

    fun requestBluetoothBondForHid(): Boolean {
        return try {
            val mac = targetMac ?: return false
            val dev = bluetoothAdapter?.getRemoteDevice(mac) ?: return false
            when (dev.bondState) {
                BluetoothDevice.BOND_BONDED -> {
                    log("Bluetooth HID: pulseira já está pareada no Android ✓")
                    true
                }
                BluetoothDevice.BOND_BONDING -> {
                    log("Bluetooth HID: pareamento já está em andamento...")
                    true
                }
                else -> {
                    log("Bluetooth HID: solicitando pareamento Android (aceite o pop-up de parear para a câmera disparar)...")
                    dev.createBond()
                }
            }
        } catch (e: Exception) {
            log("Aviso pareamento Bluetooth HID: ${e.message}")
            false
        }
    }
    private var mtuHandled = false
    private val balancedPriorityRunnable = Runnable {
        if (isAuthenticated && pendingUploadBytes == null) {
            setConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED, "BALANCED (normal)")
        }
    }

    // Upload state (shared by watchface install [type=16] and on-demand notification app icons [type=50])
    private var pendingUploadId: String? = null
    private var pendingUploadDataType: Int = XiaomiProto.MASS_DATA_TYPE_WATCHFACE
    private var pendingUploadBytes: ByteArray? = null
    private var uploadParts: List<ByteArray> = emptyList()
    private var nextPartIndex = 0
    private var totalPartsCount = 0
    private var sentDataFrames = LinkedHashMap<Int, ByteArray>()
    private var unackedDataCount = 0
    private var uploadStartTimeMs = 0L

    // Recent notification package names & wireId->packageName map for resolving APP_ICON_APPLY queries
    private val recentNotifPackages = ArrayDeque<String>()
    private val wireIdToPackage = LinkedHashMap<String, String>()
    private var pendingIconResolvedPkg: String? = null
    @Volatile
    var iconCacheEpoch: Int = com.pimentel.band9uploader.features.NotificationIconEncoder.DEFAULT_ICON_CACHE_EPOCH
    @Volatile
    private var probeLoggingUntilMs: Long = 0L

    private var isScanning = false
    private var scanShowAll = false

    private fun looksLikeXiaomiName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val n = name.lowercase(Locale.ROOT)
        return n.contains("band") || n.contains("xiaomi") || n.contains("redmi") || n.contains("mi smart") || n.contains("watch")
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val addr = device.address ?: return
            val rec = result.scanRecord
            val rawName = rec?.deviceName?.takeIf { it.isNotBlank() } ?: device.name?.takeIf { it.isNotBlank() }

            val hasFe95Uuid = rec?.serviceUuids?.contains(SERVICE_PARCEL_UUID) == true
            val hasFe95Data = rec?.getServiceData(SERVICE_PARCEL_UUID) != null
            val hasXiaomiMfg = rec?.getManufacturerSpecificData(XIAOMI_MANUFACTURER_ID) != null ||
                rec?.getManufacturerSpecificData(HUAMI_MANUFACTURER_ID) != null
            val isXiaomi = hasFe95Uuid || hasFe95Data || hasXiaomiMfg || looksLikeXiaomiName(rawName)

            if (!scanShowAll && !isXiaomi && rawName == null) return

            val displayName = rawName ?: if (isXiaomi) "Dispositivo Xiaomi BLE" else "(Sem nome)"
            val tag = if (isXiaomi) "Xiaomi BLE" else "BLE"
            val item = DiscoveredDevice(displayName, addr, result.rssi, isXiaomi, tag)
            mainHandler.post { listener.onDeviceFound(item) }
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            log("Erro no scan BLE: código $errorCode")
        }
    }

    fun emitKnownDevices() {
        val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return
        val adapter = btMgr.adapter ?: return

        try {
            for (dev in btMgr.getConnectedDevices(BluetoothProfile.GATT)) {
                val addr = dev.address ?: continue
                val name = dev.name?.takeIf { it.isNotBlank() } ?: "Conectado GATT"
                mainHandler.post { listener.onDeviceFound(DiscoveredDevice(name, addr, 0, looksLikeXiaomiName(name), "Conectado agora")) }
            }
        } catch (_: Exception) {
        }

        try {
            for (dev in adapter.bondedDevices.orEmpty()) {
                val addr = dev.address ?: continue
                val name = dev.name?.takeIf { it.isNotBlank() } ?: "Pareado"
                mainHandler.post { listener.onDeviceFound(DiscoveredDevice(name, addr, -1, looksLikeXiaomiName(name), "Pareado no Android")) }
            }
        } catch (_: Exception) {
        }
    }

    fun startScan(showAllBle: Boolean = false) {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            log("Bluetooth desativado.")
            return
        }
        stopScan()
        scanShowAll = showAllBle
        emitKnownDevices()

        val scanner = adapter.bluetoothLeScanner ?: return
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        isScanning = true
        log(if (showAllBle) "Buscando todos os dispositivos BLE..." else "Buscando dispositivos pareados/conectados e Xiaomi BLE...")
        scanner.startScan(null, settings, scanCallback)
        bleHandler.postDelayed({ stopScan() }, 15_000L)
    }

    fun stopScan() {
        if (!isScanning) return
        isScanning = false
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
    }

    fun connect(
        macAddress: String,
        authKeyHex: String,
        autoReconnect: Boolean = true,
        passiveAutoConnect: Boolean = false,
        companionOsManaged: Boolean = false,
    ) {
        stopScan()
        val parsedKey = try {
            XiaomiCrypto.parseAuthKey(authKeyHex)
        } catch (e: IllegalArgumentException) {
            log("Erro na Auth Key: ${e.message}")
            setState(State.DISCONNECTED, e.message ?: "Auth Key inválida")
            return
        }

        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            log("Bluetooth desativado.")
            return
        }
        val cleanMac = macAddress.trim().uppercase(Locale.ROOT)
        if (!BluetoothAdapter.checkBluetoothAddress(cleanMac)) {
            log("Endereço MAC inválido: $cleanMac")
            return
        }

        bleHandler.post {
            disconnectInternal(notifyUi = false, clearReconnect = false)
            targetMac = cleanMac
            secretKey = parsedKey
            keepReconnecting = autoReconnect
            deferReconnectToCompanionOs = companionOsManaged
            reconnectPolicy.onExplicitConnect()
            openGatt(cleanMac, passiveAutoConnect)
        }
    }

    private fun setConnectionPriority(priority: Int, label: String) {
        val g = gatt ?: return
        val ok = g.requestConnectionPriority(priority)
        log("BLE ConnectionPriority -> $label (ok=$ok)")
    }

    private fun armPhaseWatchdog(phase: String) {
        activeHandshakePhase = phase
        bleHandler.removeCallbacks(handshakeWatchdogRunnable)
        bleHandler.postDelayed(handshakeWatchdogRunnable, HANDSHAKE_PHASE_TIMEOUT_MS)
    }

    private fun cancelPhaseWatchdog() {
        activeHandshakePhase = ""
        bleHandler.removeCallbacks(handshakeWatchdogRunnable)
    }

    private fun armUploadWatchdog() {
        bleHandler.removeCallbacks(uploadStallRunnable)
        bleHandler.postDelayed(uploadStallRunnable, UPLOAD_STALL_TIMEOUT_MS)
    }

    private fun armUploadWindowRetry() {
        bleHandler.removeCallbacks(uploadWindowRetryRunnable)
        if (sentDataFrames.isNotEmpty()) {
            bleHandler.postDelayed(uploadWindowRetryRunnable, UPLOAD_WINDOW_RETRY_MS)
        }
    }

    private fun cancelUploadWatchdog() {
        bleHandler.removeCallbacks(uploadStallRunnable)
        bleHandler.removeCallbacks(uploadWindowRetryRunnable)
        uploadWindowRetries = 0
    }

    private fun cancelPendingReconnect() {
        pendingReconnectRunnable?.let { bleHandler.removeCallbacks(it) }
        pendingReconnectRunnable = null
    }

    private fun openGatt(cleanMac: String, autoConnect: Boolean) {
        cancelPendingReconnect()
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) {
            setState(State.WAITING_RECONNECT, "Bluetooth desligado")
            return
        }
        // Always close any previous BluetoothGatt before opening a new one (prevents native client_if leaks)
        closeGattCleanly()

        isAuthenticated = false
        sessionKeys = null
        mtuHandled = false
        seqCounter = 0
        maxWriteChunk = 20
        peerTxWin = DEFAULT_TX_WIN
        writeBusyRetries = 0
        streamDecoder.reset()
        gattWriteQueue.clear()
        gattWriteInFlight = false
        clearUploadState()

        val connGen = ++activeConnGen
        if (autoConnect) {
            cancelPhaseWatchdog() // Passive hardware wait sleeps indefinitely with 0 timers
            setState(State.WAITING_RECONNECT, cleanMac)
            log("Aguardando Band 9 Active por hardware BLE (autoConnect=true, 0% CPU em Doze)...")
        } else {
            setState(State.CONNECTING, cleanMac)
            log("Conectando em $cleanMac (BLE, gen=#$connGen)...")
            armPhaseWatchdog("Conexão GATT")
        }
        val remote = adapter.getRemoteDevice(cleanMac)
        val phyMask = BluetoothDevice.PHY_LE_1M_MASK or BluetoothDevice.PHY_LE_2M_MASK
        val newGatt = remote.connectGatt(
            context,
            autoConnect,
            createGattCallback(connGen),
            BluetoothDevice.TRANSPORT_LE,
            phyMask,
            bleHandler,
        )
        if (newGatt == null) {
            log("Falha ao abrir BluetoothGatt (retornou null).")
            handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
            return
        }
        gatt = newGatt
    }

    fun disconnect() {
        bleHandler.post { disconnectInternal(notifyUi = true, clearReconnect = true) }
    }

    fun onBluetoothEnabled(): Boolean {
        val hasTarget = targetMac != null && secretKey != null && keepReconnecting
        bleHandler.post {
            val mac = targetMac
            if (keepReconnecting && mac != null && secretKey != null && gatt == null) {
                reconnectPolicy.onExplicitConnect()
                log("Bluetooth religado — armando reconexão passiva (autoConnect=true)...")
                openGatt(mac, autoConnect = true)
            }
        }
        return hasTarget
    }

    fun onBluetoothDisabled() {
        bleHandler.post {
            if (gatt != null || pendingReconnectRunnable != null) {
                log("Bluetooth desligado — fechando GATT limpo até religar.")
                handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.BLUETOOTH_OFF)
            }
        }
    }

    fun onCompanionInRange() {
        bleHandler.post {
            reconnectPolicy.onCompanionAppeared()
            val mac = targetMac ?: return@post
            if (!isAuthenticated && keepReconnecting && secretKey != null &&
                bluetoothAdapter?.isEnabled == true && pendingReconnectRunnable == null &&
                activeHandshakePhase.isEmpty()
            ) {
                log("Companion OS detectou a pulseira — acelerando reconexão direta...")
                openGatt(mac, autoConnect = false)
            }
        }
    }

    fun onCompanionOutOfRange() {
        bleHandler.post {
            // A connected BLE peripheral stops advertising, so EVENT_BLE_DISAPPEARED while
            // authenticated is a normal Android 15/16 false positive — ignore it!
            if (isAuthenticated) return@post
            reconnectPolicy.onCompanionDisappeared()
            // Never close passive autoConnect=true GATT — it runs inside the Bluetooth controller
            // at 0% CPU and guarantees automatic reconnect even if CDM misses EVENT_BLE_APPEARED.
        }
    }

    fun release() {
        stopScan()
        bleHandler.post {
            disconnectInternal(notifyUi = false, clearReconnect = true)
            bleThread.quitSafely()
        }
    }

    // =========================================================================
    // High-level Band 9 Active Commands
    // =========================================================================
    fun syncTime() = sendIfReady("Sincronizando hora e fuso...") {
        sendEncryptedProto(XiaomiProto.buildSetSystemTime())
    }

    fun requestBatteryAndInfo() = sendIfReady(null) {
        sendEncryptedProto(XiaomiProto.buildGetDeviceInfo())
        sendEncryptedProto(XiaomiProto.buildGetDeviceStatus())
    }

    fun sendNotification(
        uid: Int,
        packageName: String,
        appName: String,
        title: String,
        text: String,
        whenMs: Long,
        key: String?,
    ) = sendIfReady("Notificação encaminhada [$appName]") {
        val wirePkg = com.pimentel.band9uploader.features.NotificationIconEncoder.wireAppId(packageName, iconCacheEpoch)
        if (packageName.isNotBlank()) {
            recentNotifPackages.remove(packageName)
            recentNotifPackages.addLast(packageName)
            while (recentNotifPackages.size > 64) recentNotifPackages.removeFirst()
            wireIdToPackage[wirePkg] = packageName
            while (wireIdToPackage.size > 128) {
                val first = wireIdToPackage.keys.firstOrNull() ?: break
                wireIdToPackage.remove(first)
            }
        }
        sendEncryptedProto(XiaomiProto.buildAddNotification(uid, wirePkg, appName, title, text, whenMs, key))
    }

    fun sendFocusNotificationProbe(v2: Boolean) = sendIfReady(
        "Lab FW: enviando teste NotifyData.${if (v2) "FocusV2 (campo 15)" else "Focus v1 (campo 14)"}..."
    ) {
        probeLoggingUntilMs = System.currentTimeMillis() + 10_000L
        val uid = if (v2) 790_002 else 790_001
        val mapsPkg = "com.google.android.apps.maps"
        recentNotifPackages.remove(mapsPkg)
        recentNotifPackages.addLast(mapsPkg)
        sendEncryptedProto(XiaomiProto.buildFocusNotificationProbe(uid, v2, System.currentTimeMillis(), sequence = 1))
    }

    fun sendPhoneAlarmProbe() = sendIfReady("Lab FW: enviando teste Alarme do Celular (type=17, sub=16)...") {
        probeLoggingUntilMs = System.currentTimeMillis() + 10_000L
        sendEncryptedProto(XiaomiProto.buildPhoneAlarmAlertProbe())
    }

    /** Sends 14 read-only GET probes spaced 220ms apart and dumps every raw FW reply to the BLE Log. */
    fun runProtocolCapabilityProbe() = sendIfReady("Lab FW: iniciando sondagem somente leitura (14 recursos)...") {
        val probes = listOf(
            Triple("STORAGE_INFO", 2, 62),
            Triple("BASIC_STATUS", 2, 78),
            Triple("APP_LAYOUT", 2, 31),
            Triple("NIGHT_MODE", 2, 10),
            Triple("LOCK_SCREEN", 2, 9),
            Triple("WIDGET_V1", 2, 28),
            Triple("WIDGET_GROUP_V2", 2, 51),
            Triple("SUPPORT_WIDGET_V2", 2, 53),
            Triple("WIDGET_V3", 2, 83),
            Triple("AOD_SETTING", 2, 65),
            Triple("REMINDERS", 17, 14),
            Triple("WORLD_CLOCKS", 17, 10),
            Triple("QUICK_REPLIES", 7, 9),
            Triple("THIRDPARTY_APPS", 20, 0),
        )
        probeLoggingUntilMs = System.currentTimeMillis() + 20_000L
        probes.forEachIndexed { idx, (label, type, sub) ->
            bleHandler.postDelayed({
                if (!isAuthenticated || pendingUploadBytes != null) return@postDelayed
                log("[PROBE TX] $label (t=$type, s=$sub)")
                sendEncryptedProto(XiaomiProto.buildSimpleQuery(type, sub))
            }, idx * 220L)
        }
        bleHandler.postDelayed({
            log("[PROBE] Sondagem concluída — toque em 'Copiar' no Log BLE para compartilhar os resultados.")
        }, probes.size * 220L + 1_200L)
    }

    fun dismissNotification(uid: Int, packageName: String, key: String?) = sendIfReady(null) {
        val wirePkg = com.pimentel.band9uploader.features.NotificationIconEncoder.wireAppId(packageName, iconCacheEpoch)
        sendEncryptedProto(XiaomiProto.buildRemoveNotification(uid, wirePkg, key))
    }

    fun sendIncomingCall(callerName: String, number: String) = sendIfReady("Chamada recebida (encaminhada).") {
        sendEncryptedProto(XiaomiProto.buildIncomingCall(callerName, number))
    }

    fun sendCallEnded() = sendIfReady("Chamada encerrada na pulseira.") {
        sendEncryptedProto(XiaomiProto.buildEndCall())
    }

    fun syncMediaInfo(snap: MediaBridge.MediaSnapshot) = sendIfReady(null) {
        sendEncryptedProto(
            XiaomiProto.buildSyncPlayerInfo(
                state = snap.state,
                volumePercent = snap.volumePercent,
                playerName = snap.playerName,
                title = snap.title,
                artist = snap.artist,
                positionSec = snap.positionSec,
                durationSec = snap.durationSec,
            )
        )
    }

    fun requestAlarms() = sendIfReady(null) {
        sendEncryptedProto(XiaomiProto.buildGetAlarms())
    }

    fun addAlarm(hour: Int, minute: Int, mode: Int, weekDays: Int, enabled: Boolean, label: String) =
        sendIfReady("Adicionando alarme %02d:%02d...".format(hour, minute)) {
            sendEncryptedProto(XiaomiProto.buildAddAlarm(hour, minute, mode, weekDays, enabled, label))
            bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetAlarms()) }, 500L)
        }

    fun updateAlarm(alarm: XiaomiProto.BandAlarm) =
        sendIfReady("Atualizando alarme #${alarm.id}...") {
            sendEncryptedProto(XiaomiProto.buildUpdateAlarm(alarm))
            bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetAlarms()) }, 500L)
        }

    fun deleteAlarm(id: Int) = sendIfReady("Removendo alarme #$id...") {
        sendEncryptedProto(XiaomiProto.buildRemoveAlarm(id))
        bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetAlarms()) }, 500L)
    }

    fun requestBasicFitness() = sendIfReady("Sincronizando passos/calorias/BPM...") {
        sendEncryptedProto(XiaomiProto.buildGetBasicFitnessData())
    }

    fun requestBandSettings() = sendIfReady(null) {
        sendEncryptedProto(XiaomiProto.buildGetDisplayItems())
        sendEncryptedProto(XiaomiProto.buildGetWristScreen())
        sendEncryptedProto(XiaomiProto.buildGetNotificationSetting())
        sendEncryptedProto(XiaomiProto.buildGetBasicStatus())
        sendEncryptedProto(XiaomiProto.buildGetWearStatus())
        sendEncryptedProto(XiaomiProto.buildGetDndSyncSetting())
        sendEncryptedProto(XiaomiProto.buildGetCameraRemote())
        sendEncryptedProto(XiaomiProto.buildGetHeartRateConfig())
        sendEncryptedProto(XiaomiProto.buildGetSpo2Config())
        sendEncryptedProto(XiaomiProto.buildGetStressConfig())
        sendEncryptedProto(XiaomiProto.buildGetStandingReminderConfig())
    }

    fun setNotifyOnlyWhenWorn(enabled: Boolean, baseConfig: XiaomiProto.NotificationSettingConfig?) =
        sendIfReady(if (enabled) "Ativando 'Notificar apenas no pulso' na pulseira..." else "Desativando 'Notificar apenas no pulso' na pulseira...") {
            val cfg = XiaomiProto.NotificationSettingConfig(
                autoScreen = baseConfig?.autoScreen?.takeIf { it != XiaomiProto.OPT_NO_FEATURE } ?: XiaomiProto.OPT_ON,
                onlyLockscreen = baseConfig?.onlyLockscreen ?: XiaomiProto.OPT_NO_FEATURE,
                onlyWear = if (enabled) XiaomiProto.OPT_ON else XiaomiProto.OPT_OFF,
            )
            sendEncryptedProto(XiaomiProto.buildSetNotificationSetting(cfg))
            bleHandler.postDelayed({
                if (isAuthenticated) {
                    sendEncryptedProto(XiaomiProto.buildGetNotificationSetting())
                    sendEncryptedProto(XiaomiProto.buildGetWearStatus())
                }
            }, 450L)
        }

    fun setDisplayItems(items: List<XiaomiProto.BandAppItem>) =
        sendIfReady("Atualizando menu de apps da pulseira (${items.size} itens)...") {
            sendEncryptedProto(XiaomiProto.buildSetDisplayItems(items))
            bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetDisplayItems()) }, 600L)
        }

    fun setWristScreen(cfg: XiaomiProto.WristScreenConfig) =
        sendIfReady("Salvando configuração nativa 'Levantar pulso'...") {
            sendEncryptedProto(XiaomiProto.buildSetWristScreen(cfg))
            bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetWristScreen()) }, 500L)
        }

    fun setDndSyncEnabled(enabled: Boolean, currentPhoneDndOn: Boolean) =
        sendIfReady(if (enabled) "Ativando sincronização de DND com o celular..." else "Desativando sincronização de DND com o celular...") {
            sendEncryptedProto(XiaomiProto.buildSetDndSyncSetting(enabled))
            if (enabled) {
                bleHandler.postDelayed({
                    if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildSyncPhoneDndState(currentPhoneDndOn))
                }, 250L)
            }
            bleHandler.postDelayed({
                if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetDndSyncSetting())
            }, 500L)
        }

    fun syncPhoneDndToBand(dndOn: Boolean) =
        sendIfReady(if (dndOn) "Sincronizando DND: ATIVADO na pulseira" else "Sincronizando DND: DESATIVADO na pulseira") {
            sendEncryptedProto(XiaomiProto.buildSyncPhoneDndState(dndOn))
        }

    fun setCameraRemote(enabled: Boolean) =
        sendIfReady(if (enabled) "Ativando obturador remoto de câmera (HID)..." else "Desativando câmera remota (HID)...") {
            sendEncryptedProto(XiaomiProto.buildSetCameraRemote(enabled))
            if (enabled) {
                bleHandler.postDelayed({
                    requestBluetoothBondForHid()
                }, 400L)
            }
            bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetCameraRemote()) }, 900L)
        }

    fun sendPhoneSilentMode(muted: Boolean) = sendIfReady(null) {
        sendEncryptedProto(XiaomiProto.buildSendPhoneSilentMode(muted))
    }

    fun setHeartRateConfig(cfg: XiaomiProto.HeartRateConfig) =
        sendIfReady(if (cfg.autoEnabled) "Configurando FC automática (${if (cfg.frequencyMin == 0) "Inteligente" else "${cfg.frequencyMin} min"})..." else "Desligando FC automática (manual mantido)...") {
            sendEncryptedProto(XiaomiProto.buildSetHeartRateConfig(cfg))
            bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetHeartRateConfig()) }, 500L)
        }

    fun setSpo2Config(cfg: XiaomiProto.Spo2Config) =
        sendIfReady("Configurando SpO2 contínuo...") {
            sendEncryptedProto(XiaomiProto.buildSetSpo2Config(cfg))
            bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetSpo2Config()) }, 500L)
        }

    fun setStressConfig(cfg: XiaomiProto.StressConfig) =
        sendIfReady(if (cfg.enabled) "Ativando monitoramento de estresse..." else "Desligando monitoramento de estresse...") {
            sendEncryptedProto(XiaomiProto.buildSetStressConfig(cfg))
            bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetStressConfig()) }, 500L)
        }

    fun setStandingReminderConfig(cfg: XiaomiProto.StandingReminderConfig) =
        sendIfReady(if (cfg.enabled) "Ativando alerta de sedentarismo..." else "Desligando alerta de sedentarismo...") {
            sendEncryptedProto(XiaomiProto.buildSetStandingReminderConfig(cfg))
            bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildGetStandingReminderConfig()) }, 500L)
        }

    fun setStepsGoal(stepsGoal: Int) =
        sendIfReady("Atualizando meta diária na pulseira (${stepsGoal} passos)...") {
            sendEncryptedProto(XiaomiProto.buildSetStepsGoal(stepsGoal))
        }

    fun applyBandMaxBatterySensors(
        baseHr: XiaomiProto.HeartRateConfig?,
        baseSpo2: XiaomiProto.Spo2Config?,
        baseStress: XiaomiProto.StressConfig?,
        baseStanding: XiaomiProto.StandingReminderConfig?,
    ) = sendIfReady("Aplicando Economia Máxima de sensores na pulseira (medição manual preservada)...") {
        sendEncryptedProto(
            XiaomiProto.buildSetHeartRateConfig(
                (baseHr ?: XiaomiProto.HeartRateConfig()).copy(autoEnabled = false, assistSleep = false)
            )
        )
        sendEncryptedProto(
            XiaomiProto.buildSetSpo2Config(
                (baseSpo2 ?: XiaomiProto.Spo2Config()).copy(mode = XiaomiProto.SPO2_MODE_OFF)
            )
        )
        sendEncryptedProto(
            XiaomiProto.buildSetStressConfig(
                (baseStress ?: XiaomiProto.StressConfig()).copy(enabled = false, relaxReminderEnabled = false)
            )
        )
        sendEncryptedProto(
            XiaomiProto.buildSetStandingReminderConfig(
                (baseStanding ?: XiaomiProto.StandingReminderConfig()).copy(enabled = false)
            )
        )
        bleHandler.postDelayed({
            if (isAuthenticated) {
                sendEncryptedProto(XiaomiProto.buildGetHeartRateConfig())
                sendEncryptedProto(XiaomiProto.buildGetSpo2Config())
                sendEncryptedProto(XiaomiProto.buildGetStressConfig())
                sendEncryptedProto(XiaomiProto.buildGetStandingReminderConfig())
            }
        }, 700L)
    }

    fun sendWeather(snapshot: XiaomiProto.WeatherSnapshot) =
        sendIfReady("Enviando clima (${snapshot.cityName}, ${snapshot.tempC}°C, ${snapshot.pubTimeIso})...") {
            sendEncryptedProto(XiaomiProto.buildWeatherConfigCelsius())
            sendEncryptedProto(XiaomiProto.buildWeatherAddLocation(snapshot.cityName))
            sendEncryptedProto(XiaomiProto.buildWeatherSetLocations(snapshot.cityName))
            sendEncryptedProto(XiaomiProto.buildWeatherLatest(snapshot))
            if (snapshot.daily.isNotEmpty()) {
                sendEncryptedProto(XiaomiProto.buildWeatherDailyForecast(snapshot))
            }
            if (snapshot.hourly.isNotEmpty()) {
                sendEncryptedProto(XiaomiProto.buildWeatherHourlyForecast(snapshot))
            }
        }

    fun sendCalendarEvents(events: List<XiaomiProto.CalendarEventItem>, disabled: Boolean = false) =
        sendIfReady(if (disabled) "Limpando eventos do calendário na pulseira..." else "Sincronizando ${events.size} eventos do calendário...") {
            sendEncryptedProto(XiaomiProto.buildCalendarSync(events, disabled = disabled))
        }

    fun requestWatchfaceList() = sendIfReady(null) {
        sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest())
    }

    fun activateWatchface(id: String) = sendIfReady("Ativando watchface ID=$id...") {
        sendEncryptedProto(XiaomiProto.buildWatchfaceSet(id))
        bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest()) }, 600L)
    }

    fun deleteWatchface(id: String) = sendIfReady("Removendo watchface ID=$id...") {
        sendEncryptedProto(XiaomiProto.buildWatchfaceDelete(id))
        bleHandler.postDelayed({ if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest()) }, 700L)
    }

    fun startWatchfaceUpload(faceId: String, binBytes: ByteArray) {
        bleHandler.post {
            if (!isAuthenticated) {
                log("Não autenticado. Conecte na Band 9 Active primeiro.")
                return@post
            }
            if (pendingUploadBytes != null) {
                log("Já existe um envio em andamento.")
                return@post
            }
            pendingUploadId = faceId
            pendingUploadDataType = XiaomiProto.MASS_DATA_TYPE_WATCHFACE
            pendingUploadBytes = binBytes
            lastUploadPrepareStatus = 0
            sentDataFrames.clear()
            unackedDataCount = 0
            uploadParts = emptyList()
            nextPartIndex = 0
            uploadStartTimeMs = System.currentTimeMillis()

            bleHandler.removeCallbacks(balancedPriorityRunnable)
            setConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH, "HIGH (upload watchface)")
            setState(State.UPLOADING, "Preparando envio...")
            armUploadWatchdog()
            mainHandler.post { listener.onUploadProgress(0, "Solicitando permissão à pulseira...") }
            log("Iniciando instalação watchface ID=$faceId (${binBytes.size} bytes)...")
            sendEncryptedProto(XiaomiProto.buildWatchfacePrepareInstall(faceId, binBytes.size))
        }
    }

    private inline fun sendIfReady(logMsg: String?, crossinline block: () -> Unit) {
        bleHandler.post {
            // Do not interleave non-essential notifications/media/weather mid-upload (keeps V2 seq clean)
            if (!isAuthenticated || pendingUploadBytes != null) return@post
            if (logMsg != null) log(logMsg)
            block()
        }
    }

    // =========================================================================
    // Internals — Hardened GATT State Machine & Protocol V2
    // =========================================================================
    private fun closeGattCleanly() {
        // Bump generation immediately so any in-flight Android BT callbacks from old GATT are ignored
        activeConnGen++
        val old = gatt
        gatt = null
        rxChar = null
        txChar = null
        if (old != null) {
            try {
                old.disconnect()
            } catch (_: Exception) {
            }
            try {
                old.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun disconnectInternal(notifyUi: Boolean, clearReconnect: Boolean) {
        cancelPendingReconnect()
        cancelPhaseWatchdog()
        cancelUploadWatchdog()
        bleHandler.removeCallbacks(writeTimeoutRunnable)
        bleHandler.removeCallbacks(writeRetryRunnable)
        bleHandler.removeCallbacks(balancedPriorityRunnable)
        gattWriteQueue.clear()
        gattWriteInFlight = false
        writeBusyRetries = 0
        val hadUpload = pendingUploadBytes != null
        clearUploadState()
        isAuthenticated = false
        sessionKeys = null
        if (clearReconnect) {
            keepReconnecting = false
        }
        closeGattCleanly()
        if (hadUpload) {
            mainHandler.post { listener.onUploadFinished(false, "Conexão BLE interrompida durante o envio.") }
        }
        if (notifyUi) {
            setState(State.DISCONNECTED)
            log("Desconectado.")
        }
    }

    private fun clearUploadState() {
        cancelUploadWatchdog()
        pendingUploadId = null
        pendingUploadDataType = XiaomiProto.MASS_DATA_TYPE_WATCHFACE
        pendingUploadBytes = null
        uploadParts = emptyList()
        nextPartIndex = 0
        totalPartsCount = 0
        sentDataFrames.clear()
        unackedDataCount = 0
    }

    private fun handleDisconnectAndSchedule(reason: BleReconnectPolicy.DisconnectReason) {
        pendingIconResolvedPkg = null
        val clearReconnect = reason == BleReconnectPolicy.DisconnectReason.USER_REQUESTED ||
            reason == BleReconnectPolicy.DisconnectReason.AUTH_REJECTED
        disconnectInternal(notifyUi = false, clearReconnect = clearReconnect)
        if (clearReconnect) {
            val detail = if (reason == BleReconnectPolicy.DisconnectReason.AUTH_REJECTED) "Auth Key recusada" else ""
            setState(State.DISCONNECTED, detail)
            log(if (detail.isNotEmpty()) "Desconectado ($detail)." else "Desconectado.")
            return
        }

        val mac = targetMac ?: run {
            setState(State.DISCONNECTED)
            return
        }
        if (secretKey == null) {
            setState(State.DISCONNECTED)
            return
        }

        when (val action = reconnectPolicy.decideNextAction(reason, keepReconnecting, deferReconnectToCompanionOs)) {
            BleReconnectPolicy.Action.Stop -> {
                setState(State.DISCONNECTED)
            }
            BleReconnectPolicy.Action.WaitForBluetooth -> {
                setState(State.WAITING_RECONNECT, "Bluetooth desligado")
            }
            is BleReconnectPolicy.Action.ConnectFast -> {
                setState(State.CONNECTING, "Reconectando (${action.attempt}/2)...")
                log("Queda transitória — tentativa rápida ${action.attempt}/2 em ${action.delayMs}ms...")
                val r = Runnable {
                    pendingReconnectRunnable = null
                    if (keepReconnecting && gatt == null && bluetoothAdapter?.isEnabled == true) {
                        openGatt(mac, autoConnect = false)
                    }
                }
                pendingReconnectRunnable = r
                bleHandler.postDelayed(r, action.delayMs)
            }
            is BleReconnectPolicy.Action.ConnectPassive -> {
                setState(State.WAITING_RECONNECT, mac)
                log("Entrando em espera passiva no chip Bluetooth (autoConnect=true, 0% CPU em Doze)...")
                val r = Runnable {
                    pendingReconnectRunnable = null
                    if (keepReconnecting && gatt == null && bluetoothAdapter?.isEnabled == true) {
                        openGatt(mac, autoConnect = true)
                    }
                }
                pendingReconnectRunnable = r
                bleHandler.postDelayed(r, action.delayMs)
            }
        }
    }

    private fun createGattCallback(connGen: Long): BluetoothGattCallback = object : BluetoothGattCallback() {
        private fun isStale(g: BluetoothGatt): Boolean = connGen != activeConnGen || g !== gatt

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            bleHandler.post {
                if (isStale(g)) {
                    // Close orphaned GATT instance if Android delivered a late callback for an old handle
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        try { g.disconnect(); g.close() } catch (_: Exception) {}
                    }
                    return@post
                }
                if (status != BluetoothGatt.GATT_SUCCESS && newState != BluetoothProfile.STATE_CONNECTED) {
                    log("BLE desconectado: ${BleReconnectPolicy.describeGattStatus(status)}.")
                    handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
                    return@post
                }
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        log("GATT conectado (gen=#$connGen)! Descobrindo serviços...")
                        setState(State.CONNECTING, "Serviços GATT...")
                        armPhaseWatchdog("Descoberta de serviços GATT")
                        bleHandler.postDelayed({
                            if (!isStale(g) && !g.discoverServices()) {
                                log("discoverServices() retornou false — reiniciando...")
                                handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
                            }
                        }, 350L)
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        log("Pulseira desconectou (${BleReconnectPolicy.describeGattStatus(status)}).")
                        handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            bleHandler.post {
                if (isStale(g)) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    log("Falha discoverServices (${BleReconnectPolicy.describeGattStatus(status)}).")
                    handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
                    return@post
                }
                val service = g.getService(SERVICE_UUID)
                hasHidGattService = g.getService(HID_SERVICE_UUID) != null
                rxChar = service?.getCharacteristic(RX_UUID)
                txChar = service?.getCharacteristic(TX_UUID)
                if (rxChar == null || txChar == null) {
                    log("Serviço 0xFE95 / BLE V2 (005e/005f) não encontrado.")
                    handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
                    return@post
                }
                log("BLE V2 (005e/005f) encontrado. Negociando MTU 512...")
                armPhaseWatchdog("Negociação MTU / CCCD")
                mtuHandled = false
                g.requestMtu(512)
                bleHandler.postDelayed({
                    if (!isStale(g) && !mtuHandled) {
                        mtuHandled = true
                        enableNotifications(g)
                    }
                }, 2000L)
            }
        }

        override fun onServiceChanged(g: BluetoothGatt) {
            bleHandler.post {
                if (isStale(g)) return@post
                log("GATT onServiceChanged recebido — redescobrindo serviços...")
                isAuthenticated = false
                setState(State.CONNECTING, "Atualizando serviços...")
                armPhaseWatchdog("Redescoberta GATT")
                if (!g.discoverServices()) {
                    handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            bleHandler.post {
                if (isStale(g)) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    maxWriteChunk = minOf(512, maxOf(20, mtu - 3))
                    log("MTU=$mtu (chunk=$maxWriteChunk B)")
                }
                if (!mtuHandled) {
                    mtuHandled = true
                    enableNotifications(g)
                }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            bleHandler.post {
                if (isStale(g)) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    log("Falha CCCD (${BleReconnectPolicy.describeGattStatus(status)}).")
                    handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
                    return@post
                }
                setState(State.AUTHENTICATING, "Sessão V2...")
                armPhaseWatchdog("SESSION_CONFIG")
                log("Notificações RX ativas. Enviando SESSION_CONFIG...")
                enqueueBleFrame(XiaomiPacketV2.encodeSessionStartRequest(seq = 0))
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            bleHandler.post {
                if (isStale(g)) return@post
                bleHandler.removeCallbacks(writeTimeoutRunnable)
                gattWriteInFlight = false
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    log("Aviso onCharacteristicWrite (${BleReconnectPolicy.describeGattStatus(status)}).")
                }
                drainGattWriteQueue()
                maybeSendMoreUploadParts()
            }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            val copy = value.copyOf()
            bleHandler.post {
                if (!isStale(g)) handleIncomingBleBytes(g, characteristic.uuid, copy)
            }
        }
    }

    private fun enableNotifications(g: BluetoothGatt) {
        val rx = rxChar ?: return
        g.setCharacteristicNotification(rx, true)
        val cccd = rx.getDescriptor(CCCD_UUID) ?: run {
            log("CCCD ausente.")
            handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
            return
        }
        val rc = g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        if (rc != BluetoothStatusCodes.SUCCESS) {
            log("Falha ao habilitar CCCD (rc=$rc).")
            handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
        }
    }

    private fun handleIncomingBleBytes(g: BluetoothGatt, charUuid: UUID, bytes: ByteArray) {
        if (g != gatt || charUuid != RX_UUID) return
        val packets = streamDecoder.appendAndDrain(bytes)
        for (pkt in packets) {
            when (pkt) {
                is XiaomiPacketV2.Packet.SessionConfig -> {
                    peerTxWin = (pkt.txWin ?: DEFAULT_TX_WIN).coerceIn(1, MAX_TX_WIN)
                    peerMaxPacketSize = (pkt.maxPacketSize ?: 32_768).coerceIn(4096, 65_535)
                    log("SESSION_CONFIG OK (maxPkt=${pkt.maxPacketSize}, txWin=${pkt.txWin} -> janela=$peerTxWin). Autenticando...")
                    startAuthHandshake()
                }
                is XiaomiPacketV2.Packet.Ack -> {
                    if (ackSentFramesUpTo(pkt.seq)) {
                        uploadWindowRetries = 0
                        unackedDataCount = sentDataFrames.size
                        armUploadWatchdog()
                        armUploadWindowRetry()
                        emitUploadProgressIfActive()
                        maybeSendMoreUploadParts()
                    }
                }
                is XiaomiPacketV2.Packet.Nack -> {
                    log("NACK seq=${pkt.seq}; retransmitindo...")
                    if (pendingUploadBytes != null) {
                        armUploadWatchdog()
                        armUploadWindowRetry()
                    }
                    retransmitFromSeq(pkt.seq)
                }
                is XiaomiPacketV2.Packet.Data -> {
                    enqueueBleFrame(XiaomiPacketV2.encodeAck(pkt.seq))
                    if (pkt.channel == XiaomiPacketV2.CHANNEL_PROTOBUF) {
                        val plain = try {
                            pkt.decryptedPayload(sessionKeys)
                        } catch (e: Exception) {
                            log("Erro decrypt seq=${pkt.seq}: ${e.message}")
                            continue
                        }
                        handleProtobufCommand(plain)
                    }
                }
            }
        }
    }

    private fun startAuthHandshake() {
        val nonce = XiaomiCrypto.randomNonce16()
        phoneNonce = nonce
        armPhaseWatchdog("Auth 1/2 (DeviceVerify)")
        log("Auth 1/2: enviando phoneNonce...")
        sendPlaintextProto(XiaomiProto.buildAuthVerify(nonce))
    }

    private fun handleProtobufCommand(protoBytes: ByteArray) {
        if (System.currentTimeMillis() < probeLoggingUntilMs) {
            log("[PROBE RX] ${XiaomiProto.summarizePacketForProbe(protoBytes)}")
        }
        when (val cmd = XiaomiProto.parseWearPacket(protoBytes)) {
            is XiaomiProto.IncomingCommand.DeviceVerify -> {
                val key = secretKey ?: return
                val pNonce = phoneNonce ?: return
                val keys = XiaomiCrypto.deriveSessionKeys(key, pNonce, cmd.deviceRandom)
                if (!XiaomiCrypto.verifyWatchHmac(keys, cmd.deviceRandom, pNonce, cmd.deviceSign)) {
                    log("ERRO: HMAC inválido! Confira a Auth Key (32 hex).")
                    handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.AUTH_REJECTED)
                    return
                }
                sessionKeys = keys
                val appSign = XiaomiCrypto.computeAppSign(keys, pNonce, cmd.deviceRandom)
                val region = Locale.getDefault().language.take(2).uppercase(Locale.ROOT).ifEmpty { "BR" }
                val companion = XiaomiProto.buildCompanionDevice(Build.VERSION.SDK_INT, Build.MODEL ?: "Android", region)
                val encCompanion = XiaomiCrypto.encryptCompanionDevice(keys, companion)
                armPhaseWatchdog("Auth 2/2 (DeviceConfirm)")
                log("Auth 2/2: HMAC verificado! Enviando AppConfirm...")
                sendPlaintextProto(XiaomiProto.buildAuthConfirm(appSign, encCompanion))
            }

            is XiaomiProto.IncomingCommand.DeviceConfirm -> {
                if (!cmd.confirmed) {
                    log("ERRO: Pulseira recusou Auth Confirm.")
                    handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.AUTH_REJECTED)
                    return
                }
                cancelPhaseWatchdog()
                reconnectPolicy.onAuthenticated()
                isAuthenticated = true
                setState(State.READY, "Conectada")
                log("Autenticado com sucesso na Band 9 Active!")
                // Keep Android default BALANCED BLE priority (never force LOW_POWER, which stalls
                // notifications when Band 9 Active enters screen-off sleep; zero extra phone CPU in Doze).
                bleHandler.removeCallbacks(balancedPriorityRunnable)
                bleHandler.postDelayed(balancedPriorityRunnable, 1_500L)
            }

            is XiaomiProto.IncomingCommand.BatteryStatus -> {
                log("Bateria da pulseira: ${cmd.percent}% (status=${cmd.chargeStatus})")
                mainHandler.post { listener.onBatteryUpdated(cmd.percent, cmd.chargeStatus) }
            }

            is XiaomiProto.IncomingCommand.DeviceInfo -> {
                log("Dispositivo: ${cmd.model} · FW ${cmd.firmware}")
                mainHandler.post { listener.onDeviceInfoUpdated(cmd.firmware, cmd.model, cmd.serial) }
            }

            is XiaomiProto.IncomingCommand.FindPhone -> {
                log(if (cmd.start) "Pulseira acionou: Encontrar celular!" else "Pulseira parou: Encontrar celular.")
                mainHandler.post { listener.onWatchFindPhone(cmd.start) }
            }

            is XiaomiProto.IncomingCommand.FitnessBasic -> {
                val d = cmd.data
                log("Saúde hoje: ${d.steps} passos · ${d.calories} kcal · ${d.distanceMeters}m · ${d.heartRate} bpm")
                mainHandler.post { listener.onFitnessUpdated(d) }
            }

            is XiaomiProto.IncomingCommand.AlarmList -> {
                log("Alarmes recebidos: ${cmd.alarms.size}/${cmd.maxAlarms}")
                mainHandler.post { listener.onAlarmsUpdated(cmd.alarms, cmd.maxAlarms) }
            }

            is XiaomiProto.IncomingCommand.DisplayItemsReply -> {
                log("Menu da pulseira: ${cmd.items.size} apps.")
                mainHandler.post { listener.onDisplayItemsUpdated(cmd.items) }
            }

            is XiaomiProto.IncomingCommand.WristScreenReply -> {
                mainHandler.post { listener.onWristScreenUpdated(cmd.config) }
            }

            is XiaomiProto.IncomingCommand.SystemSettingsReply -> {
                cmd.notificationSetting?.let { cfg ->
                    val wearLabel = when (cfg.onlyWear) {
                        XiaomiProto.OPT_ON -> "APENAS NO PULSO"
                        XiaomiProto.OPT_OFF -> "SEMPRE"
                        else -> "NÃO SUPORTADO (0)"
                    }
                    log("Notificação nativa da pulseira: only_wear=$wearLabel (auto_screen=${cfg.autoScreen}, only_lock=${cfg.onlyLockscreen})")
                    mainHandler.post { listener.onNotificationSettingUpdated(cfg) }
                }
                cmd.dndSyncEnabled?.let { enabled ->
                    log("Sincronização DND reportada pela pulseira: ${if (enabled) "ATIVA" else "DESATIVADA"}")
                    mainHandler.post { listener.onDndSyncSettingUpdated(enabled) }
                }
            }

            is XiaomiProto.IncomingCommand.WearStatusReply -> {
                log("Sensor de pulso (sub=${cmd.sourceSubtype}): ${if (cmd.isWearing) "NO PULSO" else "FORA DO PULSO"}")
                mainHandler.post { listener.onWearStatusUpdated(cmd.isWearing) }
            }

            is XiaomiProto.IncomingCommand.WatchDndStateChanged -> {
                log(if (cmd.dndOn) "Pulseira ativou Não Perturbe." else "Pulseira desativou Não Perturbe.")
                mainHandler.post { listener.onWatchDndStateChanged(cmd.dndOn) }
            }

            is XiaomiProto.IncomingCommand.CameraRemoteReply -> {
                val bonded = currentBondState() == BluetoothDevice.BOND_BONDED
                log("Câmera remota na pulseira: ${if (cmd.enabled) "ATIVA" else "DESATIVADA"} (Bond HID=${if (bonded) "SIM" else "NÃO"}, GATT 0x1812=${if (hasHidGattService) "SIM" else "NÃO"})")
                mainHandler.post { listener.onCameraRemoteUpdated(cmd.enabled) }
            }

            is XiaomiProto.IncomingCommand.WatchSilentModeRequest -> {
                mainHandler.post { listener.onWatchSilentModeRequested() }
            }

            is XiaomiProto.IncomingCommand.WatchSilentModeSet -> {
                log(if (cmd.muted) "Pulseira solicitou silenciar celular." else "Pulseira solicitou som normal no celular.")
                mainHandler.post { listener.onWatchSilentModeSet(cmd.muted) }
            }

            is XiaomiProto.IncomingCommand.HeartRateConfigReply -> {
                mainHandler.post { listener.onHeartRateConfigUpdated(cmd.config) }
            }

            is XiaomiProto.IncomingCommand.Spo2ConfigReply -> {
                mainHandler.post { listener.onSpo2ConfigUpdated(cmd.config) }
            }

            is XiaomiProto.IncomingCommand.StressConfigReply -> {
                mainHandler.post { listener.onStressConfigUpdated(cmd.config) }
            }

            is XiaomiProto.IncomingCommand.StandingReminderReply -> {
                mainHandler.post { listener.onStandingReminderUpdated(cmd.config) }
            }

            is XiaomiProto.IncomingCommand.WatchMediaInfoRequest -> {
                mainHandler.post { listener.onWatchMediaInfoRequested() }
            }

            is XiaomiProto.IncomingCommand.WatchMediaControl -> {
                log("Comando de música da pulseira: cmd=${cmd.command}, vol=${cmd.volume}")
                mainHandler.post { listener.onWatchMediaControl(cmd.command, cmd.volume) }
            }

            is XiaomiProto.IncomingCommand.WatchCallAction -> {
                mainHandler.post { listener.onWatchCallAction(cmd.reject) }
            }

            is XiaomiProto.IncomingCommand.WatchDismissNotifications -> {
                mainHandler.post { listener.onWatchDismissNotifications(cmd.uids, cmd.keys) }
            }

            is XiaomiProto.IncomingCommand.WatchOpenNotification -> {
                val realPkg = resolveRealPackageForWireId(cmd.packageName) ?: cmd.packageName
                log("Pulseira solicitou abrir notificação no celular (uid=${cmd.uid}, pkg=$realPkg).")
                mainHandler.post { listener.onWatchOpenNotification(cmd.uid, realPkg, cmd.key) }
            }

            is XiaomiProto.IncomingCommand.WatchAppIconQuery -> {
                handleAppIconQuery(cmd.packageName)
            }

            is XiaomiProto.IncomingCommand.WatchAppIconPrepareReply -> {
                handleAppIconPrepareReply(cmd)
            }

            is XiaomiProto.IncomingCommand.WatchWeatherRequest -> {
                log("Pulseira pediu atualização de clima.")
                mainHandler.post { listener.onWatchWeatherRequested() }
            }

            is XiaomiProto.IncomingCommand.WatchfaceList -> {
                log("Watchfaces: ${cmd.items.size} encontradas.")
                mainHandler.post { listener.onWatchfacesUpdated(cmd.items) }
            }

            is XiaomiProto.IncomingCommand.WatchfacePrepareReply -> {
                val bytes = pendingUploadBytes ?: return
                log("PrepareInstall: ${XiaomiProto.prepareStatusName(cmd.status)}")
                if (cmd.status != 0) {
                    lastUploadPrepareStatus = cmd.status
                    finishUpload(false, "Pulseira recusou preparo: ${XiaomiProto.prepareStatusName(cmd.status)}")
                    return
                }
                armUploadWatchdog()
                mainHandler.post { listener.onUploadProgress(1, "Pulseira aceitou! Negociando blocos...") }
                val md5 = XiaomiCrypto.md5(bytes)
                sendEncryptedProto(XiaomiProto.buildMassPrepareRequest(XiaomiProto.MASS_DATA_TYPE_WATCHFACE, md5, bytes.size))
            }

            is XiaomiProto.IncomingCommand.MassPrepareReply -> {
                val bytes = pendingUploadBytes ?: return
                val isIcon = pendingUploadDataType == XiaomiProto.MASS_DATA_TYPE_APP_ICON
                log("MassPrepare${if (isIcon) " (ícone)" else ""}: ${XiaomiProto.prepareStatusName(cmd.status)}, resume=${cmd.resumePos}, slice=${cmd.chunkSize}")
                if (cmd.status != 0) {
                    if (isIcon) {
                        log("Pulseira recusou upload do ícone: ${XiaomiProto.prepareStatusName(cmd.status)}")
                        clearUploadState()
                    } else {
                        lastUploadPrepareStatus = cmd.status
                        finishUpload(false, "Pulseira recusou upload: ${XiaomiProto.prepareStatusName(cmd.status)}")
                    }
                    return
                }
                armUploadWatchdog()
                if (!isIcon) {
                    mainHandler.post { listener.onUploadProgress(2, "Iniciando envio dos dados...") }
                }
                prepareDataPartsAndStart(bytes, cmd.resumePos, cmd.chunkSize)
            }

            is XiaomiProto.IncomingCommand.WatchfaceInstallResult -> {
                log("InstallResult (ID=${cmd.id}): ${XiaomiProto.installResultName(cmd.code)}")
                val ok = cmd.code == 2 || cmd.code == 3
                if (pendingUploadBytes != null || !ok) {
                    finishUpload(ok, XiaomiProto.installResultName(cmd.code))
                }
                if (ok) sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest())
            }

            is XiaomiProto.IncomingCommand.WatchfaceAck -> {
                log("Watchface ACK subtype=${cmd.subtype}: ok=${cmd.success}")
            }

            is XiaomiProto.IncomingCommand.Unknown -> {
                if (cmd.type == XiaomiProto.TYPE_SYSTEM && cmd.subtype in intArrayOf(7, 8, 14, 15, 22, 23, 24, 25, 42, 78, 79, 90, 91, 93)) {
                    log("System reply type=${cmd.type} sub=${cmd.subtype} err=${cmd.errorCode}")
                } else if (isDebuggable) {
                    Log.d(TAG, "Unhandled packet type=${cmd.type} subtype=${cmd.subtype} err=${cmd.errorCode}")
                }
            }
        }
    }

    /**
     * Advances the non-ROM notification icon cache epoch so the Band 9 Active allocates clean new
     * flash slots via its native APP_ICON_APPLY (7,16) flow on each app's next notification.
     *
     * NOTE: Band 9 Active firmware ignores `package_name` in unsolicited PREPARE_APP_ICON (7,15)
     * and always overwrites `notify_icon_head[count - 1]`, so we must NEVER send unsolicited
     * PREPARE_APP_ICON loops.
     */
    fun resetIconCacheEpoch(newEpoch: Int) {
        bleHandler.post {
            iconCacheEpoch = newEpoch.coerceAtLeast(1)
            pendingIconResolvedPkg = null
            log("Cache de ícones renovado (ciclo #$iconCacheEpoch) ✓ — na próxima notificação cada app enviará o ícone limpo em bloco único.")
        }
    }

    private fun resolveRealPackageForWireId(requestedId: String): String? {
        if (requestedId.isBlank()) return null
        val encoder = com.pimentel.band9uploader.features.NotificationIconEncoder
        wireIdToPackage[requestedId]?.let { return it }
        wireIdToPackage.entries.lastOrNull { (k, _) -> k.startsWith(requestedId) }?.value?.let { return it }
        if (encoder.loadAppIcon(context, requestedId) != null) return requestedId
        val ep = iconCacheEpoch
        recentNotifPackages.lastOrNull { p ->
            p.startsWith(requestedId) || encoder.wireAppId(p, ep).startsWith(requestedId)
        }?.let { return it }
        return try {
            context.packageManager.getInstalledApplications(0).firstOrNull { info ->
                val p = info.packageName
                p.startsWith(requestedId) || encoder.wireAppId(p, ep).startsWith(requestedId)
            }?.packageName
        } catch (_: Exception) {
            null
        }
    }

    private fun handleAppIconQuery(requestedPkg: String) {
        if (pendingUploadBytes != null) return
        val encoder = com.pimentel.band9uploader.features.NotificationIconEncoder
        val fullPkg = resolveRealPackageForWireId(requestedPkg)
        if (fullPkg == null || encoder.loadAppIcon(context, fullPkg) == null) {
            log("Ícone solicitado pela pulseira não encontrado no Android: $requestedPkg")
            return
        }
        pendingIconResolvedPkg = fullPkg
        log("Pulseira pediu ícone de $fullPkg ($requestedPkg) — preparando envio...")
        sendEncryptedProto(XiaomiProto.buildPrepareAppIconRequest(requestedPkg))
    }

    private fun handleAppIconPrepareReply(reply: XiaomiProto.IncomingCommand.WatchAppIconPrepareReply) {
        val fullPkg = pendingIconResolvedPkg ?: return
        pendingIconResolvedPkg = null
        if (pendingUploadBytes != null) return
        if (reply.status != 0) {
            log("Pulseira recusou ícone de $fullPkg: ${XiaomiProto.prepareStatusName(reply.status)}")
            return
        }
        val encoder = com.pimentel.band9uploader.features.NotificationIconEncoder
        val iconBytes = encoder.encodeAppIcon(context, fullPkg, reply.pixelFormat, reply.size)
        if (iconBytes == null || iconBytes.isEmpty()) {
            log("Falha ao converter ícone de $fullPkg (${reply.size}px, ${encoder.formatName(reply.pixelFormat)}).")
            return
        }
        pendingUploadId = fullPkg
        pendingUploadDataType = XiaomiProto.MASS_DATA_TYPE_APP_ICON
        pendingUploadBytes = iconBytes
        sentDataFrames.clear()
        unackedDataCount = 0
        uploadParts = emptyList()
        nextPartIndex = 0
        uploadStartTimeMs = System.currentTimeMillis()
        armUploadWatchdog()
        log("Enviando ícone de $fullPkg (${reply.size}px ${encoder.formatName(reply.pixelFormat)} c=${reply.compressMode}, ${iconBytes.size}B)...")
        val md5 = XiaomiCrypto.md5(iconBytes)
        sendEncryptedProto(XiaomiProto.buildMassPrepareRequest(XiaomiProto.MASS_DATA_TYPE_APP_ICON, md5, iconBytes.size))
    }

    private fun prepareDataPartsAndStart(binBytes: ByteArray, resumePos: Int, chunkSize: Int) {
        val safeResume = resumePos.coerceIn(0, binBytes.size)
        val md5 = XiaomiCrypto.md5(binBytes)

        val remaining = binBytes.size - safeResume
        val buf1 = ByteBuffer.allocate(2 + 16 + 4 + remaining).order(ByteOrder.LITTLE_ENDIAN)
        buf1.put(0.toByte())
        buf1.put(pendingUploadDataType.toByte())
        buf1.put(md5)
        buf1.putInt(binBytes.size)
        buf1.put(binBytes, safeResume, remaining)
        val buf1Arr = buf1.array()

        val payload = ByteBuffer.allocate(buf1Arr.size + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put(buf1Arr)
            .putInt(XiaomiCrypto.crc32(buf1Arr))
            .array()

        val effectiveChunkSize = com.pimentel.band9uploader.features.NotificationIconEncoder.resolveUploadChunkSize(
            dataType = pendingUploadDataType,
            negotiatedChunkSize = chunkSize,
            payloadSize = payload.size,
            peerMaxPacketSize = peerMaxPacketSize,
        )
        val partDataSize = maxOf(64, effectiveChunkSize - 4)
        val totalParts = (payload.size + partDataSize - 1) / partDataSize
        val parts = ArrayList<ByteArray>(totalParts)
        for (i in 0 until totalParts) {
            val partNum = i + 1
            val start = i * partDataSize
            val end = minOf(start + partDataSize, payload.size)
            val sliceLen = end - start
            val chunk = ByteArray(4 + sliceLen)
            chunk[0] = (totalParts and 0xFF).toByte()
            chunk[1] = ((totalParts ushr 8) and 0xFF).toByte()
            chunk[2] = (partNum and 0xFF).toByte()
            chunk[3] = ((partNum ushr 8) and 0xFF).toByte()
            System.arraycopy(payload, start, chunk, 4, sliceLen)
            parts.add(chunk)
        }

        uploadParts = parts
        totalPartsCount = totalParts
        nextPartIndex = 0
        sentDataFrames.clear()
        unackedDataCount = 0
        log("Enviando $totalParts partes (${payload.size} bytes)...")
        maybeSendMoreUploadParts()
    }

    private fun emitUploadProgressIfActive() {
        if (pendingUploadDataType == XiaomiProto.MASS_DATA_TYPE_APP_ICON) return
        val total = totalPartsCount
        val bytes = pendingUploadBytes ?: return
        if (total <= 0) return
        val acked = (nextPartIndex - sentDataFrames.size).coerceIn(0, total)
        val pct = ((acked * 98) / total).coerceIn(1, 99)
        val elapsedSec = maxOf(0.1, (System.currentTimeMillis() - uploadStartTimeMs) / 1000.0)
        val kbAcked = bytes.size * (acked.toDouble() / total) / 1024.0
        val speed = kbAcked / elapsedSec
        val detail = if (acked >= total) {
            "Ativando na pulseira..."
        } else {
            String.format(Locale.ROOT, "Parte %d/%d (%.1f KB/s)", acked, total, speed)
        }
        mainHandler.post { listener.onUploadProgress(pct, detail) }
    }

    /**
     * Cumulative sliding-window ACK: removes [ackSeq] and any older unacked frames before it.
     * Prevents window deadlock when the band coalesces ACKs.
     */
    private fun ackSentFramesUpTo(ackSeq: Int): Boolean {
        if (!sentDataFrames.containsKey(ackSeq)) return false
        val it = sentDataFrames.keys.iterator()
        while (it.hasNext()) {
            val k = it.next()
            it.remove()
            if (k == ackSeq) break
        }
        return true
    }

    private fun maybeSendMoreUploadParts() {
        val faceId = pendingUploadId ?: return
        if (uploadParts.isEmpty()) return

        var enqueuedAny = false
        while (nextPartIndex < totalPartsCount && unackedDataCount < peerTxWin && gattWriteQueue.size < 12) {
            val partBytes = uploadParts[nextPartIndex]
            val seq = nextSeq()
            val frame = XiaomiPacketV2.encodeDataPacket(
                seq = seq,
                channel = XiaomiPacketV2.CHANNEL_DATA,
                encrypted = false,
                payload = partBytes,
                keys = null,
            )
            sentDataFrames[seq] = frame
            unackedDataCount = sentDataFrames.size
            nextPartIndex++
            enqueueBleFrame(frame)
            enqueuedAny = true
        }
        if (enqueuedAny) {
            armUploadWindowRetry()
            emitUploadProgressIfActive()
        }

        if (nextPartIndex >= totalPartsCount && gattWriteQueue.isEmpty() && !gattWriteInFlight && sentDataFrames.isEmpty()) {
            cancelUploadWatchdog()
            if (pendingUploadDataType == XiaomiProto.MASS_DATA_TYPE_APP_ICON) {
                val sz = pendingUploadBytes?.size ?: 0
                log("Ícone de notificação salvo na pulseira ✓ ($faceId, ${sz}B)")
                clearUploadState()
            } else {
                log("Todas as $totalPartsCount partes confirmadas! Ativando watchface ID=$faceId...")
                sendEncryptedProto(XiaomiProto.buildWatchfaceSet(faceId))
                finishUpload(true, "Watchface instalada! (ID=$faceId)")
                bleHandler.postDelayed({
                    if (isAuthenticated) sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest())
                }, 1200L)
            }
        }
    }

    private fun retransmitFromSeq(expectedSeq: Int) {
        val keys = sentDataFrames.keys.toList()
        val idx = keys.indexOf(expectedSeq)
        if (idx < 0) return
        for (i in 0 until idx) sentDataFrames.remove(keys[i])
        unackedDataCount = sentDataFrames.size
        for (i in idx until keys.size) sentDataFrames[keys[i]]?.let { enqueueBleFrame(it) }
    }

    private fun finishUpload(success: Boolean, message: String) {
        clearUploadState()
        if (isAuthenticated) {
            setState(State.READY, "Conectada")
            // Return from HIGH upload priority to normal BALANCED BLE interval
            bleHandler.removeCallbacks(balancedPriorityRunnable)
            bleHandler.postDelayed(balancedPriorityRunnable, 1_500L)
        }
        mainHandler.post {
            if (success) listener.onUploadProgress(100, "Concluído!")
            listener.onUploadFinished(success, message)
        }
    }

    private fun nextSeq(): Int = (seqCounter++) and 0xFF

    private fun sendPlaintextProto(protoBytes: ByteArray) {
        enqueueBleFrame(
            XiaomiPacketV2.encodeDataPacket(nextSeq(), XiaomiPacketV2.CHANNEL_PROTOBUF, false, protoBytes, null)
        )
    }

    private fun sendEncryptedProto(protoBytes: ByteArray) {
        enqueueBleFrame(
            XiaomiPacketV2.encodeDataPacket(nextSeq(), XiaomiPacketV2.CHANNEL_PROTOBUF, true, protoBytes, sessionKeys)
        )
    }

    private fun enqueueBleFrame(frame: ByteArray) {
        var offset = 0
        while (offset < frame.size) {
            val end = minOf(offset + maxWriteChunk, frame.size)
            gattWriteQueue.addLast(frame.copyOfRange(offset, end))
            offset = end
        }
        drainGattWriteQueue()
    }

    private fun drainGattWriteQueue() {
        if (gattWriteInFlight) return
        val g = gatt ?: return
        val tx = txChar ?: return
        val nextChunk = gattWriteQueue.peekFirst() ?: return

        val useNoResp = (tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        val writeType = if (useNoResp) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

        val rc = g.writeCharacteristic(tx, nextChunk, writeType)
        when (rc) {
            BluetoothStatusCodes.SUCCESS -> {
                gattWriteQueue.pollFirst()
                writeBusyRetries = 0
                gattWriteInFlight = true
                bleHandler.postDelayed(writeTimeoutRunnable, WRITE_TIMEOUT_MS)
            }
            BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY -> {
                // Keep chunk at head of queue and retry with short backoff (never drop packets!)
                if (++writeBusyRetries <= MAX_WRITE_BUSY_RETRIES) {
                    bleHandler.removeCallbacks(writeRetryRunnable)
                    bleHandler.postDelayed(writeRetryRunnable, 50L * writeBusyRetries)
                } else {
                    log("GATT BUSY persistente após $MAX_WRITE_BUSY_RETRIES tentativas — reiniciando conexão...")
                    handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
                }
            }
            else -> {
                log("Falha writeCharacteristic (rc=$rc) — reiniciando conexão GATT...")
                handleDisconnectAndSchedule(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP)
            }
        }
    }

    private fun setState(state: State, detail: String = "") {
        mainHandler.post { listener.onStateChanged(state, detail) }
    }

    private fun log(msg: String) {
        if (isDebuggable) Log.d(TAG, msg)
        mainHandler.post { listener.onLog(msg) }
    }
}
