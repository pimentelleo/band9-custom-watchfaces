package com.pimentel.band9uploader.features

import android.content.Context
import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/**
 * Reusable searchable app-filter picker with 1-tap "Common messaging/banking apps" preset.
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

    private data class AppEntry(val label: String, val pkg: String)

    fun show(context: Context, prefs: AppPrefs, onSaved: (Set<String>) -> Unit) {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val allApps = pm.queryIntentActivities(launcherIntent, 0)
            .mapNotNull { it.activityInfo?.packageName?.let { p -> AppEntry(it.loadLabel(pm).toString(), p) } }
            .filter { it.pkg != context.packageName }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }

        val selected = prefs.allowedPackages.toMutableSet()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 16, 32, 8)
        }
        val searchBox = EditText(context).apply { hint = "Buscar por nome ou pacote..." }
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 780)
        }
        val listLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listLayout)
        root.addView(searchBox)
        root.addView(scroll)

        fun renderList(query: String) {
            listLayout.removeAllViews()
            val q = query.trim().lowercase()
            val filtered = allApps
                .filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) }
                .sortedWith(compareByDescending<AppEntry> { selected.contains(it.pkg) }.thenBy { it.label.lowercase() })
            for (app in filtered) {
                val cb = CheckBox(context).apply {
                    text = "${app.label}\n${app.pkg}"
                    isChecked = selected.contains(app.pkg)
                    setOnCheckedChangeListener { _, isChecked ->
                        if (isChecked) selected.add(app.pkg) else selected.remove(app.pkg)
                    }
                }
                listLayout.addView(cb)
            }
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderList(s?.toString().orEmpty())
            override fun afterTextChanged(s: Editable?) {}
        })
        renderList("")

        val dialog = AlertDialog.Builder(context)
            .setTitle("Apps permitidos (${allApps.size} instalados)")
            .setView(root)
            .setPositiveButton("Salvar") { _, _ ->
                prefs.allowedPackages = selected
                onSaved(selected)
                Toast.makeText(context, "${selected.size} apps salvos no filtro.", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Apps comuns", null) // overridden below so dialog stays open
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val installedPkgs = allApps.map { it.pkg }.toSet()
                val matched = COMMON_PACKAGES.intersect(installedPkgs)
                selected.addAll(matched)
                renderList(searchBox.text.toString())
                Toast.makeText(context, "${matched.size} apps comuns marcados.", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.show()
    }
}
