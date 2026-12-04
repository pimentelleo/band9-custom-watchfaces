package com.pimentel.band9uploader.features

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * 100% event-driven incoming call monitor + reject/silence handler from the Band 9 Active.
 * Registered dynamically only while Band9CompanionService is active — zero idle overhead.
 */
class CallMonitor(
    private val context: Context,
    private val onIncomingCall: (callerName: String, number: String) -> Unit,
    private val onCallEnded: () -> Unit,
    private val onLog: (String) -> Unit,
) {
    private var registered = false
    private var ringingActive = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
            val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
            when (state) {
                TelephonyManager.EXTRA_STATE_RINGING -> {
                    @Suppress("DEPRECATION")
                    val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER) ?: ""
                    val name = if (number.isNotBlank()) lookupContactName(number) else ""
                    ringingActive = true
                    onIncomingCall(name.ifBlank { number.ifBlank { "Chamada recebida" } }, number)
                }
                TelephonyManager.EXTRA_STATE_OFFHOOK, TelephonyManager.EXTRA_STATE_IDLE -> {
                    if (ringingActive) {
                        ringingActive = false
                        onCallEnded()
                    }
                }
            }
        }
    }

    fun start() {
        if (registered) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        registered = true
    }

    fun stop() {
        if (!registered) return
        registered = false
        ringingActive = false
        try {
            context.unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun handleWatchCallAction(reject: Boolean) {
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return
        try {
            if (reject) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
                ) {
                    @Suppress("DEPRECATION")
                    tm.endCall()
                    onLog("Chamada rejeitada a partir da pulseira.")
                } else {
                    onLog("Conceda permissão de chamadas (ANSWER_PHONE_CALLS) para rejeitar pela pulseira.")
                }
            } else {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.MODIFY_PHONE_STATE) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
                ) {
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
