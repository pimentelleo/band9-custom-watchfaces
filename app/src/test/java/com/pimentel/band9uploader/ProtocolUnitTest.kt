package com.pimentel.band9uploader

import com.pimentel.band9uploader.n69.N69Watchface
import com.pimentel.band9uploader.protocol.AesCcm
import com.pimentel.band9uploader.protocol.XiaomiCrypto
import com.pimentel.band9uploader.protocol.XiaomiPacketV2
import com.pimentel.band9uploader.protocol.XiaomiProto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ProtocolUnitTest {

    @Test
    fun aesCcmEncryptDecryptRoundTripAndDeterministicTag() {
        val key = ByteArray(16) { (it + 1).toByte() }
        val nonce = ByteArray(12) { (0xA0 + it).toByte() }
        val plain = XiaomiProto.buildCompanionDevice(35, "Pixel 9", "BR")

        val enc = AesCcm.encrypt(key, nonce, plain, tagLengthBytes = 4)
        assertEquals(plain.size + 4, enc.size)

        val dec = AesCcm.decrypt(key, nonce, enc, tagLengthBytes = 4)
        assertArrayEquals(plain, dec)
    }

    @Test
    fun crc16ArcMatchesStandardCheckValue() {
        // Standard CRC-16/ARC check value for ASCII "123456789" is 0xBB3D
        val check = XiaomiPacketV2.crc16Arc("123456789".toByteArray(Charsets.US_ASCII))
        assertEquals(0xBB3D, check)
    }

    @Test
    fun packetV2FragmentedStreamRoundTripWithEncryption() {
        val secret = XiaomiCrypto.parseAuthKey("0x00112233445566778899aabbccddeeff")
        val phoneNonce = ByteArray(16) { 0x11 }
        val watchNonce = ByteArray(16) { 0x22 }
        val keys = XiaomiCrypto.deriveSessionKeys(secret, phoneNonce, watchNonce)

        // Note: encryptionKey encrypts phone->watch, decryptionKey decrypts watch->phone.
        // Flip keys to simulate receiving on the peer side.
        val peerKeys = keys.copy(decryptionKey = keys.encryptionKey, encryptionKey = keys.decryptionKey)

        val payload = XiaomiProto.buildWatchfacePrepareInstall("204815", 166428)
        val encoded = XiaomiPacketV2.encodeDataPacket(
            seq = 7,
            channel = XiaomiPacketV2.CHANNEL_PROTOBUF,
            encrypted = true,
            payload = payload,
            keys = keys,
        )

        // Feed in 5-byte BLE fragments with leading junk to verify resync + reassembly
        val decoder = XiaomiPacketV2.StreamDecoder()
        val packets = mutableListOf<XiaomiPacketV2.Packet>()
        val stream = byteArrayOf(0x00, 0xFF.toByte()) + encoded
        var i = 0
        while (i < stream.size) {
            val end = minOf(i + 5, stream.size)
            packets += decoder.appendAndDrain(stream.copyOfRange(i, end))
            i = end
        }

        assertEquals(1, packets.size)
        val pkt = packets[0] as XiaomiPacketV2.Packet.Data
        assertEquals(7, pkt.seq)
        assertEquals(XiaomiPacketV2.CHANNEL_PROTOBUF, pkt.channel)
        assertArrayEquals(payload, pkt.decryptedPayload(peerKeys))
    }

    @Test
    fun protoDecodesWatchfaceListAndMassPrepare() {
        // Build a synthetic WatchfaceList response matching wear_watch_face.proto
        val listResponse = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_WATCH_FACE)
            .writeVarint(2, XiaomiProto.WF_GET_INSTALLED_LIST)
            .writeMessage(6) {
                writeMessage(1) {
                    writeMessage(1) {
                        writeString(1, "15")
                        writeString(2, "LCD-91")
                        writeVarint(3, 1)
                        writeVarint(4, 1)
                    }
                }
            }
            .toByteArray()

        val parsed = XiaomiProto.parseWearPacket(listResponse) as XiaomiProto.IncomingCommand.WatchfaceList
        assertEquals(1, parsed.items.size)
        assertEquals("15", parsed.items[0].id)
        assertEquals("LCD-91", parsed.items[0].name)
        assertTrue(parsed.items[0].isCurrent)
        assertTrue(parsed.items[0].canRemove)

        val massResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_MASS)
            .writeVarint(2, XiaomiProto.MASS_PREPARE)
            .writeMessage(24) {
                writeMessage(2) {
                    writeBytes(1, ByteArray(16))
                    writeVarint(2, 0)
                    writeVarint(4, 0)
                    writeVarint(5, 4096)
                }
            }
            .toByteArray()
        val parsedMass = XiaomiProto.parseWearPacket(massResp) as XiaomiProto.IncomingCommand.MassPrepareReply
        assertEquals(0, parsedMass.status)
        assertEquals(0, parsedMass.resumePos)
        assertEquals(4096, parsedMass.chunkSize)
    }

    @Test
    fun n69WatchfaceParsesAndPatchesFaceId() {
        val fake = ByteArray(256)
        fake[0] = 0xCD.toByte(); fake[1] = 0xAB.toByte(); fake[2] = 0x34; fake[3] = 0x12
        "N69_id_15_retro.bin".toByteArray().copyInto(fake, N69Watchface.NAME_OFFSET)
        ByteBuffer.wrap(fake, N69Watchface.ID_OFFSET, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(15)

        val wf = N69Watchface.parse("dial15_nine_custom.bin", fake)
        assertEquals(N69Watchface.Format.N69_CDAB3412, wf.format)
        assertEquals(15L, wf.faceId)
        assertEquals("N69_id_15_retro.bin", wf.embeddedName)

        val patchedBytes = wf.withPatchedIdentity(919191L, "RetroLCD91")
        val wf2 = N69Watchface.parse("dial15_nine_custom.bin", patchedBytes)
        assertEquals(919191L, wf2.faceId)
        assertEquals("RetroLCD91", wf2.embeddedName)
    }
}
