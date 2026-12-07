package com.pimentel.band9uploader.features

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.pimentel.band9uploader.R
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * BYOK (Bring Your Own Key) online GIF & Transparent Sticker search dialog for Watchface Studio.
 * Supports GIPHY (Stickers & GIFs), KLIPY (Stickers & GIFs), and direct `.gif` URL paste without any key.
 */
object GifSearchDialog {

    fun show(
        context: Context,
        prefs: AppPrefs,
        onMediaDownloaded: (bytes: ByteArray, label: String) -> Unit,
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_gif_search, null)
        val btnToggleKey = view.findViewById<MaterialButton>(R.id.btnGifToggleKey)
        val btnClose = view.findViewById<MaterialButton>(R.id.btnGifClose)
        val boxKeyConfig = view.findViewById<View>(R.id.boxGifKeyConfig)
        val chipGroupProvider = view.findViewById<ChipGroup>(R.id.chipGroupGifProvider)
        val tvKeyHint = view.findViewById<TextView>(R.id.tvGifKeyHint)
        val btnOpenPortal = view.findViewById<MaterialButton>(R.id.btnGifOpenPortal)
        val etApiKey = view.findViewById<TextInputEditText>(R.id.etGifApiKey)
        val btnSaveKey = view.findViewById<MaterialButton>(R.id.btnGifSaveKey)
        val btnClearKey = view.findViewById<MaterialButton>(R.id.btnGifClearKey)
        val etDirectUrl = view.findViewById<TextInputEditText>(R.id.etGifDirectUrl)
        val btnLoadUrl = view.findViewById<MaterialButton>(R.id.btnGifLoadUrl)

        val boxSearchArea = view.findViewById<View>(R.id.boxGifSearchArea)
        val chipGroupKind = view.findViewById<ChipGroup>(R.id.chipGroupGifKind)
        val etQuery = view.findViewById<TextInputEditText>(R.id.etGifQuery)
        val btnSearchGo = view.findViewById<MaterialButton>(R.id.btnGifSearchGo)
        val progress = view.findViewById<View>(R.id.progressGifSearch)
        val tvStatus = view.findViewById<TextView>(R.id.tvGifSearchStatus)
        val rvResults = view.findViewById<RecyclerView>(R.id.rvGifResults)

        val mainHandler = Handler(Looper.getMainLooper())
        val searchExec = Executors.newSingleThreadExecutor()
        val thumbExec = Executors.newFixedThreadPool(3)
        val thumbCache = LruCache<String, Bitmap>(48)
        val dismissed = AtomicBoolean(false)

        var provider = GifOnlineClient.Provider.fromId(prefs.gifSearchProvider)
        var mediaKind = GifOnlineClient.MediaKind.STICKERS
        var downloading = false

        fun keyFor(p: GifOnlineClient.Provider): String = when (p) {
            GifOnlineClient.Provider.GIPHY -> prefs.giphyApiKey
            GifOnlineClient.Provider.KLIPY -> prefs.klipyApiKey
        }

        fun setKeyFor(p: GifOnlineClient.Provider, key: String) {
            when (p) {
                GifOnlineClient.Provider.GIPHY -> prefs.giphyApiKey = key
                GifOnlineClient.Provider.KLIPY -> prefs.klipyApiKey = key
            }
        }

        val dialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        dialog.setOnDismissListener {
            dismissed.set(true)
            searchExec.shutdownNow()
            thumbExec.shutdownNow()
        }

