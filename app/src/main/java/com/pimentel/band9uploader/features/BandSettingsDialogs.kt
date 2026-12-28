package com.pimentel.band9uploader.features

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pimentel.band9uploader.R
import com.pimentel.band9uploader.protocol.XiaomiProto
import java.util.Locale

/**
 * Chrono Atelier modal editors for native Band 9 Active firmware settings:
 * - App Menu order / visibility / "Mais" section (SYS_DISPLAY_ITEMS)
 * - Raise-to-wake native setting (SYS_WRIST_SCREEN, completely independent from DND)
 * - Native Band DND / Quiet Mode (SYS_QUIET_MODE)
 * - Heart Rate & SpO2 background sensor intervals (preserving manual measurements)
 */
object BandSettingsDialogs {

    private fun dp(ctx: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    private fun fmtHm(h: Int, m: Int): String = String.format(Locale.US, "%02d:%02d", h.coerceIn(0, 23), m.coerceIn(0, 59))

    private fun makePill(tv: TextView, label: String, bg: Int, fg: Int) {
        tv.text = label
        tv.setTextColor(fg)
        tv.textSize = 11f
        tv.setPadding(dp(tv.context, 9), dp(tv.context, 4), dp(tv.context, 9), dp(tv.context, 4))
        tv.background = GradientDrawable().apply {
            cornerRadius = dp(tv.context, 12).toFloat()
            setColor(bg)
        }
    }

    private fun sectionLabel(ctx: Context, text: String, topMarginDp: Int = 6): TextView =
        TextView(ctx).apply {
            this.text = text
            setTextColor(ContextCompat.getColor(ctx, R.color.brand_brass))
            textSize = 10.5f
            letterSpacing = 0.1f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(ctx, topMarginDp)
                bottomMargin = dp(ctx, 6)
            }
        }

    // =========================================================================
    // 1. Native Band App Menu Editor (SYS_DISPLAY_ITEMS_GET / SET)
    // =========================================================================
    fun showDisplayItemsEditor(
        context: Context,
        currentItems: List<XiaomiProto.BandAppItem>,
        onSave: (List<XiaomiProto.BandAppItem>) -> Unit,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_band_settings, null)
        view.findViewById<ImageView>(R.id.ivBandDialogIcon).setImageResource(R.drawable.ic_ui_sliders)
        view.findViewById<TextView>(R.id.tvBandDialogKicker).text = context.getString(R.string.band_menu_kicker)
        view.findViewById<TextView>(R.id.tvBandDialogTitle).text = context.getString(R.string.band_menu_title)
        val tvHint = view.findViewById<TextView>(R.id.tvBandDialogHint)
        tvHint.visibility = View.VISIBLE
        tvHint.text = context.getString(R.string.band_menu_hint)

