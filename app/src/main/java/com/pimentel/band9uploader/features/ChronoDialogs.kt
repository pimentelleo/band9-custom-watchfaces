package com.pimentel.band9uploader.features

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.pimentel.band9uploader.R
import com.pimentel.band9uploader.protocol.Band9BleClient
import java.util.Locale

/**
 * Shared Chrono Atelier styled dialogs & pickers so every modal surface across
 * MainActivity, OnboardingActivity, and WatchfaceStudioActivity shares one cohesive identity.
 */
object ChronoDialogs {

    class DevicePickerHandle(
        private val context: Context,
        private val dialog: AlertDialog,
        private val tvCount: TextView,
        private val emptyState: View,
        private val scrollDevices: View,
        private val container: LinearLayout,
        private val onSelect: (Band9BleClient.DiscoveredDevice) -> Unit,
    ) {
        val isShowing: Boolean
            get() = dialog.isShowing

        fun dismiss() {
            if (dialog.isShowing) dialog.dismiss()
        }

        fun updateDevices(devices: List<Band9BleClient.DiscoveredDevice>) {
            tvCount.text = devices.size.toString()
            if (devices.isEmpty()) {
                emptyState.visibility = View.VISIBLE
                scrollDevices.visibility = View.GONE
                return
            }
            emptyState.visibility = View.GONE
            scrollDevices.visibility = View.VISIBLE

            container.removeAllViews()
            val inflater = LayoutInflater.from(context)
            val mint = ContextCompat.getColor(context, R.color.brand_mint)
            val secondary = ContextCompat.getColor(context, R.color.text_secondary)

            for (d in devices) {
                val row = inflater.inflate(R.layout.item_device_row, container, false)
                val iconBox = row.findViewById<View>(R.id.iconDeviceBox)
                val ivIcon = row.findViewById<ImageView>(R.id.ivDeviceIcon)
                val tvName = row.findViewById<TextView>(R.id.tvDeviceName)
                val tvMac = row.findViewById<TextView>(R.id.tvDeviceMac)
                val tvBadge = row.findViewById<TextView>(R.id.tvDeviceSourceBadge)
                val tvRssi = row.findViewById<TextView>(R.id.tvDeviceRssi)

                val featured = d.isXiaomi || d.sourceTag == "Conectado agora"
                row.setBackgroundResource(
                    if (featured) R.drawable.bg_list_row_featured else R.drawable.bg_list_row_card
                )
                iconBox.setBackgroundResource(
                    if (featured) R.drawable.bg_icon_badge else R.drawable.bg_recessed_panel
                )
                ivIcon.setImageResource(if (d.isXiaomi) R.drawable.ic_stat_band else R.drawable.ic_ui_bluetooth)
                ivIcon.imageTintList = ColorStateList.valueOf(if (featured) mint else secondary)

                tvName.text = d.name
                tvMac.text = d.address

                val (badgeBg, badgeFg) = when {
                    d.sourceTag == "Conectado agora" -> 0xFF153021.toInt() to 0xFF5CE08C.toInt()
                    d.isXiaomi -> 0xFF203025.toInt() to 0xFFA8D59D.toInt()
                    d.sourceTag == "Pareado no Android" -> 0xFF152538.toInt() to 0xFF6CB4FF.toInt()
                    else -> 0xFF1D242C.toInt() to 0xFF8E9BA8.toInt()
                }
                tvBadge.text = d.sourceTag
                tvBadge.setTextColor(badgeFg)
                tvBadge.background = GradientDrawable().apply {
                    cornerRadius = 20f
                    setColor(badgeBg)
                }

                if (d.rssi < -1) {
                    tvRssi.visibility = View.VISIBLE
                    tvRssi.text = "${d.rssi} dBm"
                    tvRssi.setTextColor(
                        when {
                            d.rssi >= -68 -> 0xFF5CE08C.toInt()
                            d.rssi >= -82 -> 0xFFE3BC67.toInt()
                            else -> 0xFF697787.toInt()
                        }
                    )
                } else {
                    tvRssi.visibility = View.GONE
                }

                row.setOnClickListener {
                    dialog.dismiss()
                    onSelect(d)
                }
                container.addView(row)
            }
        }
    }

