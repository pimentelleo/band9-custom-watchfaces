package com.pimentel.band9uploader.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.pimentel.band9uploader.features.GoogleMapsNavigationParser
import com.pimentel.band9uploader.features.VoipCallMuteParser
import java.util.concurrent.ConcurrentHashMap

/**
 * 100% event-driven, zero-overhead NotificationListenerService.
 * - Immediately short-circuits in nanoseconds when Band 9 Active is disconnected.
 * - Caches filter preferences in memory via OnSharedPreferenceChangeListener (no disk/prefs alloc per event).
 * - Deduplicates identical notifications within 3s and supports bi-directional dismiss.
 */
class Band9NotificationListener : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: Band9NotificationListener? = null
            private set

        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
            val expected = ComponentName(context, Band9NotificationListener::class.java).flattenToString()
            return flat.split(":").any { it.equals(expected, ignoreCase = true) }
        }
    }

    private val recentDedup = ConcurrentHashMap<String, Long>()
    private val keyToUid = ConcurrentHashMap<String, Int>()
    private val uidToKey = ConcurrentHashMap<Int, String>()
    private val appLabelCache = ConcurrentHashMap<String, String>()
    private val trackedKeyOrder = ArrayDeque<String>()
    private val mapsNavThrottle = GoogleMapsNavigationParser.AlertThrottle()
    @Volatile
    private var activeMapsNavKey: String? = null
    @Volatile
    private var activeVoipCall: VoipCallMuteParser.ActiveCall? = null
    @Volatile
    private var activeVoipActions: Array<Notification.Action> = emptyArray()

    private var sharedPrefs: SharedPreferences? = null
    @Volatile
    private var cachedEnabled: Boolean = true
    @Volatile
    private var cachedOnlyWhenScreenOff: Boolean = false
    @Volatile
    private var cachedScheduleEnabled: Boolean = false
    @Volatile
    private var cachedStartMinutes: Int = 8 * 60
    @Volatile
    private var cachedEndMinutes: Int = 22 * 60
    @Volatile
    private var cachedDaysMask: Int = com.pimentel.band9uploader.features.NotificationSchedule.ALL_DAYS
    @Volatile
    private var cachedAppSchedules: Map<String, com.pimentel.band9uploader.features.NotificationSchedule.Rule> = emptyMap()
    @Volatile
    private var cachedAllowedPackages: Set<String> = emptySet()
    @Volatile
    private var cachedBlockedKeywords: List<String> = emptyList()
    @Volatile
    private var cachedMapsNavEnabled: Boolean = false
    @Volatile
    private var cachedMapsNavOnlyScreenOff: Boolean = false
    @Volatile
    private var cachedCallMuteEnabled: Boolean = true

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ ->
        reloadCachedPrefs(sp)
    }

    private fun reloadCachedPrefs(sp: SharedPreferences) {
        cachedEnabled = sp.getBoolean("feat_notifications", true)
        cachedOnlyWhenScreenOff = sp.getBoolean("notif_only_screen_off", false)
        cachedScheduleEnabled = sp.getBoolean("notif_sched_on", false)
        cachedStartMinutes = sp.getInt("notif_start_min", 8 * 60)
        cachedEndMinutes = sp.getInt("notif_end_min", 22 * 60)
        cachedDaysMask = sp.getInt("notif_days_mask", com.pimentel.band9uploader.features.NotificationSchedule.ALL_DAYS) and com.pimentel.band9uploader.features.NotificationSchedule.ALL_DAYS
        cachedAppSchedules = com.pimentel.band9uploader.features.NotificationSchedule.decodeAppRules(
            sp.getString("notif_app_schedules", "") ?: ""
        )
        cachedAllowedPackages = sp.getStringSet("allowed_pkgs", emptySet())?.toSet() ?: emptySet()
        cachedBlockedKeywords = com.pimentel.band9uploader.features.NotificationKeywords.prepareNormalized(
            sp.getStringSet("notif_blocked_keywords", emptySet()) ?: emptySet()
        )
        cachedMapsNavEnabled = sp.getBoolean("feat_maps_nav", false)
        cachedMapsNavOnlyScreenOff = sp.getBoolean("maps_nav_screen_off", false)
        cachedCallMuteEnabled = sp.getBoolean("feat_call_mute", true)
        if (!cachedMapsNavEnabled) {
            mapsNavThrottle.reset()
            activeMapsNavKey = null
        }
        if (!cachedCallMuteEnabled) {
            activeVoipCall = null
            activeVoipActions = emptyArray()
            Band9CompanionService.instance?.onVoipCallStateChanged(null)
        } else {
            rescanActiveVoipCalls()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        val sp = applicationContext.getSharedPreferences("band9_uploader_prefs", Context.MODE_PRIVATE)
        sharedPrefs = sp
        reloadCachedPrefs(sp)
        sp.registerOnSharedPreferenceChangeListener(prefListener)
        val svc = Band9CompanionService.instance
        if (svc != null) {
            svc.onNotificationListenerConnected()
        } else {
            // Self-heal: if Android killed the process and just rebound NotificationListenerService,
            // resurrect the passive BLE autoConnect service automatically (zero polling!).
            val prefs = com.pimentel.band9uploader.features.AppPrefs(this)
            if (prefs.backgroundServiceEnabled && prefs.wantConnected && prefs.mac.isNotBlank() && prefs.authKey.isNotBlank()) {
                val restore = android.content.Intent(this, Band9CompanionService::class.java).apply {
                    action = Band9CompanionService.ACTION_RESTORE_PASSIVE
                    putExtra(Band9CompanionService.EXTRA_MAC, prefs.mac)
                }
                try {
                    androidx.core.content.ContextCompat.startForegroundService(this, restore)
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        sharedPrefs?.unregisterOnSharedPreferenceChangeListener(prefListener)
        sharedPrefs = null
        if (instance === this) instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // Fast-path short-circuit: zero work when band isn't connected
        val svc = Band9CompanionService.instance ?: return
        if (!svc.bleClient.isAuthenticated) return
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        // Google Maps turn-by-turn navigation bridge (handles ongoing nav cards independently of normal app filters)
        if (pkg == GoogleMapsNavigationParser.GOOGLE_MAPS_PACKAGE && cachedMapsNavEnabled) {
            if (handleGoogleMapsNavigation(svc, sbn)) return
        }

        // Active Teams / Discord VoIP call mute bridge (works even when chat notifications are filtered or screen is on)
        if (cachedCallMuteEnabled && VoipCallMuteParser.isSupportedPackage(pkg)) {
            if (handleVoipCallNotification(svc, sbn)) return
        }

        if (!cachedEnabled) return
        if (cachedOnlyWhenScreenOff) {
            val pm = getSystemService(android.os.PowerManager::class.java)
            if (pm?.isInteractive == true) return
        }
        if (!cachedAllowedPackages.contains(pkg)) return
        val globalRule = com.pimentel.band9uploader.features.NotificationSchedule.Rule(
            enabled = cachedScheduleEnabled,
            startMinutes = cachedStartMinutes,
            endMinutes = cachedEndMinutes,
            daysMask = cachedDaysMask,
        )
        if (!com.pimentel.band9uploader.features.NotificationSchedule.isPackageAllowedNow(pkg, globalRule, cachedAppSchedules)) {
            return
        }

        val notif = sbn.notification ?: return
        val flags = notif.flags
        // Ignore ongoing (music players, downloads, VPN, foreground services) & group summaries
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((flags and Notification.FLAG_LOCAL_ONLY) != 0 && notif.extras?.getInt(Notification.EXTRA_PROGRESS_MAX, 0) ?: 0 > 0) return

        val extras = notif.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val shortText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val body = bigText.ifBlank { shortText }

        if (title.isBlank() && body.isBlank()) return

        // Deduplicate rapid repeated updates (e.g., messaging apps updating badge twice in 500ms)
        val now = System.currentTimeMillis()
        val dedupKey = "$pkg|$title|$body"
        val prev = recentDedup[dedupKey]
        if (prev != null && now - prev < 3_000L) return
        recentDedup[dedupKey] = now
        if (recentDedup.size > 100) {
            recentDedup.entries.removeIf { now - it.value > 15_000L }
        }

        val appName = resolveAppLabel(pkg)
        if (com.pimentel.band9uploader.features.NotificationKeywords.isBlocked(title, body, appName, cachedBlockedKeywords)) {
            return
        }
        val uid = (sbn.key.hashCode() and 0x7FFFFFFF).let { if (it == 0) 1 else it }
        synchronized(trackedKeyOrder) {
            if (!keyToUid.containsKey(sbn.key)) {
                trackedKeyOrder.addLast(sbn.key)
                while (trackedKeyOrder.size > 150) {
                    val oldestKey = trackedKeyOrder.removeFirst()
                    keyToUid.remove(oldestKey)?.let { uidToKey.remove(it) }
                }
            }
            keyToUid[sbn.key] = uid
            uidToKey[uid] = sbn.key
        }

        Band9CompanionService.instance?.forwardNotification(
            uid = uid,
            packageName = pkg,
            appName = appName,
            title = title.ifBlank { appName },
            body = body.ifBlank { title },
            whenMs = sbn.postTime.takeIf { it > 0 } ?: now,
            key = sbn.key,
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        if (activeVoipCall?.notificationKey == sbn.key) {
            rescanActiveVoipCalls()
            return
        }
        if (sbn.packageName == GoogleMapsNavigationParser.GOOGLE_MAPS_PACKAGE &&
            activeMapsNavKey != null &&
            (sbn.key == activeMapsNavKey || (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        ) {
            activeMapsNavKey = null
            mapsNavThrottle.reset()
            Band9CompanionService.instance?.dismissNavigationOnWatch()
            return
        }
        val uid = keyToUid.remove(sbn.key) ?: return
        uidToKey.remove(uid)
        Band9CompanionService.instance?.dismissNotificationOnWatch(uid, sbn.packageName, sbn.key)
    }

    private fun handleGoogleMapsNavigation(svc: Band9CompanionService, sbn: StatusBarNotification): Boolean {
        val notif = sbn.notification ?: return false
        val flags = notif.flags
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return false
        val extras = notif.extras ?: return false

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
        val isLocalOnly = (flags and Notification.FLAG_LOCAL_ONLY) != 0
        val isNavCategory = notif.category == Notification.CATEGORY_NAVIGATION

        // Only decode 32x32 maneuver icon bitmap if text didn't already name the turn direction
        val textHit = GoogleMapsNavigationParser.detectManeuverFromText("$title $text $bigText")
        val iconMask = if (textHit == GoogleMapsNavigationParser.Maneuver.UNKNOWN && (isOngoing || isNavCategory || subText.contains('·'))) {
            extractIconMask32(notif.getLargeIcon())
        } else {
            null
        }

        val parsed = GoogleMapsNavigationParser.parse(
            GoogleMapsNavigationParser.RawInput(
                title = title,
                text = text,
                bigText = bigText,
                subText = subText,
                isOngoing = isOngoing,
                isLocalOnly = isLocalOnly,
                isNavCategory = isNavCategory,
                iconMask32 = iconMask,
            )
        ) ?: return false

        // Genuine turn-by-turn navigation notification handled — never fall through to normal notification path
        activeMapsNavKey = sbn.key
        if (cachedMapsNavOnlyScreenOff) {
            val pm = getSystemService(android.os.PowerManager::class.java)
            if (pm?.isInteractive == true) return true
        }
        val now = System.currentTimeMillis()
        if (!mapsNavThrottle.shouldAlert(parsed, now)) return true

        svc.forwardNavigationAlert(
            title = parsed.watchTitle(),
            body = parsed.watchBody(),
            whenMs = sbn.postTime.takeIf { it > 0 } ?: now,
        )
        return true
    }

    private fun extractVoipRaw(sbn: StatusBarNotification): VoipCallMuteParser.RawNotification? {
        val notif = sbn.notification ?: return null
        val extras = notif.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val shortText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val flags = notif.flags
        val actions = notif.actions?.mapIndexed { idx, act ->
            VoipCallMuteParser.RawAction(idx, act.title?.toString().orEmpty())
        }.orEmpty()
        val inComm = try {
            val mode = getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL
            VoipCallMuteParser.isVoiceCallAudioMode(mode)
        } catch (_: Exception) {
            false
        }
        val hasCallStyleHangUp = extras?.containsKey("android.hangUpIntent") == true
        return VoipCallMuteParser.RawNotification(
            packageName = sbn.packageName.orEmpty(),
            key = sbn.key.orEmpty(),
            title = title,
            text = bigText.ifBlank { shortText },
            isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0,
            isCallCategory = notif.category == Notification.CATEGORY_CALL,
            isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            actions = actions,
            isAudioInCommunication = inComm,
            hasCallStyleHangUp = hasCallStyleHangUp,
        )
    }

    private fun handleVoipCallNotification(svc: Band9CompanionService, sbn: StatusBarNotification): Boolean {
        val raw = extractVoipRaw(sbn) ?: return false
        val parsed = VoipCallMuteParser.parse(raw) ?: return false
        activeVoipCall = parsed
        activeVoipActions = sbn.notification?.actions ?: emptyArray()
        svc.onVoipCallStateChanged(parsed)
        return true
    }

    /** Scans currently active Android notifications to detect or clear ongoing Teams/Discord calls. */
    fun rescanActiveVoipCalls(): VoipCallMuteParser.ActiveCall? {
        val svc = Band9CompanionService.instance
        if (!cachedCallMuteEnabled) {
            activeVoipCall = null
            activeVoipActions = emptyArray()
            svc?.onVoipCallStateChanged(null)
            return null
        }
        val active = try {
            activeNotifications?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        var bestCall: VoipCallMuteParser.ActiveCall? = null
        var bestActions: Array<Notification.Action> = emptyArray()
        for (sbn in active) {
            val pkg = sbn.packageName ?: continue
            if (!VoipCallMuteParser.isSupportedPackage(pkg)) continue
            val raw = extractVoipRaw(sbn) ?: continue
            val parsed = VoipCallMuteParser.parse(raw) ?: continue
            if (bestCall == null || (bestCall.muteActionIndex == null && parsed.muteActionIndex != null)) {
                bestCall = parsed
                bestActions = sbn.notification?.actions ?: emptyArray()
            }
        }
        activeVoipCall = bestCall
        activeVoipActions = bestActions
        svc?.onVoipCallStateChanged(bestCall)
        return bestCall
    }

    /** Invokes a native PendingIntent action (Mute/Unmute/Deafen/Hand/Speaker) on the active call notification. */
    fun triggerVoipCallAction(notificationKey: String, actionIndex: Int): Boolean {
        val freshAction = try {
            activeNotifications
                ?.firstOrNull { it.key == notificationKey }
                ?.notification?.actions
                ?.getOrNull(actionIndex)
        } catch (_: Exception) {
            null
        }
        val action = freshAction ?: activeVoipActions.getOrNull(actionIndex) ?: return false
        val pendingIntent = action.actionIntent ?: return false
        return try {
            pendingIntent.send()
            true
        } catch (_: Exception) {
            try {
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    val opts = android.app.ActivityOptions.makeBasic()
                    if (android.os.Build.VERSION.SDK_INT >= 36) {
                        opts.setPendingIntentBackgroundActivityStartMode(
                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        opts.setPendingIntentBackgroundActivityStartMode(
                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        )
                    }
                    pendingIntent.send(opts.toBundle())
                    true
                } else {
                    false
                }
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun extractIconMask32(icon: Icon?): IntArray? {
        if (icon == null) return null
        return try {
            val drawable = icon.loadDrawable(this) ?: return null
            val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            drawable.setBounds(0, 0, 32, 32)
            drawable.draw(c)
            val px = IntArray(32 * 32)
            bmp.getPixels(px, 0, 32, 0, 0, 32, 32)
            bmp.recycle()
            val mask = IntArray(32)
            for (y in 0 until 32) {
                var row = 0
                val off = y * 32
                for (x in 0 until 32) {
                    val bit = if (((px[off + x] ushr 24) and 0xFF) >= 128) 1 else 0
                    row = (row shl 1) or bit
                }
                mask[y] = row
            }
            mask
        } catch (_: Exception) {
            null
        }
    }

    fun dismissOnPhone(uids: List<Int>, keys: List<String>) {
        for (k in keys) {
            try {
                cancelNotification(k)
            } catch (_: Exception) {
            }
        }
        for (uid in uids) {
            val k = uidToKey.remove(uid) ?: continue
            keyToUid.remove(k)
            try {
                cancelNotification(k)
            } catch (_: Exception) {
            }
        }
    }

    fun openOnPhone(uid: Int, packageNameHint: String, keyHint: String) {
        val targetKey = keyHint.takeIf { it.isNotBlank() } ?: uidToKey[uid]
        val active = try {
            activeNotifications?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        val match = active.firstOrNull { sbn ->
            (targetKey != null && sbn.key == targetKey) ||
                (packageNameHint.isNotBlank() && sbn.packageName.startsWith(packageNameHint))
        }
        val contentIntent = match?.notification?.contentIntent
        if (contentIntent != null) {
            try {
                if (android.os.Build.VERSION.SDK_INT >= 36) {
                    val opts = android.app.ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                        )
                    contentIntent.send(opts.toBundle())
                } else if (android.os.Build.VERSION.SDK_INT >= 34) {
                    @Suppress("DEPRECATION")
                    val opts = android.app.ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        )
                    contentIntent.send(opts.toBundle())
                } else {
                    contentIntent.send()
                }
                return
            } catch (_: Exception) {
            }
        }
        val pkgToLaunch = match?.packageName ?: packageNameHint
        if (pkgToLaunch.isNotBlank()) {
            try {
                val launch = packageManager.getLaunchIntentForPackage(pkgToLaunch)
                    ?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                if (launch != null) startActivity(launch)
            } catch (_: Exception) {
            }
        }
    }

    private fun resolveAppLabel(pkg: String): String =
        appLabelCache.getOrPut(pkg) {
            try {
                val pm = packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) {
                pkg
            }
        }
}
