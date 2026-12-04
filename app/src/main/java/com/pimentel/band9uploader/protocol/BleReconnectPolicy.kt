package com.pimentel.band9uploader.protocol

/**
 * Pure, deterministic BLE reconnection and error-classification state machine.
 *
 * Battery & stability invariants:
 * - Auth errors and user disconnects ALWAYS hard-stop (never retry invalid keys).
 * - Transient RF drops while in range (e.g. GATT 8/19/133 while band is on wrist) get at most
 *   [MAX_FAST_RETRIES] bounded fast retries (`autoConnect = false`), then drop to hardware-only
 *   passive `autoConnect = true` (0% CPU in Doze, zero WakeLocks, zero AlarmManager loops).
 * - When Android 16 CompanionDeviceManager reports the band is out of range, idle GATT is closed
 *   completely so the OS Bluetooth stack wakes us only when the band physically returns.
 */
class BleReconnectPolicy(
    private val maxFastRetries: Int = MAX_FAST_RETRIES,
) {
    companion object {
        const val MAX_FAST_RETRIES = 2
        const val FAST_RETRY_1_MS = 1_500L
        const val FAST_RETRY_2_MS = 4_000L
        const val PASSIVE_DELAY_MS = 2_500L

        fun describeGattStatus(status: Int): String = when (status) {
            0 -> "OK (0)"
            8 -> "Link timeout (8)"
            19 -> "Pulseira encerrou conexão (19)"
            22 -> "Android encerrou conexão (22)"
            34 -> "LMP timeout (34)"
            62 -> "Falha ao estabelecer link (62)"
            133 -> "GATT_ERROR pilha BLE (133)"
            257 -> "GATT_FAILURE (257)"
            else -> "status=$status"
        }
    }

    enum class DisconnectReason {
        USER_REQUESTED,
        AUTH_REJECTED,
        BLUETOOTH_OFF,
        COMPANION_OUT_OF_RANGE,
        TRANSIENT_RADIO_DROP,
    }

    sealed class Action {
        data object Stop : Action()
        data object WaitForBluetooth : Action()
        data object WaitForCompanionPresence : Action()
        data class ConnectFast(val delayMs: Long, val attempt: Int) : Action()
        data class ConnectPassive(val delayMs: Long) : Action()
    }

    var consecutiveFastFailures: Int = 0
        private set
    var bandReportedOutOfRange: Boolean = false
        private set

    fun onExplicitConnect() {
        consecutiveFastFailures = 0
        bandReportedOutOfRange = false
    }

    fun onAuthenticated() {
        consecutiveFastFailures = 0
        bandReportedOutOfRange = false
    }

    fun onCompanionAppeared() {
        consecutiveFastFailures = 0
        bandReportedOutOfRange = false
    }

    fun onCompanionDisappeared() {
        bandReportedOutOfRange = true
    }

    fun decideNextAction(
        reason: DisconnectReason,
        keepReconnecting: Boolean,
        companionOsManaged: Boolean,
    ): Action {
        if (!keepReconnecting) return Action.Stop

        return when (reason) {
            DisconnectReason.USER_REQUESTED,
            DisconnectReason.AUTH_REJECTED -> Action.Stop

            DisconnectReason.BLUETOOTH_OFF -> Action.WaitForBluetooth

            DisconnectReason.COMPANION_OUT_OF_RANGE -> {
                bandReportedOutOfRange = true
                consecutiveFastFailures = 0
                if (companionOsManaged) Action.WaitForCompanionPresence
                else Action.ConnectPassive(PASSIVE_DELAY_MS)
            }

            DisconnectReason.TRANSIENT_RADIO_DROP -> {
                // If Companion OS already confirmed the band physically left BLE range,
                // don't waste radio retrying — sleep until EVENT_BLE_APPEARED arrives.
                if (companionOsManaged && bandReportedOutOfRange) {
                    consecutiveFastFailures = 0
                    Action.WaitForCompanionPresence
                } else if (consecutiveFastFailures < maxFastRetries) {
                    consecutiveFastFailures++
                    val delay = if (consecutiveFastFailures == 1) FAST_RETRY_1_MS else FAST_RETRY_2_MS
                    Action.ConnectFast(delayMs = delay, attempt = consecutiveFastFailures)
                } else {
                    // Exhausted quick recoveries — hand off to pure hardware passive reconnect
                    // (or Companion OS presence if out of range). Zero loops, zero wakeups.
                    if (companionOsManaged && bandReportedOutOfRange) {
                        Action.WaitForCompanionPresence
                    } else {
                        Action.ConnectPassive(PASSIVE_DELAY_MS)
                    }
                }
            }
        }
    }
}
