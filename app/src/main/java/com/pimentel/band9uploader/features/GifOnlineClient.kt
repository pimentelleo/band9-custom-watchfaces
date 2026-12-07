package com.pimentel.band9uploader.features

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Lightweight, zero-dependency online GIF & Transparent Sticker client supporting
 * user-supplied API keys (BYOK) for GIPHY and KLIPY, plus direct `.gif` URL download.
 *
 * URL builders and JSON response parsers are pure Kotlin for full JVM unit testing.
 */
object GifOnlineClient {

    const val MAX_DOWNLOAD_BYTES = 12 * 1024 * 1024 // 12 MB safety cap
    const val MAX_PREVIEW_BYTES = 2 * 1024 * 1024   // 2 MB thumbnail cap
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val USER_AGENT = "Band9Companion/2.8 (Android; OpenSource)"

    enum class Provider(
        val id: String,
        val displayName: String,
        val portalUrl: String,
        val keyHint: String,
    ) {
        GIPHY(
            id = "GIPHY",
            displayName = "GIPHY",
            portalUrl = "https://developers.giphy.com/dashboard/",
            keyHint = "Crie uma API Key gratuita (tipo API) em developers.giphy.com",
        ),
        KLIPY(
            id = "KLIPY",
            displayName = "KLIPY",
            portalUrl = "https://partner.klipy.com/",
            keyHint = "Crie sua App Key gratuita em partner.klipy.com (Stickers & GIFs)",
        );

        companion object {
            fun fromId(id: String?): Provider =
                entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GIPHY
        }
    }

    enum class MediaKind(val label: String) {
        STICKERS("Stickers (transparente)"),
        GIFS("GIFs"),
    }

    data class GifItem(
        val id: String,
        val title: String,
        val previewUrl: String,
        val gifUrl: String,
        val width: Int,
        val height: Int,
    )

    data class SearchPage(
        val items: List<GifItem>,
        val hasMore: Boolean,
        val nextPage: Int,
    )

    internal fun buildGiphyUrl(
        apiKey: String,
        query: String,
        kind: MediaKind,
        limit: Int = 24,
        page: Int = 1,
    ): String {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Informe sua chave de API do GIPHY." }
        val section = if (kind == MediaKind.STICKERS) "stickers" else "gifs"
        val encKey = urlEncode(cleanKey)
        val safePage = page.coerceAtLeast(1)
        val offset = (safePage - 1) * limit
        val q = query.trim()
        return if (q.isEmpty()) {
            "https://api.giphy.com/v1/$section/trending?api_key=$encKey&limit=$limit&offset=$offset&rating=g"
        } else {
            "https://api.giphy.com/v1/$section/search?api_key=$encKey&q=${urlEncode(q)}&limit=$limit&offset=$offset&rating=g&lang=pt"
        }
    }

    internal fun buildKlipyUrl(
        apiKey: String,
        query: String,
        kind: MediaKind,
        limit: Int = 24,
        page: Int = 1,
    ): String {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Informe sua App Key do KLIPY." }
        val section = if (kind == MediaKind.STICKERS) "stickers" else "gifs"
        val encKey = urlEncode(cleanKey)
        val safePage = page.coerceAtLeast(1)
        val q = query.trim()
        return if (q.isEmpty()) {
            "https://api.klipy.com/api/v1/$encKey/$section/trending?page=$safePage&per_page=$limit&customer_id=band9studio&locale=pt"
        } else {
            "https://api.klipy.com/api/v1/$encKey/$section/search?page=$safePage&per_page=$limit&q=${urlEncode(q)}&customer_id=band9studio&locale=pt"
        }
    }

    /** Executes an online paginated search (or trending fetch when [query] is blank) using the user's API key. */
    fun searchPage(
        provider: Provider,
        apiKey: String,
        query: String,
        kind: MediaKind,
        page: Int = 1,
        limit: Int = 24,
    ): SearchPage {
        val safePage = page.coerceAtLeast(1)
        val url = when (provider) {
            Provider.GIPHY -> buildGiphyUrl(apiKey, query, kind, limit, safePage)
            Provider.KLIPY -> buildKlipyUrl(apiKey, query, kind, limit, safePage)
        }
        val body = httpGetString(url, provider)
        return when (provider) {
            Provider.GIPHY -> parseGiphyPage(body, safePage, limit)
            Provider.KLIPY -> parseKlipyPage(body, safePage, limit)
        }
    }

    fun search(
        provider: Provider,
        apiKey: String,
        query: String,
        kind: MediaKind,
        limit: Int = 24,
    ): List<GifItem> = searchPage(provider, apiKey, query, kind, page = 1, limit = limit).items

