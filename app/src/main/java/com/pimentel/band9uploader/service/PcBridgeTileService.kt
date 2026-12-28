package com.pimentel.band9uploader.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pimentel.band9uploader.MainActivity
import com.pimentel.band9uploader.R
import com.pimentel.band9uploader.features.AppPrefs
import com.pimentel.band9uploader.features.PcBridgeClient
import com.pimentel.band9uploader.features.UiLocalizer

/**
 * Native Android Quick Settings Tile ("Band 9 PC") for instant 1-tap toggle of Windows PC Bridge.
 * Zero background battery usage — Android only binds this TileService while the shade is open.
 */
class PcBridgeTileService : TileService() {

    companion object {
        fun requestSync(context: Context) {
            try {
                requestListeningState(context, ComponentName(context, PcBridgeTileService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val prefs = AppPrefs(this)
        val configured = prefs.pcBridgeHost.isNotBlank() &&
            PcBridgeClient.normalizePin(prefs.pcBridgePin).length >= 6

        if (!configured) {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= 34) {
                val pi = PendingIntent.getActivity(
                    this,
                    4101,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }

        val nextEnabled = !prefs.pcBridgeEnabled
        prefs.pcBridgeEnabled = nextEnabled
        Band9CompanionService.instance?.onPcBridgeToggled(nextEnabled)
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val prefs = AppPrefs(this)
        val configured = prefs.pcBridgeHost.isNotBlank() &&
            PcBridgeClient.normalizePin(prefs.pcBridgePin).length >= 6
        val mode = PcBridgeClient.Mode.fromPref(prefs.pcBridgeMode)
        val pcName = prefs.pcBridgeName.ifBlank { prefs.pcBridgeHost }

        tile.label = getString(R.string.pc_tile_label)
        when {
            !configured -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = getString(R.string.tile_pair_qr)
            }
            prefs.pcBridgeEnabled -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "${UiLocalizer.pcModeLabel(this, mode)} · $pcName"
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = getString(R.string.common_off)
            }
        }
        tile.updateTile()
    }
}
