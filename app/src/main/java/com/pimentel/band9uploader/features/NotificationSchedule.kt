package com.pimentel.band9uploader.features

import java.util.Calendar
import java.util.Locale

/**
 * Pure, zero-allocation notification schedule window & weekday evaluator.
 * Supports daytime windows (e.g. 08:00..22:00), overnight wrap-around windows (e.g. 22:00..07:00),
 * weekday bitmasks aligned with [Calendar.SUNDAY]..[Calendar.SATURDAY], and per-app overrides.
 */
object NotificationSchedule {

    const val DAY_SUN = 1 shl 0 // 1
    const val DAY_MON = 1 shl 1 // 2
    const val DAY_TUE = 1 shl 2 // 4
    const val DAY_WED = 1 shl 3 // 8
    const val DAY_THU = 1 shl 4 // 16
    const val DAY_FRI = 1 shl 5 // 32
    const val DAY_SAT = 1 shl 6 // 64

    const val ALL_DAYS = 0x7F
    const val WEEKDAYS = DAY_MON or DAY_TUE or DAY_WED or DAY_THU or DAY_FRI
    const val WEEKENDS = DAY_SUN or DAY_SAT

    private val DISPLAY_DAY_ORDER = arrayOf(
        DAY_MON to "Seg",
        DAY_TUE to "Ter",
        DAY_WED to "Qua",
        DAY_THU to "Qui",
        DAY_FRI to "Sex",
        DAY_SAT to "Sáb",
        DAY_SUN to "Dom",
    )

    data class Rule(
        val enabled: Boolean = true,
        val startMinutes: Int = 8 * 60,
        val endMinutes: Int = 22 * 60,
        val daysMask: Int = ALL_DAYS,
    )

    fun dayBitForCalendarDay(calDayOfWeek: Int): Int =
        if (calDayOfWeek in Calendar.SUNDAY..Calendar.SATURDAY) {
            1 shl (calDayOfWeek - 1)
        } else {
            0
        }

    fun previousCalendarDay(calDayOfWeek: Int): Int = when (calDayOfWeek) {
        Calendar.SUNDAY -> Calendar.SATURDAY
        in Calendar.MONDAY..Calendar.SATURDAY -> calDayOfWeek - 1
        else -> 0
    }

    fun isAllowed(nowMinutes: Int, startMinutes: Int, endMinutes: Int): Boolean {
        val now = nowMinutes.coerceIn(0, 1439)
        val start = startMinutes.coerceIn(0, 1439)
        val end = endMinutes.coerceIn(0, 1439)
        if (start == end) return true
        return if (start < end) {
            now in start until end
        } else {
            // Overnight window crossing midnight (e.g. 22:00 -> 07:00)
            now >= start || now < end
        }
    }

    fun isAllowed(
        nowMinutes: Int,
        calDayOfWeek: Int,
        startMinutes: Int,
        endMinutes: Int,
        daysMask: Int,
    ): Boolean {
        val mask = daysMask and ALL_DAYS
        if (mask == 0) return false
        val now = nowMinutes.coerceIn(0, 1439)
        val start = startMinutes.coerceIn(0, 1439)
        val end = endMinutes.coerceIn(0, 1439)
        val todayBit = dayBitForCalendarDay(calDayOfWeek)
        if (start == end) return (mask and todayBit) != 0
        return if (start < end) {
            (mask and todayBit) != 0 && now in start until end
        } else {
            // Overnight window crossing midnight: check previous day when after midnight and before end.
            when {
                now >= start -> (mask and todayBit) != 0
                now < end -> (mask and dayBitForCalendarDay(previousCalendarDay(calDayOfWeek))) != 0
                else -> false
            }
        }
    }

    fun isRuleAllowed(nowMinutes: Int, calDayOfWeek: Int, rule: Rule): Boolean {
        if (!rule.enabled) return true
        return isAllowed(nowMinutes, calDayOfWeek, rule.startMinutes, rule.endMinutes, rule.daysMask)
    }

    fun isPackageAllowed(
        packageName: String,
        nowMinutes: Int,
        calDayOfWeek: Int,
        globalRule: Rule,
        appRules: Map<String, Rule>,
    ): Boolean {
        val overrideRule = appRules[packageName]
        if (overrideRule != null && overrideRule.enabled) {
            return isAllowed(
                nowMinutes,
                calDayOfWeek,
                overrideRule.startMinutes,
                overrideRule.endMinutes,
                overrideRule.daysMask,
            )
        }
        return isRuleAllowed(nowMinutes, calDayOfWeek, globalRule)
    }

    fun isAllowedNow(startMinutes: Int, endMinutes: Int, cal: Calendar = Calendar.getInstance()): Boolean {
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return isAllowed(nowMin, startMinutes, endMinutes)
    }

    fun isPackageAllowedNow(
        packageName: String,
        globalRule: Rule,
        appRules: Map<String, Rule>,
        cal: Calendar = Calendar.getInstance(),
    ): Boolean {
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val day = cal.get(Calendar.DAY_OF_WEEK)
        return isPackageAllowed(packageName, nowMin, day, globalRule, appRules)
    }

    fun formatMinutes(minutes: Int): String {
        val clamped = minutes.coerceIn(0, 1439)
        return String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60)
    }

    fun formatDays(daysMask: Int): String {
        val mask = daysMask and ALL_DAYS
        return when (mask) {
            0 -> "Nenhum dia"
            ALL_DAYS -> "Todos os dias"
            WEEKDAYS -> "Seg–Sex"
            WEEKENDS -> "Sáb, Dom"
            else -> DISPLAY_DAY_ORDER
                .filter { (bit, _) -> (mask and bit) != 0 }
                .joinToString(", ") { (_, label) -> label }
        }
    }

    fun formatRuleSummary(rule: Rule): String {
        val days = formatDays(rule.daysMask)
        val s = rule.startMinutes.coerceIn(0, 1439)
        val e = rule.endMinutes.coerceIn(0, 1439)
        return if (s == e) "$days · 24h" else "$days · ${formatMinutes(s)}–${formatMinutes(e)}"
    }

    fun encodeAppRules(rules: Map<String, Rule>): String =
        rules.entries
            .filter { (pkg, _) -> pkg.isNotBlank() && !pkg.contains('|') && !pkg.contains('\n') && !pkg.contains('\r') }
            .sortedBy { it.key }
            .joinToString("\n") { (pkg, r) ->
                val en = if (r.enabled) 1 else 0
                "$pkg|$en|${r.startMinutes.coerceIn(0, 1439)}|${r.endMinutes.coerceIn(0, 1439)}|${r.daysMask and ALL_DAYS}"
            }

    fun decodeAppRules(raw: String): Map<String, Rule> {
        if (raw.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, Rule>()
        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val parts = line.split('|')
            if (parts.size != 5) continue
            val pkg = parts[0].trim()
            if (pkg.isEmpty()) continue
            val enabled = when (parts[1]) {
                "1" -> true
                "0" -> false
                else -> continue
            }
            val start = parts[2].toIntOrNull()?.coerceIn(0, 1439) ?: continue
            val end = parts[3].toIntOrNull()?.coerceIn(0, 1439) ?: continue
            val mask = (parts[4].toIntOrNull() ?: continue) and ALL_DAYS
            result[pkg] = Rule(enabled = enabled, startMinutes = start, endMinutes = end, daysMask = mask)
        }
        return result
    }
}
