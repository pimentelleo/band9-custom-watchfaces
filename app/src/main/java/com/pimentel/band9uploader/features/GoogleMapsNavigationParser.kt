package com.pimentel.band9uploader.features

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Pure-Kotlin Google Maps turn-by-turn navigation parser & smart anti-spam alert scheduler
 * for Xiaomi Smart Band 9 Active.
 *
 * - Extracts maneuver direction from BOTH notification text (PT-BR / EN) AND Google Maps'
 *   32x32 monochrome maneuver `largeIcon` mask (essential when Maps only puts the street name
 *   in `android.text` and distance in `android.title`).
 * - Prevents wrist-buzz spam by alerting only on new maneuvers/streets or when crossing key
 *   approach distance buckets (500 m, 200 m, 50 m), with hysteresis and a minimum cooldown.
 */
object GoogleMapsNavigationParser {

    const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"

    enum class Maneuver(val emoji: String, val shortLabel: String) {
        STRAIGHT("🚀", "Siga em frente"),
        LEFT("👈", "Vire à esquerda"),
        SLIGHT_LEFT("👈", "Mantenha à esquerda"),
        RIGHT("👉", "Vire à direita"),
        SLIGHT_RIGHT("👉", "Mantenha à direita"),
        UTURN("👇", "Faça o retorno"),
        ROUNDABOUT("🔴", "Rotatória"),
        MERGE("🚀", "Entre na via"),
        FINISH("🎉", "Chegada ao destino"),
        UNKNOWN("🚀", "Navegação"),
    }

    data class RawInput(
        val title: String,
        val text: String,
        val bigText: String = "",
        val subText: String = "",
        val isOngoing: Boolean = false,
        val isLocalOnly: Boolean = false,
        val isNavCategory: Boolean = false,
        val iconMask32: IntArray? = null,
    )

    data class ParsedTurn(
        val maneuver: Maneuver,
        val distanceLabel: String,
        val distanceMeters: Int?,
        val instruction: String,
        val routeSummary: String,
        val stepKey: String,
    ) {
        /** Formats a crisp notification title for the 172px Band 9 Active screen. */
        fun watchTitle(): String {
            val dist = distanceLabel.takeIf { it.isNotBlank() }
            val action = when (maneuver) {
                Maneuver.UNKNOWN -> "Google Maps"
                else -> maneuver.shortLabel
            }
            return if (dist != null) {
                "${maneuver.emoji} $dist · $action"
            } else {
                "${maneuver.emoji} $action"
            }
        }

        /** Formats concise body lines (street/maneuver + ETA summary) for quick wrist glance. */
        fun watchBody(): String = buildString {
            if (instruction.isNotBlank()) append(instruction)
            if (routeSummary.isNotBlank()) {
                if (isNotEmpty()) append('\n')
                append(routeSummary)
            }
            if (isEmpty()) append(maneuver.shortLabel)
        }
    }

