package com.pimentel.band9uploader.features

import java.util.Calendar
import java.util.Locale

/**
 * Pure, zero-allocation notification schedule window evaluator.
 * Supports both daytime windows (e.g. 08:00..22:00) and overnight wrap-around windows (e.g. 22:00..07:00).
 */
object NotificationSchedule {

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

    fun isAllowedNow(startMinutes: Int, endMinutes: Int, cal: Calendar = Calendar.getInstance()): Boolean {
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return isAllowed(nowMin, startMinutes, endMinutes)
    }

    fun formatMinutes(minutes: Int): String {
        val clamped = minutes.coerceIn(0, 1439)
        return String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60)
    }
}
