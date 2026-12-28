package com.pimentel.band9uploader.features

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.pimentel.band9uploader.R
import java.util.Locale
import java.util.TimeZone

/**
 * Interactive 2FA (TOTP) Account Manager & Live Verifier dialog.
 * Displays real-time 6-digit codes ticking alongside a 30s countdown so the user can
 * verify their accounts match Google Authenticator / GitHub right before & after installing
 * the offline ARMv8-M 2FA Authenticator mini-app onto the Band 9 Active (slot ID 78).
 */
object TotpManagerDialog {

    fun show(
        context: Context,
        onAccountsChanged: (Int) -> Unit,
        onInstallToBand: (List<TotpVault.Account>, TotpVault.LockSettings) -> Unit,
        onRequestQrScan: (((String) -> Unit) -> Unit)? = null,
    ) {
        val dp = context.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val accounts = TotpVault.loadAccounts(context)
        var lockSettings = TotpVault.loadLockSettings(context)
        val mainHandler = Handler(Looper.getMainLooper())

        val outerScroll = ScrollView(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(12), px(18), px(8))
        }
        outerScroll.addView(root)

        val tz = TimeZone.getDefault()
        val offMin = tz.getOffset(System.currentTimeMillis()) / 60_000
        val sign = if (offMin >= 0) "+" else "-"
        val absMin = kotlin.math.abs(offMin)
        val tzLabel = String.format(Locale.ROOT, "UTC%s%02d:%02d (%s)", sign, absMin / 60, absMin % 60, tz.id)

        val tvMeta = TextView(context).apply {
            text = context.getString(R.string.totp_meta, tzLabel)
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 11.5f
            setLineSpacing(px(2).toFloat(), 1f)
        }
        root.addView(tvMeta)

