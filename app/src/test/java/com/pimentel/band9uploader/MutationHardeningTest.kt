package com.pimentel.band9uploader

import com.pimentel.band9uploader.features.GoogleMapsNavigationParser
import com.pimentel.band9uploader.features.NotificationKeywords
import com.pimentel.band9uploader.features.NotificationSchedule
import com.pimentel.band9uploader.features.PcBridgeClient
import com.pimentel.band9uploader.features.TotpVault
import com.pimentel.band9uploader.features.VoipCallMuteParser
import com.pimentel.band9uploader.features.WatchfaceRotation
import com.pimentel.band9uploader.n69.N69Watchface
import com.pimentel.band9uploader.protocol.AesCcm
import com.pimentel.band9uploader.protocol.BleReconnectPolicy
import com.pimentel.band9uploader.protocol.XiaomiCrypto
import com.pimentel.band9uploader.protocol.XiaomiEmojiMapper
import com.pimentel.band9uploader.protocol.XiaomiPacketV2
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * Targeted boundary, security, and error-path unit tests designed to kill real bytecode
 * mutants in pure-JVM cryptographic, BLE framing, 2FA, navigation, scheduling, and N69 logic.
 */
class MutationHardeningTest {

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // =========================================================================
    // 1. AesCcm — authentication tag forgery, key/nonce/tag/block boundaries
    // =========================================================================

    @Test
    fun aesCcmDetectsTamperedTagCiphertextAndWrongKey() {
        val key = ByteArray(16) { (it * 7 + 3).toByte() }
        val wrongKey = key.copyOf().also { it[15] = (it[15].toInt() xor 0x01).toByte() }
        val nonce = ByteArray(12) { (0x50 + it).toByte() }
        val plain = ByteArray(37) { (it * 13).toByte() } // spans 3 AES blocks (16 + 16 + 5)

        val enc = AesCcm.encrypt(key, nonce, plain, tagLengthBytes = 8)
        assertEquals(plain.size + 8, enc.size)
        assertArrayEquals(plain, AesCcm.decrypt(key, nonce, enc, tagLengthBytes = 8))

        // Flip every byte of the authentication tag -> MUST fail auth
        for (i in 0 until 8) {
            val badTag = enc.copyOf()
            badTag[plain.size + i] = (badTag[plain.size + i].toInt() xor 0x01).toByte()
            assertThrowsIllegalArgument { AesCcm.decrypt(key, nonce, badTag, tagLengthBytes = 8) }
        }

        // Flip ciphertext byte -> MUST fail auth
        val badCt = enc.copyOf()
        badCt[0] = (badCt[0].toInt() xor 0x80).toByte()
        assertThrowsIllegalArgument { AesCcm.decrypt(key, nonce, badCt, tagLengthBytes = 8) }

        // Wrong key -> MUST fail auth
        assertThrowsIllegalArgument { AesCcm.decrypt(wrongKey, nonce, enc, tagLengthBytes = 8) }

        // Ciphertext shorter than tag -> MUST reject; exact tag-length (empty plaintext) -> MUST succeed
        val emptyEnc = AesCcm.encrypt(key, nonce, ByteArray(0), tagLengthBytes = 4)
        assertEquals(4, emptyEnc.size)
        assertArrayEquals(ByteArray(0), AesCcm.decrypt(key, nonce, emptyEnc, tagLengthBytes = 4))
        assertThrowsIllegalArgument { AesCcm.decrypt(key, nonce, ByteArray(3), tagLengthBytes = 4) }
    }

    @Test
    fun aesCcmValidatesKeyNonceTagAndExactBlockBoundaries() {
        val key = ByteArray(16) { it.toByte() }
        val exactBlock = ByteArray(16) { (0xF0 - it).toByte() }

        // Boundary valid nonce lengths: 7 and 13 bytes
        for (nonceLen in intArrayOf(7, 13)) {
            val nonce = ByteArray(nonceLen) { (it + 1).toByte() }
            val enc = AesCcm.encrypt(key, nonce, exactBlock, tagLengthBytes = 16)
            assertEquals(32, enc.size)
            assertArrayEquals(exactBlock, AesCcm.decrypt(key, nonce, enc, tagLengthBytes = 16))
        }

        // Invalid key sizes, nonce sizes, and odd/out-of-range tag lengths
        assertThrowsIllegalArgument { AesCcm.encrypt(ByteArray(15), ByteArray(12), exactBlock) }
        assertThrowsIllegalArgument { AesCcm.encrypt(ByteArray(17), ByteArray(12), exactBlock) }
        assertThrowsIllegalArgument { AesCcm.encrypt(key, ByteArray(6), exactBlock) }
        assertThrowsIllegalArgument { AesCcm.encrypt(key, ByteArray(14), exactBlock) }
        assertThrowsIllegalArgument { AesCcm.encrypt(key, ByteArray(12), exactBlock, tagLengthBytes = 3) }
        assertThrowsIllegalArgument { AesCcm.encrypt(key, ByteArray(12), exactBlock, tagLengthBytes = 5) }
    }

    // =========================================================================
    // 2. XiaomiCrypto — HKDF session keys, HMAC, AES-CTR, MD5, CRC32, AuthKey
    // =========================================================================

    @Test
    fun xiaomiCryptoValidatesAuthKeyDerivesDeterministicKeysAndVerifiesSignatures() {
        val k1 = XiaomiCrypto.parseAuthKey("  0x00112233 44556677 8899AABB CCDDEEFF  ")
        val k2 = XiaomiCrypto.parseAuthKey("0X00112233445566778899aabbccddeeff")
        assertArrayEquals(k1, k2)
        assertEquals(16, k1.size)
        assertEquals(0x00.toByte(), k1[0])
        assertEquals(0xFF.toByte(), k1[15])

        assertThrowsIllegalArgument { XiaomiCrypto.parseAuthKey("001122") }
        assertThrowsIllegalArgument { XiaomiCrypto.parseAuthKey("00112233445566778899aabbccddeeff00") }
        assertThrowsIllegalArgument { XiaomiCrypto.parseAuthKey("00112233445566778899aabbccddeefg") }

        val r1 = XiaomiCrypto.randomNonce16()
        val r2 = XiaomiCrypto.randomNonce16()
        assertEquals(16, r1.size)
        assertFalse(r1.contentEquals(r2))

        val phoneNonce = ByteArray(16) { (it + 1).toByte() }
        val watchNonce = ByteArray(16) { (0x80 + it).toByte() }
        val keys = XiaomiCrypto.deriveSessionKeys(k1, phoneNonce, watchNonce)
        assertEquals(16, keys.decryptionKey.size)
        assertEquals(16, keys.encryptionKey.size)
        assertEquals(4, keys.decryptionNonce.size)
        assertEquals(4, keys.encryptionNonce.size)
        assertFalse(keys.decryptionKey.contentEquals(keys.encryptionKey))
        assertFalse(keys.decryptionNonce.contentEquals(keys.encryptionNonce))
        // Nonces must be derived from block 2 of HKDF (not zeroed!)
        assertTrue(keys.decryptionNonce.any { it != 0.toByte() })
        assertTrue(keys.encryptionNonce.any { it != 0.toByte() })

        // Verify HKDF changes when secret or nonces change
        val altKeys = XiaomiCrypto.deriveSessionKeys(k1, watchNonce, phoneNonce)
        assertFalse(keys.encryptionKey.contentEquals(altKeys.encryptionKey))

        // Watch HMAC & AppSign verification
        val validWatchHmac = XiaomiCrypto.hmacSha256(keys.decryptionKey, watchNonce + phoneNonce)
        assertTrue(XiaomiCrypto.verifyWatchHmac(keys, watchNonce, phoneNonce, validWatchHmac))
        val badHmac = validWatchHmac.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        assertFalse(XiaomiCrypto.verifyWatchHmac(keys, watchNonce, phoneNonce, badHmac))

        val appSign = XiaomiCrypto.computeAppSign(keys, phoneNonce, watchNonce)
        assertArrayEquals(XiaomiCrypto.hmacSha256(keys.encryptionKey, phoneNonce + watchNonce), appSign)

        // CompanionDevice AES-CCM encryption round-trip with exact 12-byte nonce
        val companionProto = byteArrayOf(0x08, 0x01, 0x10, 0x02, 0x22, 0x03, 0x41, 0x42, 0x43)
        val encComp = XiaomiCrypto.encryptCompanionDevice(keys, companionProto)
        val expectedNonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .put(keys.encryptionNonce).putInt(0).putInt(0).array()
        assertArrayEquals(companionProto, AesCcm.decrypt(keys.encryptionKey, expectedNonce, encComp, tagLengthBytes = 4))

        // AES-128-CTR encryptV2 / decryptV2 round-trip (symmetric key swap)
        val flipped = keys.copy(decryptionKey = keys.encryptionKey)
        val ct = XiaomiCrypto.encryptV2(keys, companionProto)
        assertFalse(ct.contentEquals(companionProto))
        assertArrayEquals(companionProto, XiaomiCrypto.decryptV2(flipped, ct))

        // Standard RFC / IEEE test vectors for MD5, CRC32, and toHex
        assertEquals("900150983cd24fb0d6963f7d28e17f72", XiaomiCrypto.toHex(XiaomiCrypto.md5("abc".toByteArray())))
        assertEquals("0011...", XiaomiCrypto.toHex(byteArrayOf(0x00, 0x11, 0x22, 0x33), limit = 2))
        assertEquals("00112233", XiaomiCrypto.toHex(byteArrayOf(0x00, 0x11, 0x22, 0x33), limit = 4))
        assertEquals(0xCBF43926.toInt(), XiaomiCrypto.crc32("123456789".toByteArray(Charsets.US_ASCII)))
    }

    // =========================================================================
    // 3. XiaomiPacketV2 — ACK/NACK/SessionConfig/Plaintext/BadCRC/Resync/Reset
    // =========================================================================

