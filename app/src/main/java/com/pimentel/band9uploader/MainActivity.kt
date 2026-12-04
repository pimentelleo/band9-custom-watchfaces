package com.pimentel.band9uploader

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.pimentel.band9uploader.n69.N69Watchface
import com.pimentel.band9uploader.protocol.Band9BleClient
import com.pimentel.band9uploader.protocol.XiaomiProto
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), Band9BleClient.Listener {

    private lateinit var bleClient: Band9BleClient

    private lateinit var tvStatus: TextView
    private lateinit var etMac: EditText
    private lateinit var etAuthKey: EditText
    private lateinit var btnScan: Button
    private lateinit var btnConnect: Button
    private lateinit var btnDisconnect: Button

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

    private lateinit var tvLog: TextView
    private lateinit var scrollLog: ScrollView
    private lateinit var btnCopyLog: Button
    private lateinit var btnClearLog: Button

    private val scannedDevices = LinkedHashMap<String, Band9BleClient.DiscoveredDevice>()
    private var scanDialog: AlertDialog? = null
    private var scanDialogAdapter: android.widget.ArrayAdapter<String>? = null
    private var displayedMacs: List<String> = emptyList()
    private var selectedWatchface: N69Watchface? = null
    private var currentState = Band9BleClient.State.DISCONNECTED

    private val prefs by lazy { getSharedPreferences("band9_uploader_prefs", Context.MODE_PRIVATE) }
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            onLog("Permissões Bluetooth concedidas.")
        } else {
            onLog("Permissões Bluetooth negadas — conceda para buscar/conectar.")
        }
    }

    private val pickFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) loadWatchfaceFromUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        etMac = findViewById(R.id.etMac)
        etAuthKey = findViewById(R.id.etAuthKey)
        btnScan = findViewById(R.id.btnScan)
        btnConnect = findViewById(R.id.btnConnect)
        btnDisconnect = findViewById(R.id.btnDisconnect)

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

        etMac.setText(prefs.getString("mac", ""))
        etAuthKey.setText(prefs.getString("auth_key", ""))

        bleClient = Band9BleClient(applicationContext, this)

        btnScan.setOnClickListener {
            if (!ensureBlePermissions()) return@setOnClickListener
            scannedDevices.clear()
            showScanDialog()
            bleClient.startScan(showAllBle = false)
        }

        btnConnect.setOnClickListener {
            if (!ensureBlePermissions()) return@setOnClickListener
            val mac = etMac.text.toString().trim()
            val key = etAuthKey.text.toString().trim()
            prefs.edit().putString("mac", mac).putString("auth_key", key).apply()
            bleClient.connect(mac, key)
        }

        btnDisconnect.setOnClickListener {
            bleClient.disconnect()
        }

        btnPickBin.setOnClickListener {
            pickFileLauncher.launch(arrayOf("*/*"))
        }

        btnRandomId.setOnClickListener {
            // Pick a clean high numeric ID unlikely to collide with built-in faces (100000..999999)
            val newId = (200_000L..999_999L).random()
            etFaceId.setText(newId.toString())
            cbPatchId.isChecked = true
        }

        btnUpload.setOnClickListener {
            val wf = selectedWatchface ?: run {
                toast("Selecione um arquivo .bin primeiro.")
                return@setOnClickListener
            }
            val desiredId = etFaceId.text.toString().trim().toLongOrNull() ?: wf.faceId
            val bytesToSend = if (cbPatchId.isChecked && wf.format == N69Watchface.Format.N69_CDAB3412) {
                onLog("Aplicando Face ID $desiredId no cabeçalho (0x74) antes de enviar...")
                wf.withPatchedIdentity(desiredId)
            } else {
                wf.bytes
            }
            bleClient.startWatchfaceUpload(desiredId.toString(), bytesToSend)
        }

        btnRefreshFaces.setOnClickListener {
            bleClient.requestWatchfaceList()
        }

        btnCopyLog.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Band9 Uploader Log", tvLog.text.toString()))
            toast("Log copiado!")
        }

        btnClearLog.setOnClickListener {
            tvLog.text = ""
        }

        updateButtons()
        onLog("Pronto. Dica: desconecte o Gadgetbridge/Notify antes de conectar aqui.")
    }

    override fun onDestroy() {
        super.onDestroy()
        scanDialog?.dismiss()
        bleClient.release()
    }

    private fun loadWatchfaceFromUri(uri: Uri) {
        try {
            val name = queryFileName(uri) ?: "watchface.bin"
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Não foi possível ler o arquivo.")
            val wf = N69Watchface.parse(name, bytes)
            selectedWatchface = wf

            val formatLabel = when (wf.format) {
                N69Watchface.Format.N69_CDAB3412 -> "Band 9 Active N69 (CD AB 34 12) ✓"
                N69Watchface.Format.V2_5AA53412 -> "Xiaomi V2 (5A A5 34 12) ⚠"
                N69Watchface.Format.UNKNOWN -> "Formato desconhecido ⚠"
            }
            tvBinInfo.text = buildString {
                append("$name (${bytes.size} bytes)\n")
                append("Formato: $formatLabel\n")
                append("Nome interno: ${wf.embeddedName} · ID original: ${wf.faceId}")
            }
            etFaceId.setText(wf.faceId.toString())
            onLog("Watchface carregada: $name (${bytes.size} B, formato=${wf.format}, ID=${wf.faceId})")
            updateButtons()
        } catch (e: Exception) {
            onLog("Erro ao abrir arquivo: ${e.message}")
            toast("Erro: ${e.message}")
        }
    }

    private fun queryFileName(uri: Uri): String? {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) return c.getString(idx)
        }
        return uri.lastPathSegment
    }

    private fun sortedDevices(): List<Band9BleClient.DiscoveredDevice> {
        return scannedDevices.values.sortedWith(
            compareByDescending<Band9BleClient.DiscoveredDevice> { it.isXiaomi }
                .thenByDescending { it.sourceTag == "Conectado agora" }
                .thenByDescending { it.sourceTag == "Pareado no Android" }
                .thenByDescending { it.rssi }
        )
    }

    private fun refreshScanDialogList() {
        val adapter = scanDialogAdapter ?: return
        val sorted = sortedDevices()
        displayedMacs = sorted.map { it.address }
        adapter.clear()
        if (sorted.isEmpty()) {
            adapter.add("Procurando Band 9 Active...\n(Se ela estiver conectada em outro app, desconecte primeiro)")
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
        val adapter = android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf())
        scanDialogAdapter = adapter
        refreshScanDialogList()

        scanDialog = AlertDialog.Builder(this)
            .setTitle("Escolher Band 9 Active")
            .setAdapter(adapter) { _, which ->
                if (which in displayedMacs.indices) {
                    val chosenMac = displayedMacs[which]
                    val chosen = scannedDevices[chosenMac]
                    etMac.setText(chosenMac)
                    prefs.edit().putString("mac", chosenMac).apply()
                    bleClient.stopScan()
                    onLog("Selecionado: ${chosen?.name ?: chosenMac} ($chosenMac)")
                }
            }
            .setNeutralButton("Mostrar todos BLE") { _, _ ->
                scannedDevices.clear()
                showScanDialog()
                bleClient.startScan(showAllBle = true)
            }
            .setNegativeButton("Fechar") { _, _ -> bleClient.stopScan() }
            .setOnCancelListener { bleClient.stopScan() }
            .show()
    }

    private fun ensureBlePermissions(): Boolean {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
            return false
        }
        return true
    }

    private fun updateButtons() {
        val ready = currentState == Band9BleClient.State.READY
        val busy = currentState == Band9BleClient.State.CONNECTING ||
            currentState == Band9BleClient.State.AUTHENTICATING ||
            currentState == Band9BleClient.State.UPLOADING

        btnConnect.isEnabled = currentState == Band9BleClient.State.DISCONNECTED
        btnDisconnect.isEnabled = currentState != Band9BleClient.State.DISCONNECTED
        btnUpload.isEnabled = ready && selectedWatchface != null
        btnRefreshFaces.isEnabled = ready
        btnScan.isEnabled = !busy
    }

    // ---- Band9BleClient.Listener ----
    override fun onLog(message: String) {
        val line = "[${timeFmt.format(Date())}] $message\n"
        tvLog.append(line)
        scrollLog.post { scrollLog.fullScroll(View.FOCUS_DOWN) }
    }

    override fun onStateChanged(state: Band9BleClient.State, detail: String) {
        currentState = state
        val label = when (state) {
            Band9BleClient.State.DISCONNECTED -> "Desconectado"
            Band9BleClient.State.CONNECTING -> "Conectando..."
            Band9BleClient.State.AUTHENTICATING -> "Autenticando..."
            Band9BleClient.State.READY -> "Conectado e autenticado ✓"
            Band9BleClient.State.UPLOADING -> "Enviando watchface..."
        }
        tvStatus.text = if (detail.isNotBlank()) "$label · $detail" else label
        updateButtons()
    }

    override fun onDeviceFound(device: Band9BleClient.DiscoveredDevice) {
        val prev = scannedDevices[device.address]
        val merged = if (prev == null) {
            device
        } else {
            val betterName = when {
                !device.name.startsWith("(") && !device.name.startsWith("Dispositivo ") -> device.name
                else -> prev.name
            }
            val betterTag = when {
                prev.sourceTag == "Conectado agora" || device.sourceTag == "Conectado agora" -> "Conectado agora"
                prev.sourceTag == "Pareado no Android" || device.sourceTag == "Pareado no Android" -> "Pareado no Android"
                prev.isXiaomi || device.isXiaomi -> "Xiaomi BLE"
                else -> device.sourceTag
            }
            val betterRssi = if (device.rssi < -1) device.rssi else prev.rssi
            Band9BleClient.DiscoveredDevice(
                name = betterName,
                address = device.address,
                rssi = betterRssi,
                isXiaomi = prev.isXiaomi || device.isXiaomi,
                sourceTag = betterTag,
            )
        }
        scannedDevices[device.address] = merged
        if (scanDialog?.isShowing == true) {
            refreshScanDialogList()
        }
    }

    override fun onWatchfacesUpdated(items: List<XiaomiProto.InstalledWatchface>) {
        containerFaces.removeAllViews()
        if (items.isEmpty()) {
            val empty = TextView(this).apply {
                text = "Nenhuma watchface listada."
                setTextColor(0xFF9EA98B.toInt())
            }
            containerFaces.addView(empty)
            return
        }
        for (wf in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 8, 0, 8)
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
                setOnClickListener { bleClient.activateWatchface(wf.id) }
            }
            row.addView(info)
            row.addView(btnUse)
            if (wf.canRemove && !wf.isCurrent) {
                val btnDel = Button(this).apply {
                    text = "Del"
                    setOnClickListener { bleClient.deleteWatchface(wf.id) }
                }
                row.addView(btnDel)
            }
            containerFaces.addView(row)
        }
    }

    override fun onUploadProgress(percent: Int, detail: String) {
        progressUpload.progress = percent.coerceIn(0, 100)
        tvProgress.text = "$percent% · $detail"
    }

    override fun onUploadFinished(success: Boolean, message: String) {
        tvProgress.text = message
        toast(message)
        updateButtons()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