        fun downloadAndReturn(url: String, label: String) {
            if (downloading) return
            downloading = true
            progress.visibility = View.VISIBLE
            btnSearchGo.isEnabled = false
            btnLoadUrl.isEnabled = false
            tvStatus.text = "Baixando '$label'..."
            searchExec.execute {
                try {
                    val bytes = GifOnlineClient.downloadBytes(url, GifOnlineClient.MAX_DOWNLOAD_BYTES)
                    mainHandler.post {
                        if (dismissed.get()) return@post
                        downloading = false
                        dialog.dismiss()
                        onMediaDownloaded(bytes, label)
                    }
                } catch (e: Exception) {
                    mainHandler.post {
                        if (dismissed.get()) return@post
                        downloading = false
                        progress.visibility = View.GONE
                        btnSearchGo.isEnabled = true
                        btnLoadUrl.isEnabled = true
                        tvStatus.text = "Erro ao baixar: ${e.message}"
                        Toast.makeText(context, "Erro ao baixar: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        class ResultAdapter : RecyclerView.Adapter<ResultAdapter.VH>() {
            private var items: List<GifOnlineClient.GifItem> = emptyList()

            fun submit(list: List<GifOnlineClient.GifItem>) {
                items = list
                notifyDataSetChanged()
            }

            inner class VH(
                val card: MaterialCardView,
                val iv: ImageView,
                val tvDim: TextView,
            ) : RecyclerView.ViewHolder(card) {
                var boundUrl: String = ""
            }

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
                val d = parent.resources.displayMetrics.density
                val card = MaterialCardView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        (104 * d).toInt(),
                    ).apply {
                        val m = (4 * d).toInt()
                        setMargins(m, m, m, m)
                    }
                    radius = 12 * d
                    cardElevation = 0f
                    setCardBackgroundColor(ContextCompat.getColor(parent.context, R.color.bg_canvas))
                    strokeColor = ContextCompat.getColor(parent.context, R.color.stroke_subtle)
                    strokeWidth = (1 * d).toInt()
                }
                val frame = FrameLayout(parent.context)
                val iv = ImageView(parent.context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (18 * d).toInt())
                }
                val tvDim = TextView(parent.context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM,
                    )
                    gravity = Gravity.CENTER
                    textSize = 9.5f
                    setPadding(0, (1 * d).toInt(), 0, (2 * d).toInt())
                    setTextColor(ContextCompat.getColor(parent.context, R.color.text_muted))
                    setBackgroundColor(0xAA0A0D12.toInt())
                }
                frame.addView(iv)
                frame.addView(tvDim)
                card.addView(frame)
                return VH(card, iv, tvDim)
            }

            override fun getItemCount(): Int = items.size

