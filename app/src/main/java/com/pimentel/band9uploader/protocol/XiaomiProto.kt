package com.pimentel.band9uploader.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal zero-dependency Protobuf wire codec for the exact subset of Xiaomi wear*.proto
 * needed for Band 9 Active auth, watchface listing/install/set/delete, and mass data upload.
 */
object XiaomiProto {

    const val TYPE_ACCOUNT = 1
    const val TYPE_WATCH_FACE = 4
    const val TYPE_MASS = 22

    const val ACCOUNT_AUTH_VERIFY = 26
    const val ACCOUNT_AUTH_CONFIRM = 27

    const val WF_GET_INSTALLED_LIST = 0
    const val WF_SET_WATCH_FACE = 1
    const val WF_REMOVE_WATCH_FACE = 2
    const val WF_PREPARE_INSTALL = 4
    const val WF_REPORT_INSTALL_RESULT = 5

    const val MASS_PREPARE = 0
    const val MASS_DATA_TYPE_WATCHFACE = 16

    // ----- Low-level Protobuf writer -----
    class Writer {
        private val out = ByteArrayOutputStream()

        fun writeVarint(fieldNumber: Int, value: Long): Writer {
            writeTag(fieldNumber, 0)
            writeRawVarint(value)
            return this
        }

        fun writeVarint(fieldNumber: Int, value: Int): Writer = writeVarint(fieldNumber, value.toLong() and 0xFFFFFFFFL)

        fun writeFloat(fieldNumber: Int, value: Float): Writer {
            writeTag(fieldNumber, 5)
            val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(java.lang.Float.floatToRawIntBits(value))
                .array()
            out.write(b)
            return this
        }

        fun writeBytes(fieldNumber: Int, data: ByteArray): Writer {
            writeTag(fieldNumber, 2)
            writeRawVarint(data.size.toLong())
            out.write(data)
            return this
        }

        fun writeString(fieldNumber: Int, value: String): Writer =
            writeBytes(fieldNumber, value.toByteArray(Charsets.UTF_8))

        fun writeMessage(fieldNumber: Int, build: Writer.() -> Unit): Writer {
            val child = Writer().apply(build).toByteArray()
            return writeBytes(fieldNumber, child)
        }

        fun toByteArray(): ByteArray = out.toByteArray()

        private fun writeTag(fieldNumber: Int, wireType: Int) {
            writeRawVarint(((fieldNumber shl 3) or wireType).toLong())
        }

        private fun writeRawVarint(value: Long) {
            var v = value
            while (true) {
                if ((v and 0x7FL.inv()) == 0L) {
                    out.write(v.toInt())
                    return
                }
                out.write(((v.toInt() and 0x7F) or 0x80))
                v = v ushr 7
            }
        }
    }

    // ----- Low-level Protobuf reader -----
    data class Field(val number: Int, val wireType: Int, val varint: Long = 0L, val bytes: ByteArray? = null)

    fun parseFields(data: ByteArray): List<Field> {
        val fields = mutableListOf<Field>()
        var pos = 0

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (pos < data.size && shift < 64) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return result
        }

