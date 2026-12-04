package com.pimentel.band9uploader.n69

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Parser & identity patcher for Xiaomi Smart Band 9 Active (N69) watchface .bin containers.
 * Format: magic CD AB 34 12, name at 0x0C..0x3C (48 bytes), face ID uint32 LE at 0x74..0x78.
 */
data class N69Watchface(
    val fileName: String,
    val bytes: ByteArray,
    val format: Format,
    val embeddedName: String,
    val faceId: Long,
) {
    enum class Format { N69_CDAB3412, V2_5AA53412, UNKNOWN }

    fun withPatchedIdentity(newFaceId: Long, newName: String? = null): ByteArray {
        if (format != Format.N69_CDAB3412) return bytes.copyOf()
        val patched = bytes.copyOf()
        ByteBuffer.wrap(patched, ID_OFFSET, 4)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt((newFaceId and 0xFFFFFFFFL).toInt())
        if (!newName.isNullOrBlank()) {
            patched.fill(0, NAME_OFFSET, NAME_END)
            val nameBytes = newName.toByteArray(Charsets.UTF_8)
            val len = minOf(nameBytes.size, NAME_END - NAME_OFFSET - 1)
            System.arraycopy(nameBytes, 0, patched, NAME_OFFSET, len)
        }
        return patched
    }

    companion object {
        private val MAGIC_N69 = byteArrayOf(0xCD.toByte(), 0xAB.toByte(), 0x34, 0x12)
        private val MAGIC_V2 = byteArrayOf(0x5A, 0xA5.toByte(), 0x34, 0x12)
        const val NAME_OFFSET = 0x0C
        const val NAME_END = 0x3C
        const val ID_OFFSET = 0x74

        fun parse(fileName: String, bytes: ByteArray): N69Watchface {
            require(bytes.size >= 0x80) { "Arquivo muito pequeno (${bytes.size} bytes) para ser uma watchface." }

            if (bytes.copyOfRange(0, 4).contentEquals(MAGIC_N69)) {
                val nameSlice = bytes.copyOfRange(NAME_OFFSET, NAME_END)
                val zeroIdx = nameSlice.indexOf(0)
                val name = String(
                    if (zeroIdx >= 0) nameSlice.copyOfRange(0, zeroIdx) else nameSlice,
                    Charsets.UTF_8,
                ).trim()
                val faceId = ByteBuffer.wrap(bytes, ID_OFFSET, 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .int.toLong() and 0xFFFFFFFFL
                return N69Watchface(fileName, bytes, Format.N69_CDAB3412, name, faceId)
            }

            if (bytes.copyOfRange(0, 4).contentEquals(MAGIC_V2)) {
                val idBytes = bytes.copyOfRange(0x28, minOf(0x68, bytes.size))
                val z = idBytes.indexOf(0)
                val idStr = String(if (z >= 0) idBytes.copyOfRange(0, z) else idBytes, Charsets.UTF_8).trim()
                val faceId = idStr.toLongOrNull() ?: 0L
                return N69Watchface(fileName, bytes, Format.V2_5AA53412, fileName, faceId)
            }

            return N69Watchface(fileName, bytes, Format.UNKNOWN, fileName, 0L)
        }
    }
}