            override fun onBindViewHolder(holder: VH, position: Int) {
                val item = items[position]
                holder.boundUrl = item.previewUrl
                holder.tvDim.text = if (item.width > 0 && item.height > 0) {
                    "${item.width}×${item.height}"
                } else {
                    item.title.take(12).ifBlank { "GIF" }
                }
                holder.card.setOnClickListener {
                    downloadAndReturn(item.gifUrl, item.title.ifBlank { "Sticker ${provider.displayName}" })
                }

                val cached = thumbCache.get(item.previewUrl)
                if (cached != null) {
                    holder.iv.setImageBitmap(cached)
                } else {
                    holder.iv.setImageDrawable(null)
                    val previewUrl = item.previewUrl
                    thumbExec.execute {
                        if (dismissed.get()) return@execute
                        val bmp = try {
                            val raw = GifOnlineClient.downloadBytes(previewUrl, GifOnlineClient.MAX_PREVIEW_BYTES)
                            BitmapFactory.decodeByteArray(raw, 0, raw.size)
                        } catch (_: Exception) {
                            null
                        } ?: return@execute
                        thumbCache.put(previewUrl, bmp)
                        mainHandler.post {
                            if (!dismissed.get() && holder.boundUrl == previewUrl) {
                                holder.iv.setImageBitmap(bmp)
                            }
                        }
                    }
                }
            }
        }

        val adapter = ResultAdapter()
        rvResults.layoutManager = GridLayoutManager(context, 3)
        rvResults.adapter = adapter
        rvResults.itemAnimator = null

        fun runSearch(query: String) {
            val activeKey = keyFor(provider)
            if (activeKey.isBlank()) {
                boxKeyConfig.visibility = View.VISIBLE
                tvStatus.text = "Informe sua chave de API do ${provider.displayName} (ou cole um link .gif acima)."
                return
            }
            progress.visibility = View.VISIBLE
            btnSearchGo.isEnabled = false
            val q = query.trim()
            tvStatus.text = if (q.isEmpty()) {
                "Carregando ${mediaKind.label} em alta (${provider.displayName})..."
            } else {
                "Buscando '$q' em ${provider.displayName}..."
            }
            val pSnap = provider
            val kSnap = mediaKind
            searchExec.execute {
                try {
                    val items = GifOnlineClient.search(pSnap, activeKey, q, kSnap, limit = 24)
                    mainHandler.post {
                        if (dismissed.get()) return@post
                        progress.visibility = View.GONE
                        btnSearchGo.isEnabled = true
                        adapter.submit(items)
                        tvStatus.text = if (items.isEmpty()) {
                            "Nenhum resultado para '$q'. Tente termos em inglês (ex: cat, pixel, anime)."
                        } else {
                            "${items.size} resultados (${pSnap.displayName}) · toque para carregar no relógio"
                        }
                    }
                } catch (e: Exception) {
                    mainHandler.post {
                        if (dismissed.get()) return@post
                        progress.visibility = View.GONE
                        btnSearchGo.isEnabled = true
                        tvStatus.text = e.message ?: "Erro na busca online."
                    }
                }
            }
        }

        fun syncProviderUi(autoFetchIfReady: Boolean) {
            val k = keyFor(provider)
            tvKeyHint.text = provider.keyHint
            etApiKey.setText(k)
            val hasKey = k.isNotBlank()
            btnClearKey.visibility = if (hasKey) View.VISIBLE else View.GONE
            boxSearchArea.visibility = if (hasKey) View.VISIBLE else View.GONE
            boxKeyConfig.visibility = if (hasKey) View.GONE else View.VISIBLE
            btnToggleKey.text = if (hasKey) "✓ ${provider.displayName}" else "Chave API"
            if (hasKey && autoFetchIfReady) {
                runSearch(etQuery.text?.toString().orEmpty())
            }
        }

        // Provider chips (GIPHY | KLIPY)
        GifOnlineClient.Provider.entries.forEach { p ->
            chipGroupProvider.addView(Chip(context).apply {
                id = View.generateViewId()
                tag = p
                text = p.displayName
                isCheckable = true
                isChecked = p == provider
                setOnClickListener {
                    provider = p
                    prefs.gifSearchProvider = p.id
                    etApiKey.setText(keyFor(p))
                    tvKeyHint.text = p.keyHint
                    btnClearKey.visibility = if (keyFor(p).isNotBlank()) View.VISIBLE else View.GONE
                    btnToggleKey.text = if (keyFor(p).isNotBlank()) "✓ ${p.displayName}" else "Chave API"
                    if (keyFor(p).isNotBlank()) {
                        boxSearchArea.visibility = View.VISIBLE
                        runSearch(etQuery.text?.toString().orEmpty())
                    } else {
                        boxSearchArea.visibility = View.GONE
                    }
                }
            })
        }

        // Kind chips (Stickers Transparentes | GIFs)
        GifOnlineClient.MediaKind.entries.forEach { mk ->
            chipGroupKind.addView(Chip(context).apply {
                id = View.generateViewId()
                tag = mk
                text = mk.label
                isCheckable = true
                isChecked = mk == mediaKind
                setOnClickListener {
                    mediaKind = mk
                    runSearch(etQuery.text?.toString().orEmpty())
                }
            })
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        btnToggleKey.setOnClickListener {
            boxKeyConfig.visibility = if (boxKeyConfig.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        btnOpenPortal.setOnClickListener {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(provider.portalUrl)))
            } catch (_: Exception) {
                Toast.makeText(context, provider.portalUrl, Toast.LENGTH_LONG).show()
            }
        }
        btnSaveKey.setOnClickListener {
            val entered = etApiKey.text?.toString()?.trim().orEmpty()
            if (entered.length < 8) {
                Toast.makeText(context, "Chave muito curta — cole a chave completa do ${provider.displayName}.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            setKeyFor(provider, entered)
            prefs.gifSearchProvider = provider.id
            Toast.makeText(context, "Chave ${provider.displayName} salva localmente ✓", Toast.LENGTH_SHORT).show()
            syncProviderUi(autoFetchIfReady = true)
        }
        btnClearKey.setOnClickListener {
            setKeyFor(provider, "")
            adapter.submit(emptyList())
            Toast.makeText(context, "Chave ${provider.displayName} removida.", Toast.LENGTH_SHORT).show()
            syncProviderUi(autoFetchIfReady = false)
        }
        btnLoadUrl.setOnClickListener {
            val url = etDirectUrl.text?.toString()?.trim().orEmpty()
            if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
                Toast.makeText(context, "Cole um link começando com https://...", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            downloadAndReturn(url, "GIF Online")
        }
        etDirectUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                btnLoadUrl.performClick()
                true
            } else {
                false
            }
        }
        btnSearchGo.setOnClickListener { runSearch(etQuery.text?.toString().orEmpty()) }
        etQuery.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                runSearch(etQuery.text?.toString().orEmpty())
                true
            } else {
                false
            }
        }

        syncProviderUi(autoFetchIfReady = true)
        dialog.show()
    }
}
