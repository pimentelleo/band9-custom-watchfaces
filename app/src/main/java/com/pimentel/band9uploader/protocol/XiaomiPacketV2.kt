package com.pimentel.band9uploader.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Framing layer for Xiaomi BLE V2 (Service 0xFE95, RX 0x005E, TX 0x005F) used by Band 9 Active.
 * Matches Gadgetbridge's XiaomiSppPacketV2 and XiaomiBleProtocolV2.
 */
object XiaomiPacketV2 {
    const val PREAMBLE_BYTE: Byte = 0xA5.toByte()

    const val TYPE_NACK = 0
    const val TYPE_ACK = 1
    const val TYPE_SESSION_CONFIG = 2
    const val TYPE_DATA = 3

    const val SESSION_OPCODE_START_REQ = 1
    const val SESSION_OPCODE_START_RESP = 2

    const val CHANNEL_PROTOBUF = 1
    const val CHANNEL_DATA = 2
    const val CHANNEL_ACTIVITY = 5

    const val DATA_OPCODE_PLAINTEXT = 1
    const val DATA_OPCODE_ENCRYPTED = 2

    sealed class Packet(val type: Int, val seq: Int) {
        class Ack(seq: Int) : Packet(TYPE_ACK, seq)
        class Nack(seq: Int) : Packet(TYPE_NACK, seq)
        class SessionConfig(seq: Int, val opCode: Int, val maxPacketSize: Int?, val txWin: Int?) :
            Packet(TYPE_SESSION_CONFIG, seq)

        class Data(seq: Int, val channel: Int, val opCode: Int, val rawPayload: ByteArray) :
            Packet(TYPE_DATA, seq) {
            fun decryptedPayload(keys: XiaomiSessionKeys?): ByteArray {
                return if (opCode == DATA_OPCODE_ENCRYPTED) {
                    val k = requireNotNull(keys) { "Received encrypted packet before session keys initialized" }
                    XiaomiCrypto.decryptV2(k, rawPayload)
                } else {
                    rawPayload
                }
            }
        }
    }

    /** CRC-16/ARC: poly=0x8005, init=0, refin=true, refout=true, xorout=0 */
    fun crc16Arc(payload: ByteArray): Int {
        var crc = 0
        for (b in payload) {
            val bv = b.toInt() and 0xFF
            for (j in 0 until 8) {
                crc = crc shl 1
                if ((((crc ushr 16) and 1) xor ((bv ushr j) and 1)) == 1) {
                    crc = crc xor 0x8005
                }
            }
        }
        return Integer.reverse(crc) ushr 16
    }

    fun encodeFrame(packetType: Int, seq: Int, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(PREAMBLE_BYTE)
        buf.put(PREAMBLE_BYTE)
        buf.put((packetType and 0x0F).toByte())
        buf.put((seq and 0xFF).toByte())
        buf.putShort(payload.size.toShort())
        buf.putShort(crc16Arc(payload).toShort())
        buf.put(payload)
        return buf.array()
    }

    fun encodeSessionStartRequest(seq: Int = 0): ByteArray {
        val payload = byteArrayOf(
            SESSION_OPCODE_START_REQ.toByte(),
            // VERSION = 01.00.00
            0x01, 0x03, 0x00, 0x01, 0x00, 0x00,
            // MAX_PACKET_SIZE = 64512 (0xFC00)
            0x02, 0x02, 0x00, 0x00, 0xFC.toByte(),
            // TX_WIN = 32 (0x0020)
            0x03, 0x02, 0x00, 0x20, 0x00,
            // SEND_TIMEOUT = 10000 ms (0x2710)
            0x04, 0x02, 0x00, 0x10, 0x27,
        )
        return encodeFrame(TYPE_SESSION_CONFIG, seq, payload)
    }

    fun encodeAck(seq: Int): ByteArray = encodeFrame(TYPE_ACK, seq, ByteArray(0))

