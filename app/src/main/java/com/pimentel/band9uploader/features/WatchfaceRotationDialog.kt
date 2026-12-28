package com.pimentel.band9uploader.features

import android.app.TimePickerDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.pimentel.band9uploader.R
import com.pimentel.band9uploader.protocol.XiaomiProto
import java.util.Calendar
import java.util.UUID

/**
 * Chrono Atelier interactive configuration modal for Watchface Rotation routines:
 * - Rodízio (CYCLE): ordered or shuffled playlist on selected weekdays & time
 * - Por dia (WEEKLY): dedicated watchface per day of week (Mon..Sun)
 * - Rotinas (ROUTINES): custom day-of-week + time rules (e.g. Work 08:00, Night 19:00, Weekend 09:00)
 */
object WatchfaceRotationDialog {

    data class FaceOption(
        val id: String,
        val name: String,
        val isCurrent: Boolean = false,
        val isInstalledNow: Boolean = true,
        val isStudio: Boolean = false,
        val subtitleTag: String = "",
    )

    fun buildFaceOptions(
        context: Context,
        liveFaces: List<XiaomiProto.InstalledWatchface>,
        cachedFaces: List<WatchfaceRotation.CachedFace>,
    ): List<FaceOption> {
        val out = ArrayList<FaceOption>()
        if (liveFaces.isNotEmpty()) {
            for (wf in liveFaces) {
                if (wf.id == WatchfaceRotation.DYNAMIC_SLOT_FACE_ID) continue
                out.add(
                    FaceOption(
                        id = wf.id,
                        name = wf.name.ifBlank { "Watchface ${wf.id}" },
                        isCurrent = wf.isCurrent,
                        isInstalledNow = true,
                        isStudio = false,
                        subtitleTag = if (wf.isCurrent) {
                            context.getString(R.string.rot_face_on_band_active, wf.id)
                        } else {
                            context.getString(R.string.rot_face_on_band, wf.id)
                        },
                    )
                )
            }
        } else {
            for (wf in cachedFaces) {
                if (wf.id == WatchfaceRotation.DYNAMIC_SLOT_FACE_ID) continue
                out.add(
                    FaceOption(
                        id = wf.id,
                        name = wf.name.ifBlank { "Watchface ${wf.id}" },
                        isCurrent = false,
                        isInstalledNow = true,
                        isStudio = false,
                        subtitleTag = context.getString(R.string.rot_face_on_band, wf.id),
                    )
                )
            }
        }
        for (saved in StudioLibrary.list(context)) {
            out.add(
                FaceOption(
                    id = WatchfaceRotation.studioRef(saved.id),
                    name = saved.name.ifBlank { saved.themeName },
                    isCurrent = false,
                    isInstalledNow = true,
                    isStudio = true,
                    subtitleTag = context.getString(
                        R.string.rot_face_studio_tag,
                        saved.kind.badge,
                        WatchfaceRotation.DYNAMIC_SLOT_FACE_ID,
                    ),
                )
            )
        }
        return out
    }

