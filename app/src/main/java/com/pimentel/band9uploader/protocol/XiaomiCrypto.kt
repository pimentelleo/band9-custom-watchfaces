package com.pimentel.band9uploader.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class XiaomiSessionKeys(
    val decryptionKey: ByteArray,
    val encryptionKey: ByteArray,
    val decryptionNonce: ByteArray,
    val encryptionNonce: ByteArray,
)

object XiaomiCrypto {
    private val MIWEAR_AUTH = "miwear-auth".toByteArray(Charsets.US_ASCII)

    fun parseAuthKey(raw: String): ByteArray {
        val cleaned = raw.trim().removePrefix("0x").removePrefix("0X").replace(" ", "")
        require(cleaned.length == 32 && cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            "Auth Key deve ter exatamente 32 caracteres hexadecimais (com ou sem prefixo 0x)."
        }
        return ByteArray(16) { i ->
            cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun randomNonce16(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun deriveSessionKeys(secretKey16: ByteArray, phoneNonce: ByteArray, watchNonce: ByteArray): XiaomiSessionKeys {
        val salt = phoneNonce + watchNonce
        val prk = hmacSha256(salt, secretKey16)

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(prk, "HmacSHA256"))

        val output = ByteArray(64)
        var tmp = ByteArray(0)
        var counter: Byte = 1
        var offset = 0
        while (offset < output.size) {
            mac.update(tmp)
            mac.update(MIWEAR_AUTH)
            mac.update(counter)
            tmp = mac.doFinal()
            val copyLen = minOf(tmp.size, output.size - offset)
            System.arraycopy(tmp, 0, output, offset, copyLen)
            offset += copyLen
            counter++
        }

        return XiaomiSessionKeys(
            decryptionKey = output.copyOfRange(0, 16),
            encryptionKey = output.copyOfRange(16, 32),
            decryptionNonce = output.copyOfRange(32, 36),
            encryptionNonce = output.copyOfRange(36, 40),
        )
    }

    fun verifyWatchHmac(keys: XiaomiSessionKeys, watchNonce: ByteArray, phoneNonce: ByteArray, watchHmac: ByteArray): Boolean {
        val expected = hmacSha256(keys.decryptionKey, watchNonce + phoneNonce)
        return expected.contentEquals(watchHmac)
    }

    fun computeAppSign(keys: XiaomiSessionKeys, phoneNonce: ByteArray, watchNonce: ByteArray): ByteArray {
        return hmacSha256(keys.encryptionKey, phoneNonce + watchNonce)
    }

    fun encryptCompanionDevice(keys: XiaomiSessionKeys, companionProto: ByteArray): ByteArray {
        val packetNonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .put(keys.encryptionNonce)
            .putInt(0)
            .putInt(0)
            .array()
        return AesCcm.encrypt(keys.encryptionKey, packetNonce, companionProto, tagLengthBytes = 4)
    }

    /** BLE V2 / SPP V2 uses AES-128-CTR with IV = key itself (matching XiaomiAuthService.encryptV2). */
    fun encryptV2(keys: XiaomiSessionKeys, plaintext: ByteArray): ByteArray {
        return ctrCrypt(Cipher.ENCRYPT_MODE, keys.encryptionKey, keys.encryptionKey, plaintext)
    }

    fun decryptV2(keys: XiaomiSessionKeys, ciphertext: ByteArray): ByteArray {
        return ctrCrypt(Cipher.DECRYPT_MODE, keys.decryptionKey, keys.decryptionKey, ciphertext)
    }

    private fun ctrCrypt(mode: Int, key: ByteArray, iv: ByteArray, input: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(input)
    }

    fun md5(bytes: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(bytes)

    fun crc32(bytes: ByteArray): Int = CRC32().apply { update(bytes) }.value.toInt()

    fun toHex(bytes: ByteArray, limit: Int = bytes.size): String {
        val n = minOf(bytes.size, limit)
        return buildString(n * 2) {
            for (i in 0 until n) {
                append(String.format("%02x", bytes[i].toInt() and 0xFF))
            }
            if (bytes.size > limit) append("...")
        }
    }
}