    fun showDevicePicker(
        context: Context,
        initialDevices: List<Band9BleClient.DiscoveredDevice>,
        onSelect: (Band9BleClient.DiscoveredDevice) -> Unit,
        onRescan: (showAllBle: Boolean) -> Unit,
        onClose: () -> Unit,
    ): DevicePickerHandle {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_device_picker, null)
        val tvCount = view.findViewById<TextView>(R.id.tvDeviceCount)
        val emptyState = view.findViewById<View>(R.id.emptyScanState)
        val scrollDevices = view.findViewById<View>(R.id.scrollDevices)
        val container = view.findViewById<LinearLayout>(R.id.containerDevices)
        val chipXiaomi = view.findViewById<Chip>(R.id.chipFilterXiaomi)
        val chipAll = view.findViewById<Chip>(R.id.chipFilterAll)
        val btnRescan = view.findViewById<MaterialButton>(R.id.btnRescanDevices)
        val btnClose = view.findViewById<MaterialButton>(R.id.btnCloseDevicePicker)

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .setOnCancelListener { onClose() }
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val handle = DevicePickerHandle(
            context = context,
            dialog = dialog,
            tvCount = tvCount,
            emptyState = emptyState,
            scrollDevices = scrollDevices,
            container = container,
            onSelect = onSelect,
        )

        chipXiaomi.setOnClickListener {
            handle.updateDevices(emptyList())
            onRescan(false)
        }
        chipAll.setOnClickListener {
            handle.updateDevices(emptyList())
            onRescan(true)
        }
        btnRescan.setOnClickListener {
            handle.updateDevices(emptyList())
            onRescan(chipAll.isChecked)
        }
        btnClose.setOnClickListener {
            onClose()
            dialog.dismiss()
        }