    fun show(
        context: Context,
        prefs: AppPrefs,
        liveFaces: List<XiaomiProto.InstalledWatchface>,
        onSaved: (WatchfaceRotation.Config) -> Unit,
    ) {
        val density = context.resources.displayMetrics.density
        fun px(dp: Int): Int = (dp * density).toInt()

        val initial = prefs.getWatchfaceRotationConfig()
        val state = prefs.getWatchfaceRotationState()
        val availableFaces = buildFaceOptions(context, liveFaces, prefs.getCachedWatchfaces())
        val faceNames = availableFaces.associate { it.id to it.name }
        val installedIds = availableFaces.map { it.id }.toSet()

        var mode = initial.mode
        val cyclePool = initial.cycleFaceIds.distinct().toMutableList()
        var cycleDaysMask = initial.cycleDaysMask
        var cycleMinutes = initial.cycleMinutes
        var cycleShuffle = initial.cycleShuffle
        var weeklyMinutes = initial.weeklyMinutes
        val weeklyMap = initial.weeklyMap.toMutableMap()
        val routines = initial.routines.toMutableList()
        var autoFreeSlot = initial.autoFreeSlot
        val protectedFaceIds = initial.protectedFaceIds.toMutableSet()

        val view = LayoutInflater.from(context).inflate(R.layout.dialog_watchface_rotation, null)
        val tvBadge = view.findViewById<TextView>(R.id.tvWfRotBadge)
        val chipGroupMode = view.findViewById<ChipGroup>(R.id.chipGroupWfMode)
        val chipModeCycle = view.findViewById<Chip>(R.id.chipWfModeCycle)
        val chipModeWeekly = view.findViewById<Chip>(R.id.chipWfModeWeekly)
        val chipModeRoutines = view.findViewById<Chip>(R.id.chipWfModeRoutines)
        val tvModeDesc = view.findViewById<TextView>(R.id.tvWfRotModeDesc)
        val tvEmptyFaces = view.findViewById<TextView>(R.id.tvWfRotEmptyFaces)

        val boxCycle = view.findViewById<View>(R.id.boxWfRotCycle)
        val btnCycleTime = view.findViewById<MaterialButton>(R.id.btnWfCycleTime)
        val chipGroupOrder = view.findViewById<ChipGroup>(R.id.chipGroupWfOrder)
        val chipOrderSeq = view.findViewById<Chip>(R.id.chipWfOrderSeq)
        val chipOrderShuffle = view.findViewById<Chip>(R.id.chipWfOrderShuffle)
        val btnCycleAll = view.findViewById<MaterialButton>(R.id.btnWfCycleAll)
        val btnCycleWeekdays = view.findViewById<MaterialButton>(R.id.btnWfCycleWeekdays)
        val btnCycleMwf = view.findViewById<MaterialButton>(R.id.btnWfCycleMwf)
        val btnCycleWeeklyOnce = view.findViewById<MaterialButton>(R.id.btnWfCycleWeeklyOnce)
        val cycleDayChips = listOf(
            view.findViewById<Chip>(R.id.chipWfCycleMon) to NotificationSchedule.DAY_MON,
            view.findViewById<Chip>(R.id.chipWfCycleTue) to NotificationSchedule.DAY_TUE,
            view.findViewById<Chip>(R.id.chipWfCycleWed) to NotificationSchedule.DAY_WED,
            view.findViewById<Chip>(R.id.chipWfCycleThu) to NotificationSchedule.DAY_THU,
            view.findViewById<Chip>(R.id.chipWfCycleFri) to NotificationSchedule.DAY_FRI,
            view.findViewById<Chip>(R.id.chipWfCycleSat) to NotificationSchedule.DAY_SAT,
            view.findViewById<Chip>(R.id.chipWfCycleSun) to NotificationSchedule.DAY_SUN,
        )
        val btnPoolAll = view.findViewById<MaterialButton>(R.id.btnWfPoolAll)
        val btnPoolClear = view.findViewById<MaterialButton>(R.id.btnWfPoolClear)
        val containerCyclePool = view.findViewById<LinearLayout>(R.id.containerWfCyclePool)

        val boxWeekly = view.findViewById<View>(R.id.boxWfRotWeekly)
        val btnWeeklyTime = view.findViewById<MaterialButton>(R.id.btnWfWeeklyTime)
        val btnWeeklyDistribute = view.findViewById<MaterialButton>(R.id.btnWfWeeklyDistribute)
        val btnWeeklyWorkWeekend = view.findViewById<MaterialButton>(R.id.btnWfWeeklyWorkWeekend)
        val btnWeeklyClear = view.findViewById<MaterialButton>(R.id.btnWfWeeklyClear)
        val containerWeeklyDays = view.findViewById<LinearLayout>(R.id.containerWfWeeklyDays)

        val boxRoutines = view.findViewById<View>(R.id.boxWfRotRoutines)
        val btnAddRoutine = view.findViewById<MaterialButton>(R.id.btnWfAddRoutine)
        val btnRoutineTemplate = view.findViewById<MaterialButton>(R.id.btnWfRoutineTemplate)
        val containerRoutines = view.findViewById<LinearLayout>(R.id.containerWfRoutines)

        val swAutoFreeSlot = view.findViewById<MaterialSwitch>(R.id.swWfAutoFreeSlot)
        val btnProtectedFaces = view.findViewById<MaterialButton>(R.id.btnWfProtectedFaces)

        val tvPreview = view.findViewById<TextView>(R.id.tvWfRotPreview)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnWfRotCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnWfRotSave)

        tvEmptyFaces.visibility = if (availableFaces.isEmpty()) View.VISIBLE else View.GONE

        fun currentDraft(enabledFlag: Boolean = true): WatchfaceRotation.Config = WatchfaceRotation.Config(
            enabled = enabledFlag,
            mode = mode,
            cycleFaceIds = cyclePool.toList(),
            cycleDaysMask = cycleDaysMask,
            cycleMinutes = cycleMinutes,
            cycleShuffle = cycleShuffle,
            weeklyMinutes = weeklyMinutes,
            weeklyMap = weeklyMap.toMap(),
            routines = routines.toList(),
            autoFreeSlot = autoFreeSlot,
            protectedFaceIds = protectedFaceIds.toSet(),
        )

        fun faceLabel(faceId: String): String {
            val found = faceNames[faceId]
            if (found != null) {
                return if (WatchfaceRotation.isStudioRef(faceId)) "$found (Studio)" else found
            }
            return if (WatchfaceRotation.isStudioRef(faceId)) {
                context.getString(R.string.rot_face_removed_studio)
            } else {
                context.getString(R.string.rot_face_not_installed, faceId)
            }
        }