    private val DISTANCE_REGEX = Regex(
        """^\s*(\d+(?:[.,]\d+)?)\s*(km|m|mi|ft|yd)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val ROUTE_META_REGEX = Regex(
        """\b(\d+\s*(min|h|hr|hora|horas|km|m|mi|ft))\b""",
        RegexOption.IGNORE_CASE,
    )

    private val TRANSIENT_NOISE = listOf(
        "recalculando",
        "rerouting",
        "pesquisando gps",
        "procurando gps",
        "searching for gps",
        "sinal de gps perdido",
        "gps signal lost",
    )

    /**
     * Parses a Google Maps notification into a structured [ParsedTurn], or returns `null` if it
     * is NOT an active turn-by-turn navigation notification (e.g., review prompt, shared place, promo).
     */
    fun parse(input: RawInput): ParsedTurn? {
        val rawTitle = cleanText(input.title)
        val rawText = cleanText(input.bigText.ifBlank { input.text })
        val rawSub = cleanText(input.subText)

        if (rawTitle.isBlank() && rawText.isBlank()) return null

        val lowerAll = normalizeAscii("$rawTitle $rawText")
        if (TRANSIENT_NOISE.any { lowerAll.contains(it) }) return null

        val subParts = rawSub.split('·', '•', '|').map { it.trim() }.filter { it.isNotEmpty() }
        val hasRouteSubText = subParts.size >= 2 && subParts.any { ROUTE_META_REGEX.containsMatchIn(it) }
        val titleMeters = parseDistanceMeters(rawTitle)
        val textMeters = parseDistanceMeters(rawText)
        val hasDistance = titleMeters != null || textMeters != null
        val textManeuver = detectManeuverFromText("$rawTitle $rawText")

        // Strict guard so non-navigation Maps notifications (reviews, promos, location shares) are never hijacked
        val looksLikeNavigation = when {
            hasRouteSubText && (input.isOngoing || input.isLocalOnly || input.isNavCategory || hasDistance || textManeuver != Maneuver.UNKNOWN) -> true
            input.isNavCategory && (hasDistance || textManeuver != Maneuver.UNKNOWN || rawText.isNotBlank()) -> true
            input.isOngoing && (hasDistance || textManeuver != Maneuver.UNKNOWN) -> true
            else -> false
        }
        if (!looksLikeNavigation) return null

        // Determine distance vs street instruction (Google Maps puts distance in title and street in text;
        // some builds swap or combine them when arriving)
        val distanceLabel: String
        val distanceMeters: Int?
        val instruction: String
        when {
            titleMeters != null -> {
                distanceLabel = extractDistanceToken(rawTitle)
                distanceMeters = titleMeters
                instruction = rawText.ifBlank { rawTitle.removePrefix(distanceLabel).trim(' ', '-', '·') }
            }
            textMeters != null && rawTitle.isNotBlank() -> {
                distanceLabel = extractDistanceToken(rawText)
                distanceMeters = textMeters
                instruction = rawTitle
            }
            else -> {
                distanceLabel = ""
                distanceMeters = null
                instruction = when {
                    rawText.isNotBlank() && !rawText.equals(rawTitle, ignoreCase = true) ->
                        if (rawTitle.isNotBlank()) "$rawTitle — $rawText" else rawText
                    else -> rawTitle.ifBlank { rawText }
                }
            }
        }

        val iconManeuver = input.iconMask32?.let { classifyIconMask32(it) } ?: Maneuver.UNKNOWN
        val maneuver = when {
            textManeuver != Maneuver.UNKNOWN -> textManeuver
            iconManeuver != Maneuver.UNKNOWN -> iconManeuver
            else -> Maneuver.UNKNOWN
        }

        val routeSummary = formatRouteSummary(subParts)
        val normalizedInstr = normalizeAscii(instruction).replace(Regex("[^a-z0-9]+"), " ").trim()
        val stepKey = "${maneuver.name}|$normalizedInstr"

        return ParsedTurn(
            maneuver = maneuver,
            distanceLabel = distanceLabel,
            distanceMeters = distanceMeters,
            instruction = instruction,
            routeSummary = routeSummary,
            stepKey = stepKey,
        )
    }

    /**
     * Stateful anti-spam throttle tracker: decides whether an incoming [ParsedTurn] should
     * vibrate the user's Band 9 Active right now or be silently skipped.
     */
    class AlertThrottle(
        private val sameTurnCooldownMs: Long = 6_000L,
        private val newTurnCooldownMs: Long = 1_500L,
    ) {
        private var lastStepKey: String? = null
        private var lastBucket: Int = Int.MAX_VALUE
        private var lastSentMs: Long = 0L

        @Synchronized
        fun shouldAlert(turn: ParsedTurn, nowMs: Long): Boolean {
            val bucket = distanceBucket(turn.distanceMeters)
            val prevKey = lastStepKey

            // Always notify promptly on a brand-new maneuver or street (after brief 1.5s debounce)
            if (prevKey == null || prevKey != turn.stepKey) {
                if (prevKey != null && nowMs - lastSentMs < newTurnCooldownMs) {
                    return false
                }
                lastStepKey = turn.stepKey
                lastBucket = bucket
                lastSentMs = nowMs
                return true
            }

            // Same maneuver: only re-alert when getting CLOSER across a key milestone (500m / 200m / 50m)
            if (bucket < lastBucket && (nowMs - lastSentMs) >= sameTurnCooldownMs) {
                lastBucket = bucket
                lastSentMs = nowMs
                return true
            }

            return false
        }

        @Synchronized
        fun reset() {
            lastStepKey = null
            lastBucket = Int.MAX_VALUE
            lastSentMs = 0L
        }

        companion object {
            /**
             * Approach milestones:
             * 3 = far (> 500 m), 2 = preparing (201..500 m), 1 = soon (51..200 m), 0 = now (<= 50 m).
             */
            fun distanceBucket(meters: Int?): Int = when {
                meters == null -> 3
                meters <= 50 -> 0
                meters <= 200 -> 1
                meters <= 500 -> 2
                else -> 3
            }
        }
    }

    /** Parses `"250 m"`, `"1,2 km"`, `"0.3 mi"`, `"500 ft"`, `"100 yd"` into approximate integer meters. */
    internal fun parseDistanceMeters(raw: String): Int? {
        val m = DISTANCE_REGEX.find(raw) ?: return null
        val num = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val unit = m.groupValues[2].lowercase(Locale.ROOT)
        val meters = when (unit) {
            "km" -> num * 1000.0
            "m" -> num
            "mi" -> num * 1609.34
            "yd" -> num * 0.9144
            "ft" -> num * 0.3048
            else -> return null
        }
        return meters.toInt().coerceAtLeast(0)
    }

    internal fun detectManeuverFromText(raw: String): Maneuver {
        val t = normalizeAscii(raw)
        return when {
            t.contains("chegada") || t.contains("destino") || t.contains("chegou") ||
                t.contains("arrived") || t.contains("destination") -> Maneuver.FINISH

            t.contains("rotatoria") || t.contains("roundabout") -> Maneuver.ROUNDABOUT

            t.contains("retorno") || t.contains("u-turn") || t.contains("uturn") ||
                t.contains("meia volta") -> Maneuver.UTURN

            t.contains("mantenha-se a esquerda") || t.contains("mantenha a esquerda") ||
                t.contains("leve curva a esquerda") || t.contains("keep left") ||
                t.contains("slight left") -> Maneuver.SLIGHT_LEFT

            t.contains("mantenha-se a direita") || t.contains("mantenha a direita") ||
                t.contains("leve curva a direita") || t.contains("keep right") ||
                t.contains("slight right") -> Maneuver.SLIGHT_RIGHT

            t.contains("esquerda") || t.contains("turn left") || t.contains(" left") -> Maneuver.LEFT

            t.contains("direita") || t.contains("turn right") || t.contains(" right") -> Maneuver.RIGHT

            t.contains("entre na") || t.contains("acesse") || t.contains("merge") ||
                t.contains("pegue a saida") || t.contains("take exit") -> Maneuver.MERGE

            t.contains("siga em frente") || t.contains("continue") || t.contains("em frente") ||
                t.contains("straight") || t.contains("head ") -> Maneuver.STRAIGHT

            else -> Maneuver.UNKNOWN
        }
    }

    /**
     * Classifies Google Maps' 32x32 1bpp alpha mask (`IntArray(32)`, MSB = x=0) into a [Maneuver]
     * using template Hamming distance + geometric symmetry fallback (zero Android framework dependency).
     */
    internal fun classifyIconMask32(mask32: IntArray): Maneuver {
        if (mask32.size != 32) return Maneuver.UNKNOWN
        var totalBits = 0
        for (row in mask32) totalBits += Integer.bitCount(row)
        if (totalBits < 24 || totalBits > 900) return Maneuver.UNKNOWN

        var bestManeuver = Maneuver.UNKNOWN
        var bestDiff = 72 // tight threshold out of 1024 pixels (~7% tolerance)
        for ((maneuver, tmpl) in ICON_TEMPLATES) {
            var diff = 0
            for (y in 0 until 32) {
                diff += Integer.bitCount(tmpl[y] xor mask32[y])
            }
            if (diff < bestDiff) {
                bestDiff = diff
                bestManeuver = maneuver
            }
        }
        if (bestManeuver != Maneuver.UNKNOWN) return bestManeuver

        // Geometric fallback: compare top-half horizontal centroid vs bottom-half centroid
        var topSumX = 0L; var topCnt = 0
        var botSumX = 0L; var botCnt = 0
        var leftHalf = 0; var rightHalf = 0
        for (y in 0 until 32) {
            val row = mask32[y]
            for (x in 0 until 32) {
                if ((row and (1 shl (31 - x))) != 0) {
                    if (y < 16) { topSumX += x; topCnt++ } else { botSumX += x; botCnt++ }
                    if (x < 16) leftHalf++ else rightHalf++
                }
            }
        }
        if (topCnt < 8 || botCnt < 8) return Maneuver.UNKNOWN
        val topCx = topSumX.toFloat() / topCnt
        val botCx = botSumX.toFloat() / botCnt
        val dx = topCx - botCx
        val totalLR = (leftHalf + rightHalf).coerceAtLeast(1)
        val lrBias = (rightHalf - leftHalf).toFloat() / totalLR
        return when {
            dx <= -3.0f && lrBias < -0.10f -> Maneuver.LEFT
            dx >= 3.0f && lrBias > 0.10f -> Maneuver.RIGHT
            abs(dx) < 1.8f && abs(lrBias) < 0.10f -> Maneuver.STRAIGHT
            else -> Maneuver.UNKNOWN
        }
    }

    private fun extractDistanceToken(raw: String): String {
        val m = DISTANCE_REGEX.find(raw) ?: return ""
        return "${m.groupValues[1]} ${m.groupValues[2]}"
    }

    private fun formatRouteSummary(parts: List<String>): String {
        if (parts.isEmpty()) return ""
        val cleaned = parts.take(3).map { p ->
            p.replace("Chegada:", "Chegada", ignoreCase = true)
                .replace("ETA", "", ignoreCase = true)
                .trim()
        }.filter { it.isNotEmpty() }
        return cleaned.joinToString(" · ")
    }

    private fun cleanText(s: String): String =
        s.replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()

    private fun normalizeAscii(s: String): String {
        val nfd = Normalizer.normalize(s, Normalizer.Form.NFD)
        val sb = StringBuilder(nfd.length)
        for (ch in nfd) {
            if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString()
    }

    // Core 32x32 1bpp silhouettes for standard Google Maps turn icons (straight, left, right, slight L/R, U-turn, finish)
    private val ICON_TEMPLATES: List<Pair<Maneuver, IntArray>> = listOf(
        Maneuver.STRAIGHT to intArrayOf(
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
            0x00008000, 0x0001C000, 0x0003E000, 0x000FF000,
            0x001FF800, 0x003FFC00, 0x007FFE00, 0x00FBDF00,
            0x00F3CF00, 0x0063C700, 0x0003C000, 0x0003C000,
            0x0003C000, 0x0003C000, 0x0003C000, 0x0003C000,
            0x0003C000, 0x0003C000, 0x0003C000, 0x0003C000,
            0x0003C000, 0x0003C000, 0x0003C000, 0x0003C000,
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
        ),
        Maneuver.LEFT to intArrayOf(
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
            0x00000000, 0x00300000, 0x00780000, 0x00F80000,
            0x01F00000, 0x03E00000, 0x07C00000, 0x0FFFFF80,
            0x1FFFFFE0, 0x0FFFFFF0, 0x078001F8, 0x03C00078,
            0x03E00038, 0x01F00038, 0x00F80038, 0x00780038,
            0x00100038, 0x00000038, 0x00000038, 0x00000038,
            0x00000038, 0x00000038, 0x00000038, 0x00000038,
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
        ),
        Maneuver.RIGHT to intArrayOf(
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
            0x00000000, 0x00000C00, 0x00001E00, 0x00001F00,
            0x00000F80, 0x000007C0, 0x000003E0, 0x01FFFFF0,
            0x07FFFFF8, 0x0FFFFFF8, 0x0F8001F0, 0x1E0003E0,
            0x1C0007C0, 0x1C000F80, 0x1C001F00, 0x1C001E00,
            0x1C000800, 0x1C000000, 0x1C000000, 0x1C000000,
            0x1C000000, 0x1C000000, 0x1C000000, 0x1C000000,
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
        ),
        Maneuver.SLIGHT_LEFT to intArrayOf(
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
            0x00FFF000, 0x00FFF000, 0x00FFF000, 0x00FC0000,
            0x00FE0000, 0x00FF0000, 0x00EF8000, 0x00E7C000,
            0x00E3E000, 0x00E1F000, 0x00E0F800, 0x00E07C00,
            0x00003E00, 0x00001E00, 0x00000F00, 0x00000700,
            0x00000780, 0x00000780, 0x00000380, 0x00000380,
            0x00000380, 0x00000380, 0x00000380, 0x00000380,
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
        ),
        Maneuver.SLIGHT_RIGHT to intArrayOf(
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
            0x000FFF00, 0x000FFF00, 0x000FFF00, 0x00003F00,
            0x00007F00, 0x0000FF00, 0x0001F700, 0x0003E700,
            0x0007C700, 0x000F8700, 0x001F0700, 0x003E0700,
            0x007C0000, 0x00780000, 0x00F00000, 0x00E00000,
            0x01E00000, 0x01E00000, 0x01C00000, 0x01C00000,
            0x01C00000, 0x01C00000, 0x01C00000, 0x01C00000,
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
        ),
        Maneuver.UTURN to intArrayOf(
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
            0x0000FC00, 0x0003FF00, 0x0007FF80, 0x000F8FC0,
            0x001E07E0, 0x003C01E0, 0x003C00F0, 0x003800F0,
            0x00380070, 0x00380070, 0x00380070, 0x0C38C070,
            0x1E39E070, 0x0F3BE070, 0x0FBFC070, 0x07FF8070,
            0x03FF0070, 0x01FE0070, 0x00FC0070, 0x00380070,
            0x00300070, 0x00000070, 0x00000070, 0x00000070,
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
        ),
        Maneuver.FINISH to intArrayOf(
            0x00000000, 0x00000000, 0x00000000, 0x000FF000,
            0x003FFC00, 0x007C3E00, 0x00F00F00, 0x01E00780,
            0x01C00380, 0x038001C0, 0x038001C0, 0x0303C0C0,
            0x0707E0E0, 0x0707E0E0, 0x0703C0E0, 0x0703C0E0,
            0x030000C0, 0x038001C0, 0x038001C0, 0x01C00380,
            0x00E00700, 0x00F00F00, 0x00700E00, 0x00381C00,
            0x001C3800, 0x000FF000, 0x0007E000, 0x0003C000,
            0x00018000, 0x00000000, 0x00000000, 0x00000000,
        ),
    )
}
