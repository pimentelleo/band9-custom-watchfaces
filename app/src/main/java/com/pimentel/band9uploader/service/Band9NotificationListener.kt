package com.pimentel.band9uploader.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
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

    private var sharedPrefs: SharedPreferences? = null
    @Volatile
    private var cachedEnabled: Boolean = true
    @Volatile
    private var cachedAllowedPackages: Set<String> = emptySet()

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ ->
        reloadCachedPrefs(sp)
    }

    private fun reloadCachedPrefs(sp: SharedPreferences) {
        cachedEnabled = sp.getBoolean("feat_notifications", true)
        cachedAllowedPackages = sp.getStringSet("allowed_pkgs", emptySet())?.toSet() ?: emptySet()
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
        // Fast-path short-circuit: zero work when band isn't connected or notifications are off
        val svc = Band9CompanionService.instance ?: return
        if (!svc.bleClient.isAuthenticated || !cachedEnabled) return
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        if (!cachedAllowedPackages.contains(pkg)) return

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
        val uid = keyToUid.remove(sbn.key) ?: return
        uidToKey.remove(uid)
        Band9CompanionService.instance?.dismissNotificationOnWatch(uid, sbn.packageName, sbn.key)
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
