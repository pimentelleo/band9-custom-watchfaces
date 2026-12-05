package com.pimentel.band9uploader.protocol

/**
 * Pure, deterministic BLE reconnection and error-classification state machine.
 *
 * Battery & stability invariants:
 * - Auth errors and user disconnects ALWAYS hard-stop (never retry invalid keys).
 * - Transient RF drops (e.g. GATT 8/19/133 while band is on wrist) get at most
 *   [MAX_FAST_RETRIES] bounded fast retries (`autoConnect = false`), then drop to hardware-only
 *   passive `autoConnect = true` (Bluetooth controller Filter Accept List: 0% CPU in Doze,
 *   zero WakeLocks, zero AlarmManager loops).
 * - Even when Android 16 CompanionDeviceManager reports `EVENT_BLE_DISAPPEARED` (which also
 *   fires normally when a connected BLE device stops advertising, or can miss a subsequent
 *   `EVENT_BLE_APPEARED` on Xiaomi Band 9), we NEVER drop hardware `autoConnect = true`!
 *   Companion OS presence acts as an additional wake-up accelerator, never a single point of failure.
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
        @Suppress("UNUSED_PARAMETER") companionOsManaged: Boolean = false,
    ): Action {
        if (!keepReconnecting) return Action.Stop

        return when (reason) {
            DisconnectReason.USER_REQUESTED,
            DisconnectReason.AUTH_REJECTED -> Action.Stop

            DisconnectReason.BLUETOOTH_OFF -> Action.WaitForBluetooth

            DisconnectReason.COMPANION_OUT_OF_RANGE -> {
                bandReportedOutOfRange = true
                consecutiveFastFailures = 0
                // Skip active retries when Companion OS says out of range, and immediately arm
                // pure hardware passive autoConnect=true (0% CPU in Doze, guaranteed reconnect!).
                Action.ConnectPassive(PASSIVE_DELAY_MS)
            }

            DisconnectReason.TRANSIENT_RADIO_DROP -> {
                if (bandReportedOutOfRange) {
                    consecutiveFastFailures = 0
                    Action.ConnectPassive(PASSIVE_DELAY_MS)
                } else if (consecutiveFastFailures < maxFastRetries) {
                    consecutiveFastFailures++
                    val delay = if (consecutiveFastFailures == 1) FAST_RETRY_1_MS else FAST_RETRY_2_MS
                    Action.ConnectFast(delayMs = delay, attempt = consecutiveFastFailures)
                } else {
                    // Exhausted quick recoveries — hand off to pure hardware passive autoConnect=true.
                    Action.ConnectPassive(PASSIVE_DELAY_MS)
                }
            }
        }
    }
}