    fun encodeDataPacket(
        seq: Int,
        channel: Int,
        encrypted: Boolean,
        payload: ByteArray,
        keys: XiaomiSessionKeys?,
    ): ByteArray {
        val opCode = if (encrypted) DATA_OPCODE_ENCRYPTED else DATA_OPCODE_PLAINTEXT
        val body = if (encrypted) {
            val k = requireNotNull(keys) { "Session keys required for encrypted packet" }
            XiaomiCrypto.encryptV2(k, payload)
        } else {
            payload
        }
        val framePayload = ByteArray(2 + body.size)
        framePayload[0] = (channel and 0x0F).toByte()
        framePayload[1] = (opCode and 0xFF).toByte()
        System.arraycopy(body, 0, framePayload, 2, body.size)
        return encodeFrame(TYPE_DATA, seq, framePayload)
    }

    /** Stateful stream reassembler for BLE notifications arriving in arbitrary MTU chunks. */
    class StreamDecoder {
        private val buffer = ByteArrayOutputStream()

        fun reset() = buffer.reset()

        fun appendAndDrain(chunk: ByteArray): List<Packet> {
            buffer.write(chunk)
            val result = mutableListOf<Packet>()
            while (true) {
                val data = buffer.toByteArray()
                if (data.size < 8) break

                if (data[0] != PREAMBLE_BYTE || data[1] != PREAMBLE_BYTE) {
                    val next = findNextPreamble(data)
                    discardPrefix(data, if (next > 0) next else data.size)
                    continue
                }

                val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                bb.position(2)
                val packetType = bb.get().toInt() and 0x0F
                val seq = bb.get().toInt() and 0xFF
                val payloadLen = bb.short.toInt() and 0xFFFF
                val givenCrc = bb.short.toInt() and 0xFFFF

                val totalSize = 8 + payloadLen
                if (data.size < totalSize) break // wait for more BLE chunks

                val payload = data.copyOfRange(8, totalSize)
                discardPrefix(data, totalSize)

                val calcCrc = crc16Arc(payload)
                if (calcCrc != givenCrc) {
                    continue
                }

                decodePayload(packetType, seq, payload)?.let { result.add(it) }
            }
            return result
        }

        private fun findNextPreamble(data: ByteArray): Int {
            for (i in 1 until data.size) {
                if (data[i] == PREAMBLE_BYTE) return i
            }
            return -1
        }

        private fun discardPrefix(data: ByteArray, count: Int) {
            buffer.reset()
            if (count < data.size) {
                buffer.write(data, count, data.size - count)
            }
        }

        private fun decodePayload(type: Int, seq: Int, payload: ByteArray): Packet? {
            return when (type) {
                TYPE_ACK -> Packet.Ack(seq)
                TYPE_NACK -> Packet.Nack(seq)
                TYPE_SESSION_CONFIG -> {
                    if (payload.isEmpty()) return null
                    val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    val opCode = bb.get().toInt() and 0xFF
                    var maxPkt: Int? = null
                    var txWin: Int? = null
                    while (bb.remaining() >= 3) {
                        val key = bb.get().toInt() and 0xFF
                        val vLen = bb.short.toInt() and 0xFFFF
                        if (bb.remaining() < vLen) break
                        when {
                            key == 2 && vLen == 2 -> maxPkt = bb.short.toInt() and 0xFFFF
                            key == 3 && vLen == 2 -> txWin = bb.short.toInt() and 0xFFFF
                            else -> bb.position(bb.position() + vLen)
                        }
                    }
                    Packet.SessionConfig(seq, opCode, maxPkt, txWin)
                }
                TYPE_DATA -> {
                    if (payload.size < 2) return null
                    val channel = payload[0].toInt() and 0x0F
                    val opCode = payload[1].toInt() and 0xFF
                    val body = payload.copyOfRange(2, payload.size)
                    Packet.Data(seq, channel, opCode, body)
                }
                else -> null
            }
        }
    }
}
