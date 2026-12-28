package com.pimentel.band9uploader.features

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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
import java.nio.ByteBuffer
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
        val previewExec = Executors.newSingleThreadExecutor()
        val thumbExec = Executors.newFixedThreadPool(3)
        val thumbCache = LruCache<String, Bitmap>(144)
        val gifBytesCache = object : LruCache<String, ByteArray>(12 * 1024 * 1024) {
            override fun sizeOf(key: String, value: ByteArray): Int = value.size
        }
        val dismissed = AtomicBoolean(false)
        var activePreviewDialog: AlertDialog? = null

        var provider = GifOnlineClient.Provider.fromId(prefs.gifSearchProvider)
        var mediaKind = GifOnlineClient.MediaKind.STICKERS
        var downloading = false
        var currentQuery = ""
        var currentPage = 0
        var hasMorePages = false
        var isLoadingPage = false
        var searchGeneration = 0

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
            activePreviewDialog?.dismiss()
            activePreviewDialog = null
            searchExec.shutdownNow()
            previewExec.shutdownNow()
            thumbExec.shutdownNow()
        }

        fun downloadAndReturn(url: String, label: String) {
            if (downloading) return
            val cached = gifBytesCache.get(url)
            if (cached != null) {
                dialog.dismiss()
                onMediaDownloaded(cached, label)
                return
            }
            downloading = true
            progress.visibility = View.VISIBLE
            btnSearchGo.isEnabled = false
            btnLoadUrl.isEnabled = false
            tvStatus.text = context.getString(R.string.gif_downloading, label)
            searchExec.execute {
                try {
                    val bytes = GifOnlineClient.downloadBytes(url, GifOnlineClient.MAX_DOWNLOAD_BYTES)
                    gifBytesCache.put(url, bytes)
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
                        val errMsg = context.getString(R.string.gif_download_err, e.message ?: "")
                        tvStatus.text = errMsg
                        Toast.makeText(context, errMsg, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        fun showAnimatedPreview(item: GifOnlineClient.GifItem) {
            activePreviewDialog?.dismiss()
            val d = context.resources.displayMetrics.density
            val previewClosed = AtomicBoolean(false)
            var activeAnim: AnimatedImageDrawable? = null

            val card = MaterialCardView(context).apply {
                radius = 20 * d
                cardElevation = 0f
                setCardBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface))
                strokeColor = ContextCompat.getColor(context, R.color.stroke_accent)
                strokeWidth = (1.2f * d).toInt()
            }
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val p = (16 * d).toInt()
                setPadding(p, p, p, (12 * d).toInt())
            }
            val label = item.title.ifBlank { "Sticker ${provider.displayName}" }
            val tvTitle = TextView(context).apply {
                text = label
                textSize = 15f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            }
            val dimText = if (item.width > 0 && item.height > 0) "${item.width}×${item.height}" else "GIF"
            val tvMeta = TextView(context).apply {
                text = context.getString(R.string.gif_preview_loading, dimText)
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                setPadding(0, (2 * d).toInt(), 0, (10 * d).toInt())
            }
            val stage = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (230 * d).toInt(),
                )
                background = GradientDrawable().apply {
                    cornerRadius = 14 * d
                    setColor(0xFF05070A.toInt())
                    setStroke((1 * d).toInt(), ContextCompat.getColor(context, R.color.stroke_subtle))
                }
            }
            val ivPreview = ImageView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
                scaleType = ImageView.ScaleType.FIT_CENTER
                val sp = (10 * d).toInt()
                setPadding(sp, sp, sp, sp)
                thumbCache.get(item.previewUrl)?.let { setImageBitmap(it) }
            }
            val spinner = ProgressBar(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    (36 * d).toInt(),
                    (36 * d).toInt(),
                    Gravity.CENTER,
                )
            }
            stage.addView(ivPreview)
            stage.addView(spinner)

            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, (12 * d).toInt(), 0, 0)
            }
            val btnClosePreview = MaterialButton(context, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = context.getString(R.string.common_close)
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            }
            val btnUseGif = MaterialButton(context).apply {
                text = context.getString(R.string.gif_btn_use_watch)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = (8 * d).toInt() }
            }
            actions.addView(btnClosePreview)
            actions.addView(btnUseGif)

            col.addView(tvTitle)
            col.addView(tvMeta)
            col.addView(stage)
            col.addView(actions)
            card.addView(col)

            val previewDialog = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Band9_Dialog)
                .setView(card)
                .create()
            previewDialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            previewDialog.setOnDismissListener {
                previewClosed.set(true)
                activeAnim?.stop()
                activeAnim = null
                if (activePreviewDialog === previewDialog) activePreviewDialog = null
            }
            activePreviewDialog = previewDialog

            btnClosePreview.setOnClickListener { previewDialog.dismiss() }
            btnUseGif.setOnClickListener {
                previewDialog.dismiss()
                downloadAndReturn(item.gifUrl, label)
            }

            fun displayDecoded(drawable: android.graphics.drawable.Drawable?, fallbackBmp: Bitmap?, sizeBytes: Int) {
                spinner.visibility = View.GONE
                if (drawable != null) {
                    ivPreview.setImageDrawable(drawable)
                    if (drawable is AnimatedImageDrawable) {
                        drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        activeAnim = drawable
                        drawable.start()
                    }
                    tvMeta.text = context.getString(R.string.gif_preview_ready, dimText, (sizeBytes + 512) / 1024)
                } else {
                    if (fallbackBmp != null) ivPreview.setImageBitmap(fallbackBmp)
                    tvMeta.text = "$dimText · ${(sizeBytes + 512) / 1024} KB"
                }
            }

            previewDialog.show()

            previewExec.execute {
                if (dismissed.get() || previewClosed.get()) return@execute
                try {
                    val bytes = gifBytesCache.get(item.gifUrl)
                        ?: GifOnlineClient.downloadBytes(item.gifUrl, GifOnlineClient.MAX_DOWNLOAD_BYTES).also {
                            gifBytesCache.put(item.gifUrl, it)
                        }
                    if (dismissed.get() || previewClosed.get()) return@execute
                    val drawable = try {
                        ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
                    } catch (_: Exception) {
                        null
                    }
                    val fallbackBmp = if (drawable == null) BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null
                    mainHandler.post {
                        if (dismissed.get() || previewClosed.get()) return@post
                        displayDecoded(drawable, fallbackBmp, bytes.size)
                    }
                } catch (e: Exception) {
                    mainHandler.post {
                        if (dismissed.get() || previewClosed.get()) return@post
                        spinner.visibility = View.GONE
                        tvMeta.text = context.getString(R.string.gif_preview_err, e.message ?: "")
                    }
                }
            }
        }

        class ResultAdapter : RecyclerView.Adapter<ResultAdapter.VH>() {
            private val items = ArrayList<GifOnlineClient.GifItem>()
            private val seenKeys = HashSet<String>()

            fun replaceAll(list: List<GifOnlineClient.GifItem>) {
                items.clear()
                seenKeys.clear()
                for (it in list) {
                    val key = it.id.ifBlank { it.gifUrl }
                    if (seenKeys.add(key)) items.add(it)
                }
                notifyDataSetChanged()
            }

            fun appendUnique(list: List<GifOnlineClient.GifItem>): Int {
                val start = items.size
                var added = 0
                for (it in list) {
                    val key = it.id.ifBlank { it.gifUrl }
                    if (seenKeys.add(key)) {
                        items.add(it)
                        added++
                    }
                }
                if (added > 0) notifyItemRangeInserted(start, added)
                return added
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
                holder.card.setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    showAnimatedPreview(item)
                    true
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
        val gridLm = GridLayoutManager(context, 3)
        rvResults.layoutManager = gridLm
        rvResults.adapter = adapter
        rvResults.itemAnimator = null

        fun fetchPage(query: String, targetPage: Int, reset: Boolean) {
            val activeKey = keyFor(provider)
            if (activeKey.isBlank()) {
                boxKeyConfig.visibility = View.VISIBLE
                tvStatus.text = context.getString(R.string.gif_enter_key_prompt, provider.displayName)
                return
            }
            if (!reset && (isLoadingPage || !hasMorePages)) return

            val q = query.trim()
            if (reset) {
                searchGeneration++
                currentQuery = q
                currentPage = 0
                hasMorePages = false
                adapter.replaceAll(emptyList())
                rvResults.scrollToPosition(0)
            }
            val genSnap = searchGeneration
            val pSnap = provider
            val kSnap = mediaKind
            isLoadingPage = true
            progress.visibility = View.VISIBLE
            if (reset) btnSearchGo.isEnabled = false

            tvStatus.text = when {
                !reset -> context.getString(R.string.gif_loading_more, adapter.itemCount)
                q.isEmpty() -> context.getString(R.string.gif_loading_trending, UiLocalizer.gifMediaKindLabel(context, mediaKind), provider.displayName)
                else -> context.getString(R.string.gif_searching_query, q, provider.displayName)
            }

            searchExec.execute {
                try {
                    val pageResult = GifOnlineClient.searchPage(pSnap, activeKey, q, kSnap, page = targetPage, limit = 24)
                    mainHandler.post {
                        if (dismissed.get() || genSnap != searchGeneration) return@post
                        isLoadingPage = false
                        progress.visibility = View.GONE
                        btnSearchGo.isEnabled = true

                        if (reset) {
                            adapter.replaceAll(pageResult.items)
                            currentPage = targetPage
                            hasMorePages = pageResult.hasMore && adapter.itemCount > 0
                        } else {
                            val added = adapter.appendUnique(pageResult.items)
                            currentPage = targetPage
                            hasMorePages = pageResult.hasMore && added > 0
                        }

                        tvStatus.text = when {
                            adapter.itemCount == 0 ->
                                context.getString(R.string.gif_no_results, q)
                            hasMorePages ->
                                context.getString(R.string.gif_results_more, adapter.itemCount, pSnap.displayName)
                            else ->
                                context.getString(R.string.gif_results_end, adapter.itemCount, pSnap.displayName)
                        }
                    }
                } catch (e: Exception) {
                    mainHandler.post {
                        if (dismissed.get() || genSnap != searchGeneration) return@post
                        isLoadingPage = false
                        progress.visibility = View.GONE
                        btnSearchGo.isEnabled = true
                        if (!reset) hasMorePages = false
                        tvStatus.text = e.message ?: context.getString(R.string.gif_search_err)
                    }
                }
            }
        }

        fun runSearch(query: String) = fetchPage(query, targetPage = 1, reset = true)

        rvResults.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || isLoadingPage || !hasMorePages || downloading) return
                val lastVisible = gridLm.findLastVisibleItemPosition()
                val total = adapter.itemCount
                if (total > 0 && lastVisible >= total - 6) {
                    fetchPage(currentQuery, targetPage = currentPage + 1, reset = false)
                }
            }
        })

        fun syncProviderUi(autoFetchIfReady: Boolean) {
            val k = keyFor(provider)
            tvKeyHint.text = UiLocalizer.gifProviderKeyHint(context, provider)
            etApiKey.setText(k)
            val hasKey = k.isNotBlank()
            btnClearKey.visibility = if (hasKey) View.VISIBLE else View.GONE
            boxSearchArea.visibility = if (hasKey) View.VISIBLE else View.GONE
            boxKeyConfig.visibility = if (hasKey) View.GONE else View.VISIBLE
            btnToggleKey.text = if (hasKey) "✓ ${provider.displayName}" else context.getString(R.string.gif_search_btn_api_key)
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
                    tvKeyHint.text = UiLocalizer.gifProviderKeyHint(context, p)
                    btnClearKey.visibility = if (keyFor(p).isNotBlank()) View.VISIBLE else View.GONE
                    btnToggleKey.text = if (keyFor(p).isNotBlank()) "✓ ${p.displayName}" else context.getString(R.string.gif_search_btn_api_key)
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
                text = UiLocalizer.gifMediaKindLabel(context, mk)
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
                Toast.makeText(context, context.getString(R.string.gif_key_too_short, provider.displayName), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            setKeyFor(provider, entered)
            prefs.gifSearchProvider = provider.id
            Toast.makeText(context, context.getString(R.string.gif_key_saved, provider.displayName), Toast.LENGTH_SHORT).show()
            syncProviderUi(autoFetchIfReady = true)
        }
        btnClearKey.setOnClickListener {
            setKeyFor(provider, "")
            searchGeneration++
            hasMorePages = false
            isLoadingPage = false
            adapter.replaceAll(emptyList())
            Toast.makeText(context, context.getString(R.string.gif_key_removed, provider.displayName), Toast.LENGTH_SHORT).show()
            syncProviderUi(autoFetchIfReady = false)
        }
        btnLoadUrl.setOnClickListener {
            val url = etDirectUrl.text?.toString()?.trim().orEmpty()
            if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
                Toast.makeText(context, context.getString(R.string.gif_url_invalid), Toast.LENGTH_SHORT).show()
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
