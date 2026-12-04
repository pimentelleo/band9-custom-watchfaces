package com.pimentel.band9uploader.features

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.VibratorManager

/**
 * Rings and vibrates the phone when the user triggers "Find Phone" from the Band 9 Active.
 * Uses Android 13+ VibratorManager directly; auto-stops after 20 seconds.
 */
class PhoneFinder(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private val autoStop = Runnable { stop() }

    private fun vibrator() = context.getSystemService(VibratorManager::class.java)?.defaultVibrator

    fun start() {
        stop()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val rt = RingtoneManager.getRingtone(context, uri)
            rt.isLooping = true
            rt.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            rt.play()
            ringtone = rt
        } catch (_: Exception) {
        }

        try {
            vibrator()?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 300), 0))
        } catch (_: Exception) {
        }

        mainHandler.postDelayed(autoStop, 20_000L)
    }

    fun stop() {
        mainHandler.removeCallbacks(autoStop)
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
        try {
            vibrator()?.cancel()
        } catch (_: Exception) {
        }
    }
}
