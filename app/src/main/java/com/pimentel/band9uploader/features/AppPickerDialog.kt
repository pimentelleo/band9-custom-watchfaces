package com.pimentel.band9uploader.features

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.pimentel.band9uploader.R

/**
 * Chrono Atelier styled searchable app-filter picker with real app icons
 * and 1-tap "Marcar comuns" preset.
 */
object AppPickerDialog {

    private val COMMON_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.instagram.android",
        "com.discord",
        "com.Slack",
        "com.microsoft.teams",
        "com.nu.production",
        "com.google.android.calendar",
        "com.ubercab",
        "br.com.brainweb.ifood",
    )

    private data class AppEntry(val label: String, val pkg: String, val icon: Drawable?)

    fun show(context: Context, prefs: AppPrefs, onSaved: (Set<String>) -> Unit) {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val allApps = pm.queryIntentActivities(launcherIntent, 0)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val icon = try {
                    info.loadIcon(pm)
                } catch (_: Exception) {
                    null
                }
                AppEntry(info.loadLabel(pm).toString(), pkg, icon)
            }
            .filter { it.pkg != context.packageName }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }

        val selected = prefs.allowedPackages.toMutableSet()
        val appSchedules = prefs.getNotifAppSchedules().toMutableMap()

        val inflater = LayoutInflater.from(context)
        val view = inflater.inflate(R.layout.dialog_app_picker, null)
        val tvTitle = view.findViewById<TextView>(R.id.tvAppPickerTitle)
        val tvSelectedBadge = view.findViewById<TextView>(R.id.tvAppSelectedBadge)
        val etSearch = view.findViewById<TextInputEditText>(R.id.etSearchApps)
        val btnCommon = view.findViewById<MaterialButton>(R.id.btnAppsCommon)
        val btnClear = view.findViewById<MaterialButton>(R.id.btnAppsClear)
        val container = view.findViewById<LinearLayout>(R.id.containerAppsList)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnAppsCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnAppsSave)

        tvTitle.text = context.getString(R.string.app_picker_title_count, allApps.size)

        fun updateBadge() {
            val customCount = selected.count { appSchedules[it]?.enabled == true }
            tvSelectedBadge.text = if (customCount > 0) {
                context.getString(R.string.app_picker_sel_badge_rules, selected.size, customCount)
            } else {
                context.getString(R.string.app_picker_sel_badge, selected.size)
            }
            tvSelectedBadge.setTextColor(if (selected.isNotEmpty()) 0xFF5CE08C.toInt() else 0xFF8E9BA8.toInt())
            tvSelectedBadge.background = GradientDrawable().apply {
                cornerRadius = 20f
                setColor(if (selected.isNotEmpty()) 0xFF153021.toInt() else 0xFF1D242C.toInt())
            }
        }

        fun renderList(query: String) {
            container.removeAllViews()
            val q = query.trim().lowercase()
            val filtered = allApps
                .filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) }
                .sortedWith(compareByDescending<AppEntry> { selected.contains(it.pkg) }.thenBy { it.label.lowercase() })

            for (app in filtered) {
                val row = inflater.inflate(R.layout.item_app_row, container, false)
                val ivIcon = row.findViewById<ImageView>(R.id.ivAppIcon)
                val tvLabel = row.findViewById<TextView>(R.id.tvAppLabel)
                val tvPkg = row.findViewById<TextView>(R.id.tvAppPkg)
                val tvScheduleBadge = row.findViewById<TextView>(R.id.tvAppScheduleBadge)
                val btnAppSchedule = row.findViewById<FrameLayout>(R.id.btnAppSchedule)
                val ivAppScheduleIcon = row.findViewById<ImageView>(R.id.ivAppScheduleIcon)
                val cb = row.findViewById<MaterialCheckBox>(R.id.cbAppSelected)

                if (app.icon != null) ivIcon.setImageDrawable(app.icon)
                else ivIcon.setImageResource(R.drawable.ic_ui_bell)
                tvLabel.text = app.label
                tvPkg.text = app.pkg

                fun applyChecked(checked: Boolean) {
                    cb.isChecked = checked
                    row.setBackgroundResource(
                        if (checked) R.drawable.bg_list_row_featured else R.drawable.bg_list_row_card
                    )
                }

                fun applyScheduleVisual(rule: NotificationSchedule.Rule?) {
                    if (rule != null && rule.enabled) {
                        tvScheduleBadge.visibility = View.VISIBLE
                        tvScheduleBadge.text = UiLocalizer.formatScheduleRuleSummary(context, rule)
                        btnAppSchedule.setBackgroundResource(R.drawable.bg_icon_badge)
                        ImageViewCompat.setImageTintList(
                            ivAppScheduleIcon,
                            ColorStateList.valueOf(ContextCompat.getColor(context, R.color.brand_mint)),
                        )
                    } else {
                        tvScheduleBadge.visibility = View.GONE
                        btnAppSchedule.setBackgroundResource(R.drawable.bg_recessed_panel)
                        ImageViewCompat.setImageTintList(
                            ivAppScheduleIcon,
                            ColorStateList.valueOf(ContextCompat.getColor(context, R.color.text_muted)),
                        )
                    }
                }

                applyChecked(selected.contains(app.pkg))
                applyScheduleVisual(appSchedules[app.pkg])

                btnAppSchedule.setOnClickListener {
                    showAppScheduleEditor(context, app, appSchedules[app.pkg], prefs) { updatedRule ->
                        if (updatedRule != null && updatedRule.enabled) {
                            appSchedules[app.pkg] = updatedRule
                            if (selected.add(app.pkg)) {
                                applyChecked(true)
                            }
                        } else {
                            appSchedules.remove(app.pkg)
                        }
                        applyScheduleVisual(appSchedules[app.pkg])
                        updateBadge()
                    }
                }

                row.setOnClickListener {
                    val nowChecked = !selected.contains(app.pkg)
                    if (nowChecked) selected.add(app.pkg) else selected.remove(app.pkg)
                    applyChecked(nowChecked)
                    updateBadge()
                }
                container.addView(row)
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) =
                renderList(s?.toString().orEmpty())
            override fun afterTextChanged(s: Editable?) {}
        })

        updateBadge()
        renderList("")

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnCommon.setOnClickListener {
            val installedPkgs = allApps.map { it.pkg }.toSet()
            val matched = COMMON_PACKAGES.intersect(installedPkgs)
            selected.addAll(matched)
            updateBadge()
            renderList(etSearch.text?.toString().orEmpty())
            Toast.makeText(context, context.getString(R.string.app_picker_common_toast, matched.size), Toast.LENGTH_SHORT).show()
        }
        btnClear.setOnClickListener {
            selected.clear()
            updateBadge()
            renderList(etSearch.text?.toString().orEmpty())
        }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            prefs.allowedPackages = selected
            prefs.setNotifAppSchedules(appSchedules)
            onSaved(selected)
            Toast.makeText(context, context.getString(R.string.app_picker_saved_toast, selected.size), Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun showAppScheduleEditor(
        context: Context,
        app: AppEntry,
        existing: NotificationSchedule.Rule?,
        prefs: AppPrefs,
        onResult: (NotificationSchedule.Rule?) -> Unit,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_app_schedule, null)
        val tvTitle = view.findViewById<TextView>(R.id.tvAppSchedTitle)
        val tvPkg = view.findViewById<TextView>(R.id.tvAppSchedPkg)
        val swEnabled = view.findViewById<MaterialSwitch>(R.id.swAppSchedEnabled)
        val btnStart = view.findViewById<MaterialButton>(R.id.btnAppSchedStart)
        val btnEnd = view.findViewById<MaterialButton>(R.id.btnAppSchedEnd)
        val btnWeekdays = view.findViewById<MaterialButton>(R.id.btnAppSchedPresetWeekdays)
        val btnWeekend = view.findViewById<MaterialButton>(R.id.btnAppSchedPresetWeekend)
        val btnAll = view.findViewById<MaterialButton>(R.id.btnAppSchedPresetAll)
        val dayChips = listOf(
            view.findViewById<Chip>(R.id.chipAppSchedMon) to NotificationSchedule.DAY_MON,
            view.findViewById<Chip>(R.id.chipAppSchedTue) to NotificationSchedule.DAY_TUE,
            view.findViewById<Chip>(R.id.chipAppSchedWed) to NotificationSchedule.DAY_WED,
            view.findViewById<Chip>(R.id.chipAppSchedThu) to NotificationSchedule.DAY_THU,
            view.findViewById<Chip>(R.id.chipAppSchedFri) to NotificationSchedule.DAY_FRI,
            view.findViewById<Chip>(R.id.chipAppSchedSat) to NotificationSchedule.DAY_SAT,
            view.findViewById<Chip>(R.id.chipAppSchedSun) to NotificationSchedule.DAY_SUN,
        )
        val tvPreview = view.findViewById<TextView>(R.id.tvAppSchedPreview)
        val btnClear = view.findViewById<MaterialButton>(R.id.btnAppSchedClear)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnAppSchedCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnAppSchedSave)

        tvTitle.text = app.label
        tvPkg.text = app.pkg

        var startMin = existing?.startMinutes ?: prefs.notifStartMinutes
        var endMin = existing?.endMinutes ?: prefs.notifEndMinutes
        var daysMask = existing?.daysMask ?: prefs.notifDaysMask.let {
            if (it == 0) NotificationSchedule.ALL_DAYS else it
        }
        var syncingChips = false

        fun syncDayChips() {
            syncingChips = true
            dayChips.forEach { (chip, bit) ->
                chip.isChecked = (daysMask and bit) != 0
            }
            syncingChips = false
        }

        fun refreshUi() {
            val active = swEnabled.isChecked
            btnStart.text = context.getString(R.string.main_notif_start_btn, NotificationSchedule.formatMinutes(startMin))
            btnEnd.text = context.getString(R.string.main_notif_end_btn, NotificationSchedule.formatMinutes(endMin))
            btnStart.isEnabled = active
            btnEnd.isEnabled = active
            btnWeekdays.isEnabled = active
            btnWeekend.isEnabled = active
            btnAll.isEnabled = active
            dayChips.forEach { (chip, _) -> chip.isEnabled = active }
            tvPreview.text = if (active) {
                if ((daysMask and NotificationSchedule.ALL_DAYS) == 0) {
                    context.getString(R.string.app_sched_no_days)
                } else {
                    val summary = UiLocalizer.formatScheduleRuleSummary(
                        context,
                        NotificationSchedule.Rule(true, startMin, endMin, daysMask),
                    )
                    context.getString(R.string.app_sched_rule_prefix, summary)
                }
            } else {
                context.getString(R.string.app_sched_following_global)
            }
        }

        fun pickTime(isStart: Boolean) {
            val cur = if (isStart) startMin else endMin
            val title = if (isStart) {
                context.getString(R.string.app_sched_start_title, app.label)
            } else {
                context.getString(R.string.app_sched_end_title, app.label)
            }
            val onPicked: (Int, Int) -> Unit = { h, m ->
                val mins = h * 60 + m
                if (isStart) startMin = mins else endMin = mins
                refreshUi()
            }
            if (context is AppCompatActivity) {
                ChronoDialogs.showTimePicker24h(
                    activity = context,
                    title = title,
                    hour = cur / 60,
                    minute = cur % 60,
                    tag = if (isStart) "app_sched_start" else "app_sched_end",
                    onPicked = onPicked,
                )
            } else {
                TimePickerDialog(
                    context,
                    { _, h, m -> onPicked(h, m) },
                    cur / 60,
                    cur % 60,
                    true,
                ).apply { setTitle(title) }.show()
            }
        }

        swEnabled.isChecked = existing?.enabled ?: true
        syncDayChips()
        refreshUi()

        swEnabled.setOnCheckedChangeListener { _, _ -> refreshUi() }
        btnStart.setOnClickListener { pickTime(isStart = true) }
        btnEnd.setOnClickListener { pickTime(isStart = false) }
        btnWeekdays.setOnClickListener {
            daysMask = NotificationSchedule.WEEKDAYS
            syncDayChips()
            refreshUi()
        }
        btnWeekend.setOnClickListener {
            daysMask = NotificationSchedule.WEEKENDS
            syncDayChips()
            refreshUi()
        }
        btnAll.setOnClickListener {
            daysMask = NotificationSchedule.ALL_DAYS
            syncDayChips()
            refreshUi()
        }
        dayChips.forEach { (chip, bit) ->
            chip.setOnCheckedChangeListener { _, checked ->
                if (syncingChips) return@setOnCheckedChangeListener
                daysMask = if (checked) (daysMask or bit) else (daysMask and bit.inv())
                refreshUi()
            }
        }

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnClear.setOnClickListener {
            onResult(null)
            dialog.dismiss()
        }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            if (swEnabled.isChecked) {
                onResult(NotificationSchedule.Rule(true, startMin, endMin, daysMask))
            } else {
                onResult(null)
            }
            dialog.dismiss()
        }
        dialog.show()
    }
}
