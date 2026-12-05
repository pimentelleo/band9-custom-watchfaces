package com.pimentel.band9uploader.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/**
 * Minimal zero-dependency Protobuf wire codec for Xiaomi wear*.proto
 * covering Auth, System (time/battery/info/find), WatchFace, Notification/Calls,
 * Fitness (basic stats), Weather, Clock (alarms), Media, and Mass Data upload.
 */
object XiaomiProto {

    // WearPacket.Type
    const val TYPE_ACCOUNT = 1
    const val TYPE_SYSTEM = 2
    const val TYPE_WATCH_FACE = 4
    const val TYPE_NOTIFICATION = 7
    const val TYPE_FITNESS = 8
    const val TYPE_WEATHER = 10
    const val TYPE_CALENDAR = 12
    const val TYPE_CLOCK = 17
    const val TYPE_MEDIA = 18
    const val TYPE_MASS = 22

    // Account IDs
    const val ACCOUNT_AUTH_VERIFY = 26
    const val ACCOUNT_AUTH_CONFIRM = 27

    // System IDs
    const val SYS_GET_DEVICE_STATUS = 1
    const val SYS_GET_DEVICE_INFO = 2
    const val SYS_SET_SYSTEM_TIME = 3
    const val SYS_FIND_PHONE = 17
    const val SYS_FIND_WEAR = 18
    const val SYS_VIBRATION_GET = 46
    const val SYS_VIBRATION_SET_PRESET = 47
    const val SYS_VIBRATION_ADD = 58
    const val SYS_VIBRATION_TEST = 59
    const val SYS_VIBRATION_REMOVE = 61
    const val SYS_REPORT_BATTERY_STATUS = 97

    // Vibration category IDs (wear_system.proto VibrationType)
    const val VIB_TYPE_CALL = 1
    const val VIB_TYPE_TASK = 2
    const val VIB_TYPE_ALARM = 3
    const val VIB_TYPE_NOTIFICATION = 4
    const val VIB_TYPE_STANDING = 5
    const val VIB_TYPE_SMS = 6
    const val VIB_TYPE_GOAL = 7
    const val VIB_TYPE_EVENT = 8

    // WatchFace IDs
    const val WF_GET_INSTALLED_LIST = 0
    const val WF_SET_WATCH_FACE = 1
    const val WF_REMOVE_WATCH_FACE = 2
    const val WF_PREPARE_INSTALL = 4
    const val WF_REPORT_INSTALL_RESULT = 5

    // Notification IDs
    const val NOTIF_ADD = 0
    const val NOTIF_REMOVE = 1
    const val NOTIF_HANG_UP = 2
    const val NOTIF_CALL_MUTE = 5
    const val NOTIF_OPEN = 8

    // Fitness IDs
    const val FITNESS_GET_BASIC_DATA = 44
    const val FITNESS_REPORT_BASIC_DATA = 47

    // Weather IDs
    const val WEATHER_LATEST = 0
    const val WEATHER_DAILY_FORECAST = 1
    const val WEATHER_HOURLY_FORECAST = 2
    const val WEATHER_WEAR_REQUEST = 3
    const val WEATHER_SET_LOCATIONS = 6
    const val WEATHER_ADD_CITY_KEY = 7
    const val WEATHER_SET_CONFIG = 10

    // Calendar IDs (wear_calendar.proto: type=12, subtype=1, Command field=14)
    const val CALENDAR_SET = 1

    // Clock (Alarm) IDs
    const val CLOCK_GET_LIST = 0
    const val CLOCK_ADD = 1
    const val CLOCK_UPDATE = 2
    const val CLOCK_REMOVE = 3

    // Media IDs
    const val MEDIA_WEAR_REQUEST = 0
    const val MEDIA_SYNC_PLAYER_INFO = 1
    const val MEDIA_CONTROL_PLAYER = 2

    const val MEDIA_STATE_NONE = 0
    const val MEDIA_STATE_PLAYING = 1
    const val MEDIA_STATE_PAUSED = 2

    const val MEDIA_CMD_PLAY = 0
    const val MEDIA_CMD_PAUSE = 1
    const val MEDIA_CMD_STOP = 2
    const val MEDIA_CMD_PREV = 3
    const val MEDIA_CMD_NEXT = 4
    const val MEDIA_CMD_ADJUST_VOLUME = 5

    // Mass Upload IDs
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

        fun writeVarint(fieldNumber: Int, value: Int): Writer =
            writeVarint(fieldNumber, value.toLong() and 0xFFFFFFFFL)

