package com.pimentel.band9uploader.features

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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

        tvTitle.text = "Apps permitidos (${allApps.size})"

        fun updateBadge() {
            tvSelectedBadge.text = "${selected.size} sel."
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
                applyChecked(selected.contains(app.pkg))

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
            Toast.makeText(context, "${matched.size} apps comuns marcados.", Toast.LENGTH_SHORT).show()
        }
        btnClear.setOnClickListener {
            selected.clear()
            updateBadge()
            renderList(etSearch.text?.toString().orEmpty())
        }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            prefs.allowedPackages = selected
            onSaved(selected)
            Toast.makeText(context, "${selected.size} apps salvos no filtro.", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }
        dialog.show()
    }
}
