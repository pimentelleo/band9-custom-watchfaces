package com.pimentel.band9uploader.service

import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.pimentel.band9uploader.features.AppPrefs

/**
 * Ensures Band 9 Active passive reconnection survives device reboots and app updates:
 * - Re-arms Android 13–16 CompanionDeviceManager hardware BLE presence observation when associated.
 * - Falls back to passive Band9CompanionService autoConnect when background mode is enabled without Companion OS.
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
        if (!prefs.backgroundServiceEnabled || prefs.mac.isBlank() || prefs.authKey.isBlank()) return

        val hasCompanion = rearmCompanionPresence(context, prefs.mac)
        if (hasCompanion) {
            Log.d(TAG, "Companion OS presence re-armed after $action — OS will wake service on band appearance.")
            return
        }

        // Fallback when user didn't associate with CompanionDeviceManager
        val svcIntent = Intent(context, Band9CompanionService::class.java).apply {
            this.action = Band9CompanionService.ACTION_AUTO_RECONNECT_BOOT
            putExtra(Band9CompanionService.EXTRA_MAC, prefs.mac)
        }
        try {
            ContextCompat.startForegroundService(context, svcIntent)
        } catch (e: Exception) {
            // Android 15+/16 restricts connectedDevice FGS from BOOT_COMPLETED unless Companion-associated
            Log.w(TAG, "Could not start passive FGS on $action (associate Companion Watch to bypass): ${e.message}")
        }
    }

    private fun rearmCompanionPresence(context: Context, targetMac: String): Boolean {
        val cdm = context.getSystemService(CompanionDeviceManager::class.java) ?: return false
        val assocs = cdm.myAssociations
        if (assocs.isEmpty()) return false

        val match = assocs.firstOrNull {
            it.deviceMacAddress?.toString()?.equals(targetMac, ignoreCase = true) == true
        } ?: assocs.first()

        return try {
            if (Build.VERSION.SDK_INT >= 36) {
                cdm.startObservingDevicePresence(
                    ObservingDevicePresenceRequest.Builder().setAssociationId(match.id).build()
                )
            } else {
                val mac = match.deviceMacAddress?.toString() ?: return false
                @Suppress("DEPRECATION")
                cdm.startObservingDevicePresence(mac)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to re-arm Companion presence: ${e.message}")
            false
        }
    }
}
