package com.pimentel.band9uploader.features

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Pure-JVM helpers for GitHub Release asset discovery (Band 9 PC Bridge `.exe`)
 * and 1-tap Obtainium deep links for Band 9 Companion.
 */
object ReleaseLinks {

    const val REPO_OWNER = "pimentelleo"
    const val REPO_NAME = "band9-custom-watchfaces"
    const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val PRIVACY_POLICY_URL = "$REPO_URL/blob/main/PRIVACY.md"
    const val LATEST_RELEASE_PAGE_URL = "$REPO_URL/releases/latest"
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"

    const val APP_PACKAGE_ID = "com.pimentel.band9uploader"
    const val APP_NAME = "Band 9 Companion"

    private const val OBTAINIUM_REDIRECT_BASE = "https://apps.obtainium.imranr.dev/redirect?r="

    data class PcBridgeDownloadTarget(
        val url: String,
        val isDirectExe: Boolean,
    )

    fun obtainiumAppConfigJson(): String =
        """{"id":"$APP_PACKAGE_ID","url":"$REPO_URL","author":"$REPO_OWNER","name":"$APP_NAME"}"""

    /**
     * Direct Obtainium Android deep link (`obtainium://app/<encoded-json>`).
     * Uses `%20` for spaces to match Obtainium's URI parser expectations.
     */
    fun obtainiumAppUri(): String {
        val encoded = URLEncoder.encode(obtainiumAppConfigJson(), Charsets.UTF_8.name())
            .replace("+", "%20")
        return "obtainium://app/$encoded"
    }

    /**
     * HTTPS fallback redirect URL for Obtainium (`apps.obtainium.imranr.dev/redirect?r=...`),
     * safe to open in any browser or embed in GitHub Markdown.
     */
    fun obtainiumRedirectUrl(): String = "$OBTAINIUM_REDIRECT_BASE${obtainiumAppUri()}"

    fun isTrustedGitHubAssetUrl(rawUrl: String): Boolean {
        val u = runCatching { URL(rawUrl.trim()) }.getOrNull() ?: return false
        if (!u.protocol.equals("https", ignoreCase = true)) return false
        val host = u.host.lowercase(Locale.ROOT)
        return host == "github.com" ||
            host == "api.github.com" ||
            host == "objects.githubusercontent.com" ||
            host == "release-assets.githubusercontent.com" ||
            host == "github-releases.githubusercontent.com" ||
            host.endsWith(".githubusercontent.com")
    }

    /**
     * Extracts the direct Windows PC Bridge download URL from a GitHub Releases API JSON payload
     * (preferring the unpacked MSIX Dev Mode zip, then Store `.msix`, then legacy `.exe`).
     */
    fun extractLatestPcBridgeDownloadUrl(releaseJson: String): String? {
        val regex = Regex(""""browser_download_url"\s*:\s*"([^"]+)"""")
        var zipCandidate: String? = null
        var msixCandidate: String? = null
        var exeCandidate: String? = null
        for (match in regex.findAll(releaseJson)) {
            val candidate = match.groupValues[1]
                .replace("\\u0026", "&")
                .replace("\\/", "/")
                .trim()
            if (!isTrustedGitHubAssetUrl(candidate)) continue
            val fileName = candidate.substringAfterLast('/').substringBefore('?').lowercase(Locale.ROOT)
            if (!fileName.startsWith("band9-pc-bridge-")) continue
            when {
                fileName.endsWith("-msix-unpacked.zip") -> if (zipCandidate == null) zipCandidate = candidate
                fileName.endsWith("-windows-x64.msix") -> if (msixCandidate == null) msixCandidate = candidate
                fileName.endsWith("-windows-x64.exe") -> if (exeCandidate == null) exeCandidate = candidate
            }
        }
        return zipCandidate ?: msixCandidate ?: exeCandidate
    }

    /**
     * Resolves the latest direct Windows PC Bridge `.exe` download URL from GitHub Releases,
     * falling back cleanly to the `/releases/latest` web page if offline or rate-limited.
     */
    fun resolveLatestPcBridgeDownloadUrl(timeoutMs: Int = 4_500): PcBridgeDownloadTarget {
        val json = runCatching { fetchLatestReleaseJson(timeoutMs) }.getOrNull()
        val direct = json?.let { extractLatestPcBridgeDownloadUrl(it) }
        return if (direct != null) {
            PcBridgeDownloadTarget(url = direct, isDirectExe = true)
        } else {
            PcBridgeDownloadTarget(url = LATEST_RELEASE_PAGE_URL, isDirectExe = false)
        }
    }

    private fun fetchLatestReleaseJson(timeoutMs: Int): String? {
        val conn = (URL(LATEST_RELEASE_API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Band9Companion-Android")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
