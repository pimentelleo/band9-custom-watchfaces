package com.pimentel.band9uploader.features

import java.text.Normalizer
import java.util.Locale

/**
 * Zero-overhead, accent-insensitive keyword blocklist matcher for notifications.
 * Runs strictly in memory when a notification arrives (0% idle battery cost).
 */
object NotificationKeywords {

    fun normalize(input: String): String {
        if (input.isEmpty()) return ""
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString().trim()
    }

    fun parseRawKeywords(raw: String): List<String> =
        raw.split(',', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { normalize(it) }

    fun prepareNormalized(keywords: Collection<String>): List<String> =
        keywords.map { normalize(it) }.filter { it.isNotEmpty() }.distinct()

    fun isBlocked(
        title: String,
        body: String,
        appName: String,
        normalizedKeywords: List<String>,
    ): Boolean {
        if (normalizedKeywords.isEmpty()) return false
        val haystack = normalize("$title $body $appName")
        if (haystack.isEmpty()) return false
        for (kw in normalizedKeywords) {
            if (haystack.contains(kw)) return true
        }
        return false
    }

    fun sortForDisplay(keywords: Collection<String>): List<String> =
        keywords.map { it.trim() }.filter { it.isNotEmpty() }.sortedBy { it.lowercase(Locale.ROOT) }
}