    @Test
    fun packetV2HandlesAllFrameTypesBadCrcResyncAndReset() {
        val decoder = XiaomiPacketV2.StreamDecoder()

        // 1. SessionStartRequest encodes TLVs: opCode=1, maxPacketSize=64512, txWin=32
        val sessFrame = XiaomiPacketV2.encodeSessionStartRequest(seq = 5)
        val ackFrame = XiaomiPacketV2.encodeAck(seq = 9)
        val nackFrame = XiaomiPacketV2.encodeFrame(XiaomiPacketV2.TYPE_NACK, seq = 11, payload = ByteArray(0))
        val plainDataFrame = XiaomiPacketV2.encodeDataPacket(
            seq = 12,
            channel = XiaomiPacketV2.CHANNEL_DATA,
            encrypted = false,
            payload = byteArrayOf(1, 2, 3, 4),
            keys = null,
        )

        // Single-byte 0xA5 false preamble followed by non-0xA5 junk must resync cleanly!
        val falsePreamble = byteArrayOf(0xA5.toByte(), 0x11, 0x22)
        // Corrupted CRC frame must be dropped without losing the next valid frame!
        val badCrcFrame = XiaomiPacketV2.encodeAck(seq = 77).also { it[6] = (it[6].toInt() xor 0xFF).toByte() }
        // Malformed empty SessionConfig, 1-byte Data, and unknown packet type must be ignored cleanly
        val emptySess = XiaomiPacketV2.encodeFrame(XiaomiPacketV2.TYPE_SESSION_CONFIG, seq = 1, payload = ByteArray(0))
        val shortData = XiaomiPacketV2.encodeFrame(XiaomiPacketV2.TYPE_DATA, seq = 2, payload = byteArrayOf(0x01))
        val unknownType = XiaomiPacketV2.encodeFrame(9, seq = 3, payload = byteArrayOf(0x01, 0x02))

        val combined = falsePreamble + sessFrame + badCrcFrame + ackFrame + nackFrame +
            emptySess + shortData + unknownType + plainDataFrame
        val decoded = decoder.appendAndDrain(combined)

        assertEquals(4, decoded.size)
        val sess = decoded[0] as XiaomiPacketV2.Packet.SessionConfig
        assertEquals(5, sess.seq)
        assertEquals(XiaomiPacketV2.SESSION_OPCODE_START_REQ, sess.opCode)
        assertEquals(64512, sess.maxPacketSize)
        assertEquals(32, sess.txWin)

        val ack = decoded[1] as XiaomiPacketV2.Packet.Ack
        assertEquals(9, ack.seq)

        val nack = decoded[2] as XiaomiPacketV2.Packet.Nack
        assertEquals(11, nack.seq)

        val data = decoded[3] as XiaomiPacketV2.Packet.Data
        assertEquals(12, data.seq)
        assertEquals(XiaomiPacketV2.CHANNEL_DATA, data.channel)
        assertEquals(XiaomiPacketV2.DATA_OPCODE_PLAINTEXT, data.opCode)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), data.decryptedPayload(null))

        // Encrypted packet without session keys must throw
        assertThrowsIllegalArgument {
            XiaomiPacketV2.encodeDataPacket(1, 1, encrypted = true, payload = byteArrayOf(1), keys = null)
        }
        val encPkt = XiaomiPacketV2.Packet.Data(1, 1, XiaomiPacketV2.DATA_OPCODE_ENCRYPTED, byteArrayOf(1, 2))
        assertThrowsIllegalArgument { encPkt.decryptedPayload(null) }

        // Truncated TLV inside SessionConfig stops cleanly without throwing
        val truncTlv = XiaomiPacketV2.encodeFrame(
            XiaomiPacketV2.TYPE_SESSION_CONFIG, 4,
            byteArrayOf(0x02, 0x02, 0x05, 0x00, 0x01), // claims 5-byte value, only 1 byte present
        )
        val truncList = decoder.appendAndDrain(truncTlv)
        assertEquals(1, truncList.size)
        assertNull((truncList[0] as XiaomiPacketV2.Packet.SessionConfig).maxPacketSize)

        // Partial frame buffered then cleared via reset() produces no stale packet
        assertTrue(decoder.appendAndDrain(ackFrame.copyOfRange(0, 4)).isEmpty())
        decoder.reset()
        assertEquals(1, decoder.appendAndDrain(ackFrame).size)
    }

    // =========================================================================
    // 4. BleReconnectPolicy — GATT descriptions & state resets
    // =========================================================================

    @Test
    fun bleReconnectPolicyDescribesAllGattStatusesAndResetsState() {
        assertEquals("OK (0)", BleReconnectPolicy.describeGattStatus(0))
        assertTrue(BleReconnectPolicy.describeGattStatus(8).contains("8"))
        assertTrue(BleReconnectPolicy.describeGattStatus(19).contains("19"))
        assertTrue(BleReconnectPolicy.describeGattStatus(22).contains("22"))
        assertTrue(BleReconnectPolicy.describeGattStatus(34).contains("34"))
        assertTrue(BleReconnectPolicy.describeGattStatus(62).contains("62"))
        assertTrue(BleReconnectPolicy.describeGattStatus(133).contains("133"))
        assertTrue(BleReconnectPolicy.describeGattStatus(257).contains("257"))
        assertEquals("status=99", BleReconnectPolicy.describeGattStatus(99))

        val policy = BleReconnectPolicy(maxFastRetries = 1)
        policy.onCompanionDisappeared()
        assertTrue(policy.bandReportedOutOfRange)
        policy.onExplicitConnect()
        assertFalse(policy.bandReportedOutOfRange)
        assertEquals(0, policy.consecutiveFastFailures)

        // With maxFastRetries=1: first transient drop is ConnectFast, second is ConnectPassive
        assertEquals(
            BleReconnectPolicy.Action.ConnectFast(BleReconnectPolicy.FAST_RETRY_1_MS, attempt = 1),
            policy.decideNextAction(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP, true),
        )
        assertEquals(
            BleReconnectPolicy.Action.ConnectPassive(BleReconnectPolicy.PASSIVE_DELAY_MS),
            policy.decideNextAction(BleReconnectPolicy.DisconnectReason.TRANSIENT_RADIO_DROP, true),
        )

        // onAuthenticated clears out-of-range flag too
        policy.onCompanionDisappeared()
        policy.onAuthenticated()
        assertFalse(policy.bandReportedOutOfRange)
    }

    // =========================================================================
    // 5. TotpVault — Base32 boundaries, otpauth:// URI errors, >64B RFC 2104 keys
    // =========================================================================

    @Test
    fun totpVaultValidatesBase32BoundariesOtpAuthErrorsAndLongKeys() {
        // Boundary characters A, Z, a, z, 2, 7 + whitespace/hyphens/padding
        val decoded = TotpVault.decodeBase32("AZaz-27== \n\r\t")
        assertEquals(3, decoded.size)
        assertArrayEquals(byteArrayOf(0x06, 0x41.toByte(), 0x9D.toByte()), decoded)

        // Invalid Base32 chars ('0', '1', '8', '!'), empty, and too-short (1 char = 5 bits < 1 byte)
        assertThrowsIllegalArgument { TotpVault.decodeBase32("") }
        assertThrowsIllegalArgument { TotpVault.decodeBase32("   ---===") }
        assertThrowsIllegalArgument { TotpVault.decodeBase32("A") }
        assertThrowsIllegalArgument { TotpVault.decodeBase32("JBSWY3DP0") }
        assertThrowsIllegalArgument { TotpVault.decodeBase32("JBSWY3DP1") }
        assertThrowsIllegalArgument { TotpVault.decodeBase32("JBSWY3DP8") }
        assertThrowsIllegalArgument { TotpVault.decodeBase32("JBSWY3DP!") }

        // otpauth:// URI variants (SHA-256, 60s, no issuer param, no colon) & error rejections
        val accSha256 = TotpVault.parseOtpAuthUri(
            "otpauth://totp/Azure:leo@sou.cloud?secret=JBSWY3DPEHPK3PXP&algorithm=SHA-256&period=60&digits=6"
        )
        assertEquals("Azure", accSha256.issuer)
        assertEquals("leo@sou.cloud", accSha256.label)
        assertEquals(TotpVault.ALGO_SHA256, accSha256.algo)
        assertEquals(60, accSha256.period)
        assertEquals("Azure", accSha256.displayTitle())
        assertEquals("leo@sou.cloud", accSha256.displaySubtitle())

        val accNoColon = TotpVault.parseOtpAuthUri("otpauth://totp/OnlyName?secret=JBSWY3DPEHPK3PXP")
        assertEquals("OnlyName", accNoColon.issuer)
        assertEquals("", accNoColon.label)
        assertEquals("TOTP · 30s", accNoColon.displaySubtitle())

        val blankAcc = TotpVault.Account("1", "", "", "JBSWY3DPEHPK3PXP", TotpVault.ALGO_SHA256, 60)
        assertEquals("Conta 2FA", blankAcc.displayTitle())
        assertEquals("SHA-256 · 60s", blankAcc.displaySubtitle())

        assertThrowsIllegalArgument { TotpVault.parseOtpAuthUri("https://example.com") }
        assertThrowsIllegalArgument { TotpVault.parseOtpAuthUri("otpauth://totp") }
        assertThrowsIllegalArgument { TotpVault.parseOtpAuthUri("otpauth://hotp/Test?secret=JBSWY3DPEHPK3PXP") }
        assertThrowsIllegalArgument { TotpVault.parseOtpAuthUri("otpauth://totp/Test") }
        assertThrowsIllegalArgument { TotpVault.parseOtpAuthUri("otpauth://totp/Test?secret=JBSWY3DPEHPK3PXP&digits=8") }
        assertThrowsIllegalArgument { TotpVault.parseOtpAuthUri("otpauth://totp/Test?secret=JBSWY3DPEHPK3PXP&period=45") }
        assertThrowsIllegalArgument { TotpVault.parseOtpAuthUri("otpauth://totp/Test?secret=JBSWY3DPEHPK3PXP&algorithm=MD5") }

        // RFC 2104: keys > 64 bytes MUST be pre-hashed with SHA-1 (20B) or SHA-256 (32B)
        val longBase32 = "A".repeat(104) // 104 * 5 / 8 = 65 bytes (> 64)
        val longSha1 = TotpVault.Account("l1", "L1", "", longBase32, TotpVault.ALGO_SHA1, 30)
        val longSha256 = TotpVault.Account("l2", "L2", "", longBase32, TotpVault.ALGO_SHA256, 30)
        assertArrayEquals(MessageDigest.getInstance("SHA-1").digest(ByteArray(65)), longSha1.normalizedSecretForHmac())
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(ByteArray(65)), longSha256.normalizedSecretForHmac())

        // Exact 64-byte key must NOT be hashed
        val exact64 = TotpVault.Account("e64", "E", "", "A".repeat(103), TotpVault.ALGO_SHA1, 30) // 64 bytes
        assertEquals(64, exact64.normalizedSecretForHmac().size)

        // Helpers: remainingSeconds, formatCodeSpaced, looksLikeOtpAuthUri, extractUriFromSharedText, demo
        assertEquals(30, TotpVault.remainingSeconds(0L, 30))
        assertEquals(29, TotpVault.remainingSeconds(1L, 30))
        assertEquals(1, TotpVault.remainingSeconds(29L, 30))
        assertEquals(30, TotpVault.remainingSeconds(30L, 30))
        assertEquals(60, TotpVault.remainingSeconds(0L, 60))
        assertEquals(30, TotpVault.remainingSeconds(0L, 5)) // invalid period defaults to 30
        assertEquals("123 456", TotpVault.formatCodeSpaced("123456"))
        assertEquals("12345", TotpVault.formatCodeSpaced("12345"))
        assertTrue(TotpVault.looksLikeOtpAuthUri("  OTPAUTH://totp/x?secret=JBSWY3DP "))
        assertFalse(TotpVault.looksLikeOtpAuthUri("https://google.com"))
        assertEquals(
            "otpauth://totp/A?secret=JBSWY3DP",
            TotpVault.extractUriFromSharedText("Use: otpauth://totp/A?secret=JBSWY3DP agora"),
        )
        assertEquals(
            "otpauth://totp/A?secret=JBSWY3DP",
            TotpVault.extractUriFromSharedText("otpauth://totp/A?secret=JBSWY3DP"),
        )
        assertNull(TotpVault.extractUriFromSharedText("sem uri aqui"))
        assertEquals("287082", TotpVault.generateCode(TotpVault.createDemoAccount().decodedSecret(), 59L, 30, 0))

        // PIN validation & auto-lock normalization boundaries
        assertTrue(TotpVault.isValidPin(""))
        assertFalse(TotpVault.isValidPin("123"))
        assertTrue(TotpVault.isValidPin("1234"))
        assertTrue(TotpVault.isValidPin("12345678"))
        assertFalse(TotpVault.isValidPin("123456789"))
        assertFalse(TotpVault.isValidPin("12a4"))
        assertEquals(0, TotpVault.normalizeAutoLockSec(-5))
        assertEquals(0, TotpVault.normalizeAutoLockSec(0))
        assertEquals(60, TotpVault.normalizeAutoLockSec(60))
        assertEquals(3600, TotpVault.normalizeAutoLockSec(9999))
        assertEquals(16, TotpVault.generateRandomSalt16().size)

        // PBKDF2-HMAC-SHA256 + Encrypt-then-MAC roundtrip, tamper & wrong-PIN rejection
        val salt = ByteArray(16) { (it * 13 + 7).toByte() }
        val dk1 = TotpVault.pbkdf2HmacSha256("482917".toByteArray(Charsets.US_ASCII), salt, 8)
        val dk2 = TotpVault.pbkdf2HmacSha256("482918".toByteArray(Charsets.US_ASCII), salt, 8)
        assertEquals(32, dk1.size)
        assertFalse(dk1.contentEquals(dk2))
        assertThrowsIllegalArgument { TotpVault.pbkdf2HmacSha256(ByteArray(0), salt, 8) }
        assertThrowsIllegalArgument { TotpVault.pbkdf2HmacSha256("1234".toByteArray(), ByteArray(8), 8) }

        val plain544 = ByteArray(TotpVault.VAULT_PAYLOAD_BYTES) { ((it * 31 + 5) and 0xFF).toByte() }
        val enc = TotpVault.encryptVaultPayload(plain544, "482917", salt, accountCount = 2, autoLockSec = 120, kdfIterations = 16)
        assertEquals(TotpVault.VAULT_PAYLOAD_BYTES, enc.ciphertext.size)
        assertEquals(16, enc.authTag16.size)
        assertFalse(plain544.contentEquals(enc.ciphertext))
        val dec = TotpVault.decryptVaultPayload(enc.ciphertext, enc.authTag16, "482917", salt, accountCount = 2, autoLockSec = 120, kdfIterations = 16)
        assertNotNull(dec)
        assertTrue(plain544.contentEquals(dec!!))
        // Wrong PIN, tampered ciphertext, tampered tag, tampered AAD (count/autoLock/iters) must all fail!
        assertNull(TotpVault.decryptVaultPayload(enc.ciphertext, enc.authTag16, "482918", salt, 2, 120, 16))
        val badCt = enc.ciphertext.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertNull(TotpVault.decryptVaultPayload(badCt, enc.authTag16, "482917", salt, 2, 120, 16))
        val badTag = enc.authTag16.copyOf().also { it[15] = (it[15].toInt() xor 1).toByte() }
        assertNull(TotpVault.decryptVaultPayload(enc.ciphertext, badTag, "482917", salt, 2, 120, 16))
        assertNull(TotpVault.decryptVaultPayload(enc.ciphertext, enc.authTag16, "482917", salt, 3, 120, 16))
        assertNull(TotpVault.decryptVaultPayload(enc.ciphertext, enc.authTag16, "482917", salt, 2, 60, 16))
        assertNull(TotpVault.decryptVaultPayload(enc.ciphertext, enc.authTag16, "482917", salt, 2, 120, 32))
        assertNull(TotpVault.decryptVaultPayload(ByteArray(10), enc.authTag16, "482917", salt, 2, 120, 16))
        assertNull(TotpVault.decryptVaultPayload(enc.ciphertext, enc.authTag16, "", salt, 2, 120, 16))
        assertThrowsIllegalArgument { TotpVault.encryptVaultPayload(ByteArray(10), "482917", salt, 2, 120, 16) }
        assertThrowsIllegalArgument { TotpVault.encryptVaultPayload(plain544, "12", salt, 2, 120, 16) }
        assertThrowsIllegalArgument { TotpVault.encryptVaultPayload(plain544, "482917", ByteArray(4), 2, 120, 16) }
    }

    @Test
    fun totpVaultBase32AndQrMigrationParsing() {
        // encodeBase32 RFC 4648 known vectors + all remainder lengths (1..5 mod 5) round-trip
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", TotpVault.encodeBase32("12345678901234567890".toByteArray()))
        assertEquals("JBSWY3DPEE", TotpVault.encodeBase32("Hello!".toByteArray()))
        for (len in listOf(1, 2, 3, 4, 5, 7, 10, 20, 32)) {
            val raw = ByteArray(len) { ((it * 73 + 19) and 0xFF).toByte() }
            val b32 = TotpVault.encodeBase32(raw)
            assertTrue(TotpVault.decodeBase32(b32).contentEquals(raw))
        }
        assertThrowsIllegalArgument { TotpVault.encodeBase32(ByteArray(0)) }

        // Unified QR payload parser: standard otpauth://totp/... + rejection of non-2FA QR
        val single = TotpVault.parseQrCodePayload(
            "  otpauth://totp/GitHub:pimentelleo?secret=JBSWY3DPEHPK3PXP&issuer=GitHub  "
        )
        assertEquals(1, single.size)
        assertEquals("GitHub", single[0].issuer)
        assertEquals("pimentelleo", single[0].label)
        assertEquals("JBSWY3DPEHPK3PXP", single[0].secretBase32)
        assertThrowsIllegalArgument { TotpVault.parseQrCodePayload("https://github.com") }

        // Helpers to construct Google Authenticator MigrationPayload protobuf bytes
        fun writeVarint(out: java.io.ByteArrayOutputStream, v: Long) {
            var x = v
            while (true) {
                if ((x and 0x7FL.inv()) == 0L) {
                    out.write(x.toInt())
                    return
                }
                out.write(((x and 0x7FL) or 0x80L).toInt())
                x = x ushr 7
            }
        }
        fun writeBytesField(out: java.io.ByteArrayOutputStream, fieldNum: Int, data: ByteArray) {
            writeVarint(out, ((fieldNum shl 3) or 2).toLong())
            writeVarint(out, data.size.toLong())
            out.write(data)
        }
        fun writeVarintField(out: java.io.ByteArrayOutputStream, fieldNum: Int, v: Long) {
            writeVarint(out, ((fieldNum shl 3) or 0).toLong())
            writeVarint(out, v)
        }
        fun buildOtpEntry(
            secret: ByteArray,
            name: String = "",
            issuer: String = "",
            algo: Int = 1,
            digits: Int = 1,
            type: Int = 2,
            includeUnknownFields: Boolean = false,
        ): ByteArray {
            val b = java.io.ByteArrayOutputStream()
            if (secret.isNotEmpty()) writeBytesField(b, 1, secret)
            if (name.isNotEmpty()) writeBytesField(b, 2, name.toByteArray(Charsets.UTF_8))
            if (issuer.isNotEmpty()) writeBytesField(b, 3, issuer.toByteArray(Charsets.UTF_8))
            if (algo != 0) writeVarintField(b, 4, algo.toLong())
            if (digits != 0) writeVarintField(b, 5, digits.toLong())
            if (type != 0) writeVarintField(b, 6, type.toLong())
            if (includeUnknownFields) {
                writeVarintField(b, 7, 12345L) // counter (wire 0)
                writeVarint(b, ((8 shl 3) or 1).toLong()); b.write(ByteArray(8)) // 64-bit (wire 1)
                writeBytesField(b, 9, byteArrayOf(1, 2, 3)) // length-delimited (wire 2)
                writeVarint(b, ((10 shl 3) or 5).toLong()); b.write(ByteArray(4)) // 32-bit (wire 5)
            }
            return b.toByteArray()
        }

        val migBuf = java.io.ByteArrayOutputStream()
        // 1. GitHub SHA-1 with issuer prefix repeated in name -> must strip "GitHub:"
        writeBytesField(migBuf, 1, buildOtpEntry("12345678901234567890".toByteArray(), "GitHub:pimentelleo", "GitHub", 1, 1, 2, includeUnknownFields = true))
        // 2. Google SHA-256 with empty issuer and "Google:leo@gmail.com" in name -> split on ':'
        writeBytesField(migBuf, 1, buildOtpEntry("Hello!".toByteArray(), "Google:leo@gmail.com", "", 2, 0, 0))
        // 3. Bare name without colon, issuer empty, unspecified algo/digits/type -> defaults to SHA1/6/TOTP
        writeBytesField(migBuf, 1, buildOtpEntry("BareKey!".toByteArray(), "WorkVPN", "", 0, 0, 0))
        // 4. Issuer set, name without prefix -> keeps both issuer and name
        writeBytesField(migBuf, 1, buildOtpEntry("AnotherKey".toByteArray(), "leo@work.com", "Cloudflare", 1, 1, 2))
        // 5. Blank issuer and blank name -> falls back to "Conta 2FA"
        writeBytesField(migBuf, 1, buildOtpEntry("Fallback12".toByteArray(), "", "", 1, 1, 2))
        // Skipped entries: HOTP (type=1), 8-digit (digits=2), SHA-512 (algo=3), empty secret
        writeBytesField(migBuf, 1, buildOtpEntry("HotpSecret".toByteArray(), "Hotp", "Hotp", 1, 1, 1))
        writeBytesField(migBuf, 1, buildOtpEntry("EightDigit".toByteArray(), "Eight", "Eight", 1, 2, 2))
        writeBytesField(migBuf, 1, buildOtpEntry("Sha512Key!".toByteArray(), "S512", "S512", 3, 1, 2))
        writeBytesField(migBuf, 1, buildOtpEntry(ByteArray(0), "EmptySec", "EmptySec", 1, 1, 2))
        // Top-level MigrationPayload metadata fields (version=1, batch_size=1, batch_index=0, batch_id=99)
        writeVarintField(migBuf, 2, 1L)
        writeVarintField(migBuf, 3, 1L)
        writeVarintField(migBuf, 5, 99L)

        // Encode with unpadded URL-safe Base64 and raw '+'->' ' simulation to verify full normalization
        val b64 = java.util.Base64.getEncoder().withoutPadding().encodeToString(migBuf.toByteArray())
            .replace('+', ' ')
            .replace('/', '_')
        val migUri = "otpauth-migration://offline?foo=bar&data=$b64"
        assertTrue(TotpVault.looksLikeOtpAuthMigrationUri(migUri))
        assertFalse(TotpVault.looksLikeOtpAuthMigrationUri("otpauth://totp/x?secret=JBSWY3DP"))

        val imported = TotpVault.parseQrCodePayload(migUri)
        assertEquals(5, imported.size)
        assertEquals("GitHub", imported[0].issuer)
        assertEquals("pimentelleo", imported[0].label)
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", imported[0].secretBase32)
        assertEquals(TotpVault.ALGO_SHA1, imported[0].algo)
        assertEquals("287082", TotpVault.generateCode(imported[0].decodedSecret(), 59L, 30, imported[0].algo))

        assertEquals("Google", imported[1].issuer)
        assertEquals("leo@gmail.com", imported[1].label)
        assertEquals("JBSWY3DPEE", imported[1].secretBase32)
        assertEquals(TotpVault.ALGO_SHA256, imported[1].algo)

        assertEquals("WorkVPN", imported[2].issuer)
        assertEquals("", imported[2].label)

        assertEquals("Cloudflare", imported[3].issuer)
        assertEquals("leo@work.com", imported[3].label)

        assertEquals("Conta 2FA", imported[4].issuer)
        assertEquals("", imported[4].label)

        // Error cases for migration URI
        assertThrowsIllegalArgument { TotpVault.parseGoogleAuthMigrationUri("https://example.com") }
        assertThrowsIllegalArgument { TotpVault.parseGoogleAuthMigrationUri("otpauth-migration://offline") }
        assertThrowsIllegalArgument { TotpVault.parseGoogleAuthMigrationUri("otpauth-migration://offline?foo=1") }
        assertThrowsIllegalArgument { TotpVault.parseGoogleAuthMigrationUri("otpauth-migration://offline?data=***invalid***") }
        // Batch containing only HOTP -> rejected cleanly
        val hotpOnly = java.io.ByteArrayOutputStream().also {
            writeBytesField(it, 1, buildOtpEntry("HotpOnly12".toByteArray(), "H", "H", 1, 1, 1))
        }
        val hotpB64 = java.util.Base64.getEncoder().encodeToString(hotpOnly.toByteArray())
        assertThrowsIllegalArgument { TotpVault.parseGoogleAuthMigrationUri("otpauth-migration://offline?data=$hotpB64") }
        // Truncated protobuf payload, invalid varint, unknown wire type (3), truncated 64-bit (1) & 32-bit (5)
        for (badProto in listOf(
            byteArrayOf(0x0A, 0x10, 0x01), // field 1 wire 2 length 16 truncated
            byteArrayOf(0x80.toByte(), 0x80.toByte()), // unterminated varint
            byteArrayOf(0x0B), // unknown wire type 3
            byteArrayOf(0x11, 0x00, 0x00), // wire type 1 truncated (<8B)
            byteArrayOf(0x15, 0x00), // wire type 5 truncated (<4B)
            byteArrayOf(0x12, 0x05, 0x01), // skipped wire type 2 truncated
            byteArrayOf(0x0A, 0x03, 0x0A, 0x05, 0x01), // inner secret truncated
            byteArrayOf(0x0A, 0x03, 0x12, 0x05, 0x01), // inner name truncated
            byteArrayOf(0x0A, 0x03, 0x1A, 0x05, 0x01), // inner issuer truncated
        )) {
            val badB64 = java.util.Base64.getEncoder().encodeToString(badProto)
            assertThrowsIllegalArgument { TotpVault.parseGoogleAuthMigrationUri("otpauth-migration://offline?data=$badB64") }
        }
    }

    // =========================================================================
    // 6. NotificationSchedule, NotificationKeywords & XiaomiEmojiMapper
    // =========================================================================

    @Test
    fun notificationScheduleBoundariesClampingAndFormatting() {
        // Equal start == end -> always allowed
        assertTrue(NotificationSchedule.isAllowed(0, 600, 600))
        assertTrue(NotificationSchedule.isAllowed(1439, 600, 600))

        // Exact daytime boundaries: start inclusive, end exclusive
        assertFalse(NotificationSchedule.isAllowed(479, 480, 1320))
        assertTrue(NotificationSchedule.isAllowed(480, 480, 1320))
        assertTrue(NotificationSchedule.isAllowed(1319, 480, 1320))
        assertFalse(NotificationSchedule.isAllowed(1320, 480, 1320))

        // Exact overnight boundaries (22:00..07:00): 1320 inclusive, 420 exclusive
        assertFalse(NotificationSchedule.isAllowed(1319, 1320, 420))
        assertTrue(NotificationSchedule.isAllowed(1320, 1320, 420))
        assertTrue(NotificationSchedule.isAllowed(0, 1320, 420))
        assertTrue(NotificationSchedule.isAllowed(419, 1320, 420))
        assertFalse(NotificationSchedule.isAllowed(420, 1320, 420))

        // Clamping out-of-range values
        assertTrue(NotificationSchedule.isAllowed(-50, 0, 60))
        assertTrue(NotificationSchedule.isAllowed(9999, 1400, 10))

        val cal = GregorianCalendar().apply {
            set(Calendar.HOUR_OF_DAY, 10)
            set(Calendar.MINUTE, 15)
        }
        assertTrue(NotificationSchedule.isAllowedNow(8 * 60, 18 * 60, cal))
        assertFalse(NotificationSchedule.isAllowedNow(11 * 60, 18 * 60, cal))

        assertEquals("00:00", NotificationSchedule.formatMinutes(-10))
        assertEquals("09:05", NotificationSchedule.formatMinutes(9 * 60 + 5))
        assertEquals("23:59", NotificationSchedule.formatMinutes(5000))
    }

    @Test
    fun notificationScheduleWeekdaysOvernightOverridesAndSerialization() {
        // dayBitForCalendarDay exact mapping + out-of-range
        assertEquals(NotificationSchedule.DAY_SUN, NotificationSchedule.dayBitForCalendarDay(Calendar.SUNDAY))
        assertEquals(NotificationSchedule.DAY_MON, NotificationSchedule.dayBitForCalendarDay(Calendar.MONDAY))
        assertEquals(NotificationSchedule.DAY_TUE, NotificationSchedule.dayBitForCalendarDay(Calendar.TUESDAY))
        assertEquals(NotificationSchedule.DAY_WED, NotificationSchedule.dayBitForCalendarDay(Calendar.WEDNESDAY))
        assertEquals(NotificationSchedule.DAY_THU, NotificationSchedule.dayBitForCalendarDay(Calendar.THURSDAY))
        assertEquals(NotificationSchedule.DAY_FRI, NotificationSchedule.dayBitForCalendarDay(Calendar.FRIDAY))
        assertEquals(NotificationSchedule.DAY_SAT, NotificationSchedule.dayBitForCalendarDay(Calendar.SATURDAY))
        assertEquals(0, NotificationSchedule.dayBitForCalendarDay(0))
        assertEquals(0, NotificationSchedule.dayBitForCalendarDay(8))
        assertEquals(0, NotificationSchedule.dayBitForCalendarDay(-1))

        // previousCalendarDay wrap-around + out-of-range
        assertEquals(Calendar.SATURDAY, NotificationSchedule.previousCalendarDay(Calendar.SUNDAY))
        assertEquals(Calendar.SUNDAY, NotificationSchedule.previousCalendarDay(Calendar.MONDAY))
        assertEquals(Calendar.FRIDAY, NotificationSchedule.previousCalendarDay(Calendar.SATURDAY))
        assertEquals(0, NotificationSchedule.previousCalendarDay(0))
        assertEquals(0, NotificationSchedule.previousCalendarDay(8))

        // Empty mask and high-bit-only mask block everything
        assertFalse(NotificationSchedule.isAllowed(600, Calendar.MONDAY, 0, 1400, 0))
        assertFalse(NotificationSchedule.isAllowed(600, Calendar.MONDAY, 0, 1400, 0x100))

        // 24h (start == end) respects selected day mask
        assertTrue(NotificationSchedule.isAllowed(0, Calendar.MONDAY, 600, 600, NotificationSchedule.WEEKDAYS))
        assertTrue(NotificationSchedule.isAllowed(1439, Calendar.FRIDAY, 600, 600, NotificationSchedule.WEEKDAYS))
        assertFalse(NotificationSchedule.isAllowed(600, Calendar.SATURDAY, 600, 600, NotificationSchedule.WEEKDAYS))
        assertFalse(NotificationSchedule.isAllowed(600, Calendar.SUNDAY, 600, 600, NotificationSchedule.WEEKDAYS))
        assertTrue(NotificationSchedule.isAllowed(600, Calendar.SATURDAY, 600, 600, NotificationSchedule.WEEKENDS))

        // Daytime window boundaries + weekday mask + clamping
        assertFalse(NotificationSchedule.isAllowed(479, Calendar.MONDAY, 480, 1080, NotificationSchedule.WEEKDAYS))
        assertTrue(NotificationSchedule.isAllowed(480, Calendar.MONDAY, 480, 1080, NotificationSchedule.WEEKDAYS))
        assertTrue(NotificationSchedule.isAllowed(1079, Calendar.FRIDAY, 480, 1080, NotificationSchedule.WEEKDAYS))
        assertFalse(NotificationSchedule.isAllowed(1080, Calendar.FRIDAY, 480, 1080, NotificationSchedule.WEEKDAYS))
        assertFalse(NotificationSchedule.isAllowed(600, Calendar.SATURDAY, 480, 1080, NotificationSchedule.WEEKDAYS))
        assertTrue(NotificationSchedule.isAllowed(-5, Calendar.MONDAY, -10, 60, NotificationSchedule.DAY_MON))
        assertFalse(NotificationSchedule.isAllowed(9999, Calendar.MONDAY, 1400, 9999, NotificationSchedule.DAY_MON))
        assertTrue(NotificationSchedule.isAllowed(9999, Calendar.MONDAY, 1400, 10, NotificationSchedule.DAY_MON))

        // Overnight window (22:00..07:00) on WEEKDAYS checks previous day after midnight
        assertFalse(NotificationSchedule.isAllowed(21 * 60 + 59, Calendar.MONDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKDAYS))
        assertTrue(NotificationSchedule.isAllowed(22 * 60, Calendar.MONDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKDAYS))
        assertTrue(NotificationSchedule.isAllowed(6 * 60 + 59, Calendar.TUESDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKDAYS))
        assertFalse(NotificationSchedule.isAllowed(7 * 60, Calendar.TUESDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKDAYS))
        assertFalse(NotificationSchedule.isAllowed(12 * 60, Calendar.WEDNESDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKDAYS))
        assertTrue(NotificationSchedule.isAllowed(2 * 60, Calendar.SATURDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKDAYS)) // started Fri 22:00
        assertFalse(NotificationSchedule.isAllowed(22 * 60, Calendar.SATURDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKDAYS))
        assertFalse(NotificationSchedule.isAllowed(2 * 60, Calendar.MONDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKDAYS)) // started Sun 22:00

        // Overnight window on WEEKENDS checks Saturday/Sunday wrap
        assertTrue(NotificationSchedule.isAllowed(2 * 60, Calendar.SUNDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKENDS)) // started Sat 22:00
        assertTrue(NotificationSchedule.isAllowed(2 * 60, Calendar.MONDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKENDS)) // started Sun 22:00
        assertFalse(NotificationSchedule.isAllowed(2 * 60, Calendar.SATURDAY, 22 * 60, 7 * 60, NotificationSchedule.WEEKENDS)) // started Fri 22:00

        // isRuleAllowed
        val disabledRule = NotificationSchedule.Rule(enabled = false, startMinutes = 9 * 60, endMinutes = 10 * 60, daysMask = 0)
        val weekdayWorkRule = NotificationSchedule.Rule(enabled = true, startMinutes = 9 * 60, endMinutes = 18 * 60, daysMask = NotificationSchedule.WEEKDAYS)
        assertTrue(NotificationSchedule.isRuleAllowed(20 * 60, Calendar.SUNDAY, disabledRule))
        assertTrue(NotificationSchedule.isRuleAllowed(9 * 60, Calendar.MONDAY, weekdayWorkRule))
        assertFalse(NotificationSchedule.isRuleAllowed(9 * 60, Calendar.SATURDAY, weekdayWorkRule))

        // isPackageAllowed precedence: enabled per-app override always wins (even when global is off or stricter)
        val appRules = mapOf(
            "com.microsoft.teams" to weekdayWorkRule,
            "com.whatsapp" to NotificationSchedule.Rule(enabled = true, startMinutes = 0, endMinutes = 0, daysMask = NotificationSchedule.ALL_DAYS),
            "com.disabled.rule" to NotificationSchedule.Rule(enabled = false, startMinutes = 9 * 60, endMinutes = 10 * 60, daysMask = 0),
        )
        assertFalse(NotificationSchedule.isPackageAllowed("com.microsoft.teams", 20 * 60, Calendar.MONDAY, disabledRule, appRules))
        assertTrue(NotificationSchedule.isPackageAllowed("com.microsoft.teams", 10 * 60, Calendar.MONDAY, disabledRule, appRules))
        assertTrue(NotificationSchedule.isPackageAllowed("com.whatsapp", 3 * 60, Calendar.SUNDAY, weekdayWorkRule, appRules))
        assertFalse(NotificationSchedule.isPackageAllowed("com.disabled.rule", 3 * 60, Calendar.SUNDAY, weekdayWorkRule, appRules))
        assertTrue(NotificationSchedule.isPackageAllowed("com.disabled.rule", 10 * 60, Calendar.MONDAY, weekdayWorkRule, appRules))
        assertFalse(NotificationSchedule.isPackageAllowed("com.other.app", 3 * 60, Calendar.SUNDAY, weekdayWorkRule, appRules))
        assertTrue(NotificationSchedule.isPackageAllowed("com.other.app", 10 * 60, Calendar.MONDAY, weekdayWorkRule, appRules))

        // isPackageAllowedNow with explicit GregorianCalendar dates
        val monday10 = GregorianCalendar(2026, Calendar.MAY, 4, 10, 0)
        assertEquals(Calendar.MONDAY, monday10.get(Calendar.DAY_OF_WEEK))
        val saturday10 = GregorianCalendar(2026, Calendar.MAY, 9, 10, 0)
        assertEquals(Calendar.SATURDAY, saturday10.get(Calendar.DAY_OF_WEEK))
        assertTrue(NotificationSchedule.isPackageAllowedNow("com.microsoft.teams", disabledRule, appRules, monday10))
        assertFalse(NotificationSchedule.isPackageAllowedNow("com.microsoft.teams", disabledRule, appRules, saturday10))
        assertTrue(NotificationSchedule.isPackageAllowedNow("com.whatsapp", weekdayWorkRule, appRules, saturday10))

        // formatDays for every special & single-day combination + high-bit mask
        assertEquals("Nenhum dia", NotificationSchedule.formatDays(0))
        assertEquals("Todos os dias", NotificationSchedule.formatDays(NotificationSchedule.ALL_DAYS))
        assertEquals("Todos os dias", NotificationSchedule.formatDays(0xFF))
        assertEquals("Seg–Sex", NotificationSchedule.formatDays(NotificationSchedule.WEEKDAYS))
        assertEquals("Sáb, Dom", NotificationSchedule.formatDays(NotificationSchedule.WEEKENDS))
        assertEquals("Seg", NotificationSchedule.formatDays(NotificationSchedule.DAY_MON))
        assertEquals("Ter", NotificationSchedule.formatDays(NotificationSchedule.DAY_TUE))
        assertEquals("Qua", NotificationSchedule.formatDays(NotificationSchedule.DAY_WED))
        assertEquals("Qui", NotificationSchedule.formatDays(NotificationSchedule.DAY_THU))
        assertEquals("Sex", NotificationSchedule.formatDays(NotificationSchedule.DAY_FRI))
        assertEquals("Sáb", NotificationSchedule.formatDays(NotificationSchedule.DAY_SAT))
        assertEquals("Dom", NotificationSchedule.formatDays(NotificationSchedule.DAY_SUN))
        assertEquals(
            "Seg, Qua, Sex",
            NotificationSchedule.formatDays(NotificationSchedule.DAY_MON or NotificationSchedule.DAY_WED or NotificationSchedule.DAY_FRI),
        )

        // formatRuleSummary
        assertEquals("Todos os dias · 24h", NotificationSchedule.formatRuleSummary(NotificationSchedule.Rule(true, 600, 600, NotificationSchedule.ALL_DAYS)))
        assertEquals("Seg–Sex · 09:00–18:00", NotificationSchedule.formatRuleSummary(weekdayWorkRule))

        // encodeAppRules & decodeAppRules round-trip, sorting, filtering invalid keys & clamping
        assertEquals("", NotificationSchedule.encodeAppRules(emptyMap()))
        assertTrue(NotificationSchedule.decodeAppRules("").isEmpty())
        assertTrue(NotificationSchedule.decodeAppRules("   \n\t  ").isEmpty())

        val toEncode = mapOf(
            "com.z.app" to NotificationSchedule.Rule(false, -5, 2000, 0xFF),
            "com.a.app" to NotificationSchedule.Rule(true, 8 * 60 + 30, 17 * 60 + 45, NotificationSchedule.WEEKDAYS),
            "" to NotificationSchedule.Rule(true, 0, 60, 1),
            "bad|pkg" to NotificationSchedule.Rule(true, 0, 60, 1),
            "bad\npkg" to NotificationSchedule.Rule(true, 0, 60, 1),
            "bad\rpkg" to NotificationSchedule.Rule(true, 0, 60, 1),
        )
        val encoded = NotificationSchedule.encodeAppRules(toEncode)
        assertEquals(
            "com.a.app|1|510|1065|62\ncom.z.app|0|0|1439|127",
            encoded,
        )
        val decoded = NotificationSchedule.decodeAppRules(encoded)
        assertEquals(2, decoded.size)
        assertEquals(NotificationSchedule.Rule(true, 510, 1065, NotificationSchedule.WEEKDAYS), decoded["com.a.app"])
        assertEquals(NotificationSchedule.Rule(false, 0, 1439, NotificationSchedule.ALL_DAYS), decoded["com.z.app"])

        // Malformed decode lines ignored cleanly
        val noisy = listOf(
            "",
            "only|four|parts|here",
            "   |1|0|60|1",
            "com.bad.flag|2|0|60|1",
            "com.bad.start|1|abc|60|1",
            "com.bad.end|1|0|xyz|1",
            "com.bad.mask|1|0|60|nope",
            "  com.ok.app|1|60|120|65  ",
        ).joinToString("\n")
        val decodedNoisy = NotificationSchedule.decodeAppRules(noisy)
        assertEquals(1, decodedNoisy.size)
        assertEquals(NotificationSchedule.Rule(true, 60, 120, NotificationSchedule.WEEKENDS), decodedNoisy["com.ok.app"])
    }

    @Test
    fun watchfaceRotationCycleWeeklyRoutinesSchedulingAndCodecs() {
        // Mode wire parsing & day helpers
        assertEquals(WatchfaceRotation.Mode.CYCLE, WatchfaceRotation.Mode.fromWire(null))
        assertEquals(WatchfaceRotation.Mode.CYCLE, WatchfaceRotation.Mode.fromWire("unknown"))
        assertEquals(WatchfaceRotation.Mode.WEEKLY, WatchfaceRotation.Mode.fromWire("weekly"))
        assertEquals(WatchfaceRotation.Mode.ROUTINES, WatchfaceRotation.Mode.fromWire(" ROUTINES "))
        assertEquals("Seg", WatchfaceRotation.dayShortLabel(Calendar.MONDAY))
        assertEquals("Ter", WatchfaceRotation.dayShortLabel(Calendar.TUESDAY))
        assertEquals("Qua", WatchfaceRotation.dayShortLabel(Calendar.WEDNESDAY))
        assertEquals("Qui", WatchfaceRotation.dayShortLabel(Calendar.THURSDAY))
        assertEquals("Sex", WatchfaceRotation.dayShortLabel(Calendar.FRIDAY))
        assertEquals("Sáb", WatchfaceRotation.dayShortLabel(Calendar.SATURDAY))
        assertEquals("Dom", WatchfaceRotation.dayShortLabel(Calendar.SUNDAY))
        assertEquals("?", WatchfaceRotation.dayShortLabel(99))

        val mon0659 = GregorianCalendar(2026, Calendar.MAY, 4, 6, 59)
        val mon0700 = GregorianCalendar(2026, Calendar.MAY, 4, 7, 0)
        val mon1000 = GregorianCalendar(2026, Calendar.MAY, 4, 10, 0)
        val mon1905 = GregorianCalendar(2026, Calendar.MAY, 4, 19, 5)
        val tue0700 = GregorianCalendar(2026, Calendar.MAY, 5, 7, 0)
        val sat1000 = GregorianCalendar(2026, Calendar.MAY, 9, 10, 0)
        val sun0600 = GregorianCalendar(2026, Calendar.MAY, 10, 6, 0)
        assertEquals(20260504, WatchfaceRotation.dateKey(mon0700))

        // hasConfiguredTargets & referencedFaceIds across all 3 modes
        assertFalse(WatchfaceRotation.hasConfiguredTargets(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.CYCLE)))
        assertFalse(WatchfaceRotation.hasConfiguredTargets(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.CYCLE, cycleFaceIds = listOf("80"), cycleDaysMask = 0)))
        assertTrue(WatchfaceRotation.hasConfiguredTargets(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.CYCLE, cycleFaceIds = listOf("80"), cycleDaysMask = NotificationSchedule.DAY_MON)))
        assertEquals(setOf("80", "81"), WatchfaceRotation.referencedFaceIds(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.CYCLE, cycleFaceIds = listOf("80", "", "81"))))

        assertFalse(WatchfaceRotation.hasConfiguredTargets(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.WEEKLY, weeklyMap = mapOf(99 to "80"))))
        assertTrue(WatchfaceRotation.hasConfiguredTargets(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.WEEKLY, weeklyMap = mapOf(Calendar.MONDAY to "80"))))
        assertEquals(setOf("80"), WatchfaceRotation.referencedFaceIds(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.WEEKLY, weeklyMap = mapOf(Calendar.MONDAY to "80", Calendar.TUESDAY to ""))))

        val slotWork = WatchfaceRotation.RoutineSlot("w", "80", NotificationSchedule.WEEKDAYS, 8 * 60, enabled = true)
        val slotNight = WatchfaceRotation.RoutineSlot("n", "81", NotificationSchedule.ALL_DAYS, 19 * 60, enabled = true)
        val slotDisabled = WatchfaceRotation.RoutineSlot("d", "82", NotificationSchedule.ALL_DAYS, 12 * 60, enabled = false)
        assertFalse(WatchfaceRotation.hasConfiguredTargets(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.ROUTINES, routines = listOf(slotDisabled))))
        assertTrue(WatchfaceRotation.hasConfiguredTargets(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.ROUTINES, routines = listOf(slotDisabled, slotWork))))
        assertEquals(setOf("80"), WatchfaceRotation.referencedFaceIds(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.ROUTINES, routines = listOf(slotDisabled, slotWork))))

        // pickCycleFace: single, sequential wrap & active-skip, shuffle non-repeat
        assertThrowsIllegalArgument { WatchfaceRotation.pickCycleFace(emptyList(), -1, null, false, 0L) }
        assertEquals(0 to "80", WatchfaceRotation.pickCycleFace(listOf("80"), 5, "80", false, 1L))
        assertEquals(0 to "80", WatchfaceRotation.pickCycleFace(listOf("80", "81", "82"), -1, null, false, 0L))
        assertEquals(1 to "81", WatchfaceRotation.pickCycleFace(listOf("80", "81", "82"), -1, "80", false, 0L))
        assertEquals(2 to "82", WatchfaceRotation.pickCycleFace(listOf("80", "81", "82"), 1, "81", false, 0L))
        assertEquals(0 to "80", WatchfaceRotation.pickCycleFace(listOf("80", "81", "82"), 2, "82", false, 0L))
        val (shufIdx, shufFace) = WatchfaceRotation.pickCycleFace(listOf("80", "81", "82"), 0, "80", shuffle = true, seed = 42L)
        assertTrue(shufIdx in 1..2)
        assertNotEquals("80", shufFace)
        // Shuffle fallback when all entries equal currentActiveFaceId
        assertEquals(0 to "80", WatchfaceRotation.pickCycleFace(listOf("80", "80"), 0, "80", shuffle = true, seed = 7L).let { 0 to it.second })

        // Evaluate Mode.CYCLE
        val cycleCfg = WatchfaceRotation.Config(
            enabled = true,
            mode = WatchfaceRotation.Mode.CYCLE,
            cycleFaceIds = listOf("80", "81", "99"), // 99 not installed
            cycleDaysMask = NotificationSchedule.WEEKDAYS,
            cycleMinutes = 7 * 60,
            cycleShuffle = false,
        )
        val installed = setOf("80", "81", "82")
        val emptyState = WatchfaceRotation.RuntimeState()

        // Disabled config returns null unless forceNow=true
        assertNull(WatchfaceRotation.evaluate(cycleCfg.copy(enabled = false), emptyState, installed, "80", mon0700, forceNow = false))
        // Before trigger time or on disabled weekday -> null
        assertNull(WatchfaceRotation.evaluate(cycleCfg, emptyState, installed, "80", mon0659))
        assertNull(WatchfaceRotation.evaluate(cycleCfg, emptyState, installed, "80", sat1000))
        // Exact trigger minute -> picks next available installed face (skips active "80" -> picks "81")
        val c1 = WatchfaceRotation.evaluate(cycleCfg, emptyState, installed, "80", mon0700)
        assertNotNull(c1)
        assertEquals("81", c1!!.targetFaceId)
        assertEquals(1, c1.nextPoolIndex)
        assertEquals("CYCLE:20260504:420", c1.triggerKey)
        // Same-day reconnect is idempotent (same triggerKey -> null)
        val stateAfterMon = WatchfaceRotation.RuntimeState(c1.triggerKey, c1.nextPoolIndex, c1.targetFaceId, mon0700.timeInMillis)
        assertNull(WatchfaceRotation.evaluate(cycleCfg, stateAfterMon, installed, "81", mon1000))
        // Next weekday advances back to "80" (99 filtered out)
        val c2 = WatchfaceRotation.evaluate(cycleCfg, stateAfterMon, installed, "81", tue0700)
        assertNotNull(c2)
        assertEquals("80", c2!!.targetFaceId)
        assertEquals(0, c2.nextPoolIndex)
        // Manual forceNow on weekend still rotates immediately and preserves lastTriggerKey
        val cManual = WatchfaceRotation.evaluate(cycleCfg, stateAfterMon, installed, "81", sat1000, forceNow = true)
        assertNotNull(cManual)
        assertEquals("80", cManual!!.targetFaceId)
        assertEquals(stateAfterMon.lastTriggerKey, cManual.triggerKey)
        // Empty installed intersection -> null
        assertNull(WatchfaceRotation.evaluate(cycleCfg, emptyState, setOf("55"), "55", mon0700, forceNow = true))

        // Evaluate Mode.WEEKLY
        val weeklyCfg = WatchfaceRotation.Config(
            enabled = true,
            mode = WatchfaceRotation.Mode.WEEKLY,
            weeklyMinutes = 7 * 60,
            weeklyMap = mapOf(Calendar.MONDAY to "80", Calendar.SATURDAY to "82"),
        )
        assertNull(WatchfaceRotation.evaluate(weeklyCfg, emptyState, installed, "81", mon0659))
        assertNull(WatchfaceRotation.evaluate(weeklyCfg, emptyState, installed, "81", tue0700)) // Tuesday unmapped
        val w1 = WatchfaceRotation.evaluate(weeklyCfg, emptyState, installed, "81", mon0700)
        assertNotNull(w1)
        assertEquals("80", w1!!.targetFaceId)
        assertEquals("WEEKLY:20260504:420:80", w1.triggerKey)
        // Same-day idempotency
        assertNull(WatchfaceRotation.evaluate(weeklyCfg, WatchfaceRotation.RuntimeState(lastTriggerKey = w1.triggerKey), installed, "80", mon1000))
        // Manual forceNow on Sunday 06:00 walks back to Saturday ("82")
        val wSun = WatchfaceRotation.evaluate(weeklyCfg, emptyState, installed, "80", sun0600, forceNow = true)
        assertNotNull(wSun)
        assertEquals("82", wSun!!.targetFaceId)
        // Manual forceNow on Monday 06:59 walks back across Sunday -> Saturday ("82")
        val wMonEarly = WatchfaceRotation.evaluate(weeklyCfg, emptyState, installed, "80", mon0659, forceNow = true)
        assertNotNull(wMonEarly)
        assertEquals("82", wMonEarly!!.targetFaceId)
        // Manual forceNow when ONLY today is mapped (before trigger hour) still falls back to todayTarget
        val monOnlyWeekly = weeklyCfg.copy(weeklyMap = mapOf(Calendar.MONDAY to "80"))
        assertEquals("80", WatchfaceRotation.evaluate(monOnlyWeekly, emptyState, installed, "81", mon0659, forceNow = true)?.targetFaceId)

        // Evaluate Mode.ROUTINES
        val routinesCfg = WatchfaceRotation.Config(
            enabled = true,
            mode = WatchfaceRotation.Mode.ROUTINES,
            routines = listOf(slotDisabled, slotWork, slotNight, WatchfaceRotation.RoutineSlot("fds", "82", NotificationSchedule.WEEKENDS, 9 * 60, true)),
        )
        // Monday 07:00 (before 08:00) -> null when automatic, walks back to Sunday 19:00 ("81") when forceNow=true
        assertNull(WatchfaceRotation.evaluate(routinesCfg, emptyState, installed, "82", mon0700))
        assertEquals("81", WatchfaceRotation.evaluate(routinesCfg, emptyState, installed, "82", mon0700, forceNow = true)?.targetFaceId)
        // Monday 10:00 -> Work slot ("80") due
        val rWork = WatchfaceRotation.evaluate(routinesCfg, emptyState, installed, "81", mon1000)
        assertNotNull(rWork)
        assertEquals("80", rWork!!.targetFaceId)
        assertEquals("ROUTINE:w:20260504:480:80", rWork.triggerKey)
        // Same slot idempotent at 10:00
        val stateAfterWork = WatchfaceRotation.RuntimeState(lastTriggerKey = rWork.triggerKey)
        assertNull(WatchfaceRotation.evaluate(routinesCfg, stateAfterWork, installed, "80", mon1000))
        // Monday 19:05 -> latest due slot today is Night ("81"), NOT Work ("80")!
        val rNight = WatchfaceRotation.evaluate(routinesCfg, stateAfterWork, installed, "80", mon1905)
        assertNotNull(rNight)
        assertEquals("81", rNight!!.targetFaceId)
        assertEquals("ROUTINE:n:20260504:1140:81", rNight.triggerKey)

        // findNextTrigger across all 3 modes (same day, tomorrow, next week +7d, disabled)
        assertNull(WatchfaceRotation.findNextTrigger(cycleCfg.copy(enabled = false), emptyState, installed, mon0659))
        val nextCycleToday = WatchfaceRotation.findNextTrigger(cycleCfg, emptyState, installed, mon0659)
        assertNotNull(nextCycleToday)
        assertEquals("Hoje às 07:00", nextCycleToday!!.label)
        assertEquals("80", nextCycleToday.faceId)
        assertTrue(nextCycleToday.epochMs > mon0659.timeInMillis)

        val nextCycleTomorrow = WatchfaceRotation.findNextTrigger(cycleCfg, stateAfterMon, installed, mon1000)
        assertNotNull(nextCycleTomorrow)
        assertEquals("Amanhã às 07:00", nextCycleTomorrow!!.label)
        assertEquals("80", nextCycleTomorrow.faceId)

        // Once-a-week Monday rule evaluated Monday 10:00 wraps +7 days to next Monday
        val onceWeeklyCfg = cycleCfg.copy(cycleDaysMask = NotificationSchedule.DAY_MON, cycleShuffle = true)
        val nextWeek = WatchfaceRotation.findNextTrigger(onceWeeklyCfg, emptyState, installed, mon1000)
        assertNotNull(nextWeek)
        assertEquals("Seg às 07:00", nextWeek!!.label)
        assertNull(nextWeek.faceId) // shuffle with >1 faces returns null preview id

        val nextWeekly = WatchfaceRotation.findNextTrigger(weeklyCfg, emptyState, installed, mon1000)
        assertNotNull(nextWeekly)
        assertEquals("Sáb às 07:00", nextWeekly!!.label)
        assertEquals("82", nextWeekly.faceId)

        val nextRoutineToday = WatchfaceRotation.findNextTrigger(routinesCfg, emptyState, installed, mon1000)
        assertNotNull(nextRoutineToday)
        assertEquals("Hoje às 19:00", nextRoutineToday!!.label)
        assertEquals("81", nextRoutineToday.faceId)

        val nextRoutineTomorrow = WatchfaceRotation.findNextTrigger(routinesCfg, emptyState, installed, mon1905)
        assertNotNull(nextRoutineTomorrow)
        assertEquals("Amanhã às 08:00", nextRoutineTomorrow!!.label)
        assertEquals("80", nextRoutineTomorrow.faceId)

        // Formatting helpers
        val names = mapOf("80" to "Cyber Deck", "81" to "Bauhaus", "82" to "Retro K7")
        assertTrue(WatchfaceRotation.formatConfigSummary(cycleCfg, names).contains("Rodízio sequencial"))
        assertTrue(WatchfaceRotation.formatConfigSummary(cycleCfg.copy(cycleShuffle = true), names).contains("aleatório"))
        assertTrue(WatchfaceRotation.formatConfigSummary(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.CYCLE), names).contains("nenhuma"))
        assertTrue(WatchfaceRotation.formatConfigSummary(weeklyCfg, names).contains("2/7"))
        assertTrue(WatchfaceRotation.formatConfigSummary(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.WEEKLY), names).contains("nenhum dia"))
        assertTrue(WatchfaceRotation.formatConfigSummary(routinesCfg, names).contains("3 regra(s)"))
        assertTrue(WatchfaceRotation.formatConfigSummary(WatchfaceRotation.Config(mode = WatchfaceRotation.Mode.ROUTINES), names).contains("nenhuma regra"))

        assertTrue(WatchfaceRotation.formatNextTriggerSummary(cycleCfg.copy(enabled = false), emptyState, installed, names, mon0659).contains("pausada"))
        assertEquals(
            "Próxima troca: Hoje às 07:00 → Cyber Deck",
            WatchfaceRotation.formatNextTriggerSummary(cycleCfg, emptyState, installed, names, mon0659),
        )
        assertEquals(
            "Próxima troca: Seg às 07:00 → Aleatória",
            WatchfaceRotation.formatNextTriggerSummary(onceWeeklyCfg, emptyState, installed, names, mon1000),
        )
        assertTrue(
            WatchfaceRotation.formatNextTriggerSummary(cycleCfg, emptyState, setOf("55"), names, mon0659).contains("Nenhuma watchface"),
        )

        // encodeConfig / decodeConfig round-trip + malformed tolerance
        val fullCfg = WatchfaceRotation.Config(
            enabled = true,
            mode = WatchfaceRotation.Mode.ROUTINES,
            cycleFaceIds = listOf("80", "81", "80", ""),
            cycleDaysMask = NotificationSchedule.WEEKDAYS,
            cycleMinutes = 6 * 60 + 30,
            cycleShuffle = true,
            weeklyMinutes = 8 * 60 + 15,
            weeklyMap = mapOf(Calendar.MONDAY to "80", Calendar.SUNDAY to "82", 99 to "bad"),
            routines = listOf(slotWork, slotNight, slotDisabled),
        )
        val encodedCfg = WatchfaceRotation.encodeConfig(fullCfg)
        val decodedCfg = WatchfaceRotation.decodeConfig(encodedCfg)
        assertTrue(decodedCfg.enabled)
        assertEquals(WatchfaceRotation.Mode.ROUTINES, decodedCfg.mode)
        assertEquals(listOf("80", "81"), decodedCfg.cycleFaceIds)
        assertEquals(NotificationSchedule.WEEKDAYS, decodedCfg.cycleDaysMask)
        assertEquals(6 * 60 + 30, decodedCfg.cycleMinutes)
        assertTrue(decodedCfg.cycleShuffle)
        assertEquals(8 * 60 + 15, decodedCfg.weeklyMinutes)
        assertEquals(mapOf(Calendar.MONDAY to "80", Calendar.SUNDAY to "82"), decodedCfg.weeklyMap)
        assertEquals(listOf(slotWork, slotNight, slotDisabled), decodedCfg.routines)

        assertEquals(WatchfaceRotation.Config(), WatchfaceRotation.decodeConfig(""))
        val noisyCfg = WatchfaceRotation.decodeConfig(
            "badline\n=noname\nenabled=0\nmode=WEEKLY\nweek|99|80\nweek|2|\nweek|2|80\nslot|bad|only|4\nslot|a|80|62|480|2\nslot|ok|81|127|9999|1\n",
        )
        assertFalse(noisyCfg.enabled)
        assertEquals(WatchfaceRotation.Mode.WEEKLY, noisyCfg.mode)
        assertEquals(mapOf(2 to "80"), noisyCfg.weeklyMap)
        assertEquals(1, noisyCfg.routines.size)
        assertEquals(1439, noisyCfg.routines[0].triggerMinutes)

        // encodeCachedFaces / decodeCachedFaces round-trip & sanitization
        val cached = listOf(
            WatchfaceRotation.CachedFace("80", "Cyber | Deck"),
            WatchfaceRotation.CachedFace("80", "Duplicate"),
            WatchfaceRotation.CachedFace("", "Blank"),
            WatchfaceRotation.CachedFace("81", ""),
        )
        val encodedFaces = WatchfaceRotation.encodeCachedFaces(cached)
        val decodedFaces = WatchfaceRotation.decodeCachedFaces(encodedFaces + "\nmalformed\n|noid\n")
        assertEquals(2, decodedFaces.size)
        assertEquals(WatchfaceRotation.CachedFace("80", "Cyber   Deck"), decodedFaces[0])
        assertEquals(WatchfaceRotation.CachedFace("81", "Watchface 81"), decodedFaces[1])
        assertTrue(WatchfaceRotation.decodeCachedFaces("  ").isEmpty())
    }

    @Test
    fun watchfaceRotationDynamicSlotProtectionEvictionAndStudioRefs() {
        // Studio ref helpers
        assertFalse(WatchfaceRotation.isStudioRef("80"))
        assertFalse(WatchfaceRotation.isStudioRef("studio:"))
        assertTrue(WatchfaceRotation.isStudioRef("studio:wf_123"))
        assertEquals("studio:wf_abc", WatchfaceRotation.studioRef(" wf_abc "))
        assertEquals("wf_123", WatchfaceRotation.extractStudioId("studio:wf_123"))
        assertNull(WatchfaceRotation.extractStudioId("80"))
        assertNull(WatchfaceRotation.extractStudioId("studio:"))

        val romFace = WatchfaceRotation.BandFaceSnapshot("1", "Xiaomi ROM", isCurrent = false, canRemove = false)
        val totpById = WatchfaceRotation.BandFaceSnapshot("78", "Meu Relogio", isCurrent = false, canRemove = true)
        val totpByName2fa = WatchfaceRotation.BandFaceSnapshot("85", "Custom 2FA Vault", isCurrent = false, canRemove = true)
        val totpByNameTotp = WatchfaceRotation.BandFaceSnapshot("86", "My totp codes", isCurrent = false, canRemove = true)
        val pinnedFace = WatchfaceRotation.BandFaceSnapshot("80", "Favorita", isCurrent = false, canRemove = true)
        val inRoutineFace = WatchfaceRotation.BandFaceSnapshot("81", "Na Rotina", isCurrent = false, canRemove = true)
        val spareInactive = WatchfaceRotation.BandFaceSnapshot("82", "Avulsa 1", isCurrent = false, canRemove = true)
        val spareActive = WatchfaceRotation.BandFaceSnapshot("83", "Avulsa 2", isCurrent = true, canRemove = true)
        val dynActive = WatchfaceRotation.BandFaceSnapshot("96", "Studio Slot", isCurrent = true, canRemove = true)
        val dynInactive = WatchfaceRotation.BandFaceSnapshot("96", "Studio Slot", isCurrent = false, canRemove = true)

        val dynCfg = WatchfaceRotation.Config(
            enabled = true,
            mode = WatchfaceRotation.Mode.CYCLE,
            cycleFaceIds = listOf("81", WatchfaceRotation.studioRef("wf_a"), WatchfaceRotation.studioRef("wf_b")),
            autoFreeSlot = true,
            protectedFaceIds = setOf("80"),
        )
        assertTrue(WatchfaceRotation.usesDynamicSlot(dynCfg))
        assertFalse(WatchfaceRotation.usesDynamicSlot(dynCfg.copy(cycleFaceIds = listOf("80", "81"))))

        // Protection matrix
        assertTrue(WatchfaceRotation.isProtectedBandFace(romFace, dynCfg))
        assertTrue(WatchfaceRotation.isProtectedBandFace(totpById, dynCfg))
        assertTrue(WatchfaceRotation.isProtectedBandFace(totpByName2fa, dynCfg))
        assertTrue(WatchfaceRotation.isProtectedBandFace(totpByNameTotp, dynCfg))
        assertTrue(WatchfaceRotation.isProtectedBandFace(pinnedFace, dynCfg))
        assertTrue(WatchfaceRotation.isProtectedBandFace(inRoutineFace, dynCfg))
        assertFalse(WatchfaceRotation.isProtectedBandFace(spareInactive, dynCfg))
        assertFalse(WatchfaceRotation.isProtectedBandFace(spareActive, dynCfg))

        // pickAnchorFaceId: prefers non-removable ROM face, falls back to another face, null when alone
        assertEquals("1", WatchfaceRotation.pickAnchorFaceId(listOf(spareActive, romFace, dynActive), "96"))
        assertEquals("83", WatchfaceRotation.pickAnchorFaceId(listOf(spareActive, dynActive), "96"))
        assertNull(WatchfaceRotation.pickAnchorFaceId(listOf(dynActive), "96"))

        // planDynamicSlotSwap: invalid empty target
        assertTrue(WatchfaceRotation.planDynamicSlotSwap("  ", listOf(romFace), dynCfg, "") is WatchfaceRotation.DynamicSwapPlan.Blocked)

        // Slot 96 already holds target Studio face -> AlreadyActive or ActivateExistingSlot (zero upload!)
        assertEquals(
            WatchfaceRotation.DynamicSwapPlan.AlreadyActive,
            WatchfaceRotation.planDynamicSlotSwap("wf_a", listOf(romFace, dynActive), dynCfg, lastDynamicStudioId = "wf_a"),
        )
        assertEquals(
            WatchfaceRotation.DynamicSwapPlan.ActivateExistingSlot("96"),
            WatchfaceRotation.planDynamicSlotSwap("wf_a", listOf(romFace, dynInactive), dynCfg, lastDynamicStudioId = "wf_a"),
        )

        // Slot 96 holds DIFFERENT Studio face: switches to ROM anchor if active, deletes 96, uploads 96
        assertEquals(
            WatchfaceRotation.DynamicSwapPlan.UploadToSlot("96", anchorFaceId = "1", deleteFaceId = "96"),
            WatchfaceRotation.planDynamicSlotSwap("wf_b", listOf(romFace, totpById, dynActive), dynCfg, lastDynamicStudioId = "wf_a"),
        )
        assertEquals(
            WatchfaceRotation.DynamicSwapPlan.UploadToSlot("96", anchorFaceId = null, deleteFaceId = "96"),
            WatchfaceRotation.planDynamicSlotSwap("wf_b", listOf(romFace, totpById, dynInactive), dynCfg, lastDynamicStudioId = "wf_a"),
        )
        // Slot 96 active with no other face at all -> Blocked
        assertTrue(
            WatchfaceRotation.planDynamicSlotSwap("wf_b", listOf(dynActive), dynCfg, lastDynamicStudioId = "wf_a")
                is WatchfaceRotation.DynamicSwapPlan.Blocked,
        )

        // Slot 96 absent & assumeBandFull=false -> direct upload without deleting anything
        assertEquals(
            WatchfaceRotation.DynamicSwapPlan.UploadToSlot("96", anchorFaceId = null, deleteFaceId = null),
            WatchfaceRotation.planDynamicSlotSwap("wf_a", listOf(romFace, totpById, pinnedFace, spareInactive), dynCfg, "", assumeBandFull = false),
        )

        // Slot 96 absent & assumeBandFull=true & autoFreeSlot=false -> Blocked
        assertTrue(
            WatchfaceRotation.planDynamicSlotSwap("wf_a", listOf(romFace, spareInactive), dynCfg.copy(autoFreeSlot = false), "", assumeBandFull = true)
                is WatchfaceRotation.DynamicSwapPlan.Blocked,
        )

        // Slot 96 absent & assumeBandFull=true & all removable faces protected -> Blocked (never touches ROM/2FA/pinned/routine!)
        assertTrue(
            WatchfaceRotation.planDynamicSlotSwap(
                "wf_a",
                listOf(romFace, totpById, totpByName2fa, pinnedFace, inRoutineFace),
                dynCfg,
                "",
                assumeBandFull = true,
            ) is WatchfaceRotation.DynamicSwapPlan.Blocked,
        )

        // Slot 96 absent & assumeBandFull=true & inactive spare exists -> evicts inactive spare (no anchor needed!)
        assertEquals(
            WatchfaceRotation.DynamicSwapPlan.UploadToSlot("96", anchorFaceId = null, deleteFaceId = "82"),
            WatchfaceRotation.planDynamicSlotSwap(
                "wf_a",
                listOf(romFace, totpById, spareActive, spareInactive),
                dynCfg,
                "",
                assumeBandFull = true,
            ),
        )

        // Slot 96 absent & assumeBandFull=true & only unprotected face is active -> switches to ROM anchor then evicts it
        assertEquals(
            WatchfaceRotation.DynamicSwapPlan.UploadToSlot("96", anchorFaceId = "1", deleteFaceId = "83"),
            WatchfaceRotation.planDynamicSlotSwap(
                "wf_a",
                listOf(romFace, totpById, pinnedFace, spareActive),
                dynCfg,
                "",
                assumeBandFull = true,
            ),
        )
        // Active victim alone on band -> Blocked
        assertTrue(
            WatchfaceRotation.planDynamicSlotSwap("wf_a", listOf(spareActive), dynCfg, "", assumeBandFull = true)
                is WatchfaceRotation.DynamicSwapPlan.Blocked,
        )

        // CYCLE resolves Slot 96 + lastDynamicStudioId as currentActiveRef so it advances past currently displayed Studio face!
        val mon0800 = GregorianCalendar(2026, Calendar.MAY, 4, 8, 0)
        val studioOnlyCycle = WatchfaceRotation.Config(
            enabled = true,
            mode = WatchfaceRotation.Mode.CYCLE,
            cycleFaceIds = listOf(WatchfaceRotation.studioRef("wf_a"), WatchfaceRotation.studioRef("wf_b")),
            cycleMinutes = 7 * 60,
        )
        val stateWithDyn = WatchfaceRotation.RuntimeState(lastPoolIndex = -1, lastDynamicStudioId = "wf_a")
        val dec = WatchfaceRotation.evaluate(
            config = studioOnlyCycle,
            state = stateWithDyn,
            installedIds = setOf("1", "96", WatchfaceRotation.studioRef("wf_a"), WatchfaceRotation.studioRef("wf_b")),
            currentActiveFaceId = "96",
            nowCal = mon0800,
        )
        assertNotNull(dec)
        assertEquals(WatchfaceRotation.studioRef("wf_b"), dec!!.targetFaceId)

        // encodeConfig / decodeConfig preserves autoFreeSlot=false, protectedFaceIds, and studio:<id> refs
        val encDyn = WatchfaceRotation.encodeConfig(dynCfg.copy(autoFreeSlot = false, protectedFaceIds = setOf("80", "85")))
        val decDyn = WatchfaceRotation.decodeConfig(encDyn)
        assertFalse(decDyn.autoFreeSlot)
        assertEquals(setOf("80", "85"), decDyn.protectedFaceIds)
        assertEquals(dynCfg.cycleFaceIds, decDyn.cycleFaceIds)
    }

    @Test
    fun notificationKeywordsNormalizationParsingDeduplicationAndSorting() {
        assertEquals("", NotificationKeywords.normalize(""))
        assertEquals("promocao acao", NotificationKeywords.normalize("  PrOmOçÃo Ação  "))

        val parsed = NotificationKeywords.parseRawKeywords("Promoção, promocao;  \n  Grupo Família ,  , iFood")
        assertEquals(listOf("Promoção", "Grupo Família", "iFood"), parsed)

        val norm = NotificationKeywords.prepareNormalized(listOf("  ", "Água", "agua", "Café"))
        assertEquals(listOf("agua", "cafe"), norm)

        assertFalse(NotificationKeywords.isBlocked("Promoção", "Texto", "App", emptyList()))
        assertFalse(NotificationKeywords.isBlocked("", "", "", norm))
        assertTrue(NotificationKeywords.isBlocked("", "", "Café Express", norm))
        assertFalse(NotificationKeywords.isBlocked("Oi", "Tudo bem", "WhatsApp", norm))

        assertEquals(
            listOf("Alpha", "beta", "Zeta"),
            NotificationKeywords.sortForDisplay(listOf("  Zeta ", "", "beta", "Alpha")),
        )
    }

    @Test
    fun emojiMapperHandlesEmptyAsciiBoundaryNonAsciiAndVariants() {
        assertEquals("", XiaomiEmojiMapper.convert(""))
        // 0x7F is highest ASCII byte -> fast-path unchanged
        assertEquals("Hello~\u007F", XiaomiEmojiMapper.convert("Hello~\u007F"))
        // 0x80+ non-ASCII text with no emoji passes through intact
        assertEquals("Ação Café \u0080", XiaomiEmojiMapper.convert("Ação Café \u0080"))
        // Both VS16 ❤️ and plain ❤ map to U+A04D
        assertEquals("\uA04D \uA04D \uA005 \uA005", XiaomiEmojiMapper.convert("\u2764\uFE0F \u2764 \u263A\uFE0F \u263A"))
    }

    // =========================================================================
    // 7. N69Watchface — size guards, V2/UNKNOWN formats, patch edge cases
    // =========================================================================

    @Test
    fun n69WatchfaceHandlesAllFormatsBoundarySizesAndPatching() {
        assertThrowsIllegalArgument { N69Watchface.parse("too_small.bin", ByteArray(0x7F)) }

        // Exact 0x80 bytes UNKNOWN format
        val unknownBuf = ByteArray(0x80) { 0x11 }
        val unk = N69Watchface.parse("mystery.bin", unknownBuf)
        assertEquals(N69Watchface.Format.UNKNOWN, unk.format)
        assertEquals(0L, unk.faceId)
        assertEquals("mystery.bin", unk.embeddedName)
        assertArrayEquals(unknownBuf, unk.withPatchedIdentity(123L, "Ignored"))

        // V2_5AA53412 format with numeric ID and non-numeric fallback
        val v2Buf = ByteArray(0x80)
        v2Buf[0] = 0x5A; v2Buf[1] = 0xA5.toByte(); v2Buf[2] = 0x34; v2Buf[3] = 0x12
        "987654".toByteArray().copyInto(v2Buf, 0x28)
        val v2 = N69Watchface.parse("v2.bin", v2Buf)
        assertEquals(N69Watchface.Format.V2_5AA53412, v2.format)
        assertEquals(987654L, v2.faceId)

        val v2BadId = v2Buf.copyOf()
        "notnum\u0000".toByteArray().copyInto(v2BadId, 0x28)
        assertEquals(0L, N69Watchface.parse("v2bad.bin", v2BadId).faceId)

        // N69 patch with null/blank name keeps original embedded name; >47-byte name truncates cleanly
        val n69Buf = ByteArray(0x80)
        n69Buf[0] = 0xCD.toByte(); n69Buf[1] = 0xAB.toByte(); n69Buf[2] = 0x34; n69Buf[3] = 0x12
        "Original".toByteArray().copyInto(n69Buf, N69Watchface.NAME_OFFSET)
        val wf = N69Watchface.parse("orig.bin", n69Buf)
        val patchedIdOnly = N69Watchface.parse("p.bin", wf.withPatchedIdentity(42L, null))
        assertEquals(42L, patchedIdOnly.faceId)
        assertEquals("Original", patchedIdOnly.embeddedName)

        val longName = "X".repeat(60)
        val patchedLong = N69Watchface.parse("l.bin", wf.withPatchedIdentity(99L, longName))
        assertEquals(47, patchedLong.embeddedName.length)
        assertEquals("X".repeat(47), patchedLong.embeddedName)
    }

    // =========================================================================
    // 8. GoogleMapsNavigationParser — units, maneuvers, geometry & throttle edges
    // =========================================================================

    @Test
    fun googleMapsParserCoversAllUnitsManeuversGeometryAndThrottleBoundaries() {
        // Distance unit conversions
        assertEquals(1250, GoogleMapsNavigationParser.parseDistanceMeters("1,25 km"))
        assertEquals(350, GoogleMapsNavigationParser.parseDistanceMeters("350 m"))
        assertEquals(1609, GoogleMapsNavigationParser.parseDistanceMeters("1 mi"))
        assertEquals(91, GoogleMapsNavigationParser.parseDistanceMeters("100 yd"))
        assertEquals(30, GoogleMapsNavigationParser.parseDistanceMeters("100 ft"))
        assertNull(GoogleMapsNavigationParser.parseDistanceMeters("Av. Paulista"))

        // Text maneuver detection across PT-BR & EN
        assertEquals(GoogleMapsNavigationParser.Maneuver.FINISH, GoogleMapsNavigationParser.detectManeuverFromText("Chegou ao destino"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.ROUNDABOUT, GoogleMapsNavigationParser.detectManeuverFromText("Na rotatória pegue a 2ª saída"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.UTURN, GoogleMapsNavigationParser.detectManeuverFromText("Faça o retorno à frente"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.SLIGHT_LEFT, GoogleMapsNavigationParser.detectManeuverFromText("Mantenha-se à esquerda"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.SLIGHT_RIGHT, GoogleMapsNavigationParser.detectManeuverFromText("Keep right onto ramp"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.LEFT, GoogleMapsNavigationParser.detectManeuverFromText("Turn left"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.RIGHT, GoogleMapsNavigationParser.detectManeuverFromText("Vire à direita"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.MERGE, GoogleMapsNavigationParser.detectManeuverFromText("Pegue a saída 12"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.STRAIGHT, GoogleMapsNavigationParser.detectManeuverFromText("Siga em frente"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.UNKNOWN, GoogleMapsNavigationParser.detectManeuverFromText("Av. Paralela"))

        // Reject blank, transient noise, and non-navigation promo notifications
        assertNull(GoogleMapsNavigationParser.parse(GoogleMapsNavigationParser.RawInput("", "")))
        assertNull(GoogleMapsNavigationParser.parse(GoogleMapsNavigationParser.RawInput("Recalculando rota...", "", isOngoing = true)))
        assertNull(GoogleMapsNavigationParser.parse(GoogleMapsNavigationParser.RawInput("Avalie este lugar", "Restaurante X", isOngoing = false)))

        // Swapped title/text (distance in text, street in title) + nav category
        val swapped = GoogleMapsNavigationParser.parse(
            GoogleMapsNavigationParser.RawInput(
                title = "Rua Augusta",
                text = "200 m",
                subText = "12 min · 4,2 km · 18:10",
                isNavCategory = true,
            )
        )!!
        assertEquals(200, swapped.distanceMeters)
        assertEquals("Rua Augusta", swapped.instruction)
        assertTrue(swapped.watchTitle().contains("200 m"))

        // Geometric 32x32 icon fallback (LEFT, RIGHT, STRAIGHT, invalid size, sparse/dense rejection)
        assertEquals(GoogleMapsNavigationParser.Maneuver.UNKNOWN, GoogleMapsNavigationParser.classifyIconMask32(IntArray(16)))
        assertEquals(GoogleMapsNavigationParser.Maneuver.UNKNOWN, GoogleMapsNavigationParser.classifyIconMask32(IntArray(32))) // 0 bits
        assertEquals(GoogleMapsNavigationParser.Maneuver.UNKNOWN, GoogleMapsNavigationParser.classifyIconMask32(IntArray(32) { -1 })) // 1024 bits

        val straightMask = IntArray(32) { 0x0003C000 } // centered 4px vertical shaft (128 bits)
        assertEquals(GoogleMapsNavigationParser.Maneuver.STRAIGHT, GoogleMapsNavigationParser.classifyIconMask32(straightMask))

        val leftMask = IntArray(32) { y -> if (y < 16) 0x3FC00000 else 0x0003C000 } // top shifted left
        assertEquals(GoogleMapsNavigationParser.Maneuver.LEFT, GoogleMapsNavigationParser.classifyIconMask32(leftMask))

        val rightMask = IntArray(32) { y -> if (y < 16) 0x000003FC else 0x0003C000 } // top shifted right
        assertEquals(GoogleMapsNavigationParser.Maneuver.RIGHT, GoogleMapsNavigationParser.classifyIconMask32(rightMask))

        // AlertThrottle exact bucket boundaries & cooldowns
        assertEquals(3, GoogleMapsNavigationParser.AlertThrottle.distanceBucket(null))
        assertEquals(0, GoogleMapsNavigationParser.AlertThrottle.distanceBucket(50))
        assertEquals(1, GoogleMapsNavigationParser.AlertThrottle.distanceBucket(51))
        assertEquals(1, GoogleMapsNavigationParser.AlertThrottle.distanceBucket(200))
        assertEquals(2, GoogleMapsNavigationParser.AlertThrottle.distanceBucket(201))
        assertEquals(2, GoogleMapsNavigationParser.AlertThrottle.distanceBucket(500))
        assertEquals(3, GoogleMapsNavigationParser.AlertThrottle.distanceBucket(501))

        val throttle = GoogleMapsNavigationParser.AlertThrottle(sameTurnCooldownMs = 6_000L, newTurnCooldownMs = 1_500L)
        val tFar = GoogleMapsNavigationParser.ParsedTurn(GoogleMapsNavigationParser.Maneuver.RIGHT, "800 m", 800, "Av A", "", "RIGHT|av a")
        val tMid = tFar.copy(distanceLabel = "400 m", distanceMeters = 400)
        val tNew = GoogleMapsNavigationParser.ParsedTurn(GoogleMapsNavigationParser.Maneuver.LEFT, "150 m", 150, "Rua B", "", "LEFT|rua b")

        assertTrue(throttle.shouldAlert(tFar, 10_000L))
        // New turn within 1.5s debounce -> suppressed; at exact 1500ms -> allowed
        assertFalse(throttle.shouldAlert(tNew, 11_499L))
        assertTrue(throttle.shouldAlert(tNew, 11_500L))
        // Same turn closer bucket within 6s cooldown -> suppressed; at exact 6000ms -> allowed
        val tNewClose = tNew.copy(distanceLabel = "40 m", distanceMeters = 40)
        assertFalse(throttle.shouldAlert(tNewClose, 17_499L))
        assertTrue(throttle.shouldAlert(tNewClose, 17_500L))
        // Reset allows immediate re-alert on same turn
        throttle.reset()
        assertTrue(throttle.shouldAlert(tMid, 17_501L))
        assertNotEquals(tFar.stepKey, tNew.stepKey)
    }

    // =========================================================================
    // 9. NotificationIconEncoder — circular mask, corner detection & zero-alpha
    // =========================================================================

    @Test
    fun notificationIconEncoderMasksOpaqueSquaresAndZeroesTransparentRgb() {
        val red = 0xFFEA1D2C.toInt() // iFood red
        val size = 16
        val opaqueSquare = IntArray(size * size) { red }
        assertTrue(com.pimentel.band9uploader.features.NotificationIconEncoder.hasOpaqueSquareCorners(opaqueSquare, size, size))

        // Transparent corner -> already shaped, must not force-mask
        val shaped = opaqueSquare.copyOf().also { it[1 * size + 1] = 0x00000000 }
        assertFalse(com.pimentel.band9uploader.features.NotificationIconEncoder.hasOpaqueSquareCorners(shaped, size, size))
        assertFalse(com.pimentel.band9uploader.features.NotificationIconEncoder.hasOpaqueSquareCorners(IntArray(4), 2, 2))

        // Circular mask clears corners to 0x00000000 and keeps center solid red
        val masked = com.pimentel.band9uploader.features.NotificationIconEncoder.applyCircularMaskToPixels(opaqueSquare, size, size)
        assertEquals(0, masked[0])
        assertEquals(0, masked[size - 1])
        assertEquals(0, masked[(size - 1) * size])
        assertEquals(0, masked[size * size - 1])
        assertEquals(red, masked[(size / 2) * size + (size / 2)])

        // Zero-alpha pixel with garbage RGB (0x00FF8844) MUST encode as all-zero bytes in ARGB8565, ABGR8565 & ARGB8888
        val dirtyZeroAlpha = intArrayOf(0x00FF8844, 0xFFFF0000.toInt())
        val a8565 = com.pimentel.band9uploader.features.NotificationIconEncoder.encodePixels(
            dirtyZeroAlpha, com.pimentel.band9uploader.features.NotificationIconEncoder.FMT_ARGB_8565_LE
        )!!
        assertEquals(0.toByte(), a8565[0]); assertEquals(0.toByte(), a8565[1]); assertEquals(0.toByte(), a8565[2])
        assertEquals(0x00.toByte(), a8565[3]); assertEquals(0xF8.toByte(), a8565[4]); assertEquals(0xFF.toByte(), a8565[5])

        val abgr8565 = com.pimentel.band9uploader.features.NotificationIconEncoder.encodePixels(
            dirtyZeroAlpha, com.pimentel.band9uploader.features.NotificationIconEncoder.FMT_ABGR_8565_LE
        )!!
        assertEquals(0.toByte(), abgr8565[0]); assertEquals(0.toByte(), abgr8565[1]); assertEquals(0.toByte(), abgr8565[2])
        // Swapped red->blue channel (0x001F in LE)
        assertEquals(0x1F.toByte(), abgr8565[3]); assertEquals(0x00.toByte(), abgr8565[4]); assertEquals(0xFF.toByte(), abgr8565[5])

        val a8888 = com.pimentel.band9uploader.features.NotificationIconEncoder.encodePixels(
            dirtyZeroAlpha, com.pimentel.band9uploader.features.NotificationIconEncoder.FMT_ARGB_8888_LE
        )!!
        assertEquals(0.toByte(), a8888[0]); assertEquals(0.toByte(), a8888[1]); assertEquals(0.toByte(), a8888[2]); assertEquals(0.toByte(), a8888[3])

        val rgb565Be = com.pimentel.band9uploader.features.NotificationIconEncoder.encodePixels(
            intArrayOf(0xFFFF0000.toInt()), com.pimentel.band9uploader.features.NotificationIconEncoder.FMT_RGB_565_BE
        )!!
        assertEquals(0xF8.toByte(), rgb565Be[0]); assertEquals(0x00.toByte(), rgb565Be[1])

        val rgb888 = com.pimentel.band9uploader.features.NotificationIconEncoder.encodePixels(
            intArrayOf(0xFF112233.toInt()), com.pimentel.band9uploader.features.NotificationIconEncoder.FMT_RGB_888
        )!!
        assertArrayEquals(byteArrayOf(0x11, 0x22, 0x33), rgb888)
        assertNull(com.pimentel.band9uploader.features.NotificationIconEncoder.encodePixels(dirtyZeroAlpha, 99))

        // Single-slice MASS upload sizing: APP_ICON (50) MUST fit in 1 slice when <= peerMaxPacketSize
        // (N69 firmware erases 4KB flash and writes 2352B on EVERY received slice!)
        val enc = com.pimentel.band9uploader.features.NotificationIconEncoder
        val iconPayloadSize = 22 + 28 * 28 * 3 + 4 // 2378 bytes
        val iconType = com.pimentel.band9uploader.protocol.XiaomiProto.MASS_DATA_TYPE_APP_ICON
        val faceType = com.pimentel.band9uploader.protocol.XiaomiProto.MASS_DATA_TYPE_WATCHFACE
        val iconChunkFromZero = enc.resolveUploadChunkSize(iconType, 0, iconPayloadSize, 32_768)
        assertEquals(iconPayloadSize + 4, iconChunkFromZero)
        assertEquals(1, (iconPayloadSize + (iconChunkFromZero - 4) - 1) / (iconChunkFromZero - 4))
        // Even if watch reported 2048, single-slice overrides to avoid 2-part flash overwrite
        assertEquals(iconPayloadSize + 4, enc.resolveUploadChunkSize(iconType, 2048, iconPayloadSize, 32_768))
        // Huge icon exceeding maxSlice falls back to negotiated/maxSlice
        assertEquals(4096, enc.resolveUploadChunkSize(iconType, 0, 50_000, 4096))
        assertEquals(1024, enc.resolveUploadChunkSize(iconType, 1024, 50_000, 4096))
        // Watchfaces (16) keep negotiated chunk or 2048 default
        assertEquals(1024, enc.resolveUploadChunkSize(faceType, 1024, 300_000, 32_768))
        assertEquals(2048, enc.resolveUploadChunkSize(faceType, 0, 300_000, 32_768))

        // Wire app_id versioning: ROM apps stay verbatim; non-ROM apps are <=28 chars & deterministic
        assertTrue(enc.isBuiltInRomPackage("com.whatsapp"))
        assertTrue(enc.isBuiltInRomPackage("com.microsoft.teams"))
        assertFalse(enc.isBuiltInRomPackage("br.com.ifood.benefits"))
        assertEquals("com.whatsapp", enc.wireAppId("com.whatsapp", 2))
        assertEquals("br.com.ifood.benefits", enc.wireAppId("br.com.ifood.benefits", 1))
        assertEquals("i2.br.com.ifood.benefits", enc.wireAppId("br.com.ifood.benefits", 2))
        assertTrue(enc.wireAppId("br.com.ifood.benefits", 2).length <= enc.MAX_WIRE_APP_ID_LEN)
        val longAdm = enc.wireAppId("com.google.android.apps.adm", 2)
        val longMaps = enc.wireAppId("com.google.android.apps.maps", 2)
        assertTrue(longAdm.length <= enc.MAX_WIRE_APP_ID_LEN)
        assertTrue(longMaps.length <= enc.MAX_WIRE_APP_ID_LEN)
        assertTrue(longAdm.startsWith("i2."))
        assertNotEquals(longAdm, longMaps)
        assertEquals(longAdm, enc.wireAppId("com.google.android.apps.adm", 2))
    }

    // =========================================================================
    // 10. VoipCallMuteParser — Teams & Discord PT-BR/EN call mute & projection
    // =========================================================================

    @Test
    fun voipCallMuteParserClassifiesTeamsAndDiscordCallsActionsAndProjections() {
        assertTrue(VoipCallMuteParser.isSupportedPackage("com.microsoft.teams"))
        assertTrue(VoipCallMuteParser.isSupportedPackage("com.discord"))
        assertTrue(VoipCallMuteParser.isSupportedPackage("com.discord.beta"))
        assertFalse(VoipCallMuteParser.isSupportedPackage("com.whatsapp"))
        assertEquals("", VoipCallMuteParser.normalizeAscii(""))

        // Critical substring ordering: "Desativar mudo" MUST classify as UNMUTE, NOT MUTE;
        // "Desensurdecer" / "Undeafen" MUST classify as UNDEAFEN, NOT DEAFEN!
        assertEquals(VoipCallMuteParser.ActionKind.UNMUTE, VoipCallMuteParser.classifyAction("Desativar mudo"))
        assertEquals(VoipCallMuteParser.ActionKind.UNMUTE, VoipCallMuteParser.classifyAction("Ativar som"))
        assertEquals(VoipCallMuteParser.ActionKind.UNMUTE, VoipCallMuteParser.classifyAction("Unmute"))
        assertEquals(VoipCallMuteParser.ActionKind.MUTE, VoipCallMuteParser.classifyAction("Ativar mudo"))
        assertEquals(VoipCallMuteParser.ActionKind.MUTE, VoipCallMuteParser.classifyAction("Silenciar"))
        assertEquals(VoipCallMuteParser.ActionKind.MUTE, VoipCallMuteParser.classifyAction("Mute"))
        assertEquals(VoipCallMuteParser.ActionKind.MUTE_TOGGLE, VoipCallMuteParser.classifyAction("Mudo"))
        assertEquals(VoipCallMuteParser.ActionKind.MUTE_TOGGLE, VoipCallMuteParser.classifyAction("Mic"))
        assertEquals(VoipCallMuteParser.ActionKind.UNDEAFEN, VoipCallMuteParser.classifyAction("Desensurdecer"))
        assertEquals(VoipCallMuteParser.ActionKind.UNDEAFEN, VoipCallMuteParser.classifyAction("Undeafen"))
        assertEquals(VoipCallMuteParser.ActionKind.DEAFEN, VoipCallMuteParser.classifyAction("Ensurdecer"))
        assertEquals(VoipCallMuteParser.ActionKind.DEAFEN, VoipCallMuteParser.classifyAction("Deafen"))
        assertEquals(VoipCallMuteParser.ActionKind.HAND, VoipCallMuteParser.classifyAction("Levantar a mão"))
        assertEquals(VoipCallMuteParser.ActionKind.SPEAKER, VoipCallMuteParser.classifyAction("Viva-voz"))
        assertEquals(VoipCallMuteParser.ActionKind.ANSWER, VoipCallMuteParser.classifyAction("Atender"))
        assertEquals(VoipCallMuteParser.ActionKind.HANGUP, VoipCallMuteParser.classifyAction("Desconectar"))
        assertEquals(VoipCallMuteParser.ActionKind.OTHER, VoipCallMuteParser.classifyAction("Responder"))
        assertEquals(VoipCallMuteParser.ActionKind.OTHER, VoipCallMuteParser.classifyAction("   "))

        // 1. Teams active meeting (PT-BR, live mic + hand + speaker)
        val teamsLive = VoipCallMuteParser.parse(
            VoipCallMuteParser.RawNotification(
                packageName = "com.microsoft.teams",
                key = "k_teams",
                title = "Daily Standup",
                text = "Reunião em andamento",
                isOngoing = true,
                isCallCategory = true,
                actions = listOf(
                    VoipCallMuteParser.RawAction(0, "Ativar mudo"),
                    VoipCallMuteParser.RawAction(1, "Levantar a mão"),
                    VoipCallMuteParser.RawAction(2, "Viva-voz"),
                    VoipCallMuteParser.RawAction(3, "Encerrar"),
                ),
            )
        )!!
        assertEquals(VoipCallMuteParser.VoipApp.TEAMS, teamsLive.app)
        assertEquals(VoipCallMuteParser.MuteState.UNMUTED, teamsLive.muteState)
        assertFalse(teamsLive.isDeafened)
        assertEquals(0, teamsLive.muteActionIndex)
        assertEquals(1, teamsLive.secondaryActionIndex)
        assertEquals(VoipCallMuteParser.ActionKind.HAND, teamsLive.secondaryActionKind)
        assertEquals(2, teamsLive.speakerActionIndex)
        val projLive = VoipCallMuteParser.buildWatchMediaProjection(teamsLive, VoipCallMuteParser.resolveEffectiveMuted(teamsLive, null, false))
        assertTrue(projLive.isPlaying)
        assertEquals("MIC ATIVO", projLive.title)
        assertEquals("Teams · Mutar", projLive.artist)

        // 2. Discord active voice channel (PT-BR, muted + deafened)
        val discordDeaf = VoipCallMuteParser.parse(
            VoipCallMuteParser.RawNotification(
                packageName = "com.discord",
                key = "k_disc",
                title = "Conectado à voz",
                text = "Sala Geral",
                isOngoing = true,
                isCallCategory = false,
                actions = listOf(
                    VoipCallMuteParser.RawAction(0, "Ativar som"),
                    VoipCallMuteParser.RawAction(1, "Desensurdecer"),
                    VoipCallMuteParser.RawAction(2, "Desconectar"),
                ),
            )
        )!!
        assertEquals(VoipCallMuteParser.VoipApp.DISCORD, discordDeaf.app)
        assertEquals(VoipCallMuteParser.MuteState.MUTED, discordDeaf.muteState)
        assertTrue(discordDeaf.isDeafened)
        assertEquals(0, discordDeaf.muteActionIndex)
        assertEquals(1, discordDeaf.secondaryActionIndex)
        assertEquals(VoipCallMuteParser.ActionKind.UNDEAFEN, discordDeaf.secondaryActionKind)
        val projDeaf = VoipCallMuteParser.buildWatchMediaProjection(discordDeaf, true)
        assertFalse(projDeaf.isPlaying)
        assertEquals("ENSURDECIDO", projDeaf.title)
        assertEquals("Discord · Ouvir", projDeaf.artist)

        // 3. Muted (not deafened) projection + optimistic/system fallback when MuteState is UNKNOWN
        val teamsMuted = teamsLive.copy(muteState = VoipCallMuteParser.MuteState.MUTED)
        val projMuted = VoipCallMuteParser.buildWatchMediaProjection(teamsMuted, true)
        assertFalse(projMuted.isPlaying)
        assertEquals("MIC MUTADO", projMuted.title)
        assertEquals("Teams · Falar", projMuted.artist)

        val unknownStateCall = VoipCallMuteParser.parse(
            VoipCallMuteParser.RawNotification(
                packageName = "com.microsoft.teams",
                key = "k_unk",
                title = "",
                text = "Chamada em andamento",
                isOngoing = true,
                isCallCategory = false,
                actions = listOf(VoipCallMuteParser.RawAction(0, "Mudo")),
            )
        )!!
        assertEquals(VoipCallMuteParser.MuteState.UNKNOWN, unknownStateCall.muteState)
        assertEquals("Chamada em andamento", unknownStateCall.callLabel)
        assertTrue(VoipCallMuteParser.resolveEffectiveMuted(unknownStateCall, optimisticMuted = true, systemMicMuted = false))
        assertFalse(VoipCallMuteParser.resolveEffectiveMuted(unknownStateCall, optimisticMuted = false, systemMicMuted = true))
        assertTrue(VoipCallMuteParser.resolveEffectiveMuted(unknownStateCall, optimisticMuted = null, systemMicMuted = true))

        // Body text infers muted when action is ambiguous ("Microfone silenciado")
        val bodyMuted = VoipCallMuteParser.parse(
            VoipCallMuteParser.RawNotification(
                packageName = "com.discord",
                key = "k_body",
                title = "Voice Connected",
                text = "You are muted",
                isOngoing = true,
                isCallCategory = false,
                isAudioInCommunication = true,
            )
        )!!
        assertEquals(VoipCallMuteParser.MuteState.MUTED, bodyMuted.muteState)

        // 4. Rejects non-supported app, group summary, normal chat message, and incoming ringing call
        assertNull(VoipCallMuteParser.parse(VoipCallMuteParser.RawNotification("com.whatsapp", "k", "Call", "Em chamada", true, true)))
        assertNull(VoipCallMuteParser.parse(VoipCallMuteParser.RawNotification("com.microsoft.teams", "k", "Calls", "", true, true, isGroupSummary = true)))
        assertNull(VoipCallMuteParser.parse(VoipCallMuteParser.RawNotification("com.microsoft.teams", "k", "João", "Oi, tudo bem?", false, false)))
        assertNull(
            VoipCallMuteParser.parse(
                VoipCallMuteParser.RawNotification(
                    packageName = "com.microsoft.teams",
                    key = "k_ring",
                    title = "Maria ligando...",
                    text = "Chamada recebida",
                    isOngoing = true,
                    isCallCategory = true,
                    actions = listOf(VoipCallMuteParser.RawAction(0, "Atender"), VoipCallMuteParser.RawAction(1, "Recusar")),
                )
            )
        )

        // 5. Teams Android CallStyle ongoing notification (empty actions[] but hasCallStyleHangUp=true)
        val callStyleTeams = VoipCallMuteParser.parse(
            VoipCallMuteParser.RawNotification(
                packageName = "com.microsoft.teams",
                key = "k_cs",
                title = "Reunião semanal",
                text = "00:12",
                isOngoing = true,
                isCallCategory = true,
                actions = emptyList(),
                hasCallStyleHangUp = true,
            )
        )!!
        assertEquals(VoipCallMuteParser.VoipApp.TEAMS, callStyleTeams.app)
        assertNull(callStyleTeams.muteActionIndex)

        // 6. Native Android AudioManager VoIP & Cellular mode detection (works without any notification!)
        assertFalse(VoipCallMuteParser.isVoiceCallAudioMode(VoipCallMuteParser.AUDIO_MODE_NORMAL))
        assertFalse(VoipCallMuteParser.isVoiceCallAudioMode(VoipCallMuteParser.AUDIO_MODE_RINGTONE))
        assertFalse(VoipCallMuteParser.isVoiceCallAudioMode(VoipCallMuteParser.AUDIO_MODE_CALL_SCREENING))
        assertTrue(VoipCallMuteParser.isVoiceCallAudioMode(VoipCallMuteParser.AUDIO_MODE_IN_COMMUNICATION))
        assertTrue(VoipCallMuteParser.isVoiceCallAudioMode(VoipCallMuteParser.AUDIO_MODE_IN_CALL))
        assertTrue(VoipCallMuteParser.isVoiceCallAudioMode(VoipCallMuteParser.AUDIO_MODE_COMMUNICATION_REDIRECT))
        assertTrue(VoipCallMuteParser.isVoiceCallAudioMode(VoipCallMuteParser.AUDIO_MODE_CALL_REDIRECT))
        assertEquals("IN_COMMUNICATION", VoipCallMuteParser.audioModeName(VoipCallMuteParser.AUDIO_MODE_IN_COMMUNICATION))
        assertEquals("IN_CALL", VoipCallMuteParser.audioModeName(VoipCallMuteParser.AUDIO_MODE_IN_CALL))
        assertEquals("NORMAL", VoipCallMuteParser.audioModeName(VoipCallMuteParser.AUDIO_MODE_NORMAL))
        assertEquals("MODE(99)", VoipCallMuteParser.audioModeName(99))

        assertNull(VoipCallMuteParser.buildSystemAudioCall(VoipCallMuteParser.AUDIO_MODE_NORMAL, false))
        val voipFallback = VoipCallMuteParser.resolveActiveCall(null, VoipCallMuteParser.AUDIO_MODE_IN_COMMUNICATION, systemMicMuted = true)!!
        assertEquals(VoipCallMuteParser.VoipApp.GENERIC_VOIP, voipFallback.app)
        assertEquals(VoipCallMuteParser.MuteState.MUTED, voipFallback.muteState)
        assertEquals("MIC MUTADO", VoipCallMuteParser.buildWatchMediaProjection(voipFallback, true).title)

        val cellularFallback = VoipCallMuteParser.resolveActiveCall(null, VoipCallMuteParser.AUDIO_MODE_IN_CALL, systemMicMuted = false)!!
        assertEquals(VoipCallMuteParser.VoipApp.CELLULAR, cellularFallback.app)
        assertEquals(VoipCallMuteParser.MuteState.UNMUTED, cellularFallback.muteState)

        // Notification-enriched Teams/Discord call takes precedence over generic AudioManager fallback
        assertEquals(
            teamsLive,
            VoipCallMuteParser.resolveActiveCall(teamsLive, VoipCallMuteParser.AUDIO_MODE_IN_COMMUNICATION, systemMicMuted = false),
        )
        assertNull(VoipCallMuteParser.resolveActiveCall(null, VoipCallMuteParser.AUDIO_MODE_NORMAL, systemMicMuted = false))
    }

    // =========================================================================
    // 11. PcBridgeClient — LAN security guard, JSON/HTTP parsing & loopback E2E
    // =========================================================================

    @Test
    fun pcBridgeClientEnforcesPrivateLanGuardsParsesJsonAndTalksOverLoopback() {
        // 1. Strict RFC1918 / loopback / .local security guard (NEVER allows public internet IPs!)
        assertTrue(PcBridgeClient.isPrivateLanHost("192.168.1.42"))
        assertTrue(PcBridgeClient.isPrivateLanHost("10.0.0.5"))
        assertTrue(PcBridgeClient.isPrivateLanHost("172.16.0.1"))
        assertTrue(PcBridgeClient.isPrivateLanHost("172.31.255.254"))
        assertTrue(PcBridgeClient.isPrivateLanHost("127.0.0.1"))
        assertTrue(PcBridgeClient.isPrivateLanHost("localhost"))
        assertTrue(PcBridgeClient.isPrivateLanHost("meu-pc.local"))
        assertFalse(PcBridgeClient.isPrivateLanHost("8.8.8.8"))
        assertFalse(PcBridgeClient.isPrivateLanHost("172.15.0.1"))
        assertFalse(PcBridgeClient.isPrivateLanHost("172.32.0.1"))
        assertFalse(PcBridgeClient.isPrivateLanHost("192.169.1.1"))
        assertFalse(PcBridgeClient.isPrivateLanHost("192.168.1.256"))
        assertFalse(PcBridgeClient.isPrivateLanHost("192.168.-1.1"))
        assertFalse(PcBridgeClient.isPrivateLanHost("192.168.1.abc"))
        assertFalse(PcBridgeClient.isPrivateLanHost("evil.com"))
        assertFalse(PcBridgeClient.isPrivateLanHost("192.168.1.1/evil"))
        assertFalse(PcBridgeClient.isPrivateLanHost("192.168.1.1 @"))
        assertFalse(PcBridgeClient.isPrivateLanHost("user@192.168.1.1"))
        assertFalse(PcBridgeClient.isPrivateLanHost(""))

        assertEquals("192.168.1.10" to 8942, PcBridgeClient.parseHostAndPort("http://192.168.1.10/status"))
        assertEquals("192.168.1.10" to 9001, PcBridgeClient.parseHostAndPort("192.168.1.10:9001"))
        assertEquals("192.168.1.10" to 8942, PcBridgeClient.parseHostAndPort("192.168.1.10:0"))
        assertEquals("192.168.1.10" to 8942, PcBridgeClient.parseHostAndPort("192.168.1.10:70000"))
        assertEquals("4F8K92QX", PcBridgeClient.normalizePin(" 4f8k-92qx "))
        assertEquals(PcBridgeClient.Mode.PC_MIC, PcBridgeClient.Mode.fromPref("pc_mic"))
        assertEquals(PcBridgeClient.Mode.PC_MEDIA, PcBridgeClient.Mode.fromPref("PC_MEDIA"))
        assertEquals(PcBridgeClient.Mode.AUTO, PcBridgeClient.Mode.fromPref("unknown"))
        assertTrue(PcBridgeClient.Mode.AUTO.label.isNotBlank())

        // Rejects public host & short PIN before opening any socket
        val pubErr = PcBridgeClient.getStatus("8.8.8.8", 8942, "ABCD-1234") as PcBridgeClient.Result.Error
        assertTrue(pubErr.reason.contains("rede local", ignoreCase = true))
        assertFalse(pubErr.unauthorized)
        val pinErr = PcBridgeClient.getStatus("127.0.0.1", 8942, "12345") as PcBridgeClient.Result.Error
        assertTrue(pinErr.reason.contains("PIN", ignoreCase = true))

        // 2. Discovery JSON & HTTP status response parsing (200 / 401 / 500 / malformed)
        val disc = PcBridgeClient.parseDiscoveryJson(
            "192.168.1.25",
            """{"magic":"BAND9_PC_BRIDGE","host":"DESKTOP-LEO","port":8942,"version":"2.14.0","mac":"11:22:33:44:55:66","macs":["11:22:33:44:55:66","AA:BB:CC:DD:EE:FF"]}"""
        )!!
        assertEquals("DESKTOP-LEO", disc.host)
        assertEquals(8942, disc.port)
        assertEquals("2.14.0", disc.version)
        assertEquals(2, disc.macs.size)
        assertTrue(disc.matchesMac("aa:bb:cc:dd:ee:ff"))
        assertFalse(disc.matchesMac(""))
        assertNull(PcBridgeClient.parseDiscoveryJson("192.168.1.25", """{"magic":"OTHER"}"""))

        val unauth = PcBridgeClient.parseHttpStatusResponse("HTTP/1.1 401 Unauthorized\r\n\r\n{\"error\":\"bad\"}".toByteArray()) as PcBridgeClient.Result.Error
        assertTrue(unauth.unauthorized)
        assertTrue(PcBridgeClient.parseHttpStatusResponse("HTTP/1.1 500 Error\r\n\r\n".toByteArray()) is PcBridgeClient.Result.Error)
        assertTrue(PcBridgeClient.parseHttpStatusResponse("HTTP/1.1 200 OK\r\n\r\nnot-json".toByteArray()) is PcBridgeClient.Result.Error)
        assertTrue(PcBridgeClient.parseHttpStatusResponse("MALFORMED".toByteArray()) is PcBridgeClient.Result.Error)
        assertNull(PcBridgeClient.parseStatusJson("{}"))

        // 3. Watch media snapshot projections across PC_MIC, Teams meeting, and PC_MEDIA
        val stTeams = PcBridgeClient.PcStatus("PC-LEO", "2.13.0", false, 80, true, true, true, false, "teams", true, "ok")
        val snapTeams = PcBridgeClient.buildWatchMediaSnapshot(stTeams, PcBridgeClient.Mode.AUTO)
        assertEquals(com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_STATE_PAUSED, snapTeams.state)
        assertEquals("PC: MIC MUTADO", snapTeams.title)
        assertEquals("Teams PC · Falar", snapTeams.artist)
        assertEquals(80, snapTeams.volumePercent)

        val stMedia = stTeams.copy(teamsInMeeting = false, effectiveMuted = false, volumePercent = 65)
        val snapMedia = PcBridgeClient.buildWatchMediaSnapshot(stMedia, PcBridgeClient.Mode.PC_MEDIA)
        assertEquals(com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_STATE_PLAYING, snapMedia.state)
        assertEquals("MÍDIA PC", snapMedia.title)
        assertTrue(snapMedia.artist.contains("65%"))

        val snapMicLive = PcBridgeClient.buildWatchMediaSnapshot(stMedia, PcBridgeClient.Mode.PC_MIC)
        assertEquals("PC: MIC ATIVO", snapMicLive.title)
        assertEquals("Mic PC · Mutar", snapMicLive.artist)

        val stActiveMic = stMedia.copy(micInUse = true, activeApp = "Discord", activeMicCount = 1, totalMicCount = 5)
        assertTrue(stActiveMic.hasActivePcCall)
        val snapDiscord = PcBridgeClient.buildWatchMediaSnapshot(stActiveMic, PcBridgeClient.Mode.AUTO)
        assertEquals("Discord PC · Mutar", snapDiscord.artist)
        assertEquals("PC: MIC ATIVO", snapDiscord.title)

        // 3b. Watch button mapping: in PC_MIC or active PC call, ⏮ / ▶❚❚ / ⏭ ALL toggle mic mute;
        // in idle PC_MEDIA, they remain play/pause, next, and prev; +/- always adjusts volume.
        for (cmd in listOf(
            com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_PLAY,
            com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_PAUSE,
            com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_STOP,
            com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_NEXT,
            com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_PREV,
        )) {
            assertEquals(PcBridgeClient.WatchAction.TOGGLE_MIC, PcBridgeClient.resolveWatchAction(cmd, PcBridgeClient.Mode.PC_MIC, stMedia))
            assertEquals(PcBridgeClient.WatchAction.TOGGLE_MIC, PcBridgeClient.resolveWatchAction(cmd, PcBridgeClient.Mode.AUTO, stActiveMic))
            assertEquals(PcBridgeClient.WatchAction.TOGGLE_MIC, PcBridgeClient.resolveWatchAction(cmd, PcBridgeClient.Mode.PC_MEDIA, stActiveMic))
        }
        assertEquals(PcBridgeClient.WatchAction.MEDIA_PLAY_PAUSE, PcBridgeClient.resolveWatchAction(com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_PLAY, PcBridgeClient.Mode.PC_MEDIA, stMedia))
        assertEquals(PcBridgeClient.WatchAction.MEDIA_PLAY_PAUSE, PcBridgeClient.resolveWatchAction(com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_PAUSE, PcBridgeClient.Mode.PC_MEDIA, stMedia))
        assertEquals(PcBridgeClient.WatchAction.MEDIA_PLAY_PAUSE, PcBridgeClient.resolveWatchAction(com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_STOP, PcBridgeClient.Mode.PC_MEDIA, stMedia))
        assertEquals(PcBridgeClient.WatchAction.MEDIA_NEXT, PcBridgeClient.resolveWatchAction(com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_NEXT, PcBridgeClient.Mode.PC_MEDIA, stMedia))
        assertEquals(PcBridgeClient.WatchAction.MEDIA_PREV, PcBridgeClient.resolveWatchAction(com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_PREV, PcBridgeClient.Mode.PC_MEDIA, stMedia))
        assertEquals(PcBridgeClient.WatchAction.MEDIA_NEXT, PcBridgeClient.resolveWatchAction(com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_NEXT, PcBridgeClient.Mode.PC_MEDIA, null))
        assertEquals(PcBridgeClient.WatchAction.ADJUST_VOLUME, PcBridgeClient.resolveWatchAction(com.pimentel.band9uploader.protocol.XiaomiProto.MEDIA_CMD_ADJUST_VOLUME, PcBridgeClient.Mode.PC_MIC, stMedia))
        assertEquals(PcBridgeClient.WatchAction.REFRESH_STATUS, PcBridgeClient.resolveWatchAction(99, PcBridgeClient.Mode.PC_MIC, stMedia))

        // 4. Real local TCP loopback round-trip against an in-process mock ServerSocket (status, mic, hand, volume, media)
        val pathsSeen = mutableListOf<String>()
        val srv = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val port = srv.localPort
        val worker = Thread {
            srv.use { s ->
                repeat(4) {
                    s.accept().use { client ->
                        val reader = client.getInputStream().bufferedReader()
                        val reqLine = reader.readLine().orEmpty()
                        var tokenHeader = ""
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("X-Band9-Token:", ignoreCase = true)) {
                                tokenHeader = line.substringAfter(':').trim()
                            }
                        }
                        pathsSeen.add("$reqLine|$tokenHeader")
                        val body = """{"host":"WIN-TEST","version":"2.13.0","micMuted":true,"volumePercent":72,"teamsConnected":true,"teamsInMeeting":false,"teamsMuted":false,"teamsHandRaised":true,"activeSource":"windows","effectiveMuted":true,"message":"ok"}"""
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\n\r\n$body"
                        client.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        client.getOutputStream().flush()
                    }
                }
            }
        }
        worker.start()
        val okMic = PcBridgeClient.toggleMic("127.0.0.1", port, "AB12-CD34", timeoutMs = 2_000) as PcBridgeClient.Result.Ok
        val okHand = PcBridgeClient.toggleTeamsHand("127.0.0.1", port, "AB12-CD34", timeoutMs = 2_000) as PcBridgeClient.Result.Ok
        val okVol = PcBridgeClient.setVolume("127.0.0.1", port, "AB12-CD34", 72, timeoutMs = 2_000) as PcBridgeClient.Result.Ok
        val okMedia = PcBridgeClient.sendMediaKey("127.0.0.1", port, "AB12-CD34", "next", timeoutMs = 2_000) as PcBridgeClient.Result.Ok
        worker.join(2_000)
        assertEquals("WIN-TEST", okMic.value.host)
        assertEquals("2.13.0", okMic.value.version)
        assertTrue(okMic.value.micMuted)
        assertTrue(okMic.value.effectiveMuted)
        assertTrue(okMic.value.teamsConnected)
        assertFalse(okMic.value.teamsMuted)
        assertEquals("windows", okMic.value.activeSource)
        assertFalse(okMic.value.micInUse)
        assertEquals(0, okMic.value.activeMicCount)
        assertEquals(0, okMic.value.totalMicCount)
        assertEquals("", okMic.value.mac)
        assertTrue(okMic.value.macs.isEmpty())
        assertTrue(okHand.value.teamsHandRaised)
        assertEquals(72, okVol.value.volumePercent)
        assertEquals("ok", okMedia.value.message)
        assertEquals(4, pathsSeen.size)
        assertTrue(pathsSeen[0].startsWith("POST /api/mic/toggle") && pathsSeen[0].endsWith("|AB12CD34"))
        assertTrue(pathsSeen[1].startsWith("POST /api/teams/hand"))
        assertTrue(pathsSeen[2].startsWith("POST /api/volume?percent=72"))
        assertTrue(pathsSeen[3].startsWith("POST /api/media?action=next"))

        // 5. Real local UDP discovery & stateless MAC rediscovery on ephemeral port
        val udpSrv = java.net.DatagramSocket(0, java.net.InetAddress.getByName("127.0.0.1"))
        val udpPort = udpSrv.localPort
        val udpWorker = Thread {
            udpSrv.use { sock ->
                sock.soTimeout = 1_500
                val rx = ByteArray(128)
                val pkt = java.net.DatagramPacket(rx, rx.size)
                sock.receive(pkt)
                if (String(pkt.data, pkt.offset, pkt.length).trim() == PcBridgeClient.DISCOVERY_MAGIC) {
                    val reply = """{"magic":"BAND9_PC_BRIDGE","host":"UDP-PC","port":8942,"version":"2.14.0","mac":"84:5C:31:79:49:FB","macs":["84:5C:31:79:49:FB"]}""".toByteArray()
                    sock.send(java.net.DatagramPacket(reply, reply.size, pkt.address, pkt.port))
                }
            }
        }
        udpWorker.start()
        val rediscovered = PcBridgeClient.rediscoverByMac("84-5c-31-79-49-fb", timeoutMs = 500, discoveryPort = udpPort)!!
        udpWorker.join(1_500)
        assertEquals("UDP-PC", rediscovered.host)
        assertEquals("127.0.0.1", rediscovered.ip)
        assertEquals("84:5C:31:79:49:FB", rediscovered.mac)
        assertTrue(rediscovered.matchesMac("845c317949fb"))
        assertFalse(rediscovered.matchesMac("00:11:22:33:44:55"))
        assertNull(PcBridgeClient.rediscoverByMac("invalid-mac"))

        // 6. QR Pairing URI parsing & MAC normalization (boundaries: 0/9/a/f/A/F, aliases, ports, short PIN)
        assertEquals("09:AF:AF:00:11:99", PcBridgeClient.normalizeMac("09-af-AF-00-11-99"))
        assertEquals("", PcBridgeClient.normalizeMac("not-a-mac"))

        // 7. PC -> Band Windows notifications JSON parsing, unescaping, icon routing & loopback SSE stream
        assertEquals("a & b <c>\n\"ok\"\\/", PcBridgeClient.unescapeJsonString("""a \u0026 b \u003cc\u003e\n\"ok\"\\\/"""))
        assertEquals(
            com.pimentel.band9uploader.features.NotificationIconEncoder.VIRTUAL_PC_GITHUB_PKG,
            PcBridgeClient.mapPcAppToBandPackage("com.github.githubapp"),
        )
        assertEquals("com.microsoft.teams", PcBridgeClient.mapPcAppToBandPackage("MSTeams_8wekyb3d8bbwe!MSTeams"))
        assertEquals("com.whatsapp", PcBridgeClient.mapPcAppToBandPackage("WhatsApp"))
        assertEquals("com.discord", PcBridgeClient.mapPcAppToBandPackage("com.squirrel.Discord.Discord"))
        assertEquals("org.telegram.messenger", PcBridgeClient.mapPcAppToBandPackage("Telegram.Desktop"))
        assertEquals("com.microsoft.office.outlook", PcBridgeClient.mapPcAppToBandPackage("Microsoft.OutlookForWindows"))
        assertEquals(
            com.pimentel.band9uploader.features.NotificationIconEncoder.VIRTUAL_PC_WINDOWS_PKG,
            PcBridgeClient.mapPcAppToBandPackage("Microsoft.VisualStudioCode"),
        )
        assertTrue(com.pimentel.band9uploader.features.NotificationIconEncoder.isBuiltInRomPackage("b9.pc.github"))
        assertEquals("b9.pc.github", com.pimentel.band9uploader.features.NotificationIconEncoder.wireAppId("b9.pc.github", 3))

        val parsedNotif = PcBridgeClient.parsePcNotificationJson(
            """{"id":901,"appId":"com.github.githubapp","appName":"GitHub / Copilot","title":"Copilot","body":"PR #12 \u0026 checks\nok","timestampMs":1734290000123}"""
        )!!
        assertEquals(901L, parsedNotif.id)
        assertEquals("add", parsedNotif.action)
        assertEquals("com.github.githubapp", parsedNotif.appId)
        assertEquals("GitHub / Copilot", parsedNotif.appName)
        assertEquals("Copilot", parsedNotif.title)
        assertEquals("PR #12 & checks\nok", parsedNotif.body)
        assertEquals(1734290000123L, parsedNotif.timestampMs)
        val removedNotif = PcBridgeClient.parsePcNotificationJson(
            """{"action":"remove","id":901,"appId":"com.github.githubapp"}"""
        )!!
        assertEquals("remove", removedNotif.action)
        assertEquals(901L, removedNotif.id)
        assertEquals("com.github.githubapp", removedNotif.appId)
        assertNull(PcBridgeClient.parsePcNotificationJson("""{"action":"remove","id":0}"""))
        assertNull(PcBridgeClient.parsePcNotificationJson("not-json"))
        assertNull(PcBridgeClient.parsePcNotificationJson("""{"id":1,"title":"","body":""}"""))

        // Rejects public host & short PIN on SSE stream
        val sockRef = java.util.concurrent.atomic.AtomicReference<java.net.Socket?>(null)
        val pubSse = PcBridgeClient.streamNotifications("8.8.8.8", 8942, "ABCD-1234", sockRef) {} as PcBridgeClient.StreamExit.Error
        assertFalse(pubSse.unauthorized)
        val shortPinSse = PcBridgeClient.streamNotifications("127.0.0.1", 8942, "123", sockRef) {} as PcBridgeClient.StreamExit.Error
        assertTrue(shortPinSse.unauthorized)

        // Loopback SSE round-trip (200 OK with heartbeat + notification event, plus 401 rejection)
        val sseSrv = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val ssePort = sseSrv.localPort
        val sseWorker = Thread {
            sseSrv.use { s ->
                s.accept().use { c ->
                    val r = c.getInputStream().bufferedReader()
                    while (true) {
                        val ln = r.readLine() ?: break
                        if (ln.isEmpty()) break
                    }
                    val resp = "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n\r\n" +
                        ": connected\n\n" +
                        ": ping\n\n" +
                        "event: notification\n" +
                        """data: {"id":77,"appId":"com.github.githubapp","appName":"GitHub / Copilot","title":"Copilot","body":"Ready!","timestampMs":1700000000000}""" + "\n\n"
                    c.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                    c.getOutputStream().flush()
                }
                s.accept().use { c ->
                    val r = c.getInputStream().bufferedReader()
                    while (true) {
                        val ln = r.readLine() ?: break
                        if (ln.isEmpty()) break
                    }
                    c.getOutputStream().write("HTTP/1.1 401 Unauthorized\r\n\r\n".toByteArray(Charsets.UTF_8))
                    c.getOutputStream().flush()
                }
            }
        }
        sseWorker.start()
        var connectedHit = false
        val received = mutableListOf<PcBridgeClient.PcNotification>()
        val exit1 = PcBridgeClient.streamNotifications(
            "127.0.0.1", ssePort, "AB12-CD34", sockRef,
            connectTimeoutMs = 2_000, readTimeoutMs = 2_000,
            onConnected = { connectedHit = true },
            onNotification = { received.add(it) },
        )
        val exit2 = PcBridgeClient.streamNotifications(
            "127.0.0.1", ssePort, "WRONGPIN", sockRef,
            connectTimeoutMs = 2_000, readTimeoutMs = 2_000,
            onNotification = {},
        ) as PcBridgeClient.StreamExit.Error
        sseWorker.join(2_000)
        assertTrue(connectedHit)
        assertEquals(PcBridgeClient.StreamExit.Closed, exit1)
        assertEquals(1, received.size)
        assertEquals(77L, received[0].id)
        assertEquals("Ready!", received[0].body)
        assertTrue(exit2.unauthorized)
        assertEquals("", PcBridgeClient.normalizeMac("0123456789AB0"))
        val paired = PcBridgeClient.parsePairingUri("band9pc://pair?h=192.168.100.11&p=8942&k=4F8K92QX&m=845C317949FB&n=DESKTOP-LEO")!!
        assertEquals("192.168.100.11", paired.host)
        assertEquals(8942, paired.port)
        assertEquals("4F8K-92QX", paired.pin)
        assertEquals("84:5C:31:79:49:FB", paired.mac)
        assertEquals("DESKTOP-LEO", paired.name)
        val pairedAlias = PcBridgeClient.parsePairingUri("band9pc://pair?host=10.0.0.2&port=9090&pin=ABCDEF&mac=001122334455")!!
        assertEquals("10.0.0.2", pairedAlias.host)
        assertEquals(9090, pairedAlias.port)
        assertEquals("ABCDEF", pairedAlias.pin)
        assertEquals("10.0.0.2", pairedAlias.name)
        assertEquals(8942, PcBridgeClient.parsePairingUri("band9pc://pair?h=10.0.0.2&p=0&token=ABCDEF")!!.port)
        assertNull(PcBridgeClient.parsePairingUri("band9pc://pair"))
        assertNull(PcBridgeClient.parsePairingUri("https://example.com/?h=192.168.1.1&k=ABCD1234"))
        assertNull(PcBridgeClient.parsePairingUri("band9pc://pair?h=8.8.8.8&k=ABCD1234"))
        assertNull(PcBridgeClient.parsePairingUri("band9pc://pair?h=192.168.1.1&k=12345"))
        assertNull(PcBridgeClient.parsePairingUri("band9pc://pair?h=192.168.1.1"))

        // 7. Optional cross-platform E2E: verify Go-generated QR matrix decodes bit-for-bit with Android's ZXing QRCodeReader!
        System.getenv("BAND9_VERIFY_QR_MATRIX")?.takeIf { it.isNotBlank() }?.let { qrFile ->
            val lines = java.io.File(qrFile).readLines().filter { it.isNotBlank() }
            val n = lines.size
            val scale = 4
            val quiet = 4
            val dim = (n + quiet * 2) * scale
            val yPlane = ByteArray(dim * dim) { 0xFF.toByte() }
            for (y in 0 until n) {
                for (x in 0 until n) {
                    if (lines[y][x] == '1') {
                        for (sy in 0 until scale) {
                            for (sx in 0 until scale) {
                                yPlane[((y + quiet) * scale + sy) * dim + ((x + quiet) * scale + sx)] = 0x00
                            }
                        }
                    }
                }
            }
            val src = com.google.zxing.PlanarYUVLuminanceSource(yPlane, dim, dim, 0, 0, dim, dim, false)
            val decoded = com.google.zxing.qrcode.QRCodeReader().decode(
                com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(src))
            ).text
            val parsedFromGoQr = PcBridgeClient.parsePairingUri(decoded)!!
            assertEquals("192.168.100.11", parsedFromGoQr.host)
            assertEquals(8942, parsedFromGoQr.port)
            assertEquals("4F8K-92QX", parsedFromGoQr.pin)
            assertEquals("84:5C:31:79:49:FB", parsedFromGoQr.mac)
            assertEquals("DESKTOP-LEO", parsedFromGoQr.name)
        }
    }
}
