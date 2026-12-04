package com.pimentel.band9uploader.features

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * Modern Android 13–16 call monitor using TelephonyCallback.CallStateListener
 * paired with lightweight caller-number resolution + TelecomManager reject/silence.
 */
class CallMonitor(
    private val context: Context,
    private val onIncomingCall: (callerName: String, number: String) -> Unit,
    private val onCallEnded: () -> Unit,
    private val onLog: (String) -> Unit,
) {
    private val telephonyManager = context.getSystemService(TelephonyManager::class.java)
    private var started = false
    private var ringingActive = false
    private var notifiedNumberForCurrentRing = false

    private val callStateCallback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) {
            when (state) {
                TelephonyManager.CALL_STATE_RINGING -> {
                    ringingActive = true
                    notifiedNumberForCurrentRing = false
                }
                TelephonyManager.CALL_STATE_OFFHOOK, TelephonyManager.CALL_STATE_IDLE -> {
                    if (ringingActive) {
                        ringingActive = false
                        notifiedNumberForCurrentRing = false
                        onCallEnded()
                    }
                }
            }
        }
    }

    // Receives incoming caller number when READ_CALL_LOG is granted
    private val numberReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
            if (intent.getStringExtra(TelephonyManager.EXTRA_STATE) != TelephonyManager.EXTRA_STATE_RINGING) return
            @Suppress("DEPRECATION")
            val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty()
            if (notifiedNumberForCurrentRing && number.isBlank()) return
            notifiedNumberForCurrentRing = true
            ringingActive = true
            val name = if (number.isNotBlank()) lookupContactName(number) else ""
            onIncomingCall(name.ifBlank { number.ifBlank { "Chamada recebida" } }, number)
        }
    }

    fun start() {
        if (started) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        try {
            telephonyManager?.registerTelephonyCallback(context.mainExecutor, callStateCallback)
            ContextCompat.registerReceiver(
                context,
                numberReceiver,
                IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
            started = true
        } catch (e: Exception) {
            onLog("Aviso CallMonitor: ${e.message}")
        }
    }

    fun stop() {
        if (!started) return
        started = false
        ringingActive = false
        notifiedNumberForCurrentRing = false
        try {
            telephonyManager?.unregisterTelephonyCallback(callStateCallback)
        } catch (_: Exception) {
        }
        try {
            context.unregisterReceiver(numberReceiver)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun handleWatchCallAction(reject: Boolean) {
        val tm = context.getSystemService(TelecomManager::class.java) ?: return
        try {
            if (reject) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                    @Suppress("DEPRECATION")
                    tm.endCall()
                    onLog("Chamada rejeitada a partir da pulseira.")
                } else {
                    onLog("Conceda permissão de chamadas (ANSWER_PHONE_CALLS) para rejeitar pela pulseira.")
                }
            } else {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                    tm.silenceRinger()
                    onLog("Toque silenciado a partir da pulseira.")
                }
            }
        } catch (e: Exception) {
            onLog("Aviso controle de chamada: ${e.message}")
        }
    }

    private fun lookupContactName(number: String): String {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return ""
        }
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) ?: "" else ""
            } ?: ""
        } catch (_: Exception) {
            ""
        }
    }
}