        // Live countdown bar
        val countdownRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(10), 0, px(6))
        }
        val pbCountdown = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 30
            progress = 30
            layoutParams = LinearLayout.LayoutParams(0, px(6), 1f)
        }
        val tvCountdown = TextView(context).apply {
            text = "30s"
            setTextColor(ContextCompat.getColor(context, R.color.brand_mint))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(px(8), 0, 0, 0)
        }
        countdownRow.addView(pbCountdown)
        countdownRow.addView(tvCountdown)
        root.addView(countdownRow)

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(listContainer)

        // Prominent QR scanner button (standard otpauth:// + Google Authenticator batch export)
        val btnScanQr = MaterialButton(context).apply {
            text = context.getString(R.string.totp_btn_scan_qr)
            visibility = if (onRequestQrScan != null) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = px(8)
                bottomMargin = px(4)
            }
        }
        root.addView(btnScanQr)

        // Secondary action bar: + Manual | Conta Demo
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(2), 0, px(8))
        }
        val btnAdd = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = context.getString(R.string.totp_btn_manual)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = px(6)
            }
        }
        val btnDemo = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = context.getString(R.string.totp_btn_demo)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        actionRow.addView(btnAdd)
        actionRow.addView(btnDemo)
        root.addView(actionRow)

        // Vault PIN & Auto-lock timeout card
        val lockCardBg = GradientDrawable().apply {
            setColor(ContextCompat.getColor(context, R.color.bg_surface_elevated))
            cornerRadius = px(12).toFloat()
            setStroke(px(1), ContextCompat.getColor(context, R.color.stroke_subtle))
        }
        val lockCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = lockCardBg
            setPadding(px(12), px(10), px(12), px(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = px(4) }
        }
        val tvLockTitle = TextView(context).apply {
            text = context.getString(R.string.totp_lock_title)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        }
        val tilPin = TextInputLayout(context).apply {
            hint = context.getString(R.string.totp_pin_hint)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = px(8) }
        }
        val etPin = TextInputEditText(tilPin.context).apply {
            setSingleLine(true)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(TotpVault.PIN_MAX_LEN))
            setText(lockSettings.pin)
        }
        tilPin.addView(etPin)

        val tvAutoLockLabel = TextView(context).apply {
            text = context.getString(R.string.totp_autolock_label)
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 11.5f
            setPadding(0, px(8), 0, px(4))
        }
        val autoLockChips = ChipGroup(context).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        val chipBySec = LinkedHashMap<Int, Chip>()
        for ((sec, label) in TotpVault.AUTO_LOCK_PRESETS) {
            val chip = Chip(context).apply {
                id = View.generateViewId()
                text = label
                isCheckable = true
                isChecked = (lockSettings.autoLockSec == sec)
            }
            chipBySec[sec] = chip
            autoLockChips.addView(chip)
        }
        if (chipBySec.values.none { it.isChecked }) {
            chipBySec[TotpVault.DEFAULT_AUTO_LOCK_SEC]?.isChecked = true
        }

        lockCard.addView(tvLockTitle)
        lockCard.addView(tilPin)
        lockCard.addView(tvAutoLockLabel)
        lockCard.addView(autoLockChips)
        root.addView(lockCard)

        val codeViews = mutableListOf<Pair<TotpVault.Account, TextView>>()
        var dialogRef: androidx.appcompat.app.AlertDialog? = null

        fun currentSelectedAutoLockSec(): Int =
            chipBySec.entries.firstOrNull { it.value.isChecked }?.key ?: TotpVault.DEFAULT_AUTO_LOCK_SEC

        fun updatePinUiState() {
            val pinText = etPin.text?.toString().orEmpty()
            val valid = TotpVault.isValidPin(pinText)
            val enabled = pinText.isNotEmpty() && valid
            tilPin.error = if (valid) null else context.getString(R.string.totp_pin_error, TotpVault.PIN_MIN_LEN, TotpVault.PIN_MAX_LEN)
            tilPin.helperText = when {
                !valid -> null
                enabled -> context.getString(R.string.totp_pin_helper_on)
                else -> context.getString(R.string.totp_pin_helper_off)
            }
            tvAutoLockLabel.alpha = if (enabled) 1f else 0.45f
            for (c in chipBySec.values) {
                c.isEnabled = enabled
                c.alpha = if (enabled) 1f else 0.45f
            }
            dialogRef?.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)?.isEnabled =
                accounts.isNotEmpty() && valid
            if (valid) {
                lockSettings = TotpVault.LockSettings(
                    pin = pinText,
                    autoLockSec = currentSelectedAutoLockSec(),
                )
                TotpVault.saveLockSettings(context, lockSettings)
            }
        }

        etPin.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = updatePinUiState()
        })
        autoLockChips.setOnCheckedStateChangeListener { _, _ -> updatePinUiState() }

        fun refreshLiveCodes() {
            val nowSec = System.currentTimeMillis() / 1000L
            val rem30 = TotpVault.remainingSeconds(nowSec, 30)
            pbCountdown.progress = rem30
            tvCountdown.text = "${rem30}s"
            val warnColor = 0xFFF43F5E.toInt()
            val okColor = ContextCompat.getColor(context, R.color.brand_mint)
            tvCountdown.setTextColor(if (rem30 <= 5) warnColor else okColor)

            for ((acc, tvCode) in codeViews) {
                val rem = TotpVault.remainingSeconds(nowSec, acc.period)
                val code = runCatching {
                    TotpVault.formatCodeSpaced(
                        TotpVault.generateCode(acc.normalizedSecretForHmac(), nowSec, acc.period, acc.algo)
                    )
                }.getOrDefault("------")
                tvCode.text = code
                tvCode.setTextColor(if (rem <= 5) warnColor else ContextCompat.getColor(context, R.color.text_primary))
            }
        }

        fun rebuildList() {
            listContainer.removeAllViews()
            codeViews.clear()
            onAccountsChanged(accounts.size)
            val hasSlots = accounts.size < TotpVault.MAX_ACCOUNTS
            btnAdd.isEnabled = hasSlots
            btnScanQr.isEnabled = hasSlots
            updatePinUiState()

            if (accounts.isEmpty()) {
                val empty = TextView(context).apply {
                    text = context.getString(R.string.totp_empty)
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 12.5f
                    gravity = Gravity.CENTER
                    setPadding(px(12), px(20), px(12), px(20))
                }
                listContainer.addView(empty)
                return
            }

            for (i in accounts.indices) {
                val acc = accounts[i]
                val cardBg = GradientDrawable().apply {
                    setColor(ContextCompat.getColor(context, R.color.bg_surface_elevated))
                    cornerRadius = px(12).toFloat()
                    setStroke(px(1), ContextCompat.getColor(context, R.color.stroke_subtle))
                }
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = cardBg
                    setPadding(px(12), px(10), px(8), px(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = px(8) }
                }

                val leftCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                val tvTitle = TextView(context).apply {
                    text = "${i + 1}. ${acc.displayTitle()}"
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 13.5f
                    typeface = Typeface.DEFAULT_BOLD
                }
                val tvSub = TextView(context).apply {
                    text = acc.displaySubtitle()
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 11f
                }
                leftCol.addView(tvTitle)
                leftCol.addView(tvSub)

                val tvCode = TextView(context).apply {
                    text = "000 000"
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 18f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    setPadding(px(8), 0, px(6), 0)
                }
                codeViews.add(acc to tvCode)

                val btnDel = MaterialButton(context, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                    text = "✕"
                    minWidth = px(36)
                    minimumWidth = px(36)
                    setPadding(px(4), 0, px(4), 0)
                    setTextColor(0xFFF43F5E.toInt())
                    setOnClickListener {
                        accounts.removeAt(i)
                        TotpVault.saveAccounts(context, accounts)
                        rebuildList()
                    }
                }

                row.addView(leftCol)
                row.addView(tvCode)
                row.addView(btnDel)
                listContainer.addView(row)
            }
            refreshLiveCodes()
        }

        fun importAccountsFromQr(scannedText: String) {
            val remaining = TotpVault.MAX_ACCOUNTS - accounts.size
            if (remaining <= 0) {
                Toast.makeText(context, context.getString(R.string.totp_limit_reached, TotpVault.MAX_ACCOUNTS), Toast.LENGTH_SHORT).show()
                return
            }
            val parsed = runCatching { TotpVault.parseQrCodePayload(scannedText) }.getOrElse { err ->
                Toast.makeText(context, err.message ?: context.getString(R.string.totp_qr_invalid), Toast.LENGTH_LONG).show()
                return
            }
            val fresh = parsed.filter { cand ->
                accounts.none { cur ->
                    cur.secretBase32.equals(cand.secretBase32, ignoreCase = true) &&
                        cur.algo == cand.algo &&
                        cur.period == cand.period
                }
            }
            if (fresh.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.totp_qr_duplicate), Toast.LENGTH_SHORT).show()
                return
            }
            if (fresh.size <= remaining) {
                accounts.addAll(fresh)
                TotpVault.saveAccounts(context, accounts)
                rebuildList()
                val msg = if (fresh.size == 1) {
                    context.getString(R.string.totp_qr_added_one, fresh[0].displayTitle())
                } else {
                    context.getString(R.string.totp_qr_added_many, fresh.size)
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                return
            }

            // Large batch export (e.g. Google Authenticator): let user pick up to `remaining` slots
            val labels = fresh.map { acc ->
                val sub = acc.label.takeIf { it.isNotBlank() && !it.equals(acc.issuer, ignoreCase = true) }
                if (sub != null) "${acc.displayTitle()} ($sub)" else acc.displayTitle()
            }.toTypedArray()
            val checked = BooleanArray(fresh.size) { it < remaining }
            MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
                .setTitle(context.getString(R.string.totp_pick_accounts_title, remaining))
                .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setNegativeButton(context.getString(R.string.common_cancel), null)
                .setPositiveButton(context.getString(R.string.totp_btn_import_selected)) { _, _ ->
                    val picked = fresh.filterIndexed { i, _ -> checked[i] }.take(remaining)
                    if (picked.isEmpty()) {
                        Toast.makeText(context, context.getString(R.string.totp_none_selected), Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    accounts.addAll(picked)
                    TotpVault.saveAccounts(context, accounts)
                    rebuildList()
                    Toast.makeText(context, context.getString(R.string.totp_qr_added_many, picked.size), Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        btnScanQr.setOnClickListener {
            if (accounts.size >= TotpVault.MAX_ACCOUNTS) {
                Toast.makeText(context, context.getString(R.string.totp_limit_reached, TotpVault.MAX_ACCOUNTS), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            onRequestQrScan?.invoke { scannedText ->
                importAccountsFromQr(scannedText)
            }
        }

        btnDemo.setOnClickListener {
            if (accounts.size >= TotpVault.MAX_ACCOUNTS) {
                Toast.makeText(context, context.getString(R.string.totp_limit_reached, TotpVault.MAX_ACCOUNTS), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (accounts.any { it.id == "demo_rfc6238" }) {
                Toast.makeText(context, context.getString(R.string.totp_demo_exists), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            accounts.add(TotpVault.createDemoAccount())
            TotpVault.saveAccounts(context, accounts)
            rebuildList()
        }

        btnAdd.setOnClickListener {
            showAddAccountDialog(
                context = context,
                onAdded = { newAcc ->
                    accounts.add(newAcc)
                    TotpVault.saveAccounts(context, accounts)
                    rebuildList()
                },
                onMigrationUriPasted = { rawUri ->
                    importAccountsFromQr(rawUri)
                },
            )
        }

        val ticker = object : Runnable {
            override fun run() {
                refreshLiveCodes()
                mainHandler.postDelayed(this, 500L)
            }
        }

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setTitle(context.getString(R.string.totp_dialog_title))
            .setView(outerScroll)
            .setNegativeButton(context.getString(R.string.common_close), null)
            .setPositiveButton(context.getString(R.string.totp_btn_install_band)) { _, _ ->
                val pinText = etPin.text?.toString().orEmpty()
                if (accounts.isNotEmpty() && TotpVault.isValidPin(pinText)) {
                    val finalLock = TotpVault.LockSettings(
                        pin = pinText,
                        autoLockSec = currentSelectedAutoLockSec(),
                    )
                    TotpVault.saveLockSettings(context, finalLock)
                    onInstallToBand(accounts.toList(), finalLock)
                }
            }
            .create()
        dialogRef = dialog

        dialog.setOnShowListener {
            rebuildList()
            mainHandler.post(ticker)
        }
        dialog.setOnDismissListener {
            mainHandler.removeCallbacks(ticker)
        }
        dialog.show()
    }

    private fun showAddAccountDialog(
        context: Context,
        onAdded: (TotpVault.Account) -> Unit,
        onMigrationUriPasted: (String) -> Unit,
    ) {
        val dp = context.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(12), px(20), px(4))
        }

        fun makeField(hint: String): Pair<TextInputLayout, TextInputEditText> {
            val til = TextInputLayout(context).apply {
                this.hint = hint
                boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = px(8) }
            }
            val et = TextInputEditText(til.context).apply {
                setSingleLine(true)
                textSize = 13.5f
            }
            til.addView(et)
            return til to et
        }

        val (tilUri, etUri) = makeField(context.getString(R.string.totp_hint_uri))
        val (tilIssuer, etIssuer) = makeField(context.getString(R.string.totp_hint_issuer))
        val (tilLabel, etLabel) = makeField(context.getString(R.string.totp_hint_label))
        val (tilSecret, etSecret) = makeField(context.getString(R.string.totp_hint_secret))

        val chips = ChipGroup(context).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        val chipSha1 = Chip(context).apply {
            id = View.generateViewId()
            text = context.getString(R.string.totp_chip_sha1_30)
            isCheckable = true
            isChecked = true
        }
        val chipSha256 = Chip(context).apply {
            id = View.generateViewId()
            text = "SHA-256 · 30s"
            isCheckable = true
        }
        val chipSha160 = Chip(context).apply {
            id = View.generateViewId()
            text = "SHA-1 · 60s"
            isCheckable = true
        }
        chips.addView(chipSha1)
        chips.addView(chipSha256)
        chips.addView(chipSha160)

        etUri.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val raw = s?.toString()?.trim().orEmpty()
                if (!TotpVault.looksLikeOtpAuthUri(raw)) return
                runCatching { TotpVault.parseOtpAuthUri(raw) }.onSuccess { parsed ->
                    etIssuer.setText(parsed.issuer)
                    etLabel.setText(parsed.label)
                    etSecret.setText(parsed.secretBase32)
                    when {
                        parsed.algo == TotpVault.ALGO_SHA256 -> chipSha256.isChecked = true
                        parsed.period == 60 -> chipSha160.isChecked = true
                        else -> chipSha1.isChecked = true
                    }
                    tilUri.error = null
                }.onFailure { err ->
                    tilUri.error = err.message
                }
            }
        })

        root.addView(tilUri)
        root.addView(tilIssuer)
        root.addView(tilLabel)
        root.addView(tilSecret)
        root.addView(chips)

        val dlg = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setTitle(context.getString(R.string.totp_add_title))
            .setView(root)
            .setNegativeButton(context.getString(R.string.common_cancel), null)
            .setPositiveButton(context.getString(R.string.common_save), null)
            .create()

        dlg.setOnShowListener {
            dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val uriText = etUri.text?.toString()?.trim().orEmpty()
                if (TotpVault.looksLikeOtpAuthMigrationUri(uriText)) {
                    dlg.dismiss()
                    onMigrationUriPasted(uriText)
                    return@setOnClickListener
                }
                if (TotpVault.looksLikeOtpAuthUri(uriText)) {
                    runCatching { TotpVault.parseOtpAuthUri(uriText) }
                        .onSuccess { parsed ->
                            val customIssuer = etIssuer.text?.toString()?.trim().orEmpty().ifBlank { parsed.issuer }
                            val customLabel = etLabel.text?.toString()?.trim().orEmpty().ifBlank { parsed.label }
                            onAdded(parsed.copy(issuer = customIssuer, label = customLabel))
                            dlg.dismiss()
                        }
                        .onFailure { tilUri.error = it.message }
                    return@setOnClickListener
                }

                val issuer = etIssuer.text?.toString()?.trim().orEmpty()
                val label = etLabel.text?.toString()?.trim().orEmpty()
                val secret = etSecret.text?.toString()?.trim().orEmpty()
                if (issuer.isBlank()) {
                    tilIssuer.error = context.getString(R.string.totp_err_issuer)
                    return@setOnClickListener
                }
                tilIssuer.error = null
                try {
                    TotpVault.decodeBase32(secret)
                    tilSecret.error = null
                } catch (e: Exception) {
                    tilSecret.error = e.message ?: context.getString(R.string.totp_err_secret)
                    return@setOnClickListener
                }
                val algo = if (chipSha256.isChecked) TotpVault.ALGO_SHA256 else TotpVault.ALGO_SHA1
                val period = if (chipSha160.isChecked) 60 else 30
                val cleanSecret = secret.uppercase(Locale.ROOT).replace(" ", "").replace("-", "")
                onAdded(
                    TotpVault.Account(
                        id = "acc_${System.currentTimeMillis()}",
                        issuer = issuer,
                        label = label,
                        secretBase32 = cleanSecret,
                        algo = algo,
                        period = period,
                    )
                )
                dlg.dismiss()
            }
        }
        dlg.show()
    }
}
