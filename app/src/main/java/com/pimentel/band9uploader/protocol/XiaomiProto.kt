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
    const val SYS_HID_GET = 7
    const val SYS_HID_SET = 8
    const val SYS_SYSTEM_SETTING_GET = 14
    const val SYS_SYSTEM_SETTING_SET = 15
    const val SYS_FIND_PHONE = 17
    const val SYS_QUIET_MODE_SET = 23
    const val SYS_WRIST_SCREEN_GET = 24
    const val SYS_WRIST_SCREEN_SET = 25
    const val SYS_DISPLAY_ITEMS_GET = 29
    const val SYS_DISPLAY_ITEMS_SET = 30
    const val SYS_SYSTEM_SETTING_REPORT = 42
    const val SYS_SILENT_MODE_GET = 43
    const val SYS_SILENT_MODE_SET_PHONE = 44
    const val SYS_SILENT_MODE_SET_WATCH = 45
    const val SYS_GET_BASIC_STATUS = 78
    const val SYS_REPORT_BASIC_STATUS = 79
    const val SYS_GET_WEAR_STATUS = 93
    const val SYS_REPORT_BATTERY_STATUS = 97

    // OptionalSwitcher (wear_common.proto)
    const val OPT_NO_FEATURE = 0
    const val OPT_ON = 1
    const val OPT_OFF = 2

    // BasicStatus.Wearing (wear_system.proto)
    const val WEARING_ON = 1
    const val WEARING_OFF = 2

    // TimingMode (wear_system.proto)
    const val TIMING_ALL_DAY_ON = 0
    const val TIMING_SCHEDULED = 1
    const val TIMING_OFF = 2
    const val TIMING_SMART_ON = 3

    // WristScreen.Sensitivity
    const val WRIST_SENS_STANDARD = 1
    const val WRIST_SENS_HIGH = 2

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
    const val NOTIF_PREPARE_APP_ICON = 15
    const val NOTIF_APP_ICON_APPLY = 16

    // Fitness IDs
    const val FITNESS_SET_USER_PROFILE = 0
    const val FITNESS_SPO2_GET = 8
    const val FITNESS_SPO2_SET = 9
    const val FITNESS_HR_GET = 10
    const val FITNESS_HR_SET = 11
    const val FITNESS_STANDING_GET = 12
    const val FITNESS_STANDING_SET = 13
    const val FITNESS_STRESS_GET = 14
    const val FITNESS_STRESS_SET = 15
    const val FITNESS_GET_BASIC_DATA = 44
    const val FITNESS_REPORT_BASIC_DATA = 47

    // SpO2 modes (wear_fitness.proto BloodOxygenMonitor.Mode)
    const val SPO2_MODE_OFF = 0
    const val SPO2_MODE_SLEEP = 1
    const val SPO2_MODE_ALL_DAY = 2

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
    const val MASS_DATA_TYPE_APP_ICON = 50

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
    // Builders — System (Status, Info, Time)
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

    // =========================================================================
    // Builders — Native Band System Settings (App Menu, Wrist Screen, DND, Camera HID, Silent Mode)
    // =========================================================================
    data class BandAppItem(
        val id: String,
        val name: String,
        val hidden: Boolean = false,
        val persist: Boolean = false,
        val canMore: Boolean = true,
        val inMore: Boolean = false,
    )

    data class WristScreenConfig(
        val timingMode: Int = TIMING_ALL_DAY_ON,
        val startHour: Int = 7,
        val startMin: Int = 0,
        val endHour: Int = 22,
        val endMin: Int = 0,
        val sensitivity: Int = WRIST_SENS_STANDARD,
    )

    fun buildGetDisplayItems(): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_DISPLAY_ITEMS_GET)
        .toByteArray()

    fun buildSetDisplayItems(items: List<BandAppItem>): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_DISPLAY_ITEMS_SET)
        .writeMessage(4) { // System
            writeMessage(10) { // app_list (App.List)
                for (item in items) {
                    writeMessage(1) { // App
                        writeString(1, item.id)
                        writeString(2, item.name)
                        if (item.hidden && !item.persist) writeBool(3, true)
                        if (item.persist) writeBool(4, true)
                        writeBool(5, item.canMore)
                        if (item.inMore && !item.hidden && !item.persist) writeBool(6, true)
                    }
                }
            }
        }
        .toByteArray()

    fun buildGetWristScreen(): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_WRIST_SCREEN_GET)
        .toByteArray()

    fun buildSetWristScreen(cfg: WristScreenConfig): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_WRIST_SCREEN_SET)
        .writeMessage(4) { // System
            writeMessage(7) { // wrist_screen (WristScreen)
                writeVarint(1, cfg.timingMode)
                writeMessage(2) { // start_time (Time)
                    writeVarint(1, cfg.startHour.coerceIn(0, 23))
                    writeVarint(2, cfg.startMin.coerceIn(0, 59))
                }
                writeMessage(3) { // end_time (Time)
                    writeVarint(1, cfg.endHour.coerceIn(0, 23))
                    writeVarint(2, cfg.endMin.coerceIn(0, 59))
                }
                if (cfg.sensitivity in WRIST_SENS_STANDARD..WRIST_SENS_HIGH) {
                    writeVarint(4, cfg.sensitivity)
                }
            }
        }
        .toByteArray()

    /** Requests native DND sync_with_phone setting (type=2, sub=14, SystemSetting.Request{items=2}). */
    fun buildGetDndSyncSetting(): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_SYSTEM_SETTING_GET)
        .writeMessage(4) { // System
            writeMessage(34) { // system_setting_request
                writeVarint(1, 2) // DNDMode item
            }
        }
        .toByteArray()

    /** Enables or disables native "Sincronizar com o celular" DND sync flag on the Band (type=2, sub=15). */
    fun buildSetDndSyncSetting(enabled: Boolean): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_SYSTEM_SETTING_SET)
        .writeMessage(4) { // System
            writeMessage(35) { // system_setting (SystemSetting)
                writeMessage(2) { // dnd_mode (DNDMode)
                    writeBool(1, enabled) // sync_with_phone
                }
            }
        }
        .toByteArray()

    data class NotificationSettingConfig(
        val autoScreen: Int = OPT_ON,
        val onlyLockscreen: Int = OPT_OFF,
        val onlyWear: Int = OPT_NO_FEATURE,
    ) {
        val isOnlyWearEnabled: Boolean get() = onlyWear == OPT_ON
    }

    /** Requests native NotificationSetting (auto_screen, only_lockscreen, only_wear) (type=2, sub=14, items=1). */
    fun buildGetNotificationSetting(): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_SYSTEM_SETTING_GET)
        .writeMessage(4) { // System
            writeMessage(34) { // system_setting_request
                writeVarint(1, 1) // NotificationSetting item
            }
        }
        .toByteArray()

    /** Writes native NotificationSetting including `only_wear` ("Notificar apenas quando estiver no pulso") (type=2, sub=15). */
    fun buildSetNotificationSetting(cfg: NotificationSettingConfig): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_SYSTEM_SETTING_SET)
        .writeMessage(4) { // System
            writeMessage(35) { // system_setting (SystemSetting)
                writeMessage(1) { // notificaton_setting (NotificationSetting)
                    writeVarint(1, cfg.autoScreen.coerceIn(OPT_NO_FEATURE, OPT_OFF))
                    writeVarint(2, cfg.onlyLockscreen.coerceIn(OPT_NO_FEATURE, OPT_OFF))
                    if (cfg.onlyWear in OPT_ON..OPT_OFF) {
                        writeVarint(3, cfg.onlyWear)
                    }
                }
            }
        }
        .toByteArray()

    /** Queries BasicStatus.Present (charging, battery, is_wearing, is_sleeping) (type=2, sub=78). */
    fun buildGetBasicStatus(): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_GET_BASIC_STATUS)
        .toByteArray()

    /** Queries BasicStatus.Wearing (ON=1 / OFF=2) directly (type=2, sub=93). */
    fun buildGetWearStatus(): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_GET_WEAR_STATUS)
        .toByteArray()

    /** Pushes the phone's current DND ON/OFF state to the Band (type=2, sub=23, TimingSetting + timestamp). */
    fun buildSyncPhoneDndState(dndOn: Boolean, epochSec: Long = System.currentTimeMillis() / 1000L): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_QUIET_MODE_SET)
        .writeMessage(4) { // System
            writeMessage(11) { // timing_setting (TimingSetting)
                writeVarint(1, if (dndOn) TIMING_ALL_DAY_ON else TIMING_OFF)
                writeVarint(5, epochSec.coerceAtLeast(0L))
            }
        }
        .toByteArray()

    fun buildGetCameraRemote(): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_HID_GET)
        .toByteArray()

    fun buildSetCameraRemote(enabled: Boolean): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_HID_SET)
        .writeMessage(4) { // System
            writeMessage(15) { // hid_status (HidStatus)
                writeBool(1, enabled)
            }
        }
        .toByteArray()

    fun buildSendPhoneSilentMode(muted: Boolean): ByteArray = Writer()
        .writeVarint(1, TYPE_SYSTEM)
        .writeVarint(2, SYS_SILENT_MODE_SET_PHONE)
        .writeMessage(4) { // System
            writeMessage(37) { // phone_setting (PhoneSetting)
                writeMessage(1) { // mute_mode (MuteMode)
                    writeBool(1, muted)
                }
            }
        }
        .toByteArray()

    // =========================================================================
    // Builders — Native Band Health Sensors (type=8, wear_fitness.proto)
    // =========================================================================
    data class HeartRateConfig(
        val autoEnabled: Boolean = false,
        val frequencyMin: Int = 30, // 0 = smart, 1 / 10 / 30 min
        val warningHighEnabled: Boolean = false,
        val warningHighBpm: Int = 150,
        val assistSleep: Boolean = false,
        val supportIntelligent: Boolean = true,
        val warningLowEnabled: Boolean = false,
        val warningLowBpm: Int = 45,
        val sleepBreatheQuality: Int = 2, // OptionalSwitcher: 0=no_feature, 1=ON, 2=OFF
        val abnormalCardiac: Int = 0,
        val sleepBreatheRate: Int = 0,
    )

    data class Spo2Config(
        val supportAllDay: Boolean = true,
        val mode: Int = SPO2_MODE_OFF, // 0=OFF, 1=SLEEP_ON, 2=ALL_DAY_ON
        val frequency: Int = 0,
        val warningEnabled: Boolean = false,
        val warningThreshold: Int = 85,
    )

    data class StressConfig(
        val enabled: Boolean = false,
        val relaxReminderEnabled: Boolean = false,
        val relaxReminderValue: Int = 0,
    )

    data class StandingReminderConfig(
        val enabled: Boolean = false,
        val startHour: Int = 8,
        val startMin: Int = 0,
        val endHour: Int = 22,
        val endMin: Int = 0,
        val lunchDnd: Boolean = false,
        val lunchStartHour: Int = 12,
        val lunchStartMin: Int = 0,
        val lunchEndHour: Int = 14,
        val lunchEndMin: Int = 0,
    )

    fun buildGetHeartRateConfig(): ByteArray = Writer()
        .writeVarint(1, TYPE_FITNESS)
        .writeVarint(2, FITNESS_HR_GET)
        .toByteArray()

    /** Syncs daily step goal to the Band's native UserProfile (type=8, sub=0, field=1 -> goal_step=7). */
    fun buildSetStepsGoal(stepsGoal: Int): ByteArray = Writer()
        .writeVarint(1, TYPE_FITNESS)
        .writeVarint(2, FITNESS_SET_USER_PROFILE)
        .writeMessage(10) { // Fitness
            writeMessage(1) { // user_profile (UserProfile)
                writeVarint(7, stepsGoal.coerceIn(1000, 50000)) // goal_step
            }
        }
        .toByteArray()

    fun buildSetHeartRateConfig(cfg: HeartRateConfig): ByteArray = Writer()
        .writeVarint(1, TYPE_FITNESS)
        .writeVarint(2, FITNESS_HR_SET)
        .writeMessage(10) { // Fitness
            writeMessage(8) { // heart_rate_monitor (HeartRateMonitor)
                writeVarint(1, if (cfg.autoEnabled) 0 else 1) // Mode: 0=AUTO, 1=OFF
                writeVarint(2, if (cfg.autoEnabled) cfg.frequencyMin.coerceAtLeast(0) else 0)
                writeBool(3, cfg.warningHighEnabled)
                writeVarint(4, cfg.warningHighBpm.coerceIn(0, 220))
                writeMessage(5) { // assit_sleep
                    writeBool(1, cfg.assistSleep)
                }
                writeBool(7, cfg.supportIntelligent)
                writeMessage(8) { // warning_low
                    writeBool(1, cfg.warningLowEnabled)
                    writeVarint(2, cfg.warningLowBpm.coerceIn(0, 120))
                }
                if (cfg.sleepBreatheQuality != 0) writeVarint(9, cfg.sleepBreatheQuality)
                if (cfg.abnormalCardiac != 0) writeVarint(10, cfg.abnormalCardiac)
                if (cfg.sleepBreatheRate != 0) writeVarint(11, cfg.sleepBreatheRate)
            }
        }
        .toByteArray()

    fun buildGetSpo2Config(): ByteArray = Writer()
        .writeVarint(1, TYPE_FITNESS)
        .writeVarint(2, FITNESS_SPO2_GET)
        .toByteArray()

    fun buildSetSpo2Config(cfg: Spo2Config): ByteArray = Writer()
        .writeVarint(1, TYPE_FITNESS)
        .writeVarint(2, FITNESS_SPO2_SET)
        .writeMessage(10) { // Fitness
            writeMessage(7) { // blood_oxygen_monitor (BloodOxygenMonitor)
                writeBool(1, cfg.supportAllDay)
                writeVarint(2, cfg.mode.coerceIn(0, 2))
                if (cfg.frequency > 0) writeVarint(3, cfg.frequency)
                writeMessage(4) { // warning_non_sleep
                    writeBool(1, cfg.warningEnabled)
                    writeVarint(2, cfg.warningThreshold.coerceIn(0, 100))
                }
            }
        }
        .toByteArray()

    fun buildGetStressConfig(): ByteArray = Writer()
        .writeVarint(1, TYPE_FITNESS)
        .writeVarint(2, FITNESS_STRESS_GET)
        .toByteArray()

    fun buildSetStressConfig(cfg: StressConfig): ByteArray = Writer()
        .writeVarint(1, TYPE_FITNESS)
        .writeVarint(2, FITNESS_STRESS_SET)
        .writeMessage(10) { // Fitness
            writeMessage(10) { // pressure_monitor (PressureMonitor)
                writeBool(1, cfg.enabled)
                writeMessage(2) { // warning_non_sleep
                    writeBool(1, cfg.relaxReminderEnabled)
                    writeVarint(2, cfg.relaxReminderValue)
                }
            }
        }
        .toByteArray()

    fun buildGetStandingReminderConfig(): ByteArray = Writer()
        .writeVarint(1, TYPE_FITNESS)
        .writeVarint(2, FITNESS_STANDING_GET)
        .toByteArray()

    fun buildSetStandingReminderConfig(cfg: StandingReminderConfig): ByteArray = Writer()
        .writeVarint(1, TYPE_FITNESS)
        .writeVarint(2, FITNESS_STANDING_SET)
        .writeMessage(10) { // Fitness
            writeMessage(9) { // sedentary_reminder (SedentaryReminder)
                writeBool(1, cfg.enabled)
                writeMessage(2) { // start_time
                    writeVarint(1, cfg.startHour.coerceIn(0, 23))
                    writeVarint(2, cfg.startMin.coerceIn(0, 59))
                }
                writeMessage(3) { // end_time
                    writeVarint(1, cfg.endHour.coerceIn(0, 23))
                    writeVarint(2, cfg.endMin.coerceIn(0, 59))
                }
                writeBool(4, cfg.lunchDnd)
                writeMessage(6) { // launch_break_start_time
                    writeVarint(1, cfg.lunchStartHour.coerceIn(0, 23))
                    writeVarint(2, cfg.lunchStartMin.coerceIn(0, 59))
                }
                writeMessage(7) { // launch_break_end_time
                    writeVarint(1, cfg.lunchEndHour.coerceIn(0, 23))
                    writeVarint(2, cfg.lunchEndMin.coerceIn(0, 59))
                }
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
                    writeString(3, XiaomiEmojiMapper.convert(title).take(120))
                    writeString(4, "")
                    writeString(5, XiaomiEmojiMapper.convert(text).take(400))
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

    /** Diagnostic probe: NotifyData with Xiaomi HyperOS Focus (field 14) or FocusV2 (field 15). */
    fun buildFocusNotificationProbe(
        uid: Int,
        v2: Boolean,
        whenMs: Long,
        sequence: Int = 1,
    ): ByteArray = Writer()
        .writeVarint(1, TYPE_NOTIFICATION)
        .writeVarint(2, NOTIF_ADD)
        .writeMessage(9) {
            writeMessage(3) { // NotifyData.List
                writeMessage(1) { // NotifyData
                    writeString(1, "com.google.android.apps.maps")
                    writeString(2, "Google Maps")
                    writeString(3, if (v2) "FocusV2 · 200 m Direita" else "FocusV1 · 200 m Direita")
                    writeString(4, "Av. Paulista")
                    writeString(5, "Av. Paulista · 12 min · 4,2 km")
                    writeString(6, formatNotificationTimestamp(whenMs))
                    writeVarint(7, uid)
                    writeString(9, "nav")
                    writeString(10, "")
                    writeString(12, "focus_probe_$uid")
                    if (!v2) {
                        writeMessage(14) { // NotifyData.Focus
                            writeVarint(1, 1) // style
                            writeMessage(2) { // title
                                writeString(1, "200 m -> Direita")
                                writeBytes(2, byteArrayOf(0x5C, 0xE0.toByte(), 0x8C.toByte()))
                            }
                            writeMessage(3) { // content
                                writeString(1, "Av. Paulista")
                            }
                            writeMessage(4) { // desc
                                writeString(1, "12 min · 4,2 km · 14:35")
                            }
                            writeMessage(5) { // progress
                                writeVarint(1, 4)
                                writeVarint(2, 2)
                                writeBytes(3, byteArrayOf(0x22, 0xC5.toByte(), 0x5E))
                            }
                            writeBool(6, true) // updatable
                            writeVarint(7, sequence)
                        }
                    } else {
                        writeMessage(15) { // NotifyData.FocusV2
                            writeVarint(1, 1) // scene
                            writeString(2, "200 m -> Av. Paulista")
                            writeMessage(3) { // basic_info
                                writeMessage(1) { writeString(1, "200 m -> Direita") }
                                writeMessage(2) { writeString(1, "Google Maps") }
                                writeMessage(3) { writeString(1, "Av. Paulista") }
                                writeMessage(4) { writeString(1, "12 min · 4,2 km") }
                                writeMessage(5) { writeString(1, "200 m") }
                                writeBytes(6, byteArrayOf(0x16, 0xA3.toByte(), 0x4A))
                            }
                            writeMessage(5) { // progress
                                writeVarint(1, 4)
                                writeVarint(2, 3)
                                writeBytes(3, byteArrayOf(0x22, 0xC5.toByte(), 0x5E))
                            }
                            writeBool(6, true)
                            writeVarint(7, sequence)
                        }
                    }
                }
            }
        }
        .toByteArray()

    /** Diagnostic probe: read-only GET command for any Xiaomi WearPacket (type, subtype). */
    fun buildSimpleQuery(type: Int, subtype: Int): ByteArray = Writer()
        .writeVarint(1, type)
        .writeVarint(2, subtype)
        .toByteArray()

    /** Diagnostic probe: PhoneAlarm.Operation (type=17, sub=16) ALERT test. */
    fun buildPhoneAlarmAlertProbe(id: Int = 99, label: String = "Alarme Teste", whenMs: Long = System.currentTimeMillis()): ByteArray = Writer()
        .writeVarint(1, TYPE_CLOCK)
        .writeVarint(2, 16) // PHONE_ALARM_OPERATION
        .writeMessage(19) { // Clock
            writeMessage(16) { // phone_alarm_operation
                writeVarint(1, 0) // OpCode.ALERT
                writeMessage(2) { // PhoneAlarm
                    writeVarint(1, id)
                    writeVarint(2, (whenMs / 1000L).toInt())
                    writeString(3, label)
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

    fun buildPrepareAppIconRequest(packageName: String): ByteArray = Writer()
        .writeVarint(1, TYPE_NOTIFICATION)
        .writeVarint(2, NOTIF_PREPARE_APP_ICON)
        .writeMessage(9) { // Notification
            writeMessage(14) { // app_icon_request (PrepareAppIcon.Request)
                writeString(1, packageName)
            }
        }
        .toByteArray()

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
        data class DisplayItemsReply(val items: List<BandAppItem>) : IncomingCommand()
        data class WristScreenReply(val config: WristScreenConfig) : IncomingCommand()
        data class SystemSettingsReply(
            val notificationSetting: NotificationSettingConfig? = null,
            val dndSyncEnabled: Boolean? = null,
        ) : IncomingCommand()
        data class WearStatusReply(val isWearing: Boolean, val sourceSubtype: Int) : IncomingCommand()
        data class WatchDndStateChanged(val dndOn: Boolean) : IncomingCommand()
        data class CameraRemoteReply(val enabled: Boolean) : IncomingCommand()
        data object WatchSilentModeRequest : IncomingCommand()
        data class WatchSilentModeSet(val muted: Boolean) : IncomingCommand()
        data class HeartRateConfigReply(val config: HeartRateConfig) : IncomingCommand()
        data class Spo2ConfigReply(val config: Spo2Config) : IncomingCommand()
        data class StressConfigReply(val config: StressConfig) : IncomingCommand()
        data class StandingReminderReply(val config: StandingReminderConfig) : IncomingCommand()
        data class WatchfaceList(val items: List<InstalledWatchface>) : IncomingCommand()
        data class WatchfacePrepareReply(val status: Int, val id: String?, val expectedSliceLen: Int?) : IncomingCommand()
        data class WatchfaceInstallResult(val id: String, val code: Int) : IncomingCommand()
        data class WatchfaceAck(val subtype: Int, val success: Boolean) : IncomingCommand()
        data class WatchDismissNotifications(val uids: List<Int>, val keys: List<String>) : IncomingCommand()
        data class WatchOpenNotification(val uid: Int, val packageName: String, val key: String) : IncomingCommand()
        data class WatchAppIconQuery(val packageName: String) : IncomingCommand()
        data class WatchAppIconPrepareReply(
            val status: Int,
            val pixelFormat: Int,
            val size: Int,
            val compressMode: Int,
            val sliceLen: Int,
        ) : IncomingCommand()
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

    /** Formats a bounded human-readable + hex diagnostic summary of any raw WearPacket for the FW Protocol Lab. */
    fun summarizePacketForProbe(protoBytes: ByteArray): String {
        val top = parseFields(protoBytes)
        val t = top.firstVarint(1, -1)
        val s = top.firstVarint(2, -1)
        val err = top.firstOrNull { it.number == 100 && it.wireType == 0 }?.varint?.toInt()
        val previewBytes = protoBytes.take(96)
        val hex = previewBytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        val ascii = previewBytes.map { b ->
            val c = b.toInt() and 0xFF
            if (c in 32..126) c.toChar() else '.'
        }.joinToString("")
        return "t=$t s=$s err=$err len=${protoBytes.size} hex=$hex str=\"$ascii\""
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
                if (subtype == SYS_SILENT_MODE_GET) return IncomingCommand.WatchSilentModeRequest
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
                    SYS_DISPLAY_ITEMS_GET -> {
                        val listBytes = sys.firstBytes(10) ?: return IncomingCommand.DisplayItemsReply(emptyList())
                        val items = parseFields(listBytes)
                            .filter { it.number == 1 && it.bytes != null }
                            .map { f ->
                                val af = parseFields(f.bytes!!)
                                BandAppItem(
                                    id = af.firstString(1),
                                    name = af.firstString(2),
                                    hidden = af.firstVarint(3, 0) != 0,
                                    persist = af.firstVarint(4, 0) != 0,
                                    canMore = af.firstVarint(5, 1) != 0,
                                    inMore = af.firstVarint(6, 0) != 0,
                                )
                            }
                        return IncomingCommand.DisplayItemsReply(items)
                    }
                    SYS_WRIST_SCREEN_GET -> {
                        val wsBytes = sys.firstBytes(7) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val ws = parseFields(wsBytes)
                        val st = ws.firstBytes(2)?.let { parseFields(it) }
                        val en = ws.firstBytes(3)?.let { parseFields(it) }
                        return IncomingCommand.WristScreenReply(
                            WristScreenConfig(
                                timingMode = ws.firstVarint(1, TIMING_ALL_DAY_ON),
                                startHour = st?.firstVarint(1, 7) ?: 7,
                                startMin = st?.firstVarint(2, 0) ?: 0,
                                endHour = en?.firstVarint(1, 22) ?: 22,
                                endMin = en?.firstVarint(2, 0) ?: 0,
                                sensitivity = ws.firstVarint(4, WRIST_SENS_STANDARD),
                            )
                        )
                    }
                    SYS_SYSTEM_SETTING_GET, SYS_SYSTEM_SETTING_REPORT -> {
                        val ssBytes = sys.firstBytes(35) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val ss = parseFields(ssBytes)
                        val notifCfg = ss.firstBytes(1)?.let { nb ->
                            val nf = parseFields(nb)
                            NotificationSettingConfig(
                                autoScreen = nf.firstVarint(1, OPT_NO_FEATURE),
                                onlyLockscreen = nf.firstVarint(2, OPT_NO_FEATURE),
                                onlyWear = nf.firstVarint(3, OPT_NO_FEATURE),
                            )
                        }
                        val dndSync = ss.firstBytes(2)?.let { db ->
                            parseFields(db).firstVarint(1, 0) != 0
                        }
                        if (notifCfg != null || dndSync != null) {
                            return IncomingCommand.SystemSettingsReply(
                                notificationSetting = notifCfg,
                                dndSyncEnabled = dndSync,
                            )
                        }
                    }
                    SYS_GET_BASIC_STATUS -> {
                        val bsBytes = sys.firstBytes(48) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val bs = parseFields(bsBytes)
                        val wearField = bs.firstOrNull { it.number == 3 }
                        if (wearField != null) {
                            return IncomingCommand.WearStatusReply(
                                isWearing = wearField.varint != 0L,
                                sourceSubtype = subtype,
                            )
                        }
                    }
                    SYS_REPORT_BASIC_STATUS -> {
                        val repBytes = sys.firstBytes(49) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val rep = parseFields(repBytes)
                        val wear = rep.firstVarint(2, 0)
                        if (wear == WEARING_ON || wear == WEARING_OFF) {
                            return IncomingCommand.WearStatusReply(
                                isWearing = wear == WEARING_ON,
                                sourceSubtype = subtype,
                            )
                        }
                    }
                    SYS_GET_WEAR_STATUS -> {
                        val wear = sys.firstVarint(60, 0)
                        if (wear == WEARING_ON || wear == WEARING_OFF) {
                            return IncomingCommand.WearStatusReply(
                                isWearing = wear == WEARING_ON,
                                sourceSubtype = subtype,
                            )
                        }
                    }
                    SYS_QUIET_MODE_SET -> {
                        val qmBytes = sys.firstBytes(11) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val mode = parseFields(qmBytes).firstVarint(1, TIMING_OFF)
                        return IncomingCommand.WatchDndStateChanged(dndOn = mode == TIMING_ALL_DAY_ON)
                    }
                    SYS_HID_GET -> {
                        val hidBytes = sys.firstBytes(15) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val en = parseFields(hidBytes).firstVarint(1, 0) != 0
                        return IncomingCommand.CameraRemoteReply(en)
                    }
                    SYS_SILENT_MODE_GET -> return IncomingCommand.WatchSilentModeRequest
                    SYS_SILENT_MODE_SET_WATCH -> {
                        val ps = sys.firstBytes(37)?.let { parseFields(it) }
                        val mm = ps?.firstBytes(1)?.let { parseFields(it) }
                        val muted = (mm?.firstVarint(1, 0) ?: 0) != 0
                        return IncomingCommand.WatchSilentModeSet(muted)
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
                    NOTIF_APP_ICON_APPLY -> {
                        val nBytes = top.firstBytes(9) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val applyBytes = parseFields(nBytes).firstBytes(16) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val pkg = parseFields(applyBytes).firstString(1)
                        if (pkg.isNotEmpty()) return IncomingCommand.WatchAppIconQuery(pkg)
                    }
                    NOTIF_PREPARE_APP_ICON -> {
                        val nBytes = top.firstBytes(9) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val respBytes = parseFields(nBytes).firstBytes(15) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val r = parseFields(respBytes)
                        return IncomingCommand.WatchAppIconPrepareReply(
                            status = r.firstVarint(1, -1),
                            pixelFormat = r.firstVarint(2, 0),
                            size = r.firstVarint(3, 48),
                            compressMode = r.firstVarint(4, 0),
                            sliceLen = r.firstVarint(5, 2048),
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
                val fBytes = top.firstBytes(10) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                val f = parseFields(fBytes)
                when (subtype) {
                    FITNESS_GET_BASIC_DATA, FITNESS_REPORT_BASIC_DATA -> {
                        val bdBytes = f.firstBytes(39) ?: return IncomingCommand.Unknown(type, subtype, topErr)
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
                    FITNESS_HR_GET -> {
                        val hrBytes = f.firstBytes(8) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val hr = parseFields(hrBytes)
                        val sleep = hr.firstBytes(5)?.let { parseFields(it) }
                        val low = hr.firstBytes(8)?.let { parseFields(it) }
                        return IncomingCommand.HeartRateConfigReply(
                            HeartRateConfig(
                                autoEnabled = hr.firstVarint(1, 1) == 0,
                                frequencyMin = hr.firstVarint(2, 0),
                                warningHighEnabled = hr.firstVarint(3, 0) != 0,
                                warningHighBpm = hr.firstVarint(4, 150),
                                assistSleep = (sleep?.firstVarint(1, 0) ?: 0) != 0,
                                supportIntelligent = hr.firstVarint(7, 1) != 0,
                                warningLowEnabled = (low?.firstVarint(1, 0) ?: 0) != 0,
                                warningLowBpm = low?.firstVarint(2, 45) ?: 45,
                                sleepBreatheQuality = hr.firstVarint(9, 0),
                                abnormalCardiac = hr.firstVarint(10, 0),
                                sleepBreatheRate = hr.firstVarint(11, 0),
                            )
                        )
                    }
                    FITNESS_SPO2_GET -> {
                        val spBytes = f.firstBytes(7) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val sp = parseFields(spBytes)
                        val warn = sp.firstBytes(4)?.let { parseFields(it) }
                        return IncomingCommand.Spo2ConfigReply(
                            Spo2Config(
                                supportAllDay = sp.firstVarint(1, 1) != 0,
                                mode = sp.firstVarint(2, SPO2_MODE_OFF),
                                frequency = sp.firstVarint(3, 0),
                                warningEnabled = (warn?.firstVarint(1, 0) ?: 0) != 0,
                                warningThreshold = warn?.firstVarint(2, 85) ?: 85,
                            )
                        )
                    }
                    FITNESS_STRESS_GET -> {
                        val stBytes = f.firstBytes(10) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val st = parseFields(stBytes)
                        val warn = st.firstBytes(2)?.let { parseFields(it) }
                        return IncomingCommand.StressConfigReply(
                            StressConfig(
                                enabled = st.firstVarint(1, 0) != 0,
                                relaxReminderEnabled = (warn?.firstVarint(1, 0) ?: 0) != 0,
                                relaxReminderValue = warn?.firstVarint(2, 0) ?: 0,
                            )
                        )
                    }
                    FITNESS_STANDING_GET -> {
                        val srBytes = f.firstBytes(9) ?: return IncomingCommand.Unknown(type, subtype, topErr)
                        val sr = parseFields(srBytes)
                        val s = sr.firstBytes(2)?.let { parseFields(it) }
                        val e = sr.firstBytes(3)?.let { parseFields(it) }
                        val ls = sr.firstBytes(6)?.let { parseFields(it) }
                        val le = sr.firstBytes(7)?.let { parseFields(it) }
                        return IncomingCommand.StandingReminderReply(
                            StandingReminderConfig(
                                enabled = sr.firstVarint(1, 0) != 0,
                                startHour = s?.firstVarint(1, 8) ?: 8,
                                startMin = s?.firstVarint(2, 0) ?: 0,
                                endHour = e?.firstVarint(1, 22) ?: 22,
                                endMin = e?.firstVarint(2, 0) ?: 0,
                                lunchDnd = sr.firstVarint(4, 0) != 0,
                                lunchStartHour = ls?.firstVarint(1, 12) ?: 12,
                                lunchStartMin = ls?.firstVarint(2, 0) ?: 0,
                                lunchEndHour = le?.firstVarint(1, 14) ?: 14,
                                lunchEndMin = le?.firstVarint(2, 0) ?: 0,
                            )
                        )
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
                        // Preserve 0 when omitted/zero (e.g. N69 APP_ICON expects a single full slice)
                        val chunk = r.firstVarint(5, 0).coerceAtLeast(0)
                        return IncomingCommand.MassPrepareReply(status, resumePos, chunk)
                    }
                }
            }
        }
        return IncomingCommand.Unknown(type, subtype, topErr)
    }
}