        /** Protobuf int32: negative values are sign-extended to 64-bit two's complement varint. */
        fun writeInt32(fieldNumber: Int, value: Int): Writer =
            writeVarint(fieldNumber, value.toLong())

        /** Protobuf sint32: ZigZag encoded. */
        fun writeSint32(fieldNumber: Int, value: Int): Writer {
            val zigzag = ((value shl 1) xor (value shr 31)).toLong() and 0xFFFFFFFFL
            return writeVarint(fieldNumber, zigzag)
        }

        fun writeBool(fieldNumber: Int, value: Boolean): Writer =
            writeVarint(fieldNumber, if (value) 1L else 0L)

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

    // =========================================================================
    // Builders — Auth
    // =========================================================================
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

    // =========================================================================
    // Builders — System (Status, Info, Time, Find Wear)
    // =========================================================================
    fun buildGetDeviceStatus(): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_GET_DEVICE_STATUS)
        .toByteArray()

    fun buildGetDeviceInfo(): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_GET_DEVICE_INFO)
        .toByteArray()

    fun buildSetSystemTime(calendar: Calendar = GregorianCalendar.getInstance(), is12Hour: Boolean = false): ByteArray {
        val tz = calendar.timeZone ?: TimeZone.getDefault()
        val zoneOffset15Min = (calendar.get(Calendar.ZONE_OFFSET) / 1000 / 60) / 15
        val dstOffset15Min = (calendar.get(Calendar.DST_OFFSET) / 1000 / 60) / 15

        return Writer()
            .writeVarint(1, TYPE_SYSTEM)
            .writeVarint(2, SYS_SET_SYSTEM_TIME)
            .writeMessage(4) {
                writeMessage(4) { // SystemTime
                    writeMessage(1) { // Date
                        writeVarint(1, calendar.get(Calendar.YEAR))
                        writeVarint(2, calendar.get(Calendar.MONTH) + 1)
                        writeVarint(3, calendar.get(Calendar.DAY_OF_MONTH))
                    }
                    writeMessage(2) { // Time
                        writeVarint(1, calendar.get(Calendar.HOUR_OF_DAY))
                        writeVarint(2, calendar.get(Calendar.MINUTE))
                        writeVarint(3, calendar.get(Calendar.SECOND))
                        writeVarint(4, calendar.get(Calendar.MILLISECOND))
                    }
                    writeMessage(3) { // Timezone
                        writeInt32(1, zoneOffset15Min)
                        writeInt32(2, dstOffset15Min)
                        writeString(3, tz.id)
                    }
                    writeBool(4, is12Hour)
                }
            }
            .toByteArray()
    }

    fun buildFindWear(start: Boolean): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_FIND_WEAR)
        .writeMessage(4) {
            writeVarint(5, if (start) 0 else 1)
        }
        .toByteArray()

    // =========================================================================
    // Builders — Custom Vibration Patterns (type=2, sub=46/47/58/59/61)
    // =========================================================================
    data class VibrationSegment(
        val vibrate: Boolean,
        val durationMs: Int,
        val strength: Int = 80,
    )

    data class VibrationCategoryMapping(
        val categoryType: Int,
        val presetId: Int, // 0 = default, >0 = custom pattern id
    )

    data class CustomVibrationPattern(
        val id: Int,
        val name: String,
        val categoryType: Int,
        val segments: List<VibrationSegment> = emptyList(),
    )

    data class VibrationState(
        val mappings: List<VibrationCategoryMapping>,
        val customPatterns: List<CustomVibrationPattern>,
        val maxPatterns: Int,
    )

    fun vibrationCategoryNamePt(type: Int): String = when (type) {
        VIB_TYPE_CALL -> "Chamadas"
        VIB_TYPE_TASK -> "Tarefas"
        VIB_TYPE_ALARM -> "Alarmes"
        VIB_TYPE_NOTIFICATION -> "Notificações"
        VIB_TYPE_STANDING -> "Sedentarismo"
        VIB_TYPE_SMS -> "SMS"
        VIB_TYPE_GOAL -> "Metas"
        VIB_TYPE_EVENT -> "Eventos / Agenda"
        else -> "Categoria #$type"
    }

    fun buildGetVibrationPatterns(): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_VIBRATION_GET)
        .toByteArray()

    fun buildSetVibrationPreset(categoryType: Int, presetId: Int): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_VIBRATION_SET_PRESET)
        .writeMessage(4) { // System
            writeMessage(39) { // vibrationSetPreset (VibrationNotificationType)
                writeVarint(1, categoryType)
                writeVarint(2, presetId)
            }
        }
        .toByteArray()

    fun buildAddVibrationPattern(
        id: Int,
        name: String,
        categoryType: Int,
        segments: List<VibrationSegment>,
    ): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_VIBRATION_ADD)
        .writeMessage(4) { // System
            writeMessage(40) { // vibrationPatternCreate (CustomVibrationPattern)
                writeVarint(1, id)
                writeString(2, name.take(24))
                for (seg in segments.take(20)) {
                    writeMessage(3) { // Vibration
                        writeVarint(1, if (seg.vibrate) 1 else 0)
                        writeVarint(2, seg.durationMs.coerceIn(40, 3000))
                        if (seg.vibrate && seg.strength > 0) {
                            writeVarint(3, seg.strength.coerceIn(1, 100))
                        }
                    }
                }
                writeVarint(4, categoryType)
            }
        }
        .toByteArray()

    fun buildTestVibration(segments: List<VibrationSegment>): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_VIBRATION_TEST)
        .writeMessage(4) { // System
            writeMessage(41) { // vibrationTestCustom (VibrationTest)
                for (seg in segments.take(20)) {
                    writeMessage(1) { // Vibration
                        writeVarint(1, if (seg.vibrate) 1 else 0)
                        writeVarint(2, seg.durationMs.coerceIn(40, 3000))
                        if (seg.vibrate && seg.strength > 0) {
                            writeVarint(3, seg.strength.coerceIn(1, 100))
                        }
                    }
                }
            }
        }
        .toByteArray()

    fun buildRemoveVibrationPattern(id: Int): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_VIBRATION_REMOVE)
        .writeMessage(4) { // System
            writeMessage(42) { // vibrationRemove (VibrationRemove)
                writeVarint(1, id)
            }
        }
        .toByteArray()

    // =========================================================================
    // Builders — Notifications & Calls (type=7)
    // =========================================================================
    private fun formatNotificationTimestamp(whenMs: Long): String {
        val sdf = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.ROOT)
        return sdf.format(Date(whenMs))
    }

    fun buildAddNotification(
        uid: Int,
        packageName: String,
        appName: String,
        title: String,
        text: String,
        whenMs: Long,
        key: String? = null,
    ): ByteArray = Writer()
        .writeVarint(1, TYPE_NOTIFICATION)
        .writeVarint(2, NOTIF_ADD)
        .writeMessage(9) {
            writeMessage(3) { // NotifyData.List
                writeMessage(1) { // NotifyData
                    writeString(1, packageName)
                    writeString(2, appName.ifBlank { packageName })
                    writeString(3, title.take(120))
                    writeString(4, "")
                    writeString(5, text.take(400))
                    writeString(6, formatNotificationTimestamp(whenMs))
                    writeVarint(7, uid)
                    if (!key.isNullOrEmpty()) {
                        writeString(12, key)
                        writeBool(13, true)
                    }
                }
            }
        }
        .toByteArray()

    fun buildRemoveNotification(uid: Int, packageName: String, key: String? = null): ByteArray = Writer()
        .writeVarint(1, TYPE_NOTIFICATION)
        .writeVarint(2, NOTIF_REMOVE)
        .writeMessage(9) {
            writeMessage(4) { // NotifyId.List
                writeMessage(1) { // NotifyId
                    writeVarint(1, uid)
                    writeString(2, packageName)
                    if (!key.isNullOrEmpty()) {
                        writeString(4, key)
                    }
                }
            }
        }
        .toByteArray()

    fun buildIncomingCall(callerName: String, phoneNumber: String): ByteArray = Writer()
        .writeVarint(1, TYPE_NOTIFICATION)
        .writeVarint(2, NOTIF_ADD)
        .writeMessage(9) {
            writeMessage(3) {
                writeMessage(1) {
                    writeString(1, "phone")
                    writeString(2, "phone")
                    writeString(3, callerName.ifBlank { phoneNumber.ifBlank { "Chamada" } })
                    writeString(4, "")
                    writeString(5, phoneNumber.ifBlank { "?" })
                    writeString(6, formatNotificationTimestamp(System.currentTimeMillis()))
                    writeVarint(7, 0)
                    writeVarint(8, 1) // CallType.INCOMING_CALL
                    writeString(10, phoneNumber)
                    writeBool(11, false)
                }
            }
        }
        .toByteArray()

    fun buildEndCall(): ByteArray = buildRemoveNotification(uid = 0, packageName = "phone")

    // =========================================================================
    // Builders — Media / Music (type=18)
    // =========================================================================
    fun buildSyncPlayerInfo(
        state: Int,
        volumePercent: Int,
        playerName: String,
        title: String,
        artist: String,
        positionSec: Int = 0,
        durationSec: Int = 0,
    ): ByteArray = Writer()
        .writeVarint(1, TYPE_MEDIA)
        .writeVarint(2, MEDIA_SYNC_PLAYER_INFO)
        .writeMessage(20) {
            writeMessage(1) { // PlayerInfo
                writeVarint(1, state)
                writeVarint(2, volumePercent.coerceIn(0, 100))
                if (state != MEDIA_STATE_NONE) {
                    writeString(3, playerName.take(40))
                    writeString(4, title.take(100))
                    writeString(5, artist.take(80))
                    if (positionSec >= 0) writeVarint(6, positionSec)
                    if (durationSec > 0) writeVarint(7, durationSec)
                }
            }
        }
        .toByteArray()

    // =========================================================================
    // Builders — Alarms / Clock (type=17)
    // =========================================================================
    data class BandAlarm(
        val id: Int,
        val hour: Int,
        val minute: Int,
        val mode: Int,       // 0=ONCE, 1=EVERY_DAY, 4=MON_FRI, 5=CUSTOM
        val weekDays: Int,   // bitmask Mon=1..Sun=64
        val enabled: Boolean,
        val label: String,
    )

    fun buildGetAlarms(): ByteArray = Writer()
        .writeVarint(1, TYPE_CLOCK)
        .writeVarint(2, CLOCK_GET_LIST)
        .toByteArray()

    fun buildAddAlarm(hour: Int, minute: Int, mode: Int, weekDays: Int, enabled: Boolean, label: String): ByteArray =
        Writer()
            .writeVarint(1, TYPE_CLOCK)
            .writeVarint(2, CLOCK_ADD)
            .writeMessage(19) {
                writeMessage(2) { // ClockInfo.Data
                    writeMessage(2) { // Time
                        writeVarint(1, hour)
                        writeVarint(2, minute)
                    }
                    writeVarint(3, mode)
                    if (weekDays != 0) writeVarint(4, weekDays)
                    writeBool(5, enabled)
                    writeString(6, label.take(32))
                }
            }
            .toByteArray()

    fun buildUpdateAlarm(alarm: BandAlarm): ByteArray = Writer()
        .writeVarint(1, TYPE_CLOCK)
        .writeVarint(2, CLOCK_UPDATE)
        .writeMessage(19) {
            writeMessage(3) { // ClockInfo
                writeVarint(1, alarm.id)
                writeMessage(2) { // ClockInfo.Data
                    writeMessage(2) { // Time
                        writeVarint(1, alarm.hour)
                        writeVarint(2, alarm.minute)
                    }
                    writeVarint(3, alarm.mode)
                    if (alarm.weekDays != 0) writeVarint(4, alarm.weekDays)
                    writeBool(5, alarm.enabled)
                    writeString(6, alarm.label.take(32))
                }
            }
        }
        .toByteArray()

    fun buildRemoveAlarm(id: Int): ByteArray = Writer()
        .writeVarint(1, TYPE_CLOCK)
        .writeVarint(2, CLOCK_REMOVE)
        .writeMessage(19) {
            writeVarint(4, id)
        }
        .toByteArray()

    // =========================================================================
    // Builders — Fitness / Health on-demand (type=8)
    // =========================================================================
    fun buildGetBasicFitnessData(): ByteArray = Writer()
        .writeVarint(1, TYPE_FITNESS)
        .writeVarint(2, FITNESS_GET_BASIC_DATA)
        .toByteArray()

    // =========================================================================
    // Builders — Weather (type=10)
    // =========================================================================
    data class DailyWeatherDay(
        val conditionCode: Int,
        val minTempC: Int,
        val maxTempC: Int,
        val sunriseIso: String = "",
        val sunsetIso: String = "",
    )

    data class HourlyWeatherItem(
        val conditionCode: Int,
        val tempC: Int,
        val windBeaufort: Int,
        val windDirDeg: Int,
    )

    data class WeatherSnapshot(
        val cityName: String,
        val pubTimeIso: String,
        val conditionCode: Int,
        val tempC: Int,
        val humidityPct: Int,
        val windBeaufort: Int,
        val windDirDeg: Int,
        val uvIndex: Int,
        val pressurePa: Float,
        val daily: List<DailyWeatherDay>,
        val hourly: List<HourlyWeatherItem> = emptyList(),
    )

    /** Formats epoch ms into Xiaomi's required ISO-8601 with colon timezone offset: "2026-12-04T16:55:00-03:00". */
    fun formatIsoWithColonOffset(timeMs: Long = System.currentTimeMillis(), tz: TimeZone = TimeZone.getDefault()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply { timeZone = tz }
        val raw = sdf.format(Date(timeMs)) // e.g. 2026-12-04T16:55:00-0300
        return if (raw.length >= 24 && (raw[19] == '+' || raw[19] == '-')) {
            raw.substring(0, 22) + ":" + raw.substring(22)
        } else {
            raw
        }
    }

    fun locationKeyFor(cityName: String): String =
        String.format(Locale.ROOT, "accu:%d", kotlin.math.abs(cityName.hashCode()) % 1_000_000)

    fun buildWeatherConfigCelsius(): ByteArray = Writer()
        .writeVarint(1, TYPE_WEATHER)
        .writeVarint(2, WEATHER_SET_CONFIG)
        .writeMessage(12) {
            writeMessage(6) { // WeatherPrefs
                writeVarint(1, 1) // CENTIGRADE
            }
        }
        .toByteArray()

    fun buildWeatherAddLocation(cityName: String): ByteArray = Writer()
        .writeVarint(1, TYPE_WEATHER)
        .writeVarint(2, WEATHER_ADD_CITY_KEY)
        .writeMessage(12) {
            writeMessage(5) { // WeatherLocation
                writeString(1, locationKeyFor(cityName))
                writeString(2, cityName)
            }
        }
        .toByteArray()

    fun buildWeatherSetLocations(cityName: String): ByteArray = Writer()
        .writeVarint(1, TYPE_WEATHER)
        .writeVarint(2, WEATHER_SET_LOCATIONS)
        .writeMessage(12) {
            writeMessage(4) { // WeatherLocations
                writeMessage(1) { // WeatherLocation
                    writeString(1, locationKeyFor(cityName))
                    writeString(2, cityName)
                }
            }
        }
        .toByteArray()

    fun buildWeatherLatest(w: WeatherSnapshot): ByteArray = Writer()
        .writeVarint(1, TYPE_WEATHER)
        .writeVarint(2, WEATHER_LATEST)
        .writeMessage(12) {
            writeMessage(1) { // WeatherCurrent
                writeMessage(1) { // WeatherMetadata
                    writeString(1, w.pubTimeIso)
                    writeString(2, "")
                    writeString(3, w.cityName)
                    writeString(4, locationKeyFor(w.cityName))
                    writeBool(5, true)
                }
                writeVarint(2, w.conditionCode.coerceIn(0, 33))
                // WeatherUnitValue.value (field 2) is sint32 (ZigZag!) in wear_weather.proto!
                writeMessage(3) { // temperature
                    writeString(1, "℃")
                    writeSint32(2, w.tempC)
                }
                writeMessage(4) { // humidity
                    writeString(1, "%")
                    writeSint32(2, w.humidityPct)
                }
                writeMessage(5) { // wind
                    writeString(1, w.windDirDeg.toString())
                    writeSint32(2, w.windBeaufort)
                }
                writeMessage(6) { // uvindex
                    writeString(1, "")
                    writeSint32(2, w.uvIndex)
                }
                writeMessage(7) { // aqi
                    writeString(1, "Good")
                    writeSint32(2, 0)
                }
                writeMessage(8) { } // WeatherWarnings
                writeFloat(9, w.pressurePa)
            }
        }
        .toByteArray()

    fun buildWeatherDailyForecast(w: WeatherSnapshot): ByteArray = Writer()
        .writeVarint(1, TYPE_WEATHER)
        .writeVarint(2, WEATHER_DAILY_FORECAST)
        .writeMessage(12) {
            writeMessage(2) { // WeatherForecast
                writeMessage(1) { // WeatherMetadata
                    writeString(1, w.pubTimeIso)
                    writeString(2, "")
                    writeString(3, w.cityName)
                    writeString(4, locationKeyFor(w.cityName))
                    writeBool(5, true)
                }
                writeMessage(2) { // ForecastEntries
                    for (day in w.daily.take(7)) {
                        writeMessage(1) { // ForecastEntry
                            writeMessage(1) { // aqi (WeatherUnitValue: sint32)
                                writeString(1, "Good")
                                writeSint32(2, 0)
                            }
                            writeMessage(2) { // conditionRange (WeatherRange: sint32)
                                val c = day.conditionCode.coerceIn(0, 33)
                                writeSint32(1, c)
                                writeSint32(2, c)
                            }
                            writeMessage(3) { // temperatureRange (from=max, to=min)
                                writeSint32(1, day.maxTempC)
                                writeSint32(2, day.minTempC)
                            }
                            writeString(4, "℃")
                            writeMessage(5) { // WeatherSunriseSunset
                                writeString(1, day.sunriseIso)
                                writeString(2, day.sunsetIso)
                            }
                        }
                    }
                }
            }
        }
        .toByteArray()

    fun buildWeatherHourlyForecast(w: WeatherSnapshot): ByteArray = Writer()
        .writeVarint(1, TYPE_WEATHER)
        .writeVarint(2, WEATHER_HOURLY_FORECAST)
        .writeMessage(12) {
            writeMessage(2) { // WeatherForecast
                writeMessage(1) { // WeatherMetadata
                    writeString(1, w.pubTimeIso)
                    writeString(2, "")
                    writeString(3, w.cityName)
                    writeString(4, locationKeyFor(w.cityName))
                    writeBool(5, true)
                }
                writeMessage(2) { // ForecastEntries
                    for (h in w.hourly.take(24)) {
                        writeMessage(1) { // ForecastEntry
                            writeMessage(1) { // aqi
                                writeString(1, "Good")
                                writeSint32(2, 0)
                            }
                            writeMessage(2) { // conditionRange (from=0, to=cond)
                                writeSint32(1, 0)
                                writeSint32(2, h.conditionCode.coerceIn(0, 33))
                            }
                            writeMessage(3) { // temperatureRange (from=0, to=tempC)
                                writeSint32(1, 0)
                                writeSint32(2, h.tempC)
                            }
                            writeString(4, "℃")
                            writeMessage(6) { // wind (WeatherUnitValue: sint32)
                                writeString(1, h.windDirDeg.toString())
                                writeSint32(2, h.windBeaufort)
                            }
                        }
                    }
                }
            }
        }
        .toByteArray()

    // =========================================================================
    // Builders — Calendar Events (type=12, subtype=1, field=14, wear_calendar.proto)
    // =========================================================================
    data class CalendarEventItem(
        val title: String,
        val description: String,
        val location: String,
        val startEpochSec: Long,
        val endEpochSec: Long,
        val allDay: Boolean,
        val notifyMinutesBefore: Int,
    )

    fun buildCalendarSync(events: List<CalendarEventItem>, disabled: Boolean = false): ByteArray = Writer()
        .writeVarint(1, TYPE_CALENDAR)
        .writeVarint(2, CALENDAR_SET)
        .writeMessage(14) { // Calendar
            writeMessage(2) { // CalendarInfo.List
                if (disabled) {
                    writeBool(2, true)
                } else {
                    for (ev in events.take(50)) {
                        writeMessage(1) { // CalendarInfo
                            writeString(1, ev.title)
                            writeString(2, ev.description)
                            writeString(3, ev.location)
                            writeVarint(4, ev.startEpochSec)
                            writeVarint(5, ev.endEpochSec)
                            writeBool(6, ev.allDay)
                            writeVarint(7, ev.notifyMinutesBefore)
                        }
                    }
                }
            }
        }
        .toByteArray()

    // =========================================================================
    // Builders — Watchface & Mass Upload (type=4, type=22)
    // =========================================================================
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

    // =========================================================================
    // Parsed Incoming Responses
    // =========================================================================
    data class InstalledWatchface(
        val id: String,
        val name: String,
        val isCurrent: Boolean,
        val canRemove: Boolean,
    )

    data class BasicFitnessData(
        val steps: Int,
        val calories: Int,
        val distanceMeters: Int,
        val heartRate: Int,
        val intensity: Int,
        val validStand: Int,
    )

    sealed class IncomingCommand {
        data class DeviceVerify(val deviceRandom: ByteArray, val deviceSign: ByteArray) : IncomingCommand()
        data class DeviceConfirm(val confirmed: Boolean) : IncomingCommand()
        data class BatteryStatus(val percent: Int, val chargeStatus: Int) : IncomingCommand()
        data class DeviceInfo(val serial: String, val firmware: String, val model: String) : IncomingCommand()
        data class FindPhone(val start: Boolean) : IncomingCommand()
        data class VibrationPatternsReply(val state: VibrationState) : IncomingCommand()
        data class VibrationAck(val subtype: Int, val status: Int) : IncomingCommand()
        data class WatchfaceList(val items: List<InstalledWatchface>) : IncomingCommand()
        data class WatchfacePrepareReply(val status: Int, val id: String?, val expectedSliceLen: Int?) : IncomingCommand()
        data class WatchfaceInstallResult(val id: String, val code: Int) : IncomingCommand()
        data class WatchfaceAck(val subtype: Int, val success: Boolean) : IncomingCommand()
        data class WatchDismissNotifications(val uids: List<Int>, val keys: List<String>) : IncomingCommand()
        data class WatchOpenNotification(val uid: Int, val packageName: String, val key: String) : IncomingCommand()
        data class WatchCallAction(val reject: Boolean) : IncomingCommand()
        data object WatchMediaInfoRequest : IncomingCommand()
        data class WatchMediaControl(val command: Int, val volume: Int?) : IncomingCommand()
        data class AlarmList(val alarms: List<BandAlarm>, val maxAlarms: Int) : IncomingCommand()
        data object WatchWeatherRequest : IncomingCommand()
        data class FitnessBasic(val data: BasicFitnessData) : IncomingCommand()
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
                        if (rand != null && sign != null) return IncomingCommand.DeviceVerify(rand, sign)
                    }
                } else if (subtype == ACCOUNT_AUTH_CONFIRM) {
                    val dcBytes = acc.firstBytes(33)
                    val ok = if (dcBytes != null) parseFields(dcBytes).firstVarint(1, 1) != 0 else acc.firstVarint(3, 0) == 0
                    return IncomingCommand.DeviceConfirm(ok)
                }
            }

            TYPE_SYSTEM -> {
                val sysBytes = top.firstBytes(4) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                val sys = parseFields(sysBytes)
                when (subtype) {
                    SYS_GET_DEVICE_STATUS -> {
                        val ds = sys.firstBytes(2)?.let { parseFields(it) }
                        val bat = ds?.firstBytes(1)?.let { parseFields(it) }
                        if (bat != null) {
                            return IncomingCommand.BatteryStatus(bat.firstVarint(1, -1), bat.firstVarint(2, 0))
                        }
                    }
                    SYS_REPORT_BATTERY_STATUS -> {
                        val bat = sys.firstBytes(63)?.let { parseFields(it) }
                        if (bat != null) {
                            return IncomingCommand.BatteryStatus(bat.firstVarint(1, -1), bat.firstVarint(2, 0))
                        }
                    }
                    SYS_GET_DEVICE_INFO -> {
                        val di = sys.firstBytes(3)?.let { parseFields(it) }
                        if (di != null) {
                            return IncomingCommand.DeviceInfo(
                                serial = di.firstString(1),
                                firmware = di.firstString(2),
                                model = di.firstString(4),
                            )
                        }
                    }
                    SYS_FIND_PHONE -> {
                        val mode = sys.firstVarint(5, 0)
                        return IncomingCommand.FindPhone(start = mode == 0)
                    }
                    SYS_VIBRATION_GET -> {
                        val vpBytes = sys.firstBytes(38) ?: return IncomingCommand.VibrationPatternsReply(
                            VibrationState(emptyList(), emptyList(), 50)
                        )
                        val vp = parseFields(vpBytes)
                        val mappings = vp.filter { it.number == 1 && it.bytes != null }.map { f ->
                            val mf = parseFields(f.bytes!!)
                            VibrationCategoryMapping(
                                categoryType = mf.firstVarint(1, 0),
                                presetId = mf.firstVarint(2, 0),
                            )
                        }
                        val maxPatterns = vp.firstVarint(2, 50)
                        val custom = vp.filter { it.number == 3 && it.bytes != null }.map { f ->
                            val cf = parseFields(f.bytes!!)
                            val segs = cf.filter { it.number == 3 && it.bytes != null }.map { sf ->
                                val v = parseFields(sf.bytes!!)
                                VibrationSegment(
                                    vibrate = v.firstVarint(1, 0) != 0,
                                    durationMs = v.firstVarint(2, 100),
                                    strength = v.firstVarint(3, 80),
                                )
                            }
                            CustomVibrationPattern(
                                id = cf.firstVarint(1, 0),
                                name = cf.firstString(2),
                                categoryType = cf.firstVarint(4, VIB_TYPE_NOTIFICATION),
                                segments = segs,
                            )
                        }
                        return IncomingCommand.VibrationPatternsReply(
                            VibrationState(mappings = mappings, customPatterns = custom, maxPatterns = maxPatterns)
                        )
                    }
                    SYS_VIBRATION_SET_PRESET, SYS_VIBRATION_ADD, SYS_VIBRATION_REMOVE -> {
                        val ack = sys.firstBytes(43)?.let { parseFields(it).firstVarint(1, 0) } ?: (topErr ?: 0)
                        return IncomingCommand.VibrationAck(subtype = subtype, status = ack)
                    }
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
                        return IncomingCommand.WatchfacePrepareReply(wf.firstVarint(5, -1), null, null)
                    }
                    WF_REPORT_INSTALL_RESULT -> {
                        val resBytes = wf.firstBytes(7)
                        if (resBytes != null) {
                            val r = parseFields(resBytes)
                            return IncomingCommand.WatchfaceInstallResult(r.firstString(1), r.firstVarint(2, -1))
                        }
                    }
                    WF_SET_WATCH_FACE, WF_REMOVE_WATCH_FACE -> {
                        return IncomingCommand.WatchfaceAck(subtype, wf.firstVarint(4, 1) != 0)
                    }
                }
            }

            TYPE_NOTIFICATION -> {
                when (subtype) {
                    NOTIF_HANG_UP -> return IncomingCommand.WatchCallAction(reject = true)
                    NOTIF_CALL_MUTE -> return IncomingCommand.WatchCallAction(reject = false)
                    NOTIF_REMOVE -> {
                        val nBytes = top.firstBytes(9) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val idListBytes = parseFields(nBytes).firstBytes(4) ?: return IncomingCommand.WatchDismissNotifications(emptyList(), emptyList())
                        val uids = mutableListOf<Int>()
                        val keys = mutableListOf<String>()
                        for (f in parseFields(idListBytes).filter { it.number == 1 && it.bytes != null }) {
                            val idf = parseFields(f.bytes!!)
                            uids.add(idf.firstVarint(1, -1))
                            val k = idf.firstString(4)
                            if (k.isNotEmpty()) keys.add(k)
                        }
                        return IncomingCommand.WatchDismissNotifications(uids, keys)
                    }
                    NOTIF_OPEN -> {
                        val nBytes = top.firstBytes(9) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val openBytes = parseFields(nBytes).firstBytes(2) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val idf = parseFields(openBytes)
                        return IncomingCommand.WatchOpenNotification(
                            uid = idf.firstVarint(1, -1),
                            packageName = idf.firstString(2),
                            key = idf.firstString(4),
                        )
                    }
                }
            }

            TYPE_MEDIA -> {
                when (subtype) {
                    MEDIA_WEAR_REQUEST -> return IncomingCommand.WatchMediaInfoRequest
                    MEDIA_CONTROL_PLAYER -> {
                        val mBytes = top.firstBytes(20) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val ctrlBytes = parseFields(mBytes).firstBytes(2) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val ctrl = parseFields(ctrlBytes)
                        val cmdCode = ctrl.firstVarint(1, -1)
                        val vol = ctrl.firstOrNull { it.number == 2 && it.wireType == 0 }?.varint?.toInt()
                        return IncomingCommand.WatchMediaControl(cmdCode, vol)
                    }
                }
            }

            TYPE_CLOCK -> {
                if (subtype == CLOCK_GET_LIST) {
                    val cBytes = top.firstBytes(19) ?: return IncomingCommand.AlarmList(emptyList(), 10)
                    val listBytes = parseFields(cBytes).firstBytes(1) ?: return IncomingCommand.AlarmList(emptyList(), 10)
                    val listFields = parseFields(listBytes)
                    val maxAlarms = listFields.firstVarint(2, 10)
                    val alarms = listFields.filter { it.number == 1 && it.bytes != null }.mapNotNull { f ->
                        val ci = parseFields(f.bytes!!)
                        val id = ci.firstVarint(1, -1)
                        val data = ci.firstBytes(2)?.let { parseFields(it) } ?: return@mapNotNull null
                        val time = data.firstBytes(2)?.let { parseFields(it) } ?: return@mapNotNull null
                        BandAlarm(
                            id = id,
                            hour = time.firstVarint(1, 0),
                            minute = time.firstVarint(2, 0),
                            mode = data.firstVarint(3, 0),
                            weekDays = data.firstVarint(4, 0),
                            enabled = data.firstVarint(5, 0) != 0,
                            label = data.firstString(6),
                        )
                    }
                    return IncomingCommand.AlarmList(alarms, maxAlarms)
                }
            }

            TYPE_WEATHER -> {
                if (subtype == WEATHER_WEAR_REQUEST) return IncomingCommand.WatchWeatherRequest
            }

            TYPE_FITNESS -> {
                if (subtype == FITNESS_GET_BASIC_DATA || subtype == FITNESS_REPORT_BASIC_DATA) {
                    val fBytes = top.firstBytes(10) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                    val bdBytes = parseFields(fBytes).firstBytes(39) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                    val bd = parseFields(bdBytes)
                    return IncomingCommand.FitnessBasic(
                        BasicFitnessData(
                            steps = bd.firstVarint(1, 0),
                            calories = bd.firstVarint(2, 0),
                            distanceMeters = bd.firstVarint(3, 0),
                            heartRate = bd.firstVarint(4, 0),
                            intensity = bd.firstVarint(5, 0),
                            validStand = bd.firstVarint(6, 0),
                        )
                    )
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
