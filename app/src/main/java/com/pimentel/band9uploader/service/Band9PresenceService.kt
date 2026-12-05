package com.pimentel.band9uploader.service

import android.companion.AssociationInfo
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.pimentel.band9uploader.features.AppPrefs

/**
 * Android 13–16 CompanionDeviceService.
 * Android's OS Bluetooth stack binds this service automatically ONLY when the associated
 * Band 9 Active comes into BLE range (or connects), eliminating manual polling and Doze wakeups.
 */
class Band9PresenceService : CompanionDeviceService() {

    companion object {
        private const val TAG = "Band9Presence"
    }

    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        if (Build.VERSION.SDK_INT >= 36) {
            Log.d(TAG, "onDevicePresenceEvent: assocId=${event.associationId} event=${event.event}")
            val mac = resolveMacForAssociation(event.associationId)
            when (event.event) {
                DevicePresenceEvent.EVENT_BLE_APPEARED,
                DevicePresenceEvent.EVENT_BT_CONNECTED -> onBandPresent(mac)
                DevicePresenceEvent.EVENT_BLE_DISAPPEARED,
                DevicePresenceEvent.EVENT_BT_DISCONNECTED -> onBandGone()
            }
        }
    }

    @Deprecated("Fallback for Android 13-15; API 36 uses onDevicePresenceEvent")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT >= 36) return
        val mac = associationInfo.deviceMacAddress?.toString()?.uppercase()
        Log.d(TAG, "onDeviceAppeared: id=${associationInfo.id} mac=$mac")
        onBandPresent(mac)
    }

    @Deprecated("Fallback for Android 13-15; API 36 uses onDevicePresenceEvent")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT >= 36) return
        Log.d(TAG, "onDeviceDisappeared: id=${associationInfo.id}")
        onBandGone()
    }

    private fun resolveMacForAssociation(assocId: Int): String? {
        val cdm = getSystemService(CompanionDeviceManager::class.java) ?: return null
        return cdm.myAssociations.firstOrNull { it.id == assocId }?.deviceMacAddress?.toString()?.uppercase()
    }

    private fun onBandPresent(mac: String?) {
        val prefs = AppPrefs(this)
        if (!prefs.backgroundServiceEnabled || !prefs.wantConnected) return
        val targetMac = mac?.takeIf { it.isNotBlank() } ?: prefs.mac
        if (targetMac.isBlank() || prefs.authKey.isBlank()) return

        val svc = Band9CompanionService.instance
        if (svc != null) {
            svc.onCompanionDevicePresent(targetMac)
        } else {
            val intent = Intent(this, Band9CompanionService::class.java).apply {
                action = Band9CompanionService.ACTION_CONNECT_FROM_PRESENCE
                putExtra(Band9CompanionService.EXTRA_MAC, targetMac)
            }
            try {
                ContextCompat.startForegroundService(this, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Could not start Band9CompanionService from presence: ${e.message}")
            }
        }
    }

    private fun onBandGone() {
        Band9CompanionService.instance?.onCompanionDeviceGone()
    }
}
