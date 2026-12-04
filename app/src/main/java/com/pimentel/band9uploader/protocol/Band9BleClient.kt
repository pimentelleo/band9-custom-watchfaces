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
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelUuid
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID

/**
 * Self-contained BLE V2 client for Xiaomi Smart Band 9 Active (Service 0xFE95, RX 005e, TX 005f).
 * Runs strictly while the user interacts with the Activity — zero background services or WakeLocks.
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
        val sourceTag: String, // "Pareado", "Conectado", "Xiaomi BLE", "BLE"
    )

    interface Listener {
        fun onLog(message: String)
        fun onStateChanged(state: State, detail: String = "")
        fun onDeviceFound(device: DiscoveredDevice)
        fun onWatchfacesUpdated(items: List<XiaomiProto.InstalledWatchface>)
        fun onUploadProgress(percent: Int, detail: String)
        fun onUploadFinished(success: Boolean, message: String)
    }

    enum class State {
        DISCONNECTED,
        CONNECTING,
        AUTHENTICATING,
        READY,
        UPLOADING,
    }

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0000fe95-0000-1000-8000-00805f9b34fb")
        val RX_UUID: UUID = UUID.fromString("0000005e-0000-1000-8000-00805f9b34fb")
        val TX_UUID: UUID = UUID.fromString("0000005f-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private const val MAX_IN_FLIGHT_DATA = 8
        private const val WRITE_TIMEOUT_MS = 4000L
        private const val XIAOMI_MANUFACTURER_ID = 0x038F
        private const val HUAMI_MANUFACTURER_ID = 0x0157
        private val SERVICE_PARCEL_UUID = ParcelUuid(SERVICE_UUID)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bleThread = HandlerThread("Band9Ble").apply { start() }
    private val bleHandler = Handler(bleThread.looper)

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    }

    private var gatt: BluetoothGatt? = null
    private var rxChar: BluetoothGattCharacteristic? = null
    private var txChar: BluetoothGattCharacteristic? = null
    private var maxWriteChunk = 20

    private val streamDecoder = XiaomiPacketV2.StreamDecoder()
    private val gattWriteQueue = ArrayDeque<ByteArray>()
    private var gattWriteInFlight = false
    private val writeTimeoutRunnable = Runnable {
        if (gattWriteInFlight) {
            log("Timeout aguardando confirmação de escrita GATT; avançando fila.")
            gattWriteInFlight = false
            drainGattWriteQueue()
        }
    }

    private var seqCounter = 0
    private var secretKey: ByteArray? = null
    private var phoneNonce: ByteArray? = null
    private var sessionKeys: XiaomiSessionKeys? = null
    private var authenticated = false
    private var mtuHandled = false

    // Upload state
    private var pendingUploadId: String? = null
    private var pendingUploadBytes: ByteArray? = null
    private var uploadParts: List<ByteArray> = emptyList()
    private var nextPartIndex = 0
    private var totalPartsCount = 0
    private var sentDataFrames = LinkedHashMap<Int, ByteArray>() // seq -> encoded packet for NACK retry
    private var unackedDataCount = 0
    private var uploadStartTimeMs = 0L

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

            // Hide nameless non-Xiaomi beacons unless the user opted into showing all BLE devices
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

    /** Immediately emits already-connected GATT and Android-bonded devices (even if not advertising!). */
    fun emitKnownDevices() {
        val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return
        val adapter = btMgr.adapter ?: return

        try {
            for (dev in btMgr.getConnectedDevices(BluetoothProfile.GATT)) {
                val addr = dev.address ?: continue
                val name = dev.name?.takeIf { it.isNotBlank() } ?: "Conectado GATT"
                val item = DiscoveredDevice(name, addr, 0, looksLikeXiaomiName(name), "Conectado agora")
                mainHandler.post { listener.onDeviceFound(item) }
            }
        } catch (_: Exception) {
        }

        try {
            for (dev in adapter.bondedDevices.orEmpty()) {
                val addr = dev.address ?: continue
                val name = dev.name?.takeIf { it.isNotBlank() } ?: "Pareado"
                val item = DiscoveredDevice(name, addr, -1, looksLikeXiaomiName(name), "Pareado no Android")
                mainHandler.post { listener.onDeviceFound(item) }
            }
        } catch (_: Exception) {
        }
    }

    fun startScan(showAllBle: Boolean = false) {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            log("Bluetooth desativado. Ative o Bluetooth e tente novamente.")
            return
        }
        stopScan()
        scanShowAll = showAllBle

        // First surface bonded/connected devices immediately (a connected Band stops advertising!)
        emitKnownDevices()

        val scanner = adapter.bluetoothLeScanner ?: run {
            log("Scanner BLE indisponível.")
            return
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        isScanning = true
        log(
            if (showAllBle) "Buscando todos os dispositivos BLE próximos..."
            else "Buscando dispositivos pareados/conectados e Xiaomi BLE (0xFE95 / 0x038F)..."
        )
        // Unfiltered hardware scan so we catch 0xFE95 Service Data + 0x038F Manufacturer Data too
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

    fun connect(macAddress: String, authKeyHex: String) {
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
            disconnectInternal(notifyUi = false)
            secretKey = parsedKey
            authenticated = false
            sessionKeys = null
            mtuHandled = false
            seqCounter = 0
            maxWriteChunk = 20
            streamDecoder.reset()
            gattWriteQueue.clear()
            gattWriteInFlight = false
            clearUploadState()

            setState(State.CONNECTING, cleanMac)
            log("Conectando em $cleanMac (BLE)...")
            val remote = adapter.getRemoteDevice(cleanMac)
            gatt = remote.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }
    }

    fun disconnect() {
        bleHandler.post { disconnectInternal(notifyUi = true) }
    }

    fun release() {
        stopScan()
        bleHandler.post {
            disconnectInternal(notifyUi = false)
            bleThread.quitSafely()
        }
    }

    fun requestWatchfaceList() {
        bleHandler.post {
            if (!authenticated) {
                log("Conecte e autentique primeiro.")
                return@post
            }
            log("Solicitando lista de watchfaces instaladas...")
            sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest())
        }
    }

    fun activateWatchface(id: String) {
        bleHandler.post {
            if (!authenticated) return@post
            log("Ativando watchface ID=$id...")
            sendEncryptedProto(XiaomiProto.buildWatchfaceSet(id))
            bleHandler.postDelayed({
                if (authenticated) sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest())
            }, 600L)
        }
    }

    fun deleteWatchface(id: String) {
        bleHandler.post {
            if (!authenticated) return@post
            log("Removendo watchface ID=$id...")
            sendEncryptedProto(XiaomiProto.buildWatchfaceDelete(id))
            bleHandler.postDelayed({
                if (authenticated) sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest())
            }, 700L)
        }
    }

    fun startWatchfaceUpload(faceId: String, binBytes: ByteArray) {
        bleHandler.post {
            if (!authenticated) {
                log("Não autenticado. Conecte na Band 9 Active primeiro.")
                return@post
            }
            if (pendingUploadBytes != null) {
                log("Já existe um envio em andamento.")
                return@post
            }
            pendingUploadId = faceId
            pendingUploadBytes = binBytes
            sentDataFrames.clear()
            unackedDataCount = 0
            uploadParts = emptyList()
            nextPartIndex = 0
            uploadStartTimeMs = System.currentTimeMillis()

            setState(State.UPLOADING, "Preparando envio...")
            mainHandler.post { listener.onUploadProgress(0, "Solicitando permissão à pulseira...") }
            log("Iniciando instalação watchface ID=$faceId (${binBytes.size} bytes)...")
            sendEncryptedProto(XiaomiProto.buildWatchfacePrepareInstall(faceId, binBytes.size))
        }
    }

    private fun disconnectInternal(notifyUi: Boolean) {
        bleHandler.removeCallbacks(writeTimeoutRunnable)
        gattWriteQueue.clear()
        gattWriteInFlight = false
        clearUploadState()
        authenticated = false
        sessionKeys = null
        rxChar = null
        txChar = null
        gatt?.let { g ->
            try {
                g.disconnect()
                g.close()
            } catch (_: Exception) {
            }
        }
        gatt = null
        if (notifyUi) {
            setState(State.DISCONNECTED)
            log("Desconectado.")
        }
    }

    private fun clearUploadState() {
        pendingUploadId = null
        pendingUploadBytes = null
        uploadParts = emptyList()
        nextPartIndex = 0
        totalPartsCount = 0
        sentDataFrames.clear()
        unackedDataCount = 0
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            bleHandler.post {
                if (g != gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    log("Conexão encerrada com status GATT=$status (dica: force parada do Gadgetbridge/Notify se houver conflito).")
                    disconnectInternal(notifyUi = true)
                    return@post
                }
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        log("GATT conectado! Aguardando descoberta de serviços...")
                        bleHandler.postDelayed({
                            if (gatt == g) g.discoverServices()
                        }, 350L)
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        log("Dispositivo desconectou.")
                        disconnectInternal(notifyUi = true)
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            bleHandler.post {
                if (g != gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    log("Falha ao descobrir serviços GATT (status=$status).")
                    disconnectInternal(notifyUi = true)
                    return@post
                }
                val service = g.getService(SERVICE_UUID)
                if (service == null) {
                    log("Serviço Xiaomi 0xFE95 não encontrado neste dispositivo.")
                    disconnectInternal(notifyUi = true)
                    return@post
                }
                rxChar = service.getCharacteristic(RX_UUID)
                txChar = service.getCharacteristic(TX_UUID)
                if (rxChar == null || txChar == null) {
                    log("Características BLE V2 (005e/005f) não encontradas. Esta é mesmo uma Band 9 Active?")
                    disconnectInternal(notifyUi = true)
                    return@post
                }
                log("Serviço 0xFE95 / BLE V2 encontrado. Solicitando MTU 512...")
                mtuHandled = false
                g.requestMtu(512)
                // Fallback in case Android stack doesn't emit onMtuChanged
                bleHandler.postDelayed({
                    if (gatt == g && !mtuHandled) {
                        log("MTU não retornou callback; prosseguindo com chunk padrão=$maxWriteChunk.")
                        enableNotifications(g)
                    }
                }, 2000L)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            bleHandler.post {
                if (g != gatt) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    maxWriteChunk = minOf(512, maxOf(20, mtu - 3))
                    log("MTU negociado: $mtu (chunk BLE = $maxWriteChunk bytes)")
                } else {
                    log("Negociação de MTU falhou (status=$status), mantendo $maxWriteChunk bytes.")
                }
                if (!mtuHandled) {
                    mtuHandled = true
                    enableNotifications(g)
                }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            bleHandler.post {
                if (g != gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    log("Falha ao habilitar notificações RX (status=$status).")
                    disconnectInternal(notifyUi = true)
                    return@post
                }
                setState(State.AUTHENTICATING, "Iniciando sessão V2...")
                log("Notificações habilitadas. Enviando SESSION_CONFIG...")
                val frame = XiaomiPacketV2.encodeSessionStartRequest(seq = 0)
                enqueueBleFrame(frame)
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            bleHandler.post {
                if (g != gatt) return@post
                bleHandler.removeCallbacks(writeTimeoutRunnable)
                gattWriteInFlight = false
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    log("Aviso: onCharacteristicWrite status=$status")
                }
                drainGattWriteQueue()
                maybeSendMoreUploadParts()
            }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                val value = characteristic.value?.copyOf() ?: return
                bleHandler.post { handleIncomingBleBytes(g, characteristic.uuid, value) }
            }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            val copy = value.copyOf()
            bleHandler.post { handleIncomingBleBytes(g, characteristic.uuid, copy) }
        }
    }

    private fun enableNotifications(g: BluetoothGatt) {
        val rx = rxChar ?: return
        g.setCharacteristicNotification(rx, true)
        val cccd = rx.getDescriptor(CCCD_UUID)
        if (cccd == null) {
            log("Descriptor CCCD não encontrado em 005e.")
            disconnectInternal(notifyUi = true)
            return
        }
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }
        if (!ok) {
            log("Falha ao solicitar escrita de CCCD.")
            disconnectInternal(notifyUi = true)
        }
    }

    private fun handleIncomingBleBytes(g: BluetoothGatt, charUuid: UUID, bytes: ByteArray) {
        if (g != gatt || charUuid != RX_UUID) return
        val packets = streamDecoder.appendAndDrain(bytes)
        for (pkt in packets) {
            when (pkt) {
                is XiaomiPacketV2.Packet.SessionConfig -> {
                    log("SESSION_CONFIG recebido (opcode=${pkt.opCode}, maxPkt=${pkt.maxPacketSize}, txWin=${pkt.txWin}). Iniciando Auth...")
                    startAuthHandshake()
                }
                is XiaomiPacketV2.Packet.Ack -> {
                    if (sentDataFrames.remove(pkt.seq) != null) {
                        unackedDataCount = sentDataFrames.size
                        maybeSendMoreUploadParts()
                    }
                }
                is XiaomiPacketV2.Packet.Nack -> {
                    log("NACK recebido! Pulseira espera seq=${pkt.seq}. Retransmitindo pendentes...")
                    retransmitFromSeq(pkt.seq)
                }
                is XiaomiPacketV2.Packet.Data -> {
                    // Always ACK incoming data frames immediately
                    enqueueBleFrame(XiaomiPacketV2.encodeAck(pkt.seq))
                    if (pkt.channel == XiaomiPacketV2.CHANNEL_PROTOBUF) {
                        val plain = try {
                            pkt.decryptedPayload(sessionKeys)
                        } catch (e: Exception) {
                            log("Erro ao descriptografar pacote seq=${pkt.seq}: ${e.message}")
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
        val cmd = XiaomiProto.buildAuthVerify(nonce)
        log("Auth passo 1: enviando phoneNonce...")
        sendPlaintextProto(cmd)
    }

    private fun handleProtobufCommand(protoBytes: ByteArray) {
        when (val cmd = XiaomiProto.parseWearPacket(protoBytes)) {
            is XiaomiProto.IncomingCommand.DeviceVerify -> {
                val key = secretKey ?: return
                val pNonce = phoneNonce ?: return
                val keys = XiaomiCrypto.deriveSessionKeys(key, pNonce, cmd.deviceRandom)
                if (!XiaomiCrypto.verifyWatchHmac(keys, cmd.deviceRandom, pNonce, cmd.deviceSign)) {
                    log("ERRO: HMAC da pulseira não bate! Verifique se a Auth Key (32 hex) está correta.")
                    disconnectInternal(notifyUi = true)
                    return
                }
                sessionKeys = keys
                val appSign = XiaomiCrypto.computeAppSign(keys, pNonce, cmd.deviceRandom)
                val region = Locale.getDefault().language.take(2).uppercase(Locale.ROOT).ifEmpty { "BR" }
                val companion = XiaomiProto.buildCompanionDevice(Build.VERSION.SDK_INT, Build.MODEL ?: "Android", region)
                val encCompanion = XiaomiCrypto.encryptCompanionDevice(keys, companion)
                log("Auth passo 2: HMAC verificado! Enviando AppConfirm...")
                sendPlaintextProto(XiaomiProto.buildAuthConfirm(appSign, encCompanion))
            }

            is XiaomiProto.IncomingCommand.DeviceConfirm -> {
                if (!cmd.confirmed) {
                    log("ERRO: Pulseira recusou Auth Confirm. Confira a Auth Key.")
                    disconnectInternal(notifyUi = true)
                    return
                }
                authenticated = true
                setState(State.READY, "Autenticado")
                log("Autenticado com sucesso na Band 9 Active! Buscando watchfaces...")
                sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest())
            }

            is XiaomiProto.IncomingCommand.WatchfaceList -> {
                log("Watchfaces na pulseira: ${cmd.items.size} encontradas.")
                mainHandler.post { listener.onWatchfacesUpdated(cmd.items) }
            }

            is XiaomiProto.IncomingCommand.WatchfacePrepareReply -> {
                val bytes = pendingUploadBytes ?: return
                log("Resposta PrepareInstall: ${XiaomiProto.prepareStatusName(cmd.status)}")
                if (cmd.status != 0) {
                    val reason = XiaomiProto.prepareStatusName(cmd.status)
                    finishUpload(false, "Pulseira recusou preparo: $reason")
                    return
                }
                val md5 = XiaomiCrypto.md5(bytes)
                log("Solicitando canal de dados (Mass Prepare, MD5=${XiaomiCrypto.toHex(md5, 8)})...")
                sendEncryptedProto(
                    XiaomiProto.buildMassPrepareRequest(
                        XiaomiProto.MASS_DATA_TYPE_WATCHFACE,
                        md5,
                        bytes.size,
                    )
                )
            }

            is XiaomiProto.IncomingCommand.MassPrepareReply -> {
                val bytes = pendingUploadBytes ?: return
                log("Resposta MassPrepare: ${XiaomiProto.prepareStatusName(cmd.status)}, resume=${cmd.resumePos}, slice=${cmd.chunkSize}")
                if (cmd.status != 0) {
                    finishUpload(false, "Pulseira recusou Mass Upload: ${XiaomiProto.prepareStatusName(cmd.status)}")
                    return
                }
                prepareDataPartsAndStart(bytes, cmd.resumePos, cmd.chunkSize)
            }

            is XiaomiProto.IncomingCommand.WatchfaceInstallResult -> {
                log("Resultado de instalação (ID=${cmd.id}): ${XiaomiProto.installResultName(cmd.code)}")
                val ok = cmd.code == 2 || cmd.code == 3
                if (pendingUploadBytes != null || !ok) {
                    finishUpload(ok, XiaomiProto.installResultName(cmd.code))
                }
                if (ok) {
                    sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest())
                }
            }

            is XiaomiProto.IncomingCommand.WatchfaceAck -> {
                log("ACK comando watchface subtype=${cmd.subtype}: ok=${cmd.success}")
            }

            is XiaomiProto.IncomingCommand.Unknown -> {
                log("Pacote protobuf ignorado: type=${cmd.type}, subtype=${cmd.subtype}, err=${cmd.errorCode}")
            }
        }
    }

    private fun prepareDataPartsAndStart(binBytes: ByteArray, resumePos: Int, chunkSize: Int) {
        val safeResume = resumePos.coerceIn(0, binBytes.size)
        val md5 = XiaomiCrypto.md5(binBytes)

        // [0x00, TYPE_WATCHFACE(16), md5(16), totalSize(u32 LE), data[resume..]] + crc32(u32 LE)
        val remaining = binBytes.size - safeResume
        val buf1 = ByteBuffer.allocate(2 + 16 + 4 + remaining).order(ByteOrder.LITTLE_ENDIAN)
        buf1.put(0.toByte())
        buf1.put(XiaomiProto.MASS_DATA_TYPE_WATCHFACE.toByte())
        buf1.put(md5)
        buf1.putInt(binBytes.size)
        buf1.put(binBytes, safeResume, remaining)
        val buf1Arr = buf1.array()

        val payload = ByteBuffer.allocate(buf1Arr.size + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put(buf1Arr)
            .putInt(XiaomiCrypto.crc32(buf1Arr))
            .array()

        val partDataSize = maxOf(64, chunkSize - 4)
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
        log("Enviando $totalParts partes (${payload.size} bytes no canal DATA)...")
        maybeSendMoreUploadParts()
    }

    private fun maybeSendMoreUploadParts() {
        val faceId = pendingUploadId ?: return
        if (uploadParts.isEmpty()) return

        // Keep sliding window bounded so we don't overwhelm the ATS3085E BLE buffer
        while (nextPartIndex < totalPartsCount && unackedDataCount < MAX_IN_FLIGHT_DATA && gattWriteQueue.size < 16) {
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

            val pct = (nextPartIndex * 100) / totalPartsCount
            val elapsedSec = maxOf(0.1, (System.currentTimeMillis() - uploadStartTimeMs) / 1000.0)
            val kbSent = (pendingUploadBytes?.size ?: 0) * (nextPartIndex.toDouble() / totalPartsCount) / 1024.0
            val speed = kbSent / elapsedSec
            mainHandler.post {
                listener.onUploadProgress(
                    pct,
                    String.format(Locale.ROOT, "Parte %d/%d (%.1f KB/s)", nextPartIndex, totalPartsCount, speed),
                )
            }
        }

        // All parts sent and drained!
        if (nextPartIndex >= totalPartsCount && gattWriteQueue.isEmpty() && !gattWriteInFlight && sentDataFrames.isEmpty()) {
            log("Todas as $totalPartsCount partes confirmadas! Ativando watchface ID=$faceId...")
            sendEncryptedProto(XiaomiProto.buildWatchfaceSet(faceId))
            finishUpload(true, "Upload concluído! Watchface ID=$faceId enviada.")
            bleHandler.postDelayed({
                if (authenticated) sendEncryptedProto(XiaomiProto.buildWatchfaceListRequest())
            }, 1200L)
        }
    }

    private fun retransmitFromSeq(expectedSeq: Int) {
        // Drop anything older than expectedSeq, re-enqueue from expectedSeq onwards
        val keys = sentDataFrames.keys.toList()
        val idx = keys.indexOf(expectedSeq)
        if (idx < 0) return
        for (i in 0 until idx) {
            sentDataFrames.remove(keys[i])
        }
        unackedDataCount = sentDataFrames.size
        for (i in idx until keys.size) {
            sentDataFrames[keys[i]]?.let { enqueueBleFrame(it) }
        }
    }

    private fun finishUpload(success: Boolean, message: String) {
        clearUploadState()
        if (authenticated) {
            setState(State.READY, "Autenticado")
        }
        mainHandler.post {
            if (success) listener.onUploadProgress(100, "Concluído!")
            listener.onUploadFinished(success, message)
        }
    }

    private fun nextSeq(): Int = (seqCounter++) and 0xFF

    private fun sendPlaintextProto(protoBytes: ByteArray) {
        val frame = XiaomiPacketV2.encodeDataPacket(
            seq = nextSeq(),
            channel = XiaomiPacketV2.CHANNEL_PROTOBUF,
            encrypted = false,
            payload = protoBytes,
            keys = null,
        )
        enqueueBleFrame(frame)
    }

    private fun sendEncryptedProto(protoBytes: ByteArray) {
        val frame = XiaomiPacketV2.encodeDataPacket(
            seq = nextSeq(),
            channel = XiaomiPacketV2.CHANNEL_PROTOBUF,
            encrypted = true,
            payload = protoBytes,
            keys = sessionKeys,
        )
        enqueueBleFrame(frame)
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
        val nextChunk = gattWriteQueue.pollFirst() ?: return

        gattWriteInFlight = true
        val useNoResp = (tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        val writeType = if (useNoResp) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(tx, nextChunk, writeType) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            tx.writeType = writeType
            @Suppress("DEPRECATION")
            tx.value = nextChunk
            @Suppress("DEPRECATION")
            g.writeCharacteristic(tx)
        }

        if (started) {
            bleHandler.postDelayed(writeTimeoutRunnable, WRITE_TIMEOUT_MS)
        } else {
            log("Falha ao iniciar writeCharacteristic (${nextChunk.size} bytes).")
            gattWriteInFlight = false
        }
    }

    private fun setState(state: State, detail: String = "") {
        mainHandler.post { listener.onStateChanged(state, detail) }
    }

    private fun log(msg: String) {
        mainHandler.post { listener.onLog(msg) }
    }
}
