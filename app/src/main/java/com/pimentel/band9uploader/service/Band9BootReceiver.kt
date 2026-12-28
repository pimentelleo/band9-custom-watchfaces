package com.pimentel.band9uploader.service

import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.pimentel.band9uploader.features.AppPrefs

/**
 * Ensures Band 9 Active passive reconnection survives device reboots and app updates:
 * - Re-arms Android 13–16 CompanionDeviceManager hardware BLE presence observation when associated.
 * - Starts passive Band9CompanionService autoConnect=true whenever user wants to stay connected.
 */
class Band9BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "Band9Boot"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val prefs = AppPrefs(context)
        com.pimentel.band9uploader.features.CalendarSyncManager.rescheduleDailySlots(context, prefs)
        com.pimentel.band9uploader.features.WatchfaceRotationManager.rescheduleNextAlarm(context, prefs)
        com.pimentel.band9uploader.Band9Application.rearmCompanionPresence(
            context.getSystemService(CompanionDeviceManager::class.java)
        )
        if (!prefs.backgroundServiceEnabled || !prefs.wantConnected || prefs.mac.isBlank() || prefs.authKey.isBlank()) return

        // Always arm hardware passive autoConnect=true on boot/update (permitted in background on
        // Android 14-16 via REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND when associated).
        val svcIntent = Intent(context, Band9CompanionService::class.java).apply {
            this.action = Band9CompanionService.ACTION_AUTO_RECONNECT_BOOT
            putExtra(Band9CompanionService.EXTRA_MAC, prefs.mac)
        }
        try {
            ContextCompat.startForegroundService(context, svcIntent)
        } catch (e: Exception) {
            Log.w(TAG, "Could not start passive FGS on $action (Companion presence remains armed): ${e.message}")
        }
    }
}
