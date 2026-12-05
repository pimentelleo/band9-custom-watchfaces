package com.pimentel.band9uploader

import android.app.Application
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.os.Build
import android.util.Log

/**
 * Process-level initializer for Android 16 (API 36) CompanionDeviceManager resilience.
 *
 * On Android 15/16, Companion presence observation can be dropped across process restarts
 * or updates unless re-registered when the app process starts. Doing this once in
 * Application.onCreate() keeps hardware BLE presence observation armed with zero polling.
 */
class Band9Application : Application() {

    companion object {
        private const val TAG = "Band9App"

        fun rearmCompanionPresence(cdm: CompanionDeviceManager?) {
            if (cdm == null) return
            val assocs = try {
                cdm.myAssociations
            } catch (_: Exception) {
                return
            }
            for (assoc in assocs) {
                try {
                    if (Build.VERSION.SDK_INT >= 36) {
                        cdm.startObservingDevicePresence(
                            ObservingDevicePresenceRequest.Builder()
                                .setAssociationId(assoc.id)
                                .build()
                        )
                    } else {
                        val mac = assoc.deviceMacAddress?.toString() ?: continue
                        @Suppress("DEPRECATION")
                        cdm.startObservingDevicePresence(mac)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Could not re-arm Companion presence for assoc=${assoc.id}: ${e.message}")
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        rearmCompanionPresence(getSystemService(CompanionDeviceManager::class.java))
    }
}