        handle.updateDevices(initialDevices)
        dialog.show()
        return handle
    }

    fun showCityPicker(
        context: Context,
        cities: List<WeatherClient.GeoCity>,
        onSelect: (WeatherClient.GeoCity) -> Unit,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_city_picker, null)
        val container = view.findViewById<LinearLayout>(R.id.containerCities)
        val btnClose = view.findViewById<MaterialButton>(R.id.btnCloseCityPicker)

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val inflater = LayoutInflater.from(context)
        for (city in cities) {
            val row = inflater.inflate(R.layout.item_city_row, container, false)
            row.findViewById<TextView>(R.id.tvCityName).text = city.displayName
            row.findViewById<TextView>(R.id.tvCityMeta).text =
                String.format(Locale.US, "%.3f, %.3f", city.lat, city.lon)
            row.setOnClickListener {
                dialog.dismiss()
                onSelect(city)
            }
            container.addView(row)
        }
        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    fun showTimePicker24h(
        activity: AppCompatActivity,
        title: String,
        hour: Int,
        minute: Int,
        tag: String,
        onPicked: (hour: Int, minute: Int) -> Unit,
    ) {
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(hour.coerceIn(0, 23))
            .setMinute(minute.coerceIn(0, 59))
            .setTitleText(title)
            .setTheme(R.style.ThemeOverlay_Band9_TimePicker)
            .build()
        picker.addOnPositiveButtonClickListener {
            onPicked(picker.hour, picker.minute)
        }
        picker.show(activity.supportFragmentManager, tag)
    }

    fun showAddAlarmDetails(
        context: Context,
        hour: Int,
        minute: Int,
        onSave: (mode: Int, weekDays: Int, label: String) -> Unit,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_add_alarm, null)
        val tvTime = view.findViewById<TextView>(R.id.tvAlarmDialogTime)
        val chipGroup = view.findViewById<ChipGroup>(R.id.chipGroupAlarmMode)
        val etLabel = view.findViewById<TextInputEditText>(R.id.etAlarmLabel)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnAlarmCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnAlarmSave)

        tvTime.text = String.format(Locale.US, "%02d:%02d", hour, minute)

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            val (mode, weekDays) = when (chipGroup.checkedChipId) {
                R.id.chipAlarmDaily -> 1 to 0
                R.id.chipAlarmWeekdays -> 4 to 0x1F
                else -> 0 to 0
            }
            onSave(mode, weekDays, etLabel.text?.toString()?.trim().orEmpty())
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showMessage(
        context: Context,
        title: String,
        message: String,
        positiveLabel: String = "Entendi",
        onPositive: (() -> Unit)? = null,
        negativeLabel: String? = null,
    ) {
        val builder = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(positiveLabel) { _, _ -> onPositive?.invoke() }
        if (negativeLabel != null) {
            builder.setNegativeButton(negativeLabel, null)
        }
        builder.show()
    }

    fun showKeywordFilter(
        context: Context,
        initialKeywords: Set<String>,
        onSaved: (Set<String>) -> Unit,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_keyword_filter, null)
        val tvCount = view.findViewById<TextView>(R.id.tvKeywordCountBadge)
        val etInput = view.findViewById<TextInputEditText>(R.id.etKeywordInput)
        val btnAdd = view.findViewById<MaterialButton>(R.id.btnKeywordAdd)
        val tvEmpty = view.findViewById<TextView>(R.id.tvKeywordsEmpty)
        val scroll = view.findViewById<View>(R.id.scrollKeywords)
        val chipGroup = view.findViewById<ChipGroup>(R.id.chipGroupKeywords)
        val btnClear = view.findViewById<MaterialButton>(R.id.btnKeywordsClear)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnKeywordsCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnKeywordsSave)

        val current = LinkedHashMap<String, String>() // normalized -> display
        for (k in NotificationKeywords.sortForDisplay(initialKeywords)) {
            val norm = NotificationKeywords.normalize(k)
            if (norm.isNotEmpty()) current[norm] = k
        }

        fun renderChips() {
            val count = current.size
            tvCount.text = count.toString()
            tvCount.setTextColor(if (count > 0) 0xFF5CE08C.toInt() else 0xFF8E9BA8.toInt())
            tvCount.background = GradientDrawable().apply {
                cornerRadius = 20f
                setColor(if (count > 0) 0xFF153021.toInt() else 0xFF1D242C.toInt())
            }
            tvEmpty.visibility = if (count == 0) View.VISIBLE else View.GONE
            scroll.visibility = if (count == 0) View.GONE else View.VISIBLE
            chipGroup.removeAllViews()
            for (display in NotificationKeywords.sortForDisplay(current.values)) {
                val norm = NotificationKeywords.normalize(display)
                val chip = Chip(context).apply {
                    text = display
                    isCloseIconVisible = true
                    isCheckable = false
                    setOnCloseIconClickListener {
                        current.remove(norm)
                        renderChips()
                    }
                }
                chipGroup.addView(chip)
            }
        }

        fun addFromInput() {
            val parsed = NotificationKeywords.parseRawKeywords(etInput.text?.toString().orEmpty())
            if (parsed.isEmpty()) return
            for (k in parsed) {
                val norm = NotificationKeywords.normalize(k)
                if (norm.isNotEmpty()) current[norm] = k
            }
            etInput.setText("")
            renderChips()
        }

        btnAdd.setOnClickListener { addFromInput() }
        etInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addFromInput()
                true
            } else {
                false
            }
        }

        renderChips()

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnClear.setOnClickListener {
            current.clear()
            renderChips()
        }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            // Also include any pending text not yet committed with "+ Add"
            addFromInput()
            onSaved(current.values.toSet())
            dialog.dismiss()
        }
        dialog.show()
    }

    /** Clean RGB + live hex swatch picker dialog for free digit or backdrop color customization in Watchface Studio. */
    fun showColorPicker(
        context: Context,
        initialArgb: Int,
        title: String = "Cor livre dos dígitos",
        onSelected: (Int) -> Unit,
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, (8 * density).toInt())
        }

        var r = (initialArgb ushr 16) and 0xFF
        var g = (initialArgb ushr 8) and 0xFF
        var b = initialArgb and 0xFF

        val preview = TextView(context).apply {
            gravity = android.view.Gravity.CENTER
            textSize = 18f
            typeface = android.graphics.Typeface.MONOSPACE
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(pad, (14 * density).toInt(), pad, (14 * density).toInt())
        }
        root.addView(preview)

        fun currentColor(): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

        fun refreshPreview() {
            val col = currentColor()
            val luma = 0.299 * r + 0.587 * g + 0.114 * b
            preview.text = String.format(Locale.ROOT, "10:35  ·  #%02X%02X%02X", r, g, b)
            preview.setTextColor(if (luma >= 125.0) 0xFF0A0D12.toInt() else 0xFFFFFFFF.toInt())
            preview.background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(col)
                setStroke((1.5f * density).toInt(), ContextCompat.getColor(context, R.color.stroke_subtle))
            }
        }

        fun addChannelRow(label: String, tintColor: Int, initial: Int, onChange: (Int) -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, (10 * density).toInt(), 0, 0)
            }
            val tvName = TextView(context).apply {
                text = label
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvVal = TextView(context).apply {
                text = initial.toString()
                textSize = 12f
                setTextColor(tintColor)
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
            row.addView(tvName)
            row.addView(tvVal)
            root.addView(row)

            val slider = Slider(context).apply {
                valueFrom = 0f
                valueTo = 255f
                stepSize = 1f
                value = initial.toFloat()
                labelBehavior = com.google.android.material.slider.LabelFormatter.LABEL_GONE
                thumbTintList = ColorStateList.valueOf(tintColor)
                trackActiveTintList = ColorStateList.valueOf(tintColor)
                trackInactiveTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.stroke_subtle))
                addOnChangeListener { _, v, _ ->
                    val iv = v.toInt().coerceIn(0, 255)
                    tvVal.text = iv.toString()
                    onChange(iv)
                    refreshPreview()
                }
            }
            root.addView(slider)
        }

        addChannelRow("Vermelho (R)", 0xFFFB7185.toInt(), r) { r = it }
        addChannelRow("Verde (G)", 0xFF34D399.toInt(), g) { g = it }
        addChannelRow("Azul (B)", 0xFF38BDF8.toInt(), b) { b = it }
        refreshPreview()

        MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setTitle(title)
            .setView(root)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Aplicar") { _, _ -> onSelected(currentColor()) }
            .show()
    }

    /** Clean text-input dialog for naming/updating a saved watchface in the Studio gallery. */
    fun showSaveWatchfaceDialog(
        context: Context,
        defaultName: String,
        canOverwrite: Boolean,
        subtitleHint: String,
        onSaveNew: (String) -> Unit,
        onOverwrite: ((String) -> Unit)? = null,
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * density).toInt(), pad, (4 * density).toInt())
        }
        val tvHint = TextView(context).apply {
            text = subtitleHint
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        }
        root.addView(tvHint)

        val inputLayout = com.google.android.material.textfield.TextInputLayout(
            context,
            null,
            com.google.android.material.R.attr.textInputOutlinedStyle,
        ).apply {
            hint = "Nome na galeria (até 28 caracteres)"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = (12 * density).toInt() }
        }
        val editText = TextInputEditText(inputLayout.context).apply {
            setText(defaultName.take(28))
            setSelection(text?.length ?: 0)
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(28))
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        }
        inputLayout.addView(editText)
        root.addView(inputLayout)

        val builder = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setTitle(if (canOverwrite) "Salvar na galeria" else "Salvar tema na galeria")
            .setView(root)
            .setNegativeButton("Cancelar", null)

        if (canOverwrite && onOverwrite != null) {
            builder.setPositiveButton("Atualizar") { _, _ ->
                val name = editText.text?.toString()?.trim().orEmpty().ifBlank { defaultName }
                onOverwrite(name)
            }
            builder.setNeutralButton("Salvar cópia") { _, _ ->
                val name = editText.text?.toString()?.trim().orEmpty().ifBlank { defaultName }
                onSaveNew(name)
            }
        } else {
            builder.setPositiveButton("Salvar") { _, _ ->
                val name = editText.text?.toString()?.trim().orEmpty().ifBlank { defaultName }
                onSaveNew(name)
            }
        }
        builder.show()
    }

    /** Action dialog on long-press of a saved watchface card (Rename / Delete). */
    fun showSavedWatchfaceActions(
        context: Context,
        currentName: String,
        onRename: (String) -> Unit,
        onDelete: () -> Unit,
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * density).toInt(), pad, (4 * density).toInt())
        }
        val inputLayout = com.google.android.material.textfield.TextInputLayout(
            context,
            null,
            com.google.android.material.R.attr.textInputOutlinedStyle,
        ).apply {
            hint = "Nome na galeria"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val editText = TextInputEditText(inputLayout.context).apply {
            setText(currentName.take(28))
            setSelection(text?.length ?: 0)
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(28))
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        }
        inputLayout.addView(editText)
        root.addView(inputLayout)

        MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setTitle("Gerenciar tema salvo")
            .setView(root)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Excluir") { _, _ -> onDelete() }
            .setPositiveButton("Renomear") { _, _ ->
                val n = editText.text?.toString()?.trim().orEmpty()
                if (n.isNotEmpty()) onRename(n)
            }
            .show()
    }

    /** Diagnostic FW 2.4.152 Protocol Lab dialog (Focus v1/v2, Phone Alarm, and 14 read-only GET probes). */
    fun showProtocolLabDialog(
        context: Context,
        onTestFocusV1: () -> Unit,
        onTestFocusV2: () -> Unit,
        onTestPhoneAlarm: () -> Unit,
        onRunReadOnlyProbes: () -> Unit,
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (10 * density).toInt(), pad, (6 * density).toInt())
        }

        val tvDesc = TextView(context).apply {
            text = "Testes seguros para descobrir o que a firmware da sua Band 9 Active suporta nativamente. Todas as respostas aparecem em Config → Log BLE."
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        }
        root.addView(tvDesc)

        lateinit var dlg: AlertDialog

        fun addActionButton(label: String, subtitle: String, primary: Boolean = false, onClick: () -> Unit) {
            val tvSub = TextView(context).apply {
                text = subtitle
                textSize = 11f
                setTextColor(ContextCompat.getColor(context, R.color.text_muted))
                setPadding(0, (10 * density).toInt(), 0, (4 * density).toInt())
            }
            val btn = MaterialButton(
                context,
                null,
                if (primary) com.google.android.material.R.attr.materialButtonStyle
                else com.google.android.material.R.attr.materialButtonOutlinedStyle,
            ).apply {
                text = label
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                setOnClickListener {
                    onClick()
                    dlg.dismiss()
                }
            }
            root.addView(tvSub)
            root.addView(btn)
        }

        addActionButton(
            label = "Testar Focus v1 (Live Card · campo 14)",
            subtitle = "Verifica se a pulseira renderiza cartão de Foco com barra de progresso.",
            onClick = onTestFocusV1,
        )
        addActionButton(
            label = "Testar Focus v2 (HyperOS · campo 15)",
            subtitle = "Verifica o formato FocusV2 mais novo (badge + barra + subtítulo).",
            onClick = onTestFocusV2,
        )
        addActionButton(
            label = "Testar Alarme do Celular (17, 16)",
            subtitle = "Verifica se a pulseira abre tela nativa de Despertador com Soneca/Parar.",
            onClick = onTestPhoneAlarm,
        )
        addActionButton(
            label = "Sondar 14 recursos (somente leitura)",
            subtitle = "Armazenamento livre, Widgets, Lembretes, Relógio Mundial, Modo Noturno, Layout Grade, Respostas Rápidas, Apps 3ºs, Status (no pulso/dormindo).",
            primary = true,
            onClick = onRunReadOnlyProbes,
        )

        dlg = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setTitle("Laboratório de Protocolo · Band 9")
            .setView(root)
            .setNegativeButton("Fechar", null)
            .show()
    }

    /** Full step-by-step guide explaining how to extract the Band 9 Active Auth Key after pairing in Mi Fitness. */
    fun showAuthKeyGuide(context: Context) {
        val dp = context.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val extractorUrl = "https://github.com/PiotrMachowski/Xiaomi-cloud-tokens-extractor"
        val logPath = "/Android/data/com.xiaomi.wearable/files/log/XiaomiFit.device.log"

        fun copyText(label: String, text: String) {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
            android.widget.Toast.makeText(context, "$label copiado ✓", android.widget.Toast.LENGTH_SHORT).show()
        }

        val scroll = android.widget.ScrollView(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(12), px(18), px(8))
        }
        scroll.addView(root)

        fun addSectionCard(
            title: String,
            body: String,
            accentColor: Int = ContextCompat.getColor(context, R.color.brand_mint),
            bgColor: Int = ContextCompat.getColor(context, R.color.bg_surface_elevated),
            strokeColor: Int = ContextCompat.getColor(context, R.color.stroke_subtle),
            actionRow: LinearLayout? = null,
        ) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = px(12).toFloat()
                    setStroke(px(1), strokeColor)
                }
                setPadding(px(12), px(10), px(12), px(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = px(10) }
            }
            card.addView(TextView(context).apply {
                text = title
                setTextColor(accentColor)
                textSize = 13f
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            card.addView(TextView(context).apply {
                text = body
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                textSize = 12f
                setLineSpacing(px(3).toFloat(), 1f)
                setPadding(0, px(4), 0, 0)
            })
            if (actionRow != null) {
                card.addView(actionRow)
            }
            root.addView(card)
        }

        addSectionCard(
            title = "Passo 0 · Pré-requisito (pulseira nova ou resetada)",
            body = "A Band 9 Active só gera sua Auth Key durante o primeiro pareamento com a conta Xiaomi.\n\n" +
                "• Instale o app oficial Mi Fitness (Xiaomi), faça login e pareie a pulseira normalmente.\n" +
                "• Depois de copiar a chave por um dos métodos abaixo, você já pode desinstalar o Mi Fitness.",
        )

        addSectionCard(
            title = "⚠ Regra de ouro — NÃO despareie no Mi Fitness!",
            body = "Nunca toque em \"Desparear\" dentro do Mi Fitness e não faça reset de fábrica na pulseira depois de copiar a chave — isso invalida a Auth Key imediatamente.\n" +
                "Apenas desinstale (ou force a parada) do Mi Fitness para liberar o Bluetooth para o Band 9 Companion.",
            accentColor = ContextCompat.getColor(context, R.color.brand_brass),
            bgColor = ContextCompat.getColor(context, R.color.brand_brass_dim),
            strokeColor = 0xFF5A4A24.toInt(),
        )

        val pcActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(8), 0, 0)
        }
        pcActions.addView(MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Copiar link PC"
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = px(6)
            }
            setOnClickListener { copyText("Link do Extractor", extractorUrl) }
        })
        pcActions.addView(MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Abrir GitHub"
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                try {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(extractorUrl)))
                } catch (_: Exception) {
                    copyText("Link do Extractor", extractorUrl)
                }
            }
        })
        addSectionCard(
            title = "Método 1 · Pelo PC (mais confiável · sem root)",
            body = "1. No computador (Windows, Linux ou macOS), baixe o Xiaomi Cloud Tokens Extractor no GitHub.\n" +
                "2. Execute o programa e faça login com a mesma conta Xiaomi usada no Mi Fitness (aceita QR Code).\n" +
                "3. Selecione a região do servidor (ou deixe em branco para buscar em todas).\n" +
                "4. Encontre a Xiaomi Smart Band 9 Active na lista e copie o campo TOKEN / BLE KEY (32 caracteres hex).\n" +
                "5. Envie a chave para o celular e cole no campo Auth Key.",
            actionRow = pcActions,
        )

        val usbActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(8), 0, 0)
        }
        usbActions.addView(MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Copiar caminho do log"
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener { copyText("Caminho do log", logPath) }
        })
        addSectionCard(
            title = "Método 2 · Cabo USB / Log do Mi Fitness (sem login em terceiros)",
            body = "1. Conecte o celular no PC via cabo USB (Transferência de arquivos / MTP ou adb).\n" +
                "2. Abra a pasta:\n   /Android/data/com.xiaomi.wearable/files/log/\n" +
                "3. Abra o arquivo XiaomiFit.device.log (ou similar) e procure por encryptKey ou authKey.\n" +
                "4. Copie a ÚLTIMA chave de 32 caracteres hex que aparecer no arquivo.\n" +
                "Obs.: versões mais recentes do Mi Fitness podem não gravar a chave no log externo — nesse caso use o Método 1.",
            actionRow = usbActions,
        )

        addSectionCard(
            title = "Método 3 · Somente pelo celular (Notify ou Root)",
            body = "• Notify for Xiaomi: abra o Menu lateral → Configurações → Auth Key, copie os 32 hex e depois pare/desinstale o Notify.\n\n" +
                "• Celular com Root (Termux / adb root):\n" +
                "  sqlite3 /data/data/com.xiaomi.wearable/databases/device_db \"select detail from device\"\n" +
                "  (procure encrypt_key ou auth_key no JSON).",
        )

        addSectionCard(
            title = "Passo final · Conectar offline para sempre",
            body = "1. Desinstale (ou force a parada) do Mi Fitness / Notify.\n" +
                "2. Selecione a Band 9 Active em \"1. Dispositivo\".\n" +
                "3. Cole a chave de 32 hex em \"2. Auth Key\" (com ou sem prefixo 0x).\n" +
                "4. Toque em \"Testar conexão\" — pronto! A partir daqui tudo roda 100% offline.",
        )

        MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setTitle("🔑 Como obter sua Auth Key")
            .setView(scroll)
            .setPositiveButton("Entendi", null)
            .show()
    }
}