    /** Downloads a GIF or preview thumbnail over HTTP(S) with strict scheme and byte-size caps. */
    fun downloadBytes(rawUrl: String, maxBytes: Int = MAX_DOWNLOAD_BYTES): ByteArray {
        val trimmed = rawUrl.trim()
        require(trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
            "Use um link válido começando com https:// ou http://"
        }
        var currentUrl = trimmed
        var redirects = 0
        while (redirects <= 4) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "image/gif,image/webp,image/png,image/jpeg,*/*")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")?.trim()
                        ?: throw IOException("Redirecionamento HTTP sem destino ($code).")
                    val resolved = URL(URL(currentUrl), loc).toString()
                    require(resolved.startsWith("https://", ignoreCase = true) || resolved.startsWith("http://", ignoreCase = true)) {
                        "Redirecionamento para protocolo não permitido."
                    }
                    currentUrl = resolved
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IOException("Falha ao baixar imagem (HTTP $code).")
                }
                val declaredLen = conn.contentLengthLong
                if (declaredLen > maxBytes) {
                    throw IOException("Arquivo muito grande (${declaredLen / 1024 / 1024} MB; limite ${maxBytes / 1024 / 1024} MB).")
                }
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream(if (declaredLen > 0) declaredLen.toInt().coerceAtMost(maxBytes) else 32_768)
                    val buf = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > maxBytes) {
                            throw IOException("Arquivo excedeu o limite de ${maxBytes / 1024 / 1024} MB.")
                        }
                        out.write(buf, 0, n)
                    }
                    val bytes = out.toByteArray()
                    if (bytes.isEmpty()) throw IOException("Resposta vazia do servidor.")
                    return bytes
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Muitos redirecionamentos ao baixar a imagem.")
    }

    private fun httpGetString(url: String, provider: Provider): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            when (code) {
                in 200..299 -> return text
                401, 403 -> throw IOException("Chave de API ${provider.displayName} inválida ou não autorizada (HTTP $code). Verifique a chave.")
                429 -> throw IOException("Limite de requisições da chave ${provider.displayName} atingido (HTTP 429). Aguarde um pouco.")
                else -> throw IOException("Erro na busca ${provider.displayName} (HTTP $code).")
            }
        } finally {
            conn.disconnect()
        }
    }

    // =========================================================================
    // Pure-Kotlin JSON Parsers (GIPHY & KLIPY)
    // =========================================================================
    internal fun parseGiphyResponse(json: String): List<GifItem> = parseGiphyPage(json, page = 1, limit = 24).items

    internal fun parseGiphyPage(json: String, page: Int, limit: Int): SearchPage {
        val root = JsonParser(json).readAny() as? Map<*, *> ?: return SearchPage(emptyList(), false, page + 1)
        val data = root["data"] as? List<*> ?: return SearchPage(emptyList(), false, page + 1)
        val results = ArrayList<GifItem>(data.size)
        for (entry in data) {
            val obj = entry as? Map<*, *> ?: continue
            val id = obj["id"]?.toString().orEmpty()
            val title = (obj["title"] as? String).orEmpty().trim()
            val images = obj["images"] as? Map<*, *> ?: continue

            fun imgMap(key: String): Map<*, *>? = images[key] as? Map<*, *>
            fun imgUrl(key: String): String? = (imgMap(key)?.get("url") as? String)?.trim()?.takeIf { it.startsWith("http") }
            fun imgSize(key: String): Long = imgMap(key)?.get("size")?.toString()?.toLongOrNull() ?: Long.MAX_VALUE

            // Prefer downsized/fixed_width (200-480px, crisp for 172x320 + zoom without downloading 15MB originals)
            val chosenKey = listOf("downsized_medium", "downsized", "fixed_width", "fixed_height", "original")
                .firstOrNull { k -> imgUrl(k) != null && imgSize(k) <= 4_500_000L }
                ?: listOf("fixed_width", "downsized", "original").firstOrNull { imgUrl(it) != null }
                ?: continue
            val gifUrl = imgUrl(chosenKey) ?: continue
            val previewUrl = imgUrl("fixed_width_small_still")
                ?: imgUrl("fixed_width_still")
                ?: imgUrl("480w_still")
                ?: imgUrl("fixed_width_small")
                ?: gifUrl

            val chosen = imgMap(chosenKey)
            val w = chosen?.get("width")?.toString()?.toIntOrNull() ?: 0
            val h = chosen?.get("height")?.toString()?.toIntOrNull() ?: 0
            results.add(GifItem(id = id, title = title, previewUrl = previewUrl, gifUrl = gifUrl, width = w, height = h))
        }
        val pag = root["pagination"] as? Map<*, *>
        val totalCount = (pag?.get("total_count") as? Number)?.toInt() ?: -1
        val count = (pag?.get("count") as? Number)?.toInt() ?: results.size
        val offset = (pag?.get("offset") as? Number)?.toInt() ?: ((page - 1) * limit)
        val hasMore = results.isNotEmpty() && page < 20 && when {
            totalCount >= 0 -> (offset + count) < totalCount && (offset + count) < 480
            else -> results.size >= limit
        }
        return SearchPage(results, hasMore = hasMore, nextPage = page + 1)
    }

    internal fun parseKlipyResponse(json: String): List<GifItem> = parseKlipyPage(json, page = 1, limit = 24).items

    internal fun parseKlipyPage(json: String, page: Int, limit: Int): SearchPage {
        val root = JsonParser(json).readAny() as? Map<*, *> ?: return SearchPage(emptyList(), false, page + 1)
        val dataObj = root["data"] as? Map<*, *>
        val items: List<*> = when (val d = root["data"]) {
            is Map<*, *> -> (d["data"] as? List<*>) ?: emptyList<Any>()
            is List<*> -> d
            else -> (root["results"] as? List<*>) ?: emptyList<Any>()
        }
        val results = ArrayList<GifItem>(items.size)
        for (entry in items) {
            val obj = entry as? Map<*, *> ?: continue
            val id = obj["id"]?.toString() ?: (obj["slug"] as? String).orEmpty()
            val title = (obj["title"] as? String).orEmpty().trim()
            val fileMap = obj["file"] as? Map<*, *> ?: continue

            fun variant(tier: String, fmt: String): Map<*, *>? =
                (fileMap[tier] as? Map<*, *>)?.get(fmt) as? Map<*, *>
            fun variantUrl(tier: String, fmt: String): String? =
                (variant(tier, fmt)?.get("url") as? String)?.trim()?.takeIf { it.startsWith("http") }

            // Prefer md.gif (320px — ideal for 172x320 + zoom), fallback hd -> sm -> xs
            val chosenTier = listOf("md", "hd", "sm", "xs").firstOrNull { variantUrl(it, "gif") != null }
                ?: continue
            val gifNode = variant(chosenTier, "gif") ?: continue
            val gifUrl = variantUrl(chosenTier, "gif") ?: continue
            val previewUrl = variantUrl("sm", "png")
                ?: variantUrl("sm", "webp")
                ?: variantUrl("sm", "jpg")
                ?: variantUrl("xs", "gif")
                ?: variantUrl("sm", "gif")
                ?: gifUrl

            val w = gifNode["width"]?.toString()?.toIntOrNull() ?: 0
            val h = gifNode["height"]?.toString()?.toIntOrNull() ?: 0
            results.add(GifItem(id = id, title = title, previewUrl = previewUrl, gifUrl = gifUrl, width = w, height = h))
        }
        val explicitHasNext = dataObj?.get("has_next") as? Boolean
        val hasMore = results.isNotEmpty() && page < 20 && (explicitHasNext ?: (results.size >= limit))
        return SearchPage(results, hasMore = hasMore, nextPage = page + 1)
    }

    private fun urlEncode(s: String): String = URLEncoder.encode(s, "UTF-8")

    private class JsonParser(private val s: String) {
        private var pos = 0

        fun readAny(): Any? {
            skipWs()
            if (pos >= s.length) return null
            return when (s[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> { pos += 4; true }
                'f' -> { pos += 5; false }
                'n' -> { pos += 4; null }
                else -> readNumber()
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') { pos++; return map }
            while (pos < s.length) {
                skipWs()
                val k = readString()
                skipWs()
                if (pos < s.length && s[pos] == ':') pos++
                map[k] = readAny()
                skipWs()
                if (pos < s.length && s[pos] == ',') { pos++; continue }
                if (pos < s.length && s[pos] == '}') { pos++; break }
                break
            }
            return map
        }

        private fun readArray(): List<Any?> {
            pos++
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') { pos++; return list }
            while (pos < s.length) {
                list.add(readAny())
                skipWs()
                if (pos < s.length && s[pos] == ',') { pos++; continue }
                if (pos < s.length && s[pos] == ']') { pos++; break }
                break
            }
            return list
        }

        private fun readString(): String {
            if (pos >= s.length || s[pos] != '"') return ""
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                if (c == '"') break
                if (c == '\\' && pos < s.length) {
                    when (val e = s[pos++]) {
                        '"', '\\', '/' -> sb.append(e)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> if (pos + 4 <= s.length) {
                            sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
                            pos += 4
                        }
                        else -> sb.append(e)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun readNumber(): Number {
            val start = pos
            while (pos < s.length && s[pos] in "0123456789-+.eE") pos++
            val tok = s.substring(start, pos)
            return if (tok.contains('.') || tok.contains('e') || tok.contains('E')) {
                tok.toDoubleOrNull() ?: 0.0
            } else {
                tok.toLongOrNull() ?: 0L
            }
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }
    }
}
