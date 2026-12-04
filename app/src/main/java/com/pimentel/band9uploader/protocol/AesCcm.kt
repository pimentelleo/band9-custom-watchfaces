package com.pimentel.band9uploader.protocol

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Pure RFC 3610 AES-128-CCM implementation built on standard JCA AES/ECB/NoPadding.
 * Matches BouncyCastle CCMBlockCipher(AESEngine, macSizeBits=32, nonce[12], aad=null).
 */
object AesCcm {

    fun encrypt(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, tagLengthBytes: Int = 4): ByteArray {
        require(key.size == 16) { "AES-128 key must be 16 bytes" }
        require(nonce.size in 7..13) { "CCM nonce length must be 7..13 bytes" }
        require(tagLengthBytes in intArrayOf(4, 6, 8, 10, 12, 14, 16)) { "Invalid CCM tag length: $tagLengthBytes" }

        val l = 15 - nonce.size // 3 when nonce is 12 bytes
        val mPrime = (tagLengthBytes - 2) / 2
        val lPrime = l - 1

        val ecb = Cipher.getInstance("AES/ECB/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        }

        // 1. CBC-MAC: B_0
        val b0 = ByteArray(16)
        b0[0] = ((mPrime shl 3) or lPrime).toByte()
        System.arraycopy(nonce, 0, b0, 1, nonce.size)
        writeBigEndianInt(b0, 16 - l, l, plaintext.size)

        var x = ecb.doFinal(b0)
        var offset = 0
        val block = ByteArray(16)
        while (offset < plaintext.size) {
            block.fill(0)
            val len = minOf(16, plaintext.size - offset)
            System.arraycopy(plaintext, offset, block, 0, len)
            for (i in 0 until 16) block[i] = (block[i].toInt() xor x[i].toInt()).toByte()
            x = ecb.doFinal(block)
            offset += len
        }
        val tag = x.copyOfRange(0, tagLengthBytes)

        // 2. CTR mode encryption: A_0 for tag, A_1..A_k for plaintext
        val ctr = ByteArray(16)
        ctr[0] = lPrime.toByte()
        System.arraycopy(nonce, 0, ctr, 1, nonce.size)

        // Encrypt tag with S_0 (counter = 0)
        val s0 = ecb.doFinal(ctr)
        val encryptedTag = ByteArray(tagLengthBytes) { i ->
            (tag[i].toInt() xor s0[i].toInt()).toByte()
        }

        // Encrypt plaintext blocks with S_1, S_2, ...
        val out = ByteArray(plaintext.size + tagLengthBytes)
        var counter = 1
        offset = 0
        while (offset < plaintext.size) {
            writeBigEndianInt(ctr, 16 - l, l, counter)
            val si = ecb.doFinal(ctr)
            val len = minOf(16, plaintext.size - offset)
            for (i in 0 until len) {
                out[offset + i] = (plaintext[offset + i].toInt() xor si[i].toInt()).toByte()
            }
            offset += len
            counter++
        }
        System.arraycopy(encryptedTag, 0, out, plaintext.size, tagLengthBytes)
        return out
    }

    fun decrypt(key: ByteArray, nonce: ByteArray, ciphertextWithTag: ByteArray, tagLengthBytes: Int = 4): ByteArray {
        require(ciphertextWithTag.size >= tagLengthBytes) { "Ciphertext shorter than tag" }
        val l = 15 - nonce.size
        val mPrime = (tagLengthBytes - 2) / 2
        val lPrime = l - 1
        val plainLen = ciphertextWithTag.size - tagLengthBytes

        val ecb = Cipher.getInstance("AES/ECB/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        }

        val ctr = ByteArray(16)
        ctr[0] = lPrime.toByte()
        System.arraycopy(nonce, 0, ctr, 1, nonce.size)
        val s0 = ecb.doFinal(ctr)

        val plain = ByteArray(plainLen)
        var counter = 1
        var offset = 0
        while (offset < plainLen) {
            writeBigEndianInt(ctr, 16 - l, l, counter)
            val si = ecb.doFinal(ctr)
            val len = minOf(16, plainLen - offset)
            for (i in 0 until len) {
                plain[offset + i] = (ciphertextWithTag[offset + i].toInt() xor si[i].toInt()).toByte()
            }
            offset += len
            counter++
        }

        // Verify CBC-MAC
        val b0 = ByteArray(16)
        b0[0] = ((mPrime shl 3) or lPrime).toByte()
        System.arraycopy(nonce, 0, b0, 1, nonce.size)
        writeBigEndianInt(b0, 16 - l, l, plainLen)

        var x = ecb.doFinal(b0)
        val block = ByteArray(16)
        offset = 0
        while (offset < plainLen) {
            block.fill(0)
            val len = minOf(16, plainLen - offset)
            System.arraycopy(plain, offset, block, 0, len)
            for (i in 0 until 16) block[i] = (block[i].toInt() xor x[i].toInt()).toByte()
            x = ecb.doFinal(block)
            offset += len
        }

        var diff = 0
        for (i in 0 until tagLengthBytes) {
            val expected = (x[i].toInt() xor s0[i].toInt()) and 0xFF
            val actual = ciphertextWithTag[plainLen + i].toInt() and 0xFF
            diff = diff or (expected xor actual)
        }
        require(diff == 0) { "AES-CCM authentication tag mismatch" }
        return plain
    }

    private fun writeBigEndianInt(buf: ByteArray, offset: Int, width: Int, value: Int) {
        for (i in 0 until width) {
            val shift = (width - 1 - i) * 8
            buf[offset + i] = ((value ushr shift) and 0xFF).toByte()
        }
    }
}
