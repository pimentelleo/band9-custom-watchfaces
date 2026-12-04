package com.pimentel.band9uploader.features

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import com.pimentel.band9uploader.protocol.XiaomiProto
import com.pimentel.band9uploader.service.Band9NotificationListener

/**
 * 100% event-driven media controller bridge via Android's MediaSessionManager.
 * Zero polling: only emits updates when track metadata or playback state actually changes,
 * and forwards PLAY/PAUSE/NEXT/PREV/VOLUME buttons pressed on the Band 9 Active.
 */
class MediaBridge(
    private val context: Context,
    private val onStateChanged: (MediaSnapshot) -> Unit,
    private val onLog: (String) -> Unit,
) {
    data class MediaSnapshot(
        val state: Int,          // XiaomiProto.MEDIA_STATE_*
        val volumePercent: Int,
        val playerName: String,
        val title: String,
        val artist: String,
        val positionSec: Int,
        val durationSec: Int,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mediaSessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val listenerComponent = ComponentName(context, Band9NotificationListener::class.java)

    private var activeController: MediaController? = null
    private var started = false
    private var lastEmittedKey = ""
    private var lastRawPbState: Int = PlaybackState.STATE_NONE
    private val appLabelCache = HashMap<String, String>()
    private val debouncedEmit = Runnable { emitCurrent(force = false) }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            // Fast-path skip noisy position-only ticks (Spotify/YouTube) when play/pause state didn't change
            val rawState = state?.state ?: PlaybackState.STATE_NONE
            if (rawState == lastRawPbState) return
            lastRawPbState = rawState
            // Debounce 150ms to coalesce track-transition / buffering bursts into 1 BLE packet
            mainHandler.removeCallbacks(debouncedEmit)
            mainHandler.postDelayed(debouncedEmit, 150L)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            mainHandler.removeCallbacks(debouncedEmit)
            mainHandler.postDelayed(debouncedEmit, 150L)
        }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        bindBestController(controllers.orEmpty())
        emitCurrent(force = false)
    }

    fun start() {
        if (started) return
        try {
            mediaSessionManager.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, mainHandler)
            val current = mediaSessionManager.getActiveSessions(listenerComponent)
            bindBestController(current)
            started = true
        } catch (se: SecurityException) {
            onLog("Controle de música aguardando permissão de Acesso a Notificações.")
        } catch (e: Exception) {
            onLog("Aviso MediaBridge: ${e.message}")
        }
    }

    fun stop() {
        if (!started) return
        started = false
        mainHandler.removeCallbacks(debouncedEmit)
        try {
            mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        unbindController()
    }

    fun currentSnapshot(): MediaSnapshot {
        val vol = currentVolumePercent()
        val ctrl = activeController ?: return MediaSnapshot(XiaomiProto.MEDIA_STATE_NONE, vol, "", "", "", 0, 0)
        val pb = ctrl.playbackState
        val md = ctrl.metadata

        val xState = when (pb?.state) {
            PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> XiaomiProto.MEDIA_STATE_PLAYING
            PlaybackState.STATE_PAUSED, PlaybackState.STATE_STOPPED -> XiaomiProto.MEDIA_STATE_PAUSED
            else -> XiaomiProto.MEDIA_STATE_NONE
        }
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: ""
        val durationSec = ((md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L) / 1000L).toInt().coerceAtLeast(0)
        val positionSec = ((pb?.position ?: 0L) / 1000L).toInt().coerceAtLeast(0)
        val playerName = resolveAppLabel(ctrl.packageName)

        return MediaSnapshot(xState, vol, playerName, title, artist, positionSec, durationSec)
    }

    fun emitCurrent(force: Boolean = true) {
        val snap = currentSnapshot()
        val key = "${snap.state}|${snap.volumePercent}|${snap.title}|${snap.artist}"
        if (!force && key == lastEmittedKey) return
        lastEmittedKey = key
        onStateChanged(snap)
    }

    fun handleWatchControl(command: Int, requestedVolume: Int?) {
        // Ensure we have the freshest controller if permission was granted after start
        if (activeController == null) {
            try {
                bindBestController(mediaSessionManager.getActiveSessions(listenerComponent))
            } catch (_: Exception) {
            }
        }

        val ctrl = activeController
        when (command) {
            XiaomiProto.MEDIA_CMD_PLAY -> {
                if (ctrl != null) ctrl.transportControls.play() else dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            }
            XiaomiProto.MEDIA_CMD_PAUSE -> {
                if (ctrl != null) ctrl.transportControls.pause() else dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
            }
            XiaomiProto.MEDIA_CMD_STOP -> {
                if (ctrl != null) ctrl.transportControls.stop() else dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_STOP)
            }
            XiaomiProto.MEDIA_CMD_PREV -> {
                if (ctrl != null) ctrl.transportControls.skipToPrevious() else dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            }
            XiaomiProto.MEDIA_CMD_NEXT -> {
                if (ctrl != null) ctrl.transportControls.skipToNext() else dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            }
            XiaomiProto.MEDIA_CMD_ADJUST_VOLUME -> {
                val targetPct = requestedVolume ?: return
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val targetVol = ((targetPct.coerceIn(0, 100) * maxVol) / 100.0).toInt().coerceIn(0, maxVol)
                val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (targetVol != curVol) {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                } else if (targetPct > currentVolumePercent()) {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                } else {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
                }
            }
        }
        mainHandler.postDelayed({ emitCurrent(force = true) }, 250L)
    }

    private fun dispatchMediaKey(keyCode: Int) {
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun currentVolumePercent(): Int {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return ((cur * 100) / max).coerceIn(0, 100)
    }

    private fun bindBestController(controllers: List<MediaController>) {
        val best = controllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers.firstOrNull()

        if (best?.sessionToken == activeController?.sessionToken) return
        unbindController()
        activeController = best
        best?.registerCallback(controllerCallback, mainHandler)
    }

    private fun unbindController() {
        try {
            activeController?.unregisterCallback(controllerCallback)
        } catch (_: Exception) {
        }
        activeController = null
        lastRawPbState = PlaybackState.STATE_NONE
    }

    private fun resolveAppLabel(pkg: String): String =
        appLabelCache.getOrPut(pkg) {
            try {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) {
                pkg
            }
        }
}
