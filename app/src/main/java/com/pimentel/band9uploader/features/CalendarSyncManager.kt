package com.pimentel.band9uploader.features

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.pimentel.band9uploader.protocol.XiaomiProto
import com.pimentel.band9uploader.service.Band9CompanionService
import java.util.Calendar

/**
 * Ultra-low-power Calendar sync helper for Xiaomi Smart Band 9 Active.
 * - Reads upcoming events for the next 7 days via CalendarContract.Instances (expands recurring events).
 * - Event-driven ContentObserver registered ONLY while connected.
 * - Optional configurable 2x/day inexact AlarmManager window (batches with Android Doze, zero WakeLocks).
 */
class CalendarSyncManager(
    private val context: Context,
    private val onEventsChanged: () -> Unit,
) {
    companion object {
        const val MAX_EVENTS = 50
        private const val HORIZON_DAYS = 7L
        private const val REQ_SLOT_1 = 4101
        private const val REQ_SLOT_2 = 4102
        private const val INEXACT_WINDOW_MS = 15 * 60_000L

        fun hasCalendarPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED

        /** Reads up to [MAX_EVENTS] upcoming visible calendar events over the next 7 days. */
        fun queryUpcomingEvents(context: Context): List<XiaomiProto.CalendarEventItem> {
            if (!hasCalendarPermission(context)) return emptyList()

            val nowMs = System.currentTimeMillis()
            val endMs = nowMs + HORIZON_DAYS * 86_400_000L

            val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(builder, nowMs)
            ContentUris.appendId(builder, endMs)

            val projection = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.DESCRIPTION,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.STATUS,
                CalendarContract.Instances.SELF_ATTENDEE_STATUS,
            )
            val selection = "${CalendarContract.Instances.VISIBLE} = 1"
            val sortOrder = "${CalendarContract.Instances.BEGIN} ASC"

            val items = ArrayList<XiaomiProto.CalendarEventItem>()
            try {
                context.contentResolver.query(builder.build(), projection, selection, null, sortOrder)?.use { c ->
                    val reminderCache = HashMap<Long, Int>()
                    while (c.moveToNext() && items.size < MAX_EVENTS) {
                        val status = c.getInt(7)
                        val attendee = c.getInt(8)
                        if (status == CalendarContract.Events.STATUS_CANCELED) continue
                        if (attendee == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue

                        val eventId = c.getLong(0)
                        val title = c.getString(1)?.trim().orEmpty()
                        if (title.isBlank()) continue
                        val desc = c.getString(2)?.trim().orEmpty()
                        val loc = c.getString(3)?.trim().orEmpty()
                        val beginMs = c.getLong(4)
                        val finishMs = c.getLong(5).coerceAtLeast(beginMs)
                        val allDay = c.getInt(6) != 0
                        if (finishMs < nowMs) continue

                        val notifyMin = reminderCache.getOrPut(eventId) { queryFirstReminderMinutes(context, eventId) }
                        items.add(
                            XiaomiProto.CalendarEventItem(
                                title = title.take(64),
                                description = desc.take(128),
                                location = loc.take(64),
                                startEpochSec = (beginMs / 1000L).coerceAtLeast(0L),
                                endEpochSec = (finishMs / 1000L).coerceAtLeast(0L),
                                allDay = allDay,
                                notifyMinutesBefore = notifyMin.coerceIn(0, 1440),
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
            return items
        }

        private fun queryFirstReminderMinutes(context: Context, eventId: Long): Int {
            return try {
                context.contentResolver.query(
                    CalendarContract.Reminders.CONTENT_URI,
                    arrayOf(CalendarContract.Reminders.MINUTES),
                    "${CalendarContract.Reminders.EVENT_ID} = ?",
                    arrayOf(eventId.toString()),
                    "${CalendarContract.Reminders.MINUTES} ASC",
                )?.use { rc ->
                    if (rc.moveToFirst()) rc.getInt(0).coerceAtLeast(0) else 10
                } ?: 10
            } catch (_: Exception) {
                10
            }
        }

        /**
         * Schedules (or cancels) the 2 daily inexact Doze-friendly calendar sync windows.
         * Uses AlarmManager.setWindow (inexact, non-wakeup-abusive, zero exact-alarm permission needed).
         */
        fun rescheduleDailySlots(context: Context, prefs: AppPrefs) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val pi1 = buildSlotPendingIntent(context, REQ_SLOT_1)
            val pi2 = buildSlotPendingIntent(context, REQ_SLOT_2)
            am.cancel(pi1)
            am.cancel(pi2)

            if (!prefs.calendarEnabled || !prefs.calendarScheduleEnabled) return

            scheduleNextWindow(am, pi1, prefs.calendarSlot1Minutes)
            if (prefs.calendarSlot2Minutes != prefs.calendarSlot1Minutes) {
                scheduleNextWindow(am, pi2, prefs.calendarSlot2Minutes)
            }
        }

        private fun scheduleNextWindow(am: AlarmManager, pi: PendingIntent, minuteOfDay: Int) {
            val hour = (minuteOfDay / 60).coerceIn(0, 23)
            val min = (minuteOfDay % 60).coerceIn(0, 59)
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, min)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis() + 60_000L) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            // RTC (not RTC_WAKEUP!) + 15-min inexact window: Android batches with normal Doze maintenance!
            am.setWindow(AlarmManager.RTC, cal.timeInMillis, INEXACT_WINDOW_MS, pi)
        }

        private fun buildSlotPendingIntent(context: Context, reqCode: Int): PendingIntent {
            val intent = Intent(context, Band9CompanionService::class.java).apply {
                action = Band9CompanionService.ACTION_CALENDAR_SCHEDULED_SYNC
            }
            return PendingIntent.getService(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun formatMinutes(minuteOfDay: Int): String =
            String.format("%02d:%02d", (minuteOfDay / 60).coerceIn(0, 23), (minuteOfDay % 60).coerceIn(0, 59))
    }

    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private val debouncedNotify = Runnable { onEventsChanged() }

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            handler.removeCallbacks(debouncedNotify)
            handler.postDelayed(debouncedNotify, 3_000L)
        }
    }

    fun start() {
        if (started || !hasCalendarPermission(context)) return
        try {
            context.contentResolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, observer)
            started = true
        } catch (_: Exception) {
        }
    }

    fun stop() {
        if (!started) return
        started = false
        handler.removeCallbacks(debouncedNotify)
        try {
            context.contentResolver.unregisterContentObserver(observer)
        } catch (_: Exception) {
        }
    }
}
