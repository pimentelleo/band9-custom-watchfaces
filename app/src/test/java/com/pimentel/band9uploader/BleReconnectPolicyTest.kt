package com.pimentel.band9uploader

import com.pimentel.band9uploader.protocol.BleReconnectPolicy
import com.pimentel.band9uploader.protocol.BleReconnectPolicy.Action
import com.pimentel.band9uploader.protocol.BleReconnectPolicy.DisconnectReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleReconnectPolicyTest {

    @Test
    fun transientDropInRangeDoesBoundedFastRetriesThenPassiveHardwareReconnect() {
        val policy = BleReconnectPolicy(maxFastRetries = 2)

        // Even with Companion OS associated, an in-range RF glitch (status 8/133 while band is on wrist)
        // must recover quickly instead of waiting forever for BLE_APPEARED.
        val a1 = policy.decideNextAction(DisconnectReason.TRANSIENT_RADIO_DROP, keepReconnecting = true, companionOsManaged = true)
        assertEquals(Action.ConnectFast(BleReconnectPolicy.FAST_RETRY_1_MS, attempt = 1), a1)

        val a2 = policy.decideNextAction(DisconnectReason.TRANSIENT_RADIO_DROP, keepReconnecting = true, companionOsManaged = true)
        assertEquals(Action.ConnectFast(BleReconnectPolicy.FAST_RETRY_2_MS, attempt = 2), a2)

        // Third consecutive failure switches to pure hardware passive autoConnect=true (zero retry loop!)
        val a3 = policy.decideNextAction(DisconnectReason.TRANSIENT_RADIO_DROP, keepReconnecting = true, companionOsManaged = true)
        assertEquals(Action.ConnectPassive(BleReconnectPolicy.PASSIVE_DELAY_MS), a3)
    }

    @Test
    fun companionOutOfRangeKeepsHardwarePassiveAutoConnectInsteadOfDroppingGatt() {
        val policy = BleReconnectPolicy()

        val outAction = policy.decideNextAction(
            DisconnectReason.COMPANION_OUT_OF_RANGE,
            keepReconnecting = true,
            companionOsManaged = true,
        )
        // Must always fall back to hardware autoConnect=true so Android 16 CDM misses never strand the band
        assertEquals(Action.ConnectPassive(BleReconnectPolicy.PASSIVE_DELAY_MS), outAction)
        assertTrue(policy.bandReportedOutOfRange)

        // A late transient drop while out of range also goes straight to passive hardware autoConnect=true
        val lateDrop = policy.decideNextAction(
            DisconnectReason.TRANSIENT_RADIO_DROP,
            keepReconnecting = true,
            companionOsManaged = true,
        )
        assertEquals(Action.ConnectPassive(BleReconnectPolicy.PASSIVE_DELAY_MS), lateDrop)

        // When Companion OS reports BLE_APPEARED again, state resets cleanly for fast retries
        policy.onCompanionAppeared()
        assertFalse(policy.bandReportedOutOfRange)
        assertEquals(0, policy.consecutiveFastFailures)
    }

    @Test
    fun authRejectionAndUserDisconnectNeverRetry() {
        val policy = BleReconnectPolicy()

        assertEquals(
            Action.Stop,
            policy.decideNextAction(DisconnectReason.AUTH_REJECTED, keepReconnecting = true, companionOsManaged = true),
        )
        assertEquals(
            Action.Stop,
            policy.decideNextAction(DisconnectReason.USER_REQUESTED, keepReconnecting = true, companionOsManaged = false),
        )
        assertEquals(
            Action.Stop,
            policy.decideNextAction(DisconnectReason.TRANSIENT_RADIO_DROP, keepReconnecting = false, companionOsManaged = false),
        )
    }

    @Test
    fun bluetoothOffWaitsPassivelyAndAuthSuccessResetsBackoffCounter() {
        val policy = BleReconnectPolicy()

        assertEquals(
            Action.WaitForBluetooth,
            policy.decideNextAction(DisconnectReason.BLUETOOTH_OFF, keepReconnecting = true, companionOsManaged = true),
        )

        policy.decideNextAction(DisconnectReason.TRANSIENT_RADIO_DROP, keepReconnecting = true, companionOsManaged = false)
        assertEquals(1, policy.consecutiveFastFailures)

        policy.onAuthenticated()
        assertEquals(0, policy.consecutiveFastFailures)
        val fresh = policy.decideNextAction(DisconnectReason.TRANSIENT_RADIO_DROP, keepReconnecting = true, companionOsManaged = false)
        assertEquals(Action.ConnectFast(BleReconnectPolicy.FAST_RETRY_1_MS, attempt = 1), fresh)
    }
}
