package com.pimentel.band9uploader.features

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.pimentel.band9uploader.R
import com.pimentel.band9uploader.protocol.Band9BleClient
import com.pimentel.band9uploader.protocol.XiaomiProto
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

    private data class VibrationPreset(
        val name: String,
        val segments: List<XiaomiProto.VibrationSegment>,
    )

    private val VIBRATION_PRESETS = listOf(
        VibrationPreset(
            "Pulso Rápido",
            listOf(XiaomiProto.VibrationSegment(true, 130, 85)),
        ),
        VibrationPreset(
            "Duplo Curto",
            listOf(
                XiaomiProto.VibrationSegment(true, 120, 85),
                XiaomiProto.VibrationSegment(false, 100, 0),
                XiaomiProto.VibrationSegment(true, 120, 85),
            ),
        ),
        VibrationPreset(
            "Triplo Alerta",
            listOf(
                XiaomiProto.VibrationSegment(true, 100, 90),
                XiaomiProto.VibrationSegment(false, 80, 0),
                XiaomiProto.VibrationSegment(true, 100, 90),
                XiaomiProto.VibrationSegment(false, 80, 0),
                XiaomiProto.VibrationSegment(true, 100, 90),
            ),
        ),
        VibrationPreset(
            "Batida Cardíaca",
            listOf(
                XiaomiProto.VibrationSegment(true, 120, 75),
                XiaomiProto.VibrationSegment(false, 110, 0),
                XiaomiProto.VibrationSegment(true, 260, 100),
                XiaomiProto.VibrationSegment(false, 420, 0),
                XiaomiProto.VibrationSegment(true, 120, 75),
                XiaomiProto.VibrationSegment(false, 110, 0),
                XiaomiProto.VibrationSegment(true, 260, 100),
            ),
        ),
        VibrationPreset(
            "Longo Forte",
            listOf(
                XiaomiProto.VibrationSegment(true, 550, 100),
                XiaomiProto.VibrationSegment(false, 220, 0),
                XiaomiProto.VibrationSegment(true, 550, 100),
            ),
        ),
        VibrationPreset(
            "SOS Morse",
            listOf(
                XiaomiProto.VibrationSegment(true, 90, 90),
                XiaomiProto.VibrationSegment(false, 80, 0),
                XiaomiProto.VibrationSegment(true, 90, 90),
                XiaomiProto.VibrationSegment(false, 80, 0),
                XiaomiProto.VibrationSegment(true, 90, 90),
                XiaomiProto.VibrationSegment(false, 200, 0),
                XiaomiProto.VibrationSegment(true, 280, 100),
                XiaomiProto.VibrationSegment(false, 120, 0),
                XiaomiProto.VibrationSegment(true, 280, 100),
                XiaomiProto.VibrationSegment(false, 120, 0),
                XiaomiProto.VibrationSegment(true, 280, 100),
            ),
        ),
    )

    @SuppressLint("ClickableViewAccessibility")
    fun showVibrationEditor(
        context: Context,
        onTest: (List<XiaomiProto.VibrationSegment>) -> Unit,
        onSave: (name: String, categoryType: Int, segments: List<XiaomiProto.VibrationSegment>, applyNow: Boolean) -> Unit,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_vibration_editor, null)
        val chipGroupCat = view.findViewById<ChipGroup>(R.id.chipGroupVibCategory)
        val etName = view.findViewById<TextInputEditText>(R.id.etVibName)
        val chipGroupPresets = view.findViewById<ChipGroup>(R.id.chipGroupVibPresets)
        val btnTapPad = view.findViewById<MaterialButton>(R.id.btnVibTapPad)
        val btnClearRec = view.findViewById<MaterialButton>(R.id.btnVibClearRec)
        val tvSummary = view.findViewById<TextView>(R.id.tvVibPatternSummary)
        val swApplyNow = view.findViewById<MaterialSwitch>(R.id.swVibApplyNow)
        val btnTest = view.findViewById<MaterialButton>(R.id.btnVibTestWrist)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnVibCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnVibSave)

        val segments = mutableListOf<XiaomiProto.VibrationSegment>()
        segments.addAll(VIBRATION_PRESETS[1].segments) // Default: Duplo Curto
        var recordingStarted = false
        var pressDownMs = 0L
        var lastReleaseMs = 0L

        fun updateSummary() {
            if (segments.isEmpty()) {
                tvSummary.text = "Toque e segure no botão acima ou escolha um ritmo pronto."
                return
            }
            val totalMs = segments.sumOf { it.durationMs }
            val parts = segments.joinToString(" · ") { seg ->
                if (seg.vibrate) "⚡${seg.durationMs}ms" else "⏸${seg.durationMs}ms"
            }
            tvSummary.text = "${segments.size} passos (${totalMs}ms)\n$parts"
        }

        VIBRATION_PRESETS.forEachIndexed { idx, preset ->
            val chip = Chip(context).apply {
                text = preset.name
                isCheckable = true
                isChecked = idx == 1
                setOnClickListener {
                    recordingStarted = false
                    segments.clear()
                    segments.addAll(preset.segments)
                    etName.setText(preset.name)
                    updateSummary()
                }
            }
            chipGroupPresets.addView(chip)
        }

        btnTapPad.setOnTouchListener { v, ev ->
            val now = SystemClock.elapsedRealtime()
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    if (!recordingStarted) {
                        recordingStarted = true
                        segments.clear()
                        lastReleaseMs = 0L
                        chipGroupPresets.clearCheck()
                    } else if (lastReleaseMs > 0L && segments.size < 18) {
                        val gap = (now - lastReleaseMs).toInt().coerceIn(50, 2000)
                        segments.add(XiaomiProto.VibrationSegment(false, gap, 0))
                    }
                    pressDownMs = now
                    btnTapPad.text = "⚡ Vibrando..."
                    v.isPressed = true
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (pressDownMs > 0L && segments.size < 20) {
                        val dur = (now - pressDownMs).toInt().coerceIn(60, 2000)
                        segments.add(XiaomiProto.VibrationSegment(true, dur, 90))
                        lastReleaseMs = now
                    }
                    pressDownMs = 0L
                    btnTapPad.text = "Segure para vibrar (gravar)"
                    v.isPressed = false
                    updateSummary()
                    true
                }
                else -> false
            }
        }

        btnClearRec.setOnClickListener {
            recordingStarted = false
            pressDownMs = 0L
            lastReleaseMs = 0L
            segments.clear()
            chipGroupPresets.clearCheck()
            updateSummary()
        }

        updateSummary()

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnTest.setOnClickListener {
            if (segments.none { it.vibrate }) {
                Toast.makeText(context, "Grave ou escolha um ritmo primeiro.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            onTest(segments.toList())
        }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            if (segments.none { it.vibrate }) {
                Toast.makeText(context, "Grave ou escolha um ritmo primeiro.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val cat = when (chipGroupCat.checkedChipId) {
                R.id.chipVibCall -> XiaomiProto.VIB_TYPE_CALL
                R.id.chipVibAlarm -> XiaomiProto.VIB_TYPE_ALARM
                R.id.chipVibEvent -> XiaomiProto.VIB_TYPE_EVENT
                R.id.chipVibSms -> XiaomiProto.VIB_TYPE_SMS
                else -> XiaomiProto.VIB_TYPE_NOTIFICATION
            }
            val name = etName.text?.toString()?.trim().orEmpty().ifBlank { "Custom" }
            onSave(name, cat, segments.toList(), swApplyNow.isChecked)
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showVibrationAssignPicker(
        context: Context,
        categoryType: Int,
        currentPresetId: Int,
        customPatterns: List<XiaomiProto.CustomVibrationPattern>,
        onChoose: (presetId: Int) -> Unit,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_city_picker, null)
        // Reuse the clean Chrono Atelier list-picker shell
        val container = view.findViewById<LinearLayout>(R.id.containerCities)
        val btnClose = view.findViewById<MaterialButton>(R.id.btnCloseCityPicker)
        val rootTexts = collectTextViews(view)
        rootTexts.getOrNull(0)?.text = "ATRIBUIR VIBRAÇÃO"
        rootTexts.getOrNull(1)?.text = XiaomiProto.vibrationCategoryNamePt(categoryType)

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val inflater = LayoutInflater.from(context)
        val options = mutableListOf(0 to "Padrão da pulseira (ID 0)")
        for (p in customPatterns) {
            options.add(p.id to "${p.name.ifBlank { "Padrão #${p.id}" }} (ID ${p.id})")
        }
        for ((id, label) in options) {
            val row = inflater.inflate(R.layout.item_city_row, container, false)
            if (id == currentPresetId) row.setBackgroundResource(R.drawable.bg_list_row_featured)
            row.findViewById<TextView>(R.id.tvCityName).text = label
            row.findViewById<TextView>(R.id.tvCityMeta).text =
                if (id == currentPresetId) "● Em uso agora" else "Toque para aplicar"
            row.setOnClickListener {
                dialog.dismiss()
                onChoose(id)
            }
            container.addView(row)
        }
        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun collectTextViews(root: View): List<TextView> {
        val out = mutableListOf<TextView>()
        if (root is TextView) out.add(root)
        if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) out.addAll(collectTextViews(root.getChildAt(i)))
        }
        return out
    }
}
