package com.pimentel.band9uploader.features

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.pimentel.band9uploader.service.Band9CompanionService
import java.util.Calendar

/**
 * Ultra-low-power scheduler for automatic watchface rotation.
 *
 * Uses a SINGLE inexact Doze-friendly `AlarmManager.RTC` window for the next upcoming
 * scheduled transition (zero WakeLocks, zero exact-alarm permissions, zero polling).
 */
object WatchfaceRotationManager {

    private const val REQ_ROTATION = 4201
    private const val INEXACT_WINDOW_MS = 10 * 60_000L

    fun rescheduleNextAlarm(context: Context, prefs: AppPrefs) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = buildPendingIntent(context)
        am.cancel(pi)

        val config = prefs.getWatchfaceRotationConfig()
        if (!config.enabled) return

        val state = prefs.getWatchfaceRotationState()
        val availableRefs = buildSet {
            prefs.getCachedWatchfaces().forEach { add(it.id) }
            StudioLibrary.list(context).forEach { add(WatchfaceRotation.studioRef(it.id)) }
        }
        val next = WatchfaceRotation.findNextTrigger(
            config = config,
            state = state,
            installedIds = availableRefs,
            nowCal = Calendar.getInstance(),
        ) ?: return

        val triggerAt = next.epochMs.coerceAtLeast(System.currentTimeMillis() + 30_000L)
        am.setWindow(AlarmManager.RTC, triggerAt, INEXACT_WINDOW_MS, pi)
    }

    private fun buildPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, Band9CompanionService::class.java).apply {
            action = Band9CompanionService.ACTION_WATCHFACE_ROTATION_TICK
        }
        return PendingIntent.getService(
            context,
            REQ_ROTATION,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