        fun pickTime24h(title: String, initialMin: Int, tag: String, onPicked: (Int) -> Unit) {
            val h0 = (initialMin / 60).coerceIn(0, 23)
            val m0 = (initialMin % 60).coerceIn(0, 59)
            if (context is AppCompatActivity) {
                ChronoDialogs.showTimePicker24h(context, title, h0, m0, tag) { h, m ->
                    onPicked(h * 60 + m)
                }
            } else {
                TimePickerDialog(context, { _, h, m -> onPicked(h * 60 + m) }, h0, m0, true)
                    .apply { setTitle(title) }
                    .show()
            }
        }

        fun showFaceChoiceDialog(
            title: String,
            currentId: String?,
            allowClear: Boolean,
            onChosen: (String?) -> Unit,
        ) {
            if (availableFaces.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.rot_connect_refresh_first), Toast.LENGTH_SHORT).show()
                return
            }
            val labels = ArrayList<String>()
            val ids = ArrayList<String?>()
            if (allowClear) {
                labels.add(context.getString(R.string.rot_keep_previous_opt))
                ids.add(null)
            }
            for (f in availableFaces) {
                val label = if (f.isStudio) {
                    "${f.name} · ${f.subtitleTag}"
                } else {
                    val activeTag = if (f.isCurrent) context.getString(R.string.rot_active_suffix) else ""
                    "${f.name} (ID ${f.id}$activeTag)"
                }
                labels.add(label)
                ids.add(f.id)
            }
            val checked = ids.indexOf(currentId).coerceAtLeast(if (allowClear) 0 else -1)
            MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
                .setTitle(title)
                .setSingleChoiceItems(labels.toTypedArray(), checked) { dlg, which ->
                    onChosen(ids[which])
                    dlg.dismiss()
                }
                .setNegativeButton(context.getString(R.string.common_cancel), null)
                .show()
        }

        fun updateSummaryAndBadge() {
            val draft = currentDraft(enabledFlag = true)
            val (badgeText, active) = when (mode) {
                WatchfaceRotation.Mode.CYCLE -> context.getString(R.string.rot_badge_faces, cyclePool.size) to cyclePool.isNotEmpty()
                WatchfaceRotation.Mode.WEEKLY -> context.getString(R.string.rot_badge_days, weeklyMap.size) to weeklyMap.isNotEmpty()
                WatchfaceRotation.Mode.ROUTINES -> {
                    val en = routines.count { it.enabled }
                    context.getString(R.string.rot_badge_rules, en) to (en > 0)
                }
            }
            tvBadge.text = badgeText
            tvBadge.setTextColor(if (active) 0xFF5CE08C.toInt() else 0xFF8E9BA8.toInt())
            tvBadge.background = GradientDrawable().apply {
                cornerRadius = 20f * density
                setColor(if (active) 0xFF153021.toInt() else 0xFF1D242C.toInt())
            }
            tvModeDesc.text = UiLocalizer.rotationModeDesc(context, mode)
            btnCycleTime.text = context.getString(R.string.rot_btn_time_fmt, NotificationSchedule.formatMinutes(cycleMinutes))
            btnWeeklyTime.text = context.getString(R.string.rot_btn_time_fmt, NotificationSchedule.formatMinutes(weeklyMinutes))
            btnProtectedFaces.text = context.getString(R.string.rot_btn_protected_fmt, protectedFaceIds.size)
            btnProtectedFaces.isEnabled = autoFreeSlot

            val nextTxt = UiLocalizer.formatRotationNextSummary(
                context = context,
                config = draft,
                state = state,
                installedIds = installedIds,
                faceNames = faceNames,
                nowCal = Calendar.getInstance(),
            )
            tvPreview.text = nextTxt
        }

        var syncingCycleChips = false
        fun syncCycleDayChips() {
            syncingCycleChips = true
            cycleDayChips.forEach { (chip, bit) ->
                chip.isChecked = (cycleDaysMask and bit) != 0
            }
            syncingCycleChips = false
        }

        fun renderCyclePool() {
            containerCyclePool.removeAllViews()
            // Build combined list: selected faces in pool order first, then remaining available faces
            val merged = ArrayList<FaceOption>()
            val availById = availableFaces.associateBy { it.id }
            for (id in cyclePool) {
                merged.add(availById[id] ?: FaceOption(id, context.getString(R.string.rot_face_not_installed, id), isInstalledNow = false))
            }
            for (f in availableFaces) {
                if (f.id !in cyclePool) merged.add(f)
            }
            if (merged.isEmpty()) {
                containerCyclePool.addView(TextView(context).apply {
                    text = context.getString(R.string.rot_no_faces_yet)
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 12f
                    setPadding(px(4), px(6), px(4), px(6))
                })
                return
            }

            val mint = ContextCompat.getColor(context, R.color.brand_mint)
            val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
            val textMuted = ContextCompat.getColor(context, R.color.text_muted)
            val brass = ContextCompat.getColor(context, R.color.brand_brass)

            for (face in merged) {
                val poolIdx = cyclePool.indexOf(face.id)
                val selected = poolIdx >= 0
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(if (selected) R.drawable.bg_list_row_featured else R.drawable.bg_list_row_card)
                    setPadding(px(10), px(9), px(8), px(9))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = px(6) }
                }

                // Order badge (#1, #2...) or muted dot
                val tvOrder = TextView(context).apply {
                    text = if (selected) "#${poolIdx + 1}" else "+"
                    textSize = 11f
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setTextColor(if (selected) 0xFF5CE08C.toInt() else textMuted)
                    background = GradientDrawable().apply {
                        cornerRadius = 10f * density
                        setColor(if (selected) 0xFF153021.toInt() else 0xFF1D242C.toInt())
                    }
                    layoutParams = LinearLayout.LayoutParams(px(28), px(26)).apply { marginEnd = px(10) }
                }
                row.addView(tvOrder)

                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(context).apply {
                    text = face.name
                    textSize = 13f
                    setTypeface(typeface, Typeface.BOLD)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(if (face.isInstalledNow) textPrimary else brass)
                })
                col.addView(TextView(context).apply {
                    val tag = when {
                        !face.isInstalledNow -> if (WatchfaceRotation.isStudioRef(face.id)) {
                            context.getString(R.string.rot_removed_from_studio_sub)
                        } else {
                            context.getString(R.string.rot_removed_from_band_sub, face.id)
                        }
                        face.subtitleTag.isNotBlank() -> face.subtitleTag
                        face.isCurrent -> context.getString(R.string.rot_active_now_sub, face.id)
                        else -> "ID ${face.id}"
                    }
                    text = tag
                    textSize = 10.5f
                    typeface = Typeface.MONOSPACE
                    setTextColor(
                        when {
                            face.isStudio -> brass
                            face.isCurrent -> mint
                            else -> textMuted
                        }
                    )
                })
                row.addView(col)

                if (selected && cyclePool.size > 1) {
                    fun makeMoveBtn(symbol: String, enabled: Boolean, delta: Int): TextView = TextView(context).apply {
                        text = symbol
                        textSize = 13f
                        setTypeface(typeface, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setTextColor(if (enabled) mint else textMuted)
                        alpha = if (enabled) 1f else 0.35f
                        background = GradientDrawable().apply {
                            cornerRadius = 8f * density
                            setColor(0xFF1A222B.toInt())
                        }
                        layoutParams = LinearLayout.LayoutParams(px(28), px(28)).apply { marginStart = px(4) }
                        isEnabled = enabled
                        setOnClickListener {
                            val targetIdx = poolIdx + delta
                            if (targetIdx in cyclePool.indices) {
                                val item = cyclePool.removeAt(poolIdx)
                                cyclePool.add(targetIdx, item)
                                renderCyclePool()
                                updateSummaryAndBadge()
                            }
                        }
                    }
                    row.addView(makeMoveBtn("↑", poolIdx > 0, -1))
                    row.addView(makeMoveBtn("↓", poolIdx < cyclePool.lastIndex, +1))
                }

                row.setOnClickListener {
                    if (selected) {
                        cyclePool.remove(face.id)
                    } else {
                        cyclePool.add(face.id)
                    }
                    renderCyclePool()
                    updateSummaryAndBadge()
                }
                containerCyclePool.addView(row)
            }
        }

        fun renderWeeklyDays() {
            containerWeeklyDays.removeAllViews()
            val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
            val textMuted = ContextCompat.getColor(context, R.color.text_muted)
            val mint = ContextCompat.getColor(context, R.color.brand_mint)
            val brass = ContextCompat.getColor(context, R.color.brand_brass)

            for ((calDay, _) in WatchfaceRotation.DISPLAY_WEEKDAYS) {
                val dayLabel = UiLocalizer.rotationDayShort(context, calDay)
                val mappedId = weeklyMap[calDay]
                val hasFace = !mappedId.isNullOrBlank()
                val installed = hasFace && (installedIds.isEmpty() || mappedId in installedIds)

                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(if (hasFace) R.drawable.bg_list_row_featured else R.drawable.bg_list_row_card)
                    setPadding(px(10), px(9), px(10), px(9))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = px(6) }
                }

                val pill = TextView(context).apply {
                    text = dayLabel.uppercase()
                    textSize = 10.5f
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setTextColor(if (hasFace) 0xFF5CE08C.toInt() else textMuted)
                    background = GradientDrawable().apply {
                        cornerRadius = 8f * density
                        setColor(if (hasFace) 0xFF153021.toInt() else 0xFF1D242C.toInt())
                    }
                    layoutParams = LinearLayout.LayoutParams(px(40), px(26)).apply { marginEnd = px(10) }
                }
                row.addView(pill)

                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(context).apply {
                    text = if (hasFace) faceLabel(mappedId!!) else context.getString(R.string.rot_keep_previous)
                    textSize = 13f
                    setTypeface(typeface, if (hasFace) Typeface.BOLD else Typeface.NORMAL)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(
                        when {
                            !hasFace -> textMuted
                            !installed -> brass
                            else -> textPrimary
                        }
                    )
                })
                if (hasFace) {
                    col.addView(TextView(context).apply {
                        text = if (WatchfaceRotation.isStudioRef(mappedId!!)) {
                            context.getString(R.string.rot_studio_gallery_slot, WatchfaceRotation.DYNAMIC_SLOT_FACE_ID)
                        } else {
                            context.getString(R.string.rot_face_on_band, mappedId)
                        }
                        textSize = 10.5f
                        typeface = Typeface.MONOSPACE
                        setTextColor(if (WatchfaceRotation.isStudioRef(mappedId)) brass else textMuted)
                    })
                }
                row.addView(col)

                row.addView(TextView(context).apply {
                    text = context.getString(if (hasFace) R.string.common_change else R.string.common_set)
                    textSize = 11.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (hasFace) mint else textMuted)
                })

                row.setOnClickListener {
                    showFaceChoiceDialog(
                        title = context.getString(R.string.rot_pick_face_for_day, dayLabel),
                        currentId = mappedId,
                        allowClear = true,
                    ) { chosen ->
                        if (chosen == null) weeklyMap.remove(calDay) else weeklyMap[calDay] = chosen
                        renderWeeklyDays()
                        updateSummaryAndBadge()
                    }
                }
                containerWeeklyDays.addView(row)
            }
        }

        lateinit var renderRoutines: () -> Unit
        fun openSlotEditorAndRefresh(existing: WatchfaceRotation.RoutineSlot?, index: Int?) {
            if (availableFaces.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.rot_connect_refresh_first), Toast.LENGTH_SHORT).show()
                return
            }
            val slotView = LayoutInflater.from(context).inflate(R.layout.dialog_watchface_slot_editor, null)
            val tvTitle = slotView.findViewById<TextView>(R.id.tvSlotEditorTitle)
            val btnPickFace = slotView.findViewById<MaterialButton>(R.id.btnSlotPickFace)
            val btnPickTime = slotView.findViewById<MaterialButton>(R.id.btnSlotPickTime)
            val btnPresetWeekdays = slotView.findViewById<MaterialButton>(R.id.btnSlotPresetWeekdays)
            val btnPresetWeekend = slotView.findViewById<MaterialButton>(R.id.btnSlotPresetWeekend)
            val btnPresetAll = slotView.findViewById<MaterialButton>(R.id.btnSlotPresetAll)
            val slotDayChips = listOf(
                slotView.findViewById<Chip>(R.id.chipSlotMon) to NotificationSchedule.DAY_MON,
                slotView.findViewById<Chip>(R.id.chipSlotTue) to NotificationSchedule.DAY_TUE,
                slotView.findViewById<Chip>(R.id.chipSlotWed) to NotificationSchedule.DAY_WED,
                slotView.findViewById<Chip>(R.id.chipSlotThu) to NotificationSchedule.DAY_THU,
                slotView.findViewById<Chip>(R.id.chipSlotFri) to NotificationSchedule.DAY_FRI,
                slotView.findViewById<Chip>(R.id.chipSlotSat) to NotificationSchedule.DAY_SAT,
                slotView.findViewById<Chip>(R.id.chipSlotSun) to NotificationSchedule.DAY_SUN,
            )
            val tvSlotPreview = slotView.findViewById<TextView>(R.id.tvSlotPreview)
            val btnSlotCancel = slotView.findViewById<MaterialButton>(R.id.btnSlotCancel)
            val btnSlotSave = slotView.findViewById<MaterialButton>(R.id.btnSlotSave)

            tvTitle.text = context.getString(if (existing == null) R.string.rot_slot_new_title else R.string.rot_slot_edit_title)
            var selectedFaceId = existing?.faceId ?: availableFaces.first().id
            var triggerMin = existing?.triggerMinutes ?: (8 * 60)
            var daysMask = existing?.daysMask ?: NotificationSchedule.WEEKDAYS
            var syncing = false

            fun syncSlotChips() {
                syncing = true
                slotDayChips.forEach { (chip, bit) -> chip.isChecked = (daysMask and bit) != 0 }
                syncing = false
            }

            fun refreshSlotUi() {
                btnPickFace.text = context.getString(R.string.rot_slot_btn_face, faceLabel(selectedFaceId))
                btnPickTime.text = context.getString(R.string.rot_slot_btn_time, NotificationSchedule.formatMinutes(triggerMin))
                val daysTxt = UiLocalizer.formatScheduleDays(context, daysMask)
                tvSlotPreview.text = if ((daysMask and NotificationSchedule.ALL_DAYS) == 0) {
                    context.getString(R.string.rot_slot_pick_day_warn)
                } else {
                    context.getString(
                        R.string.rot_slot_preview_fmt,
                        daysTxt,
                        NotificationSchedule.formatMinutes(triggerMin),
                        faceLabel(selectedFaceId),
                    )
                }
            }

            syncSlotChips()
            refreshSlotUi()

            btnPickFace.setOnClickListener {
                showFaceChoiceDialog(context.getString(R.string.rot_slot_pick_face_title), selectedFaceId, allowClear = false) { chosen ->
                    if (chosen != null) {
                        selectedFaceId = chosen
                        refreshSlotUi()
                    }
                }
            }
            btnPickTime.setOnClickListener {
                pickTime24h(context.getString(R.string.rot_slot_time_title), triggerMin, "wf_slot_time") { mins ->
                    triggerMin = mins
                    refreshSlotUi()
                }
            }
            btnPresetWeekdays.setOnClickListener {
                daysMask = NotificationSchedule.WEEKDAYS
                syncSlotChips()
                refreshSlotUi()
            }
            btnPresetWeekend.setOnClickListener {
                daysMask = NotificationSchedule.WEEKENDS
                syncSlotChips()
                refreshSlotUi()
            }
            btnPresetAll.setOnClickListener {
                daysMask = NotificationSchedule.ALL_DAYS
                syncSlotChips()
                refreshSlotUi()
            }
            slotDayChips.forEach { (chip, bit) ->
                chip.setOnCheckedChangeListener { _, checked ->
                    if (syncing) return@setOnCheckedChangeListener
                    daysMask = if (checked) (daysMask or bit) else (daysMask and bit.inv())
                    refreshSlotUi()
                }
            }

            val slotDialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
                .setView(slotView)
                .create()
            slotDialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

            btnSlotCancel.setOnClickListener { slotDialog.dismiss() }
            btnSlotSave.setOnClickListener {
                if ((daysMask and NotificationSchedule.ALL_DAYS) == 0) {
                    Toast.makeText(context, context.getString(R.string.rot_slot_pick_day_toast), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val updated = WatchfaceRotation.RoutineSlot(
                    id = existing?.id ?: "r_${UUID.randomUUID().toString().take(6)}",
                    faceId = selectedFaceId,
                    daysMask = daysMask,
                    triggerMinutes = triggerMin,
                    enabled = existing?.enabled ?: true,
                )
                if (index != null && index in routines.indices) {
                    routines[index] = updated
                } else {
                    routines.add(updated)
                }
                slotDialog.dismiss()
                renderRoutines()
                updateSummaryAndBadge()
            }
            slotDialog.show()
        }

        renderRoutines = {
            containerRoutines.removeAllViews()
            if (routines.isEmpty()) {
                containerRoutines.addView(TextView(context).apply {
                    text = context.getString(R.string.rot_routines_empty)
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 12f
                    setPadding(px(4), px(8), px(4), px(8))
                })
            } else {
                val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
                val textMuted = ContextCompat.getColor(context, R.color.text_muted)
                val mint = ContextCompat.getColor(context, R.color.brand_mint)
                val brass = ContextCompat.getColor(context, R.color.brand_brass)

                routines.forEachIndexed { idx, slot ->
                    val installed = installedIds.isEmpty() || slot.faceId in installedIds
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(if (slot.enabled) R.drawable.bg_list_row_featured else R.drawable.bg_list_row_card)
                        setPadding(px(11), px(9), px(8), px(9))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { bottomMargin = px(6) }
                    }

                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(TextView(context).apply {
                        text = faceLabel(slot.faceId)
                        textSize = 13f
                        setTypeface(typeface, Typeface.BOLD)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(if (installed) textPrimary else brass)
                    })
                    col.addView(TextView(context).apply {
                        val daysTxt = UiLocalizer.formatScheduleDays(context, slot.daysMask)
                        val timeTxt = NotificationSchedule.formatMinutes(slot.triggerMinutes)
                        text = "$daysTxt · $timeTxt"
                        textSize = 11.5f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (slot.enabled) mint else textMuted)
                    })
                    row.addView(col)

                    val sw = MaterialSwitch(context).apply {
                        isChecked = slot.enabled
                        scaleX = 0.85f
                        scaleY = 0.85f
                        setOnCheckedChangeListener { _, checked ->
                            routines[idx] = routines[idx].copy(enabled = checked)
                            renderRoutines()
                            updateSummaryAndBadge()
                        }
                    }
                    row.addView(sw)

                    val btnDel = TextView(context).apply {
                        text = "✕"
                        textSize = 14f
                        setTypeface(typeface, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setTextColor(textMuted)
                        layoutParams = LinearLayout.LayoutParams(px(28), px(28)).apply { marginStart = px(2) }
                        setOnClickListener {
                            routines.removeAt(idx)
                            renderRoutines()
                            updateSummaryAndBadge()
                        }
                    }
                    row.addView(btnDel)

                    row.setOnClickListener {
                        openSlotEditorAndRefresh(slot, idx)
                    }
                    containerRoutines.addView(row)
                }
            }
        }

        fun applyModeVisibility() {
            boxCycle.visibility = if (mode == WatchfaceRotation.Mode.CYCLE) View.VISIBLE else View.GONE
            boxWeekly.visibility = if (mode == WatchfaceRotation.Mode.WEEKLY) View.VISIBLE else View.GONE
            boxRoutines.visibility = if (mode == WatchfaceRotation.Mode.ROUTINES) View.VISIBLE else View.GONE
            updateSummaryAndBadge()
        }

        // Hydrate initial controls
        when (mode) {
            WatchfaceRotation.Mode.CYCLE -> chipModeCycle.isChecked = true
            WatchfaceRotation.Mode.WEEKLY -> chipModeWeekly.isChecked = true
            WatchfaceRotation.Mode.ROUTINES -> chipModeRoutines.isChecked = true
        }
        if (cycleShuffle) chipOrderShuffle.isChecked = true else chipOrderSeq.isChecked = true
        swAutoFreeSlot.isChecked = autoFreeSlot
        syncCycleDayChips()
        renderCyclePool()
        renderWeeklyDays()
        renderRoutines()
        applyModeVisibility()

        swAutoFreeSlot.setOnCheckedChangeListener { _, checked ->
            autoFreeSlot = checked
            updateSummaryAndBadge()
        }
        btnProtectedFaces.setOnClickListener {
            val removableCandidates = if (liveFaces.isNotEmpty()) {
                liveFaces.filter {
                    it.canRemove &&
                        it.id != WatchfaceRotation.DYNAMIC_SLOT_FACE_ID &&
                        it.id != WatchfaceRotation.TOTP_FACE_ID &&
                        !it.name.contains("2FA", ignoreCase = true) &&
                        !it.name.contains("TOTP", ignoreCase = true)
                }.map { it.id to it.name.ifBlank { "Watchface ${it.id}" } }
            } else {
                prefs.getCachedWatchfaces().filter {
                    it.id != WatchfaceRotation.DYNAMIC_SLOT_FACE_ID &&
                        it.id != WatchfaceRotation.TOTP_FACE_ID &&
                        !it.name.contains("2FA", ignoreCase = true) &&
                        !it.name.contains("TOTP", ignoreCase = true)
                }.map { it.id to it.name.ifBlank { "Watchface ${it.id}" } }
            }
            if (removableCandidates.isEmpty()) {
                Toast.makeText(
                    context,
                    context.getString(R.string.rot_no_extra_removable),
                    Toast.LENGTH_LONG,
                ).show()
                return@setOnClickListener
            }
            val labels = removableCandidates.map { (id, name) -> "$name (ID $id)" }.toTypedArray()
            val checked = BooleanArray(removableCandidates.size) { idx -> removableCandidates[idx].first in protectedFaceIds }
            MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
                .setTitle(context.getString(R.string.rot_protect_dialog_title))
                .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setNegativeButton(context.getString(R.string.common_cancel), null)
                .setPositiveButton(context.getString(R.string.common_save)) { _, _ ->
                    protectedFaceIds.clear()
                    removableCandidates.forEachIndexed { idx, (id, _) ->
                        if (checked[idx]) protectedFaceIds.add(id)
                    }
                    updateSummaryAndBadge()
                }
                .show()
        }

        // Listeners
        chipGroupMode.setOnCheckedStateChangeListener { _, checkedIds ->
            mode = when (checkedIds.firstOrNull()) {
                R.id.chipWfModeWeekly -> WatchfaceRotation.Mode.WEEKLY
                R.id.chipWfModeRoutines -> WatchfaceRotation.Mode.ROUTINES
                else -> WatchfaceRotation.Mode.CYCLE
            }
            applyModeVisibility()
        }
        chipGroupOrder.setOnCheckedStateChangeListener { _, checkedIds ->
            cycleShuffle = (checkedIds.firstOrNull() == R.id.chipWfOrderShuffle)
            updateSummaryAndBadge()
        }
        btnCycleTime.setOnClickListener {
            pickTime24h(context.getString(R.string.rot_cycle_time_title), cycleMinutes, "wf_cycle_time") { mins ->
                cycleMinutes = mins
                updateSummaryAndBadge()
            }
        }
        btnCycleAll.setOnClickListener {
            cycleDaysMask = NotificationSchedule.ALL_DAYS
            syncCycleDayChips()
            updateSummaryAndBadge()
        }
        btnCycleWeekdays.setOnClickListener {
            cycleDaysMask = NotificationSchedule.WEEKDAYS
            syncCycleDayChips()
            updateSummaryAndBadge()
        }
        btnCycleMwf.setOnClickListener {
            cycleDaysMask = NotificationSchedule.DAY_MON or NotificationSchedule.DAY_WED or NotificationSchedule.DAY_FRI
            syncCycleDayChips()
            updateSummaryAndBadge()
        }
        btnCycleWeeklyOnce.setOnClickListener {
            cycleDaysMask = NotificationSchedule.DAY_MON
            syncCycleDayChips()
            updateSummaryAndBadge()
        }
        cycleDayChips.forEach { (chip, bit) ->
            chip.setOnCheckedChangeListener { _, checked ->
                if (syncingCycleChips) return@setOnCheckedChangeListener
                cycleDaysMask = if (checked) (cycleDaysMask or bit) else (cycleDaysMask and bit.inv())
                updateSummaryAndBadge()
            }
        }
        btnPoolAll.setOnClickListener {
            cyclePool.clear()
            cyclePool.addAll(availableFaces.map { it.id })
            renderCyclePool()
            updateSummaryAndBadge()
        }
        btnPoolClear.setOnClickListener {
            cyclePool.clear()
            renderCyclePool()
            updateSummaryAndBadge()
        }

        btnWeeklyTime.setOnClickListener {
            pickTime24h(context.getString(R.string.rot_weekly_time_title), weeklyMinutes, "wf_weekly_time") { mins ->
                weeklyMinutes = mins
                updateSummaryAndBadge()
            }
        }
        btnWeeklyDistribute.setOnClickListener {
            if (availableFaces.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.rot_connect_refresh_first), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            WatchfaceRotation.DISPLAY_WEEKDAYS.forEachIndexed { idx, (calDay, _) ->
                weeklyMap[calDay] = availableFaces[idx % availableFaces.size].id
            }
            renderWeeklyDays()
            updateSummaryAndBadge()
        }
        btnWeeklyWorkWeekend.setOnClickListener {
            if (availableFaces.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.rot_connect_refresh_first), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            showFaceChoiceDialog(context.getString(R.string.rot_work_face_title), weeklyMap[Calendar.MONDAY], allowClear = false) { workFace ->
                if (workFace == null) return@showFaceChoiceDialog
                showFaceChoiceDialog(context.getString(R.string.rot_weekend_face_title), weeklyMap[Calendar.SATURDAY], allowClear = false) { fdsFace ->
                    if (fdsFace == null) return@showFaceChoiceDialog
                    for (d in listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)) {
                        weeklyMap[d] = workFace
                    }
                    weeklyMap[Calendar.SATURDAY] = fdsFace
                    weeklyMap[Calendar.SUNDAY] = fdsFace
                    renderWeeklyDays()
                    updateSummaryAndBadge()
                }
            }
        }
        btnWeeklyClear.setOnClickListener {
            weeklyMap.clear()
            renderWeeklyDays()
            updateSummaryAndBadge()
        }

        btnAddRoutine.setOnClickListener {
            openSlotEditorAndRefresh(existing = null, index = null)
        }
        btnRoutineTemplate.setOnClickListener {
            if (availableFaces.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.rot_connect_refresh_first), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val f1 = availableFaces[0].id
            val f2 = availableFaces[1 % availableFaces.size].id
            val f3 = availableFaces[2 % availableFaces.size].id
            routines.clear()
            routines.add(WatchfaceRotation.RoutineSlot("tpl_work", f1, NotificationSchedule.WEEKDAYS, 8 * 60, true))
            routines.add(WatchfaceRotation.RoutineSlot("tpl_night", f2, NotificationSchedule.ALL_DAYS, 19 * 60, true))
            routines.add(WatchfaceRotation.RoutineSlot("tpl_fds", f3, NotificationSchedule.WEEKENDS, 9 * 60, true))
            renderRoutines()
            updateSummaryAndBadge()
            Toast.makeText(context, context.getString(R.string.rot_template_created), Toast.LENGTH_SHORT).show()
        }

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            val draft = currentDraft(enabledFlag = true)
            val hasTargets = WatchfaceRotation.hasConfiguredTargets(draft)
            val finalConfig = draft.copy(enabled = if (hasTargets) true else initial.enabled)
            prefs.setWatchfaceRotationConfig(finalConfig)
            WatchfaceRotationManager.rescheduleNextAlarm(context, prefs)
            onSaved(finalConfig)
            val msg = context.getString(
                if (hasTargets) R.string.rot_saved_active_toast else R.string.rot_saved_empty_toast
            )
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            dialog.dismiss()
        }
        dialog.show()
    }
}