        while (pos < data.size) {
            val tag = readVarint().toInt()
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x07
            if (fieldNumber == 0) break
            when (wireType) {
                0 -> fields.add(Field(fieldNumber, 0, varint = readVarint()))
                1 -> {
                    if (pos + 8 > data.size) break
                    val b = data.copyOfRange(pos, pos + 8)
                    pos += 8
                    fields.add(Field(fieldNumber, 1, bytes = b))
                }
                2 -> {
                    val len = readVarint().toInt()
                    if (len < 0 || pos + len > data.size) break
                    val b = data.copyOfRange(pos, pos + len)
                    pos += len
                    fields.add(Field(fieldNumber, 2, bytes = b))
                }
                5 -> {
                    if (pos + 4 > data.size) break
                    val b = data.copyOfRange(pos, pos + 4)
                    pos += 4
                    fields.add(Field(fieldNumber, 5, bytes = b))
                }
                else -> break
            }
        }
        return fields
    }

    private fun List<Field>.firstVarint(num: Int, default: Int = 0): Int =
        firstOrNull { it.number == num && it.wireType == 0 }?.varint?.toInt() ?: default

    private fun List<Field>.firstBytes(num: Int): ByteArray? =
        firstOrNull { it.number == num && it.wireType == 2 }?.bytes

    private fun List<Field>.firstString(num: Int, default: String = ""): String =
        firstBytes(num)?.toString(Charsets.UTF_8) ?: default

    // ----- Builders -----
    fun buildAuthVerify(phoneNonce: ByteArray): ByteArray = Writer()
        .writeVarint(1, TYPE_ACCOUNT)
        .writeVarint(2, ACCOUNT_AUTH_VERIFY)
        .writeMessage(3) {
            writeMessage(30) {
                writeBytes(1, phoneNonce)
            }
        }
        .toByteArray()

    fun buildCompanionDevice(sdkInt: Int, phoneModel: String, region: String): ByteArray = Writer()
        .writeVarint(1, 0) // DeviceType.ANDROID
        .writeFloat(2, sdkInt.toFloat())
        .writeString(3, phoneModel)
        .writeVarint(4, 224)
        .writeString(5, region)
        .toByteArray()

    fun buildAuthConfirm(appSign: ByteArray, encryptedCompanionDevice: ByteArray): ByteArray = Writer()
        .writeVarint(1, TYPE_ACCOUNT)
        .writeVarint(2, ACCOUNT_AUTH_CONFIRM)
        .writeMessage(3) {
            writeMessage(32) {
                writeBytes(1, appSign)
                writeBytes(2, encryptedCompanionDevice)
            }
        }
        .toByteArray()

    fun buildWatchfaceListRequest(): ByteArray = Writer()
        .writeVarint(1, TYPE_WATCH_FACE)
        .writeVarint(2, WF_GET_INSTALLED_LIST)
        .toByteArray()

    fun buildWatchfaceSet(id: String): ByteArray = Writer()
        .writeVarint(1, TYPE_WATCH_FACE)
        .writeVarint(2, WF_SET_WATCH_FACE)
        .writeMessage(6) {
            writeString(2, id)
        }
        .toByteArray()

    fun buildWatchfaceDelete(id: String): ByteArray = Writer()
        .writeVarint(1, TYPE_WATCH_FACE)
        .writeVarint(2, WF_REMOVE_WATCH_FACE)
        .writeMessage(6) {
            writeString(2, id)
        }
        .toByteArray()

    fun buildWatchfacePrepareInstall(id: String, size: Int): ByteArray = Writer()
        .writeVarint(1, TYPE_WATCH_FACE)
        .writeVarint(2, WF_PREPARE_INSTALL)
        .writeMessage(6) {
            writeMessage(6) {
                writeString(1, id)
                writeVarint(2, size)
            }
        }
        .toByteArray()

    fun buildMassPrepareRequest(dataType: Int, md5: ByteArray, size: Int): ByteArray = Writer()
        .writeVarint(1, TYPE_MASS)
        .writeVarint(2, MASS_PREPARE)
        .writeMessage(24) {
            writeMessage(1) {
                writeVarint(1, dataType)
                writeBytes(2, md5)
                writeVarint(3, size)
            }
        }
        .toByteArray()

    // ----- Parsed responses -----
    data class InstalledWatchface(
        val id: String,
        val name: String,
        val isCurrent: Boolean,
        val canRemove: Boolean,
    )

    sealed class IncomingCommand {
        data class DeviceVerify(val deviceRandom: ByteArray, val deviceSign: ByteArray) : IncomingCommand()
        data class DeviceConfirm(val confirmed: Boolean) : IncomingCommand()
        data class WatchfaceList(val items: List<InstalledWatchface>) : IncomingCommand()
        data class WatchfacePrepareReply(val status: Int, val id: String?, val expectedSliceLen: Int?) : IncomingCommand()
        data class WatchfaceInstallResult(val id: String, val code: Int) : IncomingCommand()
        data class WatchfaceAck(val subtype: Int, val success: Boolean) : IncomingCommand()
        data class MassPrepareReply(val status: Int, val resumePos: Int, val chunkSize: Int) : IncomingCommand()
        data class Unknown(val type: Int, val subtype: Int, val errorCode: Int?) : IncomingCommand()
    }

    fun prepareStatusName(status: Int): String = when (status) {
        0 -> "READY (0)"
        1 -> "BUSY (1)"
        2 -> "DUPLICATED (2 — esse ID já existe na pulseira)"
        3 -> "LOW_STORAGE (3 — memória da pulseira cheia)"
        4 -> "LOW_BATTERY (4 — bateria baixa na pulseira)"
        5 -> "DOWNGRADE (5)"
        6 -> "OP_NOT_SUPPORT (6)"
        7 -> "EXCEED_QUANTITY_LIMIT (7 — limite de watchfaces atingido)"
        8 -> "NETWORK_ERROR (8)"
        255 -> "FAILED (255)"
        else -> "STATUS($status)"
    }

    fun installResultName(code: Int): String = when (code) {
        0 -> "VERIFY_FAILED (0)"
        1 -> "INSTALL_FAILED (1)"
        2 -> "INSTALL_SUCCESS (2)"
        3 -> "INSTALL_USED (3 — instalada e ativada!)"
        else -> "CODE($code)"
    }

    fun parseWearPacket(bytes: ByteArray): IncomingCommand {
        val top = parseFields(bytes)
        val type = top.firstVarint(1, -1)
        val subtype = top.firstVarint(2, -1)
        val topErr = top.firstOrNull { it.number == 100 && it.wireType == 0 }?.varint?.toInt()

        when (type) {
            TYPE_ACCOUNT -> {
                val accBytes = top.firstBytes(3) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                val acc = parseFields(accBytes)
                if (subtype == ACCOUNT_AUTH_VERIFY) {
                    val dvBytes = acc.firstBytes(31)
                    if (dvBytes != null) {
                        val dv = parseFields(dvBytes)
                        val rand = dv.firstBytes(1)
                        val sign = dv.firstBytes(2)
                        if (rand != null && sign != null) {
                            return IncomingCommand.DeviceVerify(rand, sign)
                        }
                    }
                } else if (subtype == ACCOUNT_AUTH_CONFIRM) {
                    val dcBytes = acc.firstBytes(33)
                    val ok = if (dcBytes != null) {
                        parseFields(dcBytes).firstVarint(1, 1) != 0
                    } else {
                        acc.firstVarint(3, 0) == 0 // no error_code
                    }
                    return IncomingCommand.DeviceConfirm(ok)
                }
            }
            TYPE_WATCH_FACE -> {
                val wfBytes = top.firstBytes(6) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                val wf = parseFields(wfBytes)
                when (subtype) {
                    WF_GET_INSTALLED_LIST -> {
                        val listBytes = wf.firstBytes(1) ?: return IncomingCommand.WatchfaceList(emptyList())
                        val items = parseFields(listBytes)
                            .filter { it.number == 1 && it.bytes != null }
                            .map { f ->
                                val itemFields = parseFields(f.bytes!!)
                                InstalledWatchface(
                                    id = itemFields.firstString(1),
                                    name = itemFields.firstString(2),
                                    isCurrent = itemFields.firstVarint(3, 0) != 0,
                                    canRemove = itemFields.firstVarint(4, 0) != 0,
                                )
                            }
                        return IncomingCommand.WatchfaceList(items)
                    }
                    WF_PREPARE_INSTALL -> {
                        val replyBytes = wf.firstBytes(9)
                        if (replyBytes != null) {
                            val r = parseFields(replyBytes)
                            return IncomingCommand.WatchfacePrepareReply(
                                status = r.firstVarint(2, -1),
                                id = r.firstString(1).ifEmpty { null },
                                expectedSliceLen = r.firstOrNull { it.number == 4 }?.varint?.toInt(),
                            )
                        }
                        val status = wf.firstVarint(5, -1)
                        return IncomingCommand.WatchfacePrepareReply(status, null, null)
                    }
                    WF_REPORT_INSTALL_RESULT -> {
                        val resBytes = wf.firstBytes(7)
                        if (resBytes != null) {
                            val r = parseFields(resBytes)
                            return IncomingCommand.WatchfaceInstallResult(
                                id = r.firstString(1),
                                code = r.firstVarint(2, -1),
                            )
                        }
                    }
                    WF_SET_WATCH_FACE, WF_REMOVE_WATCH_FACE -> {
                        val ok = wf.firstVarint(4, 1) != 0
                        return IncomingCommand.WatchfaceAck(subtype, ok)
                    }
                }
            }
            TYPE_MASS -> {
                val massBytes = top.firstBytes(24) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                val mass = parseFields(massBytes)
                if (subtype == MASS_PREPARE) {
                    val respBytes = mass.firstBytes(2)
                    if (respBytes != null) {
                        val r = parseFields(respBytes)
                        val status = r.firstVarint(2, -1)
                        val resumePos = r.firstVarint(4, 0)
                        val chunk = r.firstVarint(5, 2048).let { if (it > 4) it else 2048 }
                        return IncomingCommand.MassPrepareReply(status, resumePos, chunk)
                    }
                }
            }
        }
        return IncomingCommand.Unknown(type, subtype, topErr)
    }
}
