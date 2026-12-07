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
        view.findViewById<TextView>(R.id.tvBandDialogKicker).text = "MENU DA PULSEIRA · NATIVO"
        view.findViewById<TextView>(R.id.tvBandDialogTitle).text = "Organizar aplicativos"
        val tvHint = view.findViewById<TextView>(R.id.tvBandDialogHint)
        tvHint.visibility = View.VISIBLE
        tvHint.text = "Toque no selo para alternar entre Principal, Mais e Oculto. Use ▲/▼ para mudar a ordem no relógio."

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
                        item.persist -> makePill(this, "Fixo", 0xFF1F2730.toInt(), 0xFFB0BEC5.toInt())
                        item.hidden -> makePill(this, "Oculto", 0xFF2B1C1E.toInt(), 0xFFEF9A9A.toInt())
                        item.inMore -> makePill(this, "Mais", 0xFF2D2514.toInt(), 0xFFE3BC67.toInt())
                        else -> makePill(this, "Principal", 0xFF153021.toInt(), 0xFF5CE08C.toInt())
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
        view.findViewById<TextView>(R.id.tvBandDialogKicker).text = "TELA DA PULSEIRA · NATIVO"
        view.findViewById<TextView>(R.id.tvBandDialogTitle).text = "Levantar pulso para acender"
        val tvHint = view.findViewById<TextView>(R.id.tvBandDialogHint)
        tvHint.visibility = View.VISIBLE
        tvHint.text = "Altera diretamente a mesma configuração nativa existente na pulseira (independente de Não Perturbe)."

        val body = view.findViewById<LinearLayout>(R.id.containerBandDialogBody)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnBandDialogCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnBandDialogSave)

        var mode = current.timingMode
        var startH = current.startHour
        var startM = current.startMin
        var endH = current.endHour
        var endM = current.endMin
        var sensitivity = current.sensitivity.coerceIn(XiaomiProto.WRIST_SENS_STANDARD, XiaomiProto.WRIST_SENS_HIGH)

        body.addView(sectionLabel(activity, "MODO DE ATIVAÇÃO", topMarginDp = 0))
        val cgMode = ChipGroup(activity).apply { isSingleSelection = true; isSelectionRequired = true }
        val modeOptions = listOf(
            XiaomiProto.TIMING_ALL_DAY_ON to "O dia todo",
            XiaomiProto.TIMING_SCHEDULED to "Agendado",
            XiaomiProto.TIMING_OFF to "Desligado",
        )

        val timeRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(activity, 8) }
        }
        val btnStart = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Início: ${fmtHm(startH, startM)}"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                ChronoDialogs.showTimePicker24h(activity, "Início (levantar pulso)", startH, startM, "wrist_start") { h, m ->
                    startH = h; startM = m; text = "Início: ${fmtHm(h, m)}"
                }
            }
        }
        val btnEnd = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Fim: ${fmtHm(endH, endM)}"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(activity, 8)
            }
            setOnClickListener {
                ChronoDialogs.showTimePicker24h(activity, "Fim (levantar pulso)", endH, endM, "wrist_end") { h, m ->
                    endH = h; endM = m; text = "Fim: ${fmtHm(h, m)}"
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

        body.addView(sectionLabel(activity, "SENSIBILIDADE DO GESTO", topMarginDp = 14))
        val cgSens = ChipGroup(activity).apply { isSingleSelection = true; isSelectionRequired = true }
        for ((sCode, sLabel) in listOf(
            XiaomiProto.WRIST_SENS_STANDARD to "Padrão",
            XiaomiProto.WRIST_SENS_HIGH to "Alta",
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
    // 3. Native Band Quiet Mode / DND (SYS_QUIET_MODE, independent!)
    // =========================================================================
    fun showQuietModeDialog(
        activity: AppCompatActivity,
        current: XiaomiProto.QuietModeConfig,
        onSave: (XiaomiProto.QuietModeConfig) -> Unit,
    ) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_band_settings, null)
        view.findViewById<ImageView>(R.id.ivBandDialogIcon).setImageResource(R.drawable.ic_ui_bell)
        view.findViewById<TextView>(R.id.tvBandDialogKicker).text = "NÃO PERTURBE · NATIVO"
        view.findViewById<TextView>(R.id.tvBandDialogTitle).text = "Não Perturbe na pulseira"
        val tvHint = view.findViewById<TextView>(R.id.tvBandDialogHint)
        tvHint.visibility = View.VISIBLE
        tvHint.text = "Configura o modo Não Perturbe nativo da Band 9 Active (independente de levantar o pulso)."

        val body = view.findViewById<LinearLayout>(R.id.containerBandDialogBody)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnBandDialogCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnBandDialogSave)

        var mode = current.timingMode
        var startH = current.startHour
        var startM = current.startMin
        var endH = current.endHour
        var endM = current.endMin

        body.addView(sectionLabel(activity, "MODO NÃO PERTURBE", topMarginDp = 0))
        val cgMode = ChipGroup(activity).apply { isSingleSelection = true; isSelectionRequired = true }
        val modeOptions = listOf(
            XiaomiProto.TIMING_OFF to "Desligado",
            XiaomiProto.TIMING_ALL_DAY_ON to "Sempre ativo",
            XiaomiProto.TIMING_SCHEDULED to "Agendado",
            XiaomiProto.TIMING_SMART_ON to "Inteligente (sono)",
        )

        val timeRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(activity, 8) }
        }
        val btnStart = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Início: ${fmtHm(startH, startM)}"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                ChronoDialogs.showTimePicker24h(activity, "Início do DND", startH, startM, "dnd_start") { h, m ->
                    startH = h; startM = m; text = "Início: ${fmtHm(h, m)}"
                }
            }
        }
        val btnEnd = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Fim: ${fmtHm(endH, endM)}"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(activity, 8)
            }
            setOnClickListener {
                ChronoDialogs.showTimePicker24h(activity, "Fim do DND", endH, endM, "dnd_end") { h, m ->
                    endH = h; endM = m; text = "Fim: ${fmtHm(h, m)}"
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

        val dialog = MaterialAlertDialogBuilder(activity, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            onSave(
                XiaomiProto.QuietModeConfig(
                    timingMode = mode,
                    startHour = startH,
                    startMin = startM,
                    endHour = endH,
                    endMin = endM,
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
            Triple(false, 0, "Desligado (só medição manual)") to "Máxima economia de bateria; app de FC continua disponível na pulseira",
            Triple(true, 0, "Inteligente (automático)") to "Ajusta a frequência conforme sua atividade",
            Triple(true, 30, "A cada 30 minutos") to "Equilíbrio entre acompanhamento e bateria",
            Triple(true, 10, "A cada 10 minutos") to "Medição frequente ao longo do dia",
            Triple(true, 1, "A cada 1 minuto") to "Monitoramento contínuo (maior consumo na pulseira)",
        )
        showSingleChoiceList(
            context = context,
            iconRes = R.drawable.ic_ui_pulse,
            kicker = "SENSORES · BATERIA DA PULSEIRA",
            title = "Batimentos automáticos (FC)",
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
            XiaomiProto.SPO2_MODE_OFF to ("Desligado (só medição manual)" to "Economiza bastante bateria na pulseira"),
            XiaomiProto.SPO2_MODE_SLEEP to ("Apenas durante o sono" to "Mede SpO2 automaticamente enquanto dorme"),
            XiaomiProto.SPO2_MODE_ALL_DAY to ("O dia todo" to "Monitoramento automático contínuo de SpO2"),
        )
        showSingleChoiceList(
            context = context,
            iconRes = R.drawable.ic_ui_pulse,
            kicker = "SENSORES · BATERIA DA PULSEIRA",
            title = "Oxigênio no sangue (SpO2)",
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
        view.findViewById<TextView>(R.id.tvBandDialogKicker).text = "META DIÁRIA · PULSEIRA & STUDIO"
        view.findViewById<TextView>(R.id.tvBandDialogTitle).text = "Meta diária de passos"
        val tvHint = view.findViewById<TextView>(R.id.tvBandDialogHint)
        tvHint.visibility = View.VISIBLE
        tvHint.text = "Sincroniza a meta na Band 9 Active e ajusta automaticamente a barra de progresso das watchfaces geradas no Studio."

        val body = view.findViewById<LinearLayout>(R.id.containerBandDialogBody)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnBandDialogCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnBandDialogSave)
        btnSave.text = "Salvar meta"

        body.addView(sectionLabel(context, "ATALHOS RÁPIDOS", topMarginDp = 0))
        val cg = ChipGroup(context).apply { isSingleSelection = true }
        val input = com.google.android.material.textfield.TextInputEditText(context).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(currentGoal.toString())
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            hint = "Ex.: 8000 (1.000 a 50.000)"
            setHintTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setBackgroundResource(R.drawable.bg_list_row_card)
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val presets = intArrayOf(5000, 6000, 8000, 10000, 12000, 15000)
        val ptBr = Locale.forLanguageTag("pt-BR")
        for (goal in presets) {
            val chip = Chip(context).apply {
                id = View.generateViewId()
                text = String.format(ptBr, "%,d", goal)
                isCheckable = true
                isChecked = goal == currentGoal
                setOnClickListener { input.setText(goal.toString()) }
            }
            cg.addView(chip)
        }
        body.addView(cg)
        body.addView(sectionLabel(context, "OU DIGITE O VALOR (1.000 – 50.000)", topMarginDp = 12))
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

    fun formatStepsGoalSummary(goal: Int): String =
        String.format(Locale.forLanguageTag("pt-BR"), "%,d passos/dia · sincronizada na pulseira e no Studio", goal)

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
    fun formatWristSummary(cfg: XiaomiProto.WristScreenConfig?): String {
        if (cfg == null) return "Toque em Ler para sincronizar o estado da pulseira"
        val sens = if (cfg.sensitivity == XiaomiProto.WRIST_SENS_HIGH) "Sensibilidade Alta" else "Sensibilidade Padrão"
        return when (cfg.timingMode) {
            XiaomiProto.TIMING_ALL_DAY_ON -> "O dia todo · $sens"
            XiaomiProto.TIMING_SCHEDULED -> "Agendado ${fmtHm(cfg.startHour, cfg.startMin)}–${fmtHm(cfg.endHour, cfg.endMin)} · $sens"
            XiaomiProto.TIMING_OFF -> "Desligado"
            else -> "Modo #${cfg.timingMode} · $sens"
        }
    }

    fun formatQuietSummary(cfg: XiaomiProto.QuietModeConfig?): String {
        if (cfg == null) return "Toque em Ler para sincronizar o estado da pulseira"
        return when (cfg.timingMode) {
            XiaomiProto.TIMING_OFF -> "Desligado"
            XiaomiProto.TIMING_ALL_DAY_ON -> "Sempre ativo"
            XiaomiProto.TIMING_SCHEDULED -> "Agendado ${fmtHm(cfg.startHour, cfg.startMin)}–${fmtHm(cfg.endHour, cfg.endMin)}"
            XiaomiProto.TIMING_SMART_ON -> "Inteligente (ativa ao dormir)"
            else -> "Modo #${cfg.timingMode}"
        }
    }

    fun formatHrSummary(cfg: XiaomiProto.HeartRateConfig?): String {
        if (cfg == null) return "Não lido ainda"
        if (!cfg.autoEnabled) return "Desligado (só manual · economia máxima)"
        return when (cfg.frequencyMin) {
            0 -> "Automático · Inteligente"
            else -> "Automático · a cada ${cfg.frequencyMin} min"
        }
    }

    fun formatSpo2Summary(cfg: XiaomiProto.Spo2Config?): String {
        if (cfg == null) return "Não lido ainda"
        return when (cfg.mode) {
            XiaomiProto.SPO2_MODE_OFF -> "Desligado (só manual)"
            XiaomiProto.SPO2_MODE_SLEEP -> "Apenas durante o sono"
            XiaomiProto.SPO2_MODE_ALL_DAY -> "Monitoramento o dia todo"
            else -> "Modo #${cfg.mode}"
        }
    }
}