        val body = view.findViewById<LinearLayout>(R.id.containerBandDialogBody)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnBandDialogCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnBandDialogSave)

        val working = currentItems.toMutableList()

        fun renderRows() {
            body.removeAllViews()
            working.forEachIndexed { idx, item ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(
                        if (!item.hidden && !item.inMore) R.drawable.bg_list_row_featured else R.drawable.bg_list_row_card
                    )
                    val padH = dp(context, 10)
                    val padV = dp(context, 8)
                    setPadding(padH, padV, padH, padV)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = dp(context, 6) }
                }

                val tvName = TextView(context).apply {
                    text = item.name.ifBlank { item.id }
                    setTextColor(
                        ContextCompat.getColor(
                            context,
                            if (item.hidden) R.color.text_secondary else R.color.text_primary,
                        )
                    )
                    textSize = 13.5f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

                val pill = TextView(context).apply {
                    when {
                        item.persist -> makePill(this, context.getString(R.string.band_pill_fixed), 0xFF1F2730.toInt(), 0xFFB0BEC5.toInt())
                        item.hidden -> makePill(this, context.getString(R.string.band_pill_hidden), 0xFF2B1C1E.toInt(), 0xFFEF9A9A.toInt())
                        item.inMore -> makePill(this, context.getString(R.string.band_pill_more), 0xFF2D2514.toInt(), 0xFFE3BC67.toInt())
                        else -> makePill(this, context.getString(R.string.band_pill_main), 0xFF153021.toInt(), 0xFF5CE08C.toInt())
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { marginEnd = dp(context, 6) }
                    if (!item.persist) {
                        setOnClickListener {
                            val next = when {
                                !item.hidden && !item.inMore -> {
                                    if (item.canMore) item.copy(inMore = true, hidden = false)
                                    else item.copy(inMore = false, hidden = true)
                                }
                                item.inMore -> item.copy(inMore = false, hidden = true)
                                else -> item.copy(inMore = false, hidden = false)
                            }
                            working[idx] = next
                            renderRows()
                        }
                    }
                }

                fun arrowBtn(label: String, enabled: Boolean, onClick: () -> Unit): TextView =
                    TextView(context).apply {
                        text = label
                        gravity = Gravity.CENTER
                        textSize = 13f
                        setTextColor(
                            ContextCompat.getColor(
                                context,
                                if (enabled) R.color.text_primary else R.color.text_secondary,
                            )
                        )
                        alpha = if (enabled) 1f else 0.3f
                        setPadding(dp(context, 7), dp(context, 4), dp(context, 7), dp(context, 4))
                        if (enabled) setOnClickListener { onClick() }
                    }

                val btnUp = arrowBtn("▲", idx > 0) {
                    val tmp = working[idx - 1]
                    working[idx - 1] = working[idx]
                    working[idx] = tmp
                    renderRows()
                }
                val btnDown = arrowBtn("▼", idx < working.lastIndex) {
                    val tmp = working[idx + 1]
                    working[idx + 1] = working[idx]
                    working[idx] = tmp
                    renderRows()
                }

                row.addView(tvName)
                row.addView(pill)
                row.addView(btnUp)
                row.addView(btnDown)
                body.addView(row)
            }
        }

        renderRows()

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            // Re-order cleanly into [Principal..., Mais..., Oculto...] matching Xiaomi firmware expectations
            val ordered = working.filter { !it.hidden && !it.inMore } +
                working.filter { !it.hidden && it.inMore } +
                working.filter { it.hidden }
            onSave(ordered)
            dialog.dismiss()
        }
        dialog.show()
    }

    // =========================================================================
    // 2. Native Raise-to-Wake Editor (SYS_WRIST_SCREEN, independent from DND!)
    // =========================================================================
    fun showWristScreenDialog(
        activity: AppCompatActivity,
        current: XiaomiProto.WristScreenConfig,
        onSave: (XiaomiProto.WristScreenConfig) -> Unit,
    ) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_band_settings, null)
        view.findViewById<ImageView>(R.id.ivBandDialogIcon).setImageResource(R.drawable.ic_ui_bolt)
        view.findViewById<TextView>(R.id.tvBandDialogKicker).text = activity.getString(R.string.band_wrist_kicker)
        view.findViewById<TextView>(R.id.tvBandDialogTitle).text = activity.getString(R.string.main_band_wrist_title)
        val tvHint = view.findViewById<TextView>(R.id.tvBandDialogHint)
        tvHint.visibility = View.VISIBLE
        tvHint.text = activity.getString(R.string.band_wrist_hint)

        val body = view.findViewById<LinearLayout>(R.id.containerBandDialogBody)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnBandDialogCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnBandDialogSave)

        var mode = current.timingMode
        var startH = current.startHour
        var startM = current.startMin
        var endH = current.endHour
        var endM = current.endMin
        var sensitivity = current.sensitivity.coerceIn(XiaomiProto.WRIST_SENS_STANDARD, XiaomiProto.WRIST_SENS_HIGH)

        body.addView(sectionLabel(activity, activity.getString(R.string.band_wrist_mode_kicker), topMarginDp = 0))
        val cgMode = ChipGroup(activity).apply { isSingleSelection = true; isSelectionRequired = true }
        val modeOptions = listOf(
            XiaomiProto.TIMING_ALL_DAY_ON to activity.getString(R.string.band_mode_all_day),
            XiaomiProto.TIMING_SCHEDULED to activity.getString(R.string.band_mode_scheduled),
            XiaomiProto.TIMING_OFF to activity.getString(R.string.common_off),
        )

        val timeRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(activity, 8) }
        }
        val btnStart = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = activity.getString(R.string.main_notif_start_btn, fmtHm(startH, startM))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                ChronoDialogs.showTimePicker24h(activity, activity.getString(R.string.band_wrist_start_title), startH, startM, "wrist_start") { h, m ->
                    startH = h; startM = m; text = activity.getString(R.string.main_notif_start_btn, fmtHm(h, m))
                }
            }
        }
        val btnEnd = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = activity.getString(R.string.main_notif_end_btn, fmtHm(endH, endM))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(activity, 8)
            }
            setOnClickListener {
                ChronoDialogs.showTimePicker24h(activity, activity.getString(R.string.band_wrist_end_title), endH, endM, "wrist_end") { h, m ->
                    endH = h; endM = m; text = activity.getString(R.string.main_notif_end_btn, fmtHm(h, m))
                }
            }
        }
        timeRow.addView(btnStart)
        timeRow.addView(btnEnd)

        fun refreshTimeVisibility() {
            timeRow.visibility = if (mode == XiaomiProto.TIMING_SCHEDULED) View.VISIBLE else View.GONE
        }

        for ((valCode, label) in modeOptions) {
            val chip = Chip(activity).apply {
                id = View.generateViewId()
                text = label
                isCheckable = true
                isChecked = mode == valCode
                setOnClickListener {
                    mode = valCode
                    refreshTimeVisibility()
                }
            }
            cgMode.addView(chip)
        }
        body.addView(cgMode)
        body.addView(timeRow)
        refreshTimeVisibility()

        body.addView(sectionLabel(activity, activity.getString(R.string.band_wrist_sens_kicker), topMarginDp = 14))
        val cgSens = ChipGroup(activity).apply { isSingleSelection = true; isSelectionRequired = true }
        for ((sCode, sLabel) in listOf(
            XiaomiProto.WRIST_SENS_STANDARD to activity.getString(R.string.band_sens_standard),
            XiaomiProto.WRIST_SENS_HIGH to activity.getString(R.string.band_sens_high),
        )) {
            val chip = Chip(activity).apply {
                id = View.generateViewId()
                text = sLabel
                isCheckable = true
                isChecked = sensitivity == sCode
                setOnClickListener { sensitivity = sCode }
            }
            cgSens.addView(chip)
        }
        body.addView(cgSens)

        val dialog = MaterialAlertDialogBuilder(activity, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            onSave(
                XiaomiProto.WristScreenConfig(
                    timingMode = mode,
                    startHour = startH,
                    startMin = startM,
                    endHour = endH,
                    endMin = endM,
                    sensitivity = sensitivity,
                )
            )
            dialog.dismiss()
        }
        dialog.show()
    }

    // =========================================================================
    // 4. Heart Rate & SpO2 Background Monitoring Pickers
    // =========================================================================
    fun showHeartRatePicker(
        context: Context,
        current: XiaomiProto.HeartRateConfig,
        onSave: (XiaomiProto.HeartRateConfig) -> Unit,
    ) {
        val options = listOf(
            Triple(false, 0, context.getString(R.string.band_hr_off)) to context.getString(R.string.band_hr_off_desc),
            Triple(true, 0, context.getString(R.string.band_hr_smart)) to context.getString(R.string.band_hr_smart_desc),
            Triple(true, 30, context.getString(R.string.band_hr_30m)) to context.getString(R.string.band_hr_30m_desc),
            Triple(true, 10, context.getString(R.string.band_hr_10m)) to context.getString(R.string.band_hr_10m_desc),
            Triple(true, 1, context.getString(R.string.band_hr_1m)) to context.getString(R.string.band_hr_1m_desc),
        )
        showSingleChoiceList(
            context = context,
            iconRes = R.drawable.ic_ui_pulse,
            kicker = context.getString(R.string.band_sensors_kicker),
            title = context.getString(R.string.main_hr_title),
            options = options.map { (key, desc) ->
                val selected = (current.autoEnabled == key.first) && (!key.first || current.frequencyMin == key.second)
                Triple(key.third, desc, selected)
            },
        ) { idx ->
            val (en, freq, _) = options[idx].first
            onSave(current.copy(autoEnabled = en, frequencyMin = freq))
        }
    }

    fun showSpo2Picker(
        context: Context,
        current: XiaomiProto.Spo2Config,
        onSave: (XiaomiProto.Spo2Config) -> Unit,
    ) {
        val options = listOf(
            XiaomiProto.SPO2_MODE_OFF to (context.getString(R.string.band_hr_off) to context.getString(R.string.band_spo2_off_desc)),
            XiaomiProto.SPO2_MODE_SLEEP to (context.getString(R.string.band_spo2_sleep) to context.getString(R.string.band_spo2_sleep_desc)),
            XiaomiProto.SPO2_MODE_ALL_DAY to (context.getString(R.string.band_mode_all_day) to context.getString(R.string.band_spo2_all_day_desc)),
        )
        showSingleChoiceList(
            context = context,
            iconRes = R.drawable.ic_ui_pulse,
            kicker = context.getString(R.string.band_sensors_kicker),
            title = context.getString(R.string.main_spo2_title),
            options = options.map { (modeCode, pair) ->
                Triple(pair.first, pair.second, current.mode == modeCode)
            },
        ) { idx ->
            onSave(current.copy(mode = options[idx].first))
        }
    }

    fun showStepsGoalDialog(
        context: Context,
        currentGoal: Int,
        onSave: (Int) -> Unit,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_band_settings, null)
        view.findViewById<ImageView>(R.id.ivBandDialogIcon).setImageResource(R.drawable.ic_ui_pulse)
        view.findViewById<TextView>(R.id.tvBandDialogKicker).text = context.getString(R.string.band_steps_kicker)
        view.findViewById<TextView>(R.id.tvBandDialogTitle).text = context.getString(R.string.main_steps_goal_title)
        val tvHint = view.findViewById<TextView>(R.id.tvBandDialogHint)
        tvHint.visibility = View.VISIBLE
        tvHint.text = context.getString(R.string.band_steps_hint)

        val body = view.findViewById<LinearLayout>(R.id.containerBandDialogBody)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnBandDialogCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnBandDialogSave)
        btnSave.text = context.getString(R.string.band_steps_save_btn)

        body.addView(sectionLabel(context, context.getString(R.string.studio_quick_presets_heading), topMarginDp = 0))
        val cg = ChipGroup(context).apply { isSingleSelection = true }
        val input = com.google.android.material.textfield.TextInputEditText(context).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(currentGoal.toString())
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            hint = context.getString(R.string.band_steps_hint_input)
            setHintTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setBackgroundResource(R.drawable.bg_list_row_card)
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val presets = intArrayOf(5000, 6000, 8000, 10000, 12000, 15000)
        val loc = Locale.getDefault()
        for (goal in presets) {
            val chip = Chip(context).apply {
                id = View.generateViewId()
                text = String.format(loc, "%,d", goal)
                isCheckable = true
                isChecked = goal == currentGoal
                setOnClickListener { input.setText(goal.toString()) }
            }
            cg.addView(chip)
        }
        body.addView(cg)
        body.addView(sectionLabel(context, context.getString(R.string.band_steps_custom_kicker), topMarginDp = 12))
        body.addView(input)

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            val parsed = input.text?.toString()?.trim()?.toIntOrNull()?.coerceIn(1000, 50000) ?: currentGoal
            onSave(parsed)
            dialog.dismiss()
        }
        dialog.show()
    }

    fun formatStepsGoalSummary(context: Context, goal: Int): String =
        context.getString(R.string.band_steps_summary_fmt, String.format(Locale.getDefault(), "%,d", goal))

    private fun showSingleChoiceList(
        context: Context,
        iconRes: Int,
        kicker: String,
        title: String,
        options: List<Triple<String, String, Boolean>>,
        onSelect: (Int) -> Unit,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_band_settings, null)
        view.findViewById<ImageView>(R.id.ivBandDialogIcon).setImageResource(iconRes)
        view.findViewById<TextView>(R.id.tvBandDialogKicker).text = kicker
        view.findViewById<TextView>(R.id.tvBandDialogTitle).text = title
        val body = view.findViewById<LinearLayout>(R.id.containerBandDialogBody)
        view.findViewById<MaterialButton>(R.id.btnBandDialogSave).visibility = View.GONE
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnBandDialogCancel)

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val inflater = LayoutInflater.from(context)
        options.forEachIndexed { idx, (label, sub, selected) ->
            val row = inflater.inflate(R.layout.item_city_row, body, false)
            if (selected) row.setBackgroundResource(R.drawable.bg_list_row_featured)
            row.findViewById<TextView>(R.id.tvCityName).text = if (selected) "● $label" else label
            row.findViewById<TextView>(R.id.tvCityMeta).text = sub
            row.setOnClickListener {
                dialog.dismiss()
                onSelect(idx)
            }
            body.addView(row)
        }
        btnCancel.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    // =========================================================================
    // Human-readable summaries for MainActivity cards
    // =========================================================================
    fun formatWristSummary(context: Context, cfg: XiaomiProto.WristScreenConfig?): String {
        if (cfg == null) return context.getString(R.string.main_band_wrist_placeholder)
        val sens = if (cfg.sensitivity == XiaomiProto.WRIST_SENS_HIGH) {
            context.getString(R.string.band_wrist_sens_high_lbl)
        } else {
            context.getString(R.string.band_wrist_sens_std_lbl)
        }
        return when (cfg.timingMode) {
            XiaomiProto.TIMING_ALL_DAY_ON -> context.getString(R.string.band_wrist_summary_all_day, sens)
            XiaomiProto.TIMING_SCHEDULED -> context.getString(
                R.string.band_wrist_summary_sched,
                fmtHm(cfg.startHour, cfg.startMin),
                fmtHm(cfg.endHour, cfg.endMin),
                sens,
            )
            XiaomiProto.TIMING_OFF -> context.getString(R.string.common_off)
            else -> context.getString(R.string.band_wrist_summary_mode, cfg.timingMode, sens)
        }
    }

    fun formatHrSummary(context: Context, cfg: XiaomiProto.HeartRateConfig?): String {
        if (cfg == null) return context.getString(R.string.main_not_read_yet)
        if (!cfg.autoEnabled) return context.getString(R.string.band_hr_summary_off)
        return when (cfg.frequencyMin) {
            0 -> context.getString(R.string.band_hr_summary_smart)
            else -> context.getString(R.string.band_hr_summary_freq, cfg.frequencyMin)
        }
    }

    fun formatSpo2Summary(context: Context, cfg: XiaomiProto.Spo2Config?): String {
        if (cfg == null) return context.getString(R.string.main_not_read_yet)
        return when (cfg.mode) {
            XiaomiProto.SPO2_MODE_OFF -> context.getString(R.string.band_spo2_summary_off)
            XiaomiProto.SPO2_MODE_SLEEP -> context.getString(R.string.band_spo2_sleep)
            XiaomiProto.SPO2_MODE_ALL_DAY -> context.getString(R.string.band_spo2_summary_all_day)
            else -> context.getString(R.string.band_mode_num, cfg.mode)
        }
    }
}
