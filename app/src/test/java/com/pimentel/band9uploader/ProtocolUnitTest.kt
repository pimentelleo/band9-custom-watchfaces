package com.pimentel.band9uploader

import com.pimentel.band9uploader.features.GoogleMapsNavigationParser
import com.pimentel.band9uploader.n69.N69Watchface
import com.pimentel.band9uploader.protocol.AesCcm
import com.pimentel.band9uploader.protocol.XiaomiCrypto
import com.pimentel.band9uploader.protocol.XiaomiPacketV2
import com.pimentel.band9uploader.protocol.XiaomiProto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

        val iconMassResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_MASS)
            .writeVarint(2, XiaomiProto.MASS_PREPARE)
            .writeMessage(24) {
                writeMessage(2) {
                    writeBytes(1, ByteArray(16))
                    writeVarint(2, 0)
                    writeVarint(4, 0)
                }
            }
            .toByteArray()
        val parsedIconMass = XiaomiProto.parseWearPacket(iconMassResp) as XiaomiProto.IncomingCommand.MassPrepareReply
        assertEquals(0, parsedIconMass.status)
        assertEquals(0, parsedIconMass.chunkSize)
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

    @Test
    fun companionProtoEncodesTimeWeatherMediaAlarmsAndDecodesFitness() {
        // 1. System time with negative Brazil timezone (-3h = -12 quarter-hours)
        val cal = java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("GMT-03:00")).apply {
            set(2026, java.util.Calendar.DECEMBER, 4, 13, 15, 30)
        }
        val timeBytes = XiaomiProto.buildSetSystemTime(cal, is12Hour = false)
        val top = XiaomiProto.parseFields(timeBytes)
        assertEquals(XiaomiProto.TYPE_SYSTEM, top.first { it.number == 1 }.varint.toInt())
        assertEquals(XiaomiProto.SYS_SET_SYSTEM_TIME, top.first { it.number == 2 }.varint.toInt())
        val sysTime = XiaomiProto.parseFields(XiaomiProto.parseFields(top.first { it.number == 4 }.bytes!!).first { it.number == 4 }.bytes!!)
        val tzFields = XiaomiProto.parseFields(sysTime.first { it.number == 3 }.bytes!!)
        assertEquals(-12, tzFields.first { it.number == 1 }.varint.toInt())

        // 2. Fitness basic data decode
        val fitResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_FITNESS)
            .writeVarint(2, XiaomiProto.FITNESS_GET_BASIC_DATA)
            .writeMessage(10) {
                writeMessage(39) {
                    writeVarint(1, 8420)
                    writeVarint(2, 345)
                    writeVarint(3, 6100)
                    writeVarint(4, 72)
                }
            }
            .toByteArray()
        val parsedFit = XiaomiProto.parseWearPacket(fitResp) as XiaomiProto.IncomingCommand.FitnessBasic
        assertEquals(8420, parsedFit.data.steps)
        assertEquals(345, parsedFit.data.calories)
        assertEquals(72, parsedFit.data.heartRate)

        // 3. Media control from watch decode
        val mediaCtrl = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_MEDIA)
            .writeVarint(2, XiaomiProto.MEDIA_CONTROL_PLAYER)
            .writeMessage(20) {
                writeMessage(2) {
                    writeVarint(1, XiaomiProto.MEDIA_CMD_NEXT)
                }
            }
            .toByteArray()
        val parsedMedia = XiaomiProto.parseWearPacket(mediaCtrl) as XiaomiProto.IncomingCommand.WatchMediaControl
        assertEquals(XiaomiProto.MEDIA_CMD_NEXT, parsedMedia.command)

        // 4. Weather ISO-8601 colon timezone + sint32 WeatherUnitValue ZigZag check
        val iso = XiaomiProto.formatIsoWithColonOffset(1_764_878_100_000L, java.util.TimeZone.getTimeZone("GMT-03:00"))
        assertTrue("Expected ISO-8601 with colon offset, got $iso", iso.endsWith("-03:00") && iso.length == 25)
        assertEquals(0, com.pimentel.band9uploader.features.WeatherClient.wmoToXiaomi(0))
        assertEquals(4, com.pimentel.band9uploader.features.WeatherClient.wmoToXiaomi(95))
        val snap = XiaomiProto.WeatherSnapshot(
            cityName = "Curitiba",
            pubTimeIso = iso,
            conditionCode = 1,
            tempC = 28,
            humidityPct = 65,
            windBeaufort = 2,
            windDirDeg = 180,
            uvIndex = 6,
            pressurePa = 101300f,
            daily = listOf(XiaomiProto.DailyWeatherDay(1, 18, 29, "2026-12-04T05:14:00-03:00", "2026-12-04T17:42:00-03:00")),
            hourly = listOf(XiaomiProto.HourlyWeatherItem(1, 27, 2, 180)),
        )
        val latestBytes = XiaomiProto.buildWeatherLatest(snap)
        assertTrue(latestBytes.size > 20)
        // Verify tempC=28 is ZigZag sint32 encoded (28 << 1 = 56), NOT plain int32 (28)!
        val wMsg = XiaomiProto.parseFields(XiaomiProto.parseFields(latestBytes).first { it.number == 12 }.bytes!!)
        val curMsg = XiaomiProto.parseFields(wMsg.first { it.number == 1 }.bytes!!)
        val tempMsg = XiaomiProto.parseFields(curMsg.first { it.number == 3 }.bytes!!)
        assertEquals(56L, tempMsg.first { it.number == 2 }.varint)
        assertTrue(XiaomiProto.buildWeatherSetLocations(snap.cityName).size > 10)
        assertTrue(XiaomiProto.buildWeatherDailyForecast(snap).size > 20)
        assertTrue(XiaomiProto.buildWeatherHourlyForecast(snap).size > 20)

        // 5. Coarse location Haversine distance check (same point ~0km; Salvador <-> Lauro de Freitas ~22km)
        val zeroKm = com.pimentel.band9uploader.features.CoarseLocationHelper.distanceKm(-12.9714, -38.5014, -12.9714, -38.5014)
        assertEquals(0.0, zeroKm, 0.001)
        val travelKm = com.pimentel.band9uploader.features.CoarseLocationHelper.distanceKm(-12.9714, -38.5014, -12.8944, -38.3272)
        assertTrue("Expected ~20km between Salvador and Lauro de Freitas, got $travelKm", travelKm in 15.0..28.0)

        // 6. Calendar sync protobuf check (wear_calendar.proto: type=12, subtype=1, field 14 -> calendarSync=2)
        val calPacket = XiaomiProto.buildCalendarSync(
            events = listOf(
                XiaomiProto.CalendarEventItem(
                    title = "Daily Standup",
                    description = "Sprint review",
                    location = "Meet",
                    startEpochSec = 1_764_850_000L,
                    endEpochSec = 1_764_853_600L,
                    allDay = false,
                    notifyMinutesBefore = 15,
                )
            ),
            disabled = false,
        )
        val calTop = XiaomiProto.parseFields(calPacket)
        assertEquals(XiaomiProto.TYPE_CALENDAR, calTop.first { it.number == 1 }.varint.toInt())
        assertEquals(XiaomiProto.CALENDAR_SET, calTop.first { it.number == 2 }.varint.toInt())
        val calPayload = XiaomiProto.parseFields(calTop.first { it.number == 14 }.bytes!!)
        val calList = XiaomiProto.parseFields(calPayload.first { it.number == 2 }.bytes!!)
        val evFields = XiaomiProto.parseFields(calList.first { it.number == 1 }.bytes!!)
        assertEquals("Daily Standup", evFields.first { it.number == 1 }.bytes!!.toString(Charsets.UTF_8))
        assertEquals(1_764_850_000L, evFields.first { it.number == 4 }.varint)
        assertEquals(15L, evFields.first { it.number == 7 }.varint)

        val calDisabled = XiaomiProto.buildCalendarSync(emptyList(), disabled = true)
        val calDisPayload = XiaomiProto.parseFields(XiaomiProto.parseFields(calDisabled).first { it.number == 14 }.bytes!!)
        val calDisList = XiaomiProto.parseFields(calDisPayload.first { it.number == 2 }.bytes!!)
        assertEquals(1L, calDisList.first { it.number == 2 }.varint)

        // 7. Notification schedule window (daytime + overnight wrap-around) & Open-on-Phone protobuf decode
        val sched = com.pimentel.band9uploader.features.NotificationSchedule
        assertTrue(sched.isAllowed(8 * 60, 8 * 60, 22 * 60))
        assertTrue(sched.isAllowed(21 * 60 + 59, 8 * 60, 22 * 60))
        assertTrue(!sched.isAllowed(22 * 60, 8 * 60, 22 * 60))
        assertTrue(!sched.isAllowed(7 * 60 + 59, 8 * 60, 22 * 60))
        // Overnight window 22:00..07:00
        assertTrue(sched.isAllowed(23 * 60, 22 * 60, 7 * 60))
        assertTrue(sched.isAllowed(2 * 60, 22 * 60, 7 * 60))
        assertTrue(!sched.isAllowed(12 * 60, 22 * 60, 7 * 60))

        val openNotifPacket = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_NOTIFICATION)
            .writeVarint(2, XiaomiProto.NOTIF_OPEN)
            .writeMessage(9) {
                writeMessage(2) {
                    writeVarint(1, 4242)
                    writeString(2, "com.whatsapp")
                    writeString(4, "0|com.whatsapp|42|null|10123")
                }
            }
            .toByteArray()
        val parsedOpen = XiaomiProto.parseWearPacket(openNotifPacket) as XiaomiProto.IncomingCommand.WatchOpenNotification
        assertEquals(4242, parsedOpen.uid)
        assertEquals("com.whatsapp", parsedOpen.packageName)
        assertEquals("0|com.whatsapp|42|null|10123", parsedOpen.key)

        // 8. ConfigBackup JSON round-trip (must preserve settings + Studio favorites and NEVER leak authKey/mac)
        val backupSnap = com.pimentel.band9uploader.features.ConfigBackup.Snapshot(
            notifOnlyWhenScreenOff = true,
            notifScheduleEnabled = true,
            notifStartMinutes = 9 * 60,
            notifEndMinutes = 21 * 60 + 30,
            notifDaysMask = com.pimentel.band9uploader.features.NotificationSchedule.WEEKDAYS,
            notifAppSchedules = mapOf(
                "com.microsoft.teams" to com.pimentel.band9uploader.features.NotificationSchedule.Rule(
                    enabled = true,
                    startMinutes = 9 * 60,
                    endMinutes = 18 * 60,
                    daysMask = com.pimentel.band9uploader.features.NotificationSchedule.WEEKDAYS,
                ),
                "com.whatsapp" to com.pimentel.band9uploader.features.NotificationSchedule.Rule(
                    enabled = true,
                    startMinutes = 0,
                    endMinutes = 0,
                    daysMask = com.pimentel.band9uploader.features.NotificationSchedule.ALL_DAYS,
                ),
            ),
            allowedPackages = listOf("com.whatsapp", "com.nu.production"),
            blockedKeywords = listOf("Promoção", "Grupo Família"),
            weatherEnabled = true,
            weatherAutoLocation = true,
            weatherCity = "Salvador",
            weatherLat = -12.9714,
            weatherLon = -38.5014,
            weatherModel = "ecmwf_ifs025",
            calendarEnabled = true,
            calendarSlot1Minutes = 0,
            calendarSlot2Minutes = 18 * 60,
            watchfaceRotation = com.pimentel.band9uploader.features.WatchfaceRotation.Config(
                enabled = true,
                mode = com.pimentel.band9uploader.features.WatchfaceRotation.Mode.WEEKLY,
                cycleFaceIds = listOf("80", "studio:wf_cyber"),
                cycleDaysMask = com.pimentel.band9uploader.features.NotificationSchedule.WEEKDAYS,
                cycleMinutes = 7 * 60 + 30,
                cycleShuffle = true,
                weeklyMinutes = 8 * 60,
                weeklyMap = mapOf(java.util.Calendar.MONDAY to "80", java.util.Calendar.SATURDAY to "studio:wf_cyber"),
                routines = listOf(
                    com.pimentel.band9uploader.features.WatchfaceRotation.RoutineSlot(
                        id = "r1",
                        faceId = "studio:wf_cyber",
                        daysMask = com.pimentel.band9uploader.features.NotificationSchedule.WEEKDAYS,
                        triggerMinutes = 9 * 60,
                        enabled = true,
                    ),
                ),
                autoFreeSlot = false,
                protectedFaceIds = setOf("80", "82"),
            ),
            studioFavorites = listOf(
                com.pimentel.band9uploader.features.ConfigBackup.StudioFavorite(
                    id = "CASSETTE_80S:k7_walkman:MIX-90",
                    themeName = "CASSETTE_80S",
                    paletteId = "k7_walkman",
                    title = "MIX \"90\"",
                    subtitle = "HI-FI",
                    liveArm = true,
                    anim = true,
                    ghosts = false,
                )
            ),
        )
        val json = com.pimentel.band9uploader.features.ConfigBackup.toJson(backupSnap)
        assertTrue("Backup JSON must never contain authKey", !json.contains("authKey", ignoreCase = true))
        val restored = com.pimentel.band9uploader.features.ConfigBackup.fromJson(json)
        assertEquals(backupSnap.notifOnlyWhenScreenOff, restored.notifOnlyWhenScreenOff)
        assertEquals(backupSnap.notifStartMinutes, restored.notifStartMinutes)
        assertEquals(backupSnap.notifEndMinutes, restored.notifEndMinutes)
        assertEquals(backupSnap.notifDaysMask, restored.notifDaysMask)
        assertEquals(backupSnap.notifAppSchedules, restored.notifAppSchedules)
        assertEquals(backupSnap.allowedPackages, restored.allowedPackages)
        assertEquals(backupSnap.blockedKeywords, restored.blockedKeywords)
        assertEquals(backupSnap.weatherCity, restored.weatherCity)
        assertEquals(backupSnap.weatherLat, restored.weatherLat, 0.0001)
        assertEquals("ecmwf_ifs025", restored.weatherModel)
        assertEquals(backupSnap.watchfaceRotation, restored.watchfaceRotation)
        assertEquals(1, restored.studioFavorites.size)
        assertEquals("MIX \"90\"", restored.studioFavorites[0].title)
        assertTrue(restored.studioFavorites[0].anim)

        // Legacy backup without weatherModel / notifDaysMask / notifAppSchedules must keep defaults
        val legacyRestored = com.pimentel.band9uploader.features.ConfigBackup.fromJson("""{"weatherCity":"Recife"}""")
        assertEquals("", legacyRestored.weatherModel)
        assertEquals(com.pimentel.band9uploader.features.NotificationSchedule.ALL_DAYS, legacyRestored.notifDaysMask)
        assertTrue(legacyRestored.notifAppSchedules.isEmpty())
        assertEquals(com.pimentel.band9uploader.features.WatchfaceRotation.Config(), legacyRestored.watchfaceRotation)

        // 8a-2. Open-Meteo WeatherModel parsing & forecast URL generation
        assertEquals(
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.BEST_MATCH,
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.fromPref(null),
        )
        assertEquals(
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.BEST_MATCH,
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.fromPref(""),
        )
        assertEquals(
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.BEST_MATCH,
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.fromPref("best_match"),
        )
        assertEquals(
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.BEST_MATCH,
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.fromPref("unknown_model"),
        )
        assertEquals(
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.ECMWF_IFS,
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.fromPref("ecmwf_ifs025"),
        )
        assertEquals(
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.DWD_ICON,
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.fromPref("ICON_SEAMLESS"),
        )
        assertEquals(
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.NOAA_GFS,
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.fromPref("NOAA_GFS"),
        )
        assertEquals(
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.GEM_GLOBAL,
            com.pimentel.band9uploader.features.WeatherClient.WeatherModel.fromPref("gem_seamless"),
        )

        val autoUrl = com.pimentel.band9uploader.features.WeatherClient.buildForecastUrl(
            -23.5505, -46.6333, com.pimentel.band9uploader.features.WeatherClient.WeatherModel.BEST_MATCH
        )
        assertTrue("Auto URL must not pass &models=", !autoUrl.contains("&models="))
        val ecmwfUrl = com.pimentel.band9uploader.features.WeatherClient.buildForecastUrl(
            -23.5505, -46.6333, com.pimentel.band9uploader.features.WeatherClient.WeatherModel.ECMWF_IFS
        )
        assertTrue("ECMWF URL must append &models=ecmwf_ifs025", ecmwfUrl.endsWith("&models=ecmwf_ifs025"))
        val iconUrl = com.pimentel.band9uploader.features.WeatherClient.buildForecastUrl(
            -23.5505, -46.6333, com.pimentel.band9uploader.features.WeatherClient.WeatherModel.DWD_ICON
        )
        assertTrue("ICON URL must append &models=icon_seamless", iconUrl.endsWith("&models=icon_seamless"))
        val gfsUrl = com.pimentel.band9uploader.features.WeatherClient.buildForecastUrl(
            -23.5505, -46.6333, com.pimentel.band9uploader.features.WeatherClient.WeatherModel.NOAA_GFS
        )
        assertTrue("GFS URL must append &models=gfs_seamless", gfsUrl.endsWith("&models=gfs_seamless"))
        val gemUrl = com.pimentel.band9uploader.features.WeatherClient.buildForecastUrl(
            -23.5505, -46.6333, com.pimentel.band9uploader.features.WeatherClient.WeatherModel.GEM_GLOBAL
        )
        assertTrue("GEM URL must append &models=gem_seamless", gemUrl.endsWith("&models=gem_seamless"))

        // 8b. Accent-insensitive NotificationKeywords filter check
        val normKw = com.pimentel.band9uploader.features.NotificationKeywords.prepareNormalized(
            listOf("promocao", "Grupo Família")
        )
        assertTrue(com.pimentel.band9uploader.features.NotificationKeywords.isBlocked("Nova PROMOÇÃO relâmpago!", "50% off", "iFood", normKw))
        assertTrue(com.pimentel.band9uploader.features.NotificationKeywords.isBlocked("Grupo Familia", "Bom dia", "WhatsApp", normKw))
        assertTrue(!com.pimentel.band9uploader.features.NotificationKeywords.isBlocked("João", "Chegando em 5 min", "WhatsApp", normKw))

        // 8c. Native Xiaomi Emoji mapper + native Band 9 Active settings/sensors round-trip tests
        assertEquals("Oi \uA009 \uA004 \uA04D \uA064", com.pimentel.band9uploader.protocol.XiaomiEmojiMapper.convert("Oi 👍 😂 ❤️ 🚀"))
        assertEquals("Plain ASCII 123", com.pimentel.band9uploader.protocol.XiaomiEmojiMapper.convert("Plain ASCII 123"))

        // Display Items (App Menu) encode + decode
        val menuItems = listOf(
            XiaomiProto.BandAppItem("weather", "Clima", hidden = false, persist = false, canMore = true, inMore = false),
            XiaomiProto.BandAppItem("heart_rate", "FC", hidden = false, persist = false, canMore = true, inMore = true),
            XiaomiProto.BandAppItem("setting", "Config.", hidden = false, persist = true, canMore = false, inMore = false),
        )
        val setMenuBytes = XiaomiProto.buildSetDisplayItems(menuItems)
        val setMenuTop = XiaomiProto.parseFields(setMenuBytes)
        assertEquals(XiaomiProto.SYS_DISPLAY_ITEMS_SET, setMenuTop.first { it.number == 2 }.varint.toInt())
        val menuGetResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_SYSTEM)
            .writeVarint(2, XiaomiProto.SYS_DISPLAY_ITEMS_GET)
            .writeBytes(4, setMenuTop.first { it.number == 4 }.bytes!!)
            .toByteArray()
        val parsedMenu = XiaomiProto.parseWearPacket(menuGetResp) as XiaomiProto.IncomingCommand.DisplayItemsReply
        assertEquals(3, parsedMenu.items.size)
        assertTrue(parsedMenu.items[1].inMore)
        assertTrue(parsedMenu.items[2].persist)

        // WristScreen (independent raise-to-wake) encode + decode
        val wsCfg = XiaomiProto.WristScreenConfig(
            timingMode = XiaomiProto.TIMING_SCHEDULED,
            startHour = 7, startMin = 30, endHour = 22, endMin = 15,
            sensitivity = XiaomiProto.WRIST_SENS_HIGH,
        )
        val wsSetBytes = XiaomiProto.buildSetWristScreen(wsCfg)
        val wsGetResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_SYSTEM)
            .writeVarint(2, XiaomiProto.SYS_WRIST_SCREEN_GET)
            .writeBytes(4, XiaomiProto.parseFields(wsSetBytes).first { it.number == 4 }.bytes!!)
            .toByteArray()
        val parsedWs = (XiaomiProto.parseWearPacket(wsGetResp) as XiaomiProto.IncomingCommand.WristScreenReply).config
        assertEquals(XiaomiProto.TIMING_SCHEDULED, parsedWs.timingMode)
        assertEquals(7, parsedWs.startHour)
        assertEquals(30, parsedWs.startMin)
        assertEquals(22, parsedWs.endHour)
        assertEquals(15, parsedWs.endMin)
        assertEquals(XiaomiProto.WRIST_SENS_HIGH, parsedWs.sensitivity)

        // DND Sync (SystemSetting.dnd_mode + TimingSetting sync + Watch -> Phone DND) & Camera Remote HID
        val dndSyncGet = XiaomiProto.buildGetDndSyncSetting()
        assertEquals(XiaomiProto.SYS_SYSTEM_SETTING_GET, XiaomiProto.parseFields(dndSyncGet).first { it.number == 2 }.varint.toInt())
        val dndSyncSet = XiaomiProto.buildSetDndSyncSetting(true)
        val dndSyncResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_SYSTEM)
            .writeVarint(2, XiaomiProto.SYS_SYSTEM_SETTING_GET)
            .writeBytes(4, XiaomiProto.parseFields(dndSyncSet).first { it.number == 4 }.bytes!!)
            .toByteArray()
        val parsedDndSys = XiaomiProto.parseWearPacket(dndSyncResp) as XiaomiProto.IncomingCommand.SystemSettingsReply
        assertEquals(true, parsedDndSys.dndSyncEnabled)
        assertEquals(null, parsedDndSys.notificationSetting)

        val dndPushOn = XiaomiProto.buildSyncPhoneDndState(dndOn = true, epochSec = 1_765_000_000L)
        assertTrue((XiaomiProto.parseWearPacket(dndPushOn) as XiaomiProto.IncomingCommand.WatchDndStateChanged).dndOn)
        val dndPushOff = XiaomiProto.buildSyncPhoneDndState(dndOn = false, epochSec = 1_765_000_000L)
        assertTrue(!(XiaomiProto.parseWearPacket(dndPushOff) as XiaomiProto.IncomingCommand.WatchDndStateChanged).dndOn)

        // NotificationSetting.only_wear (SystemSetting field 1) + combined SystemSetting (both field 1 & field 2) + BasicStatus / WearStatus (sub=78, 79, 93)
        val notifGet = XiaomiProto.buildGetNotificationSetting()
        assertEquals(XiaomiProto.SYS_SYSTEM_SETTING_GET, XiaomiProto.parseFields(notifGet).first { it.number == 2 }.varint.toInt())
        val notifCfg = XiaomiProto.NotificationSettingConfig(
            autoScreen = XiaomiProto.OPT_ON,
            onlyLockscreen = XiaomiProto.OPT_OFF,
            onlyWear = XiaomiProto.OPT_ON,
        )
        val notifSet = XiaomiProto.buildSetNotificationSetting(notifCfg)
        val notifResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_SYSTEM)
            .writeVarint(2, XiaomiProto.SYS_SYSTEM_SETTING_GET)
            .writeBytes(4, XiaomiProto.parseFields(notifSet).first { it.number == 4 }.bytes!!)
            .toByteArray()
        val parsedNotif = (XiaomiProto.parseWearPacket(notifResp) as XiaomiProto.IncomingCommand.SystemSettingsReply).notificationSetting!!
        assertEquals(XiaomiProto.OPT_ON, parsedNotif.autoScreen)
        assertEquals(XiaomiProto.OPT_OFF, parsedNotif.onlyLockscreen)
        assertEquals(XiaomiProto.OPT_ON, parsedNotif.onlyWear)
        assertTrue(parsedNotif.isOnlyWearEnabled)

        val combinedSysResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_SYSTEM)
            .writeVarint(2, XiaomiProto.SYS_SYSTEM_SETTING_REPORT)
            .writeMessage(4) {
                writeMessage(35) {
                    writeMessage(1) {
                        writeVarint(1, XiaomiProto.OPT_ON)
                        writeVarint(2, XiaomiProto.OPT_OFF)
                        writeVarint(3, XiaomiProto.OPT_OFF)
                    }
                    writeMessage(2) { writeBool(1, true) }
                }
            }
            .toByteArray()
        val parsedCombined = XiaomiProto.parseWearPacket(combinedSysResp) as XiaomiProto.IncomingCommand.SystemSettingsReply
        assertEquals(XiaomiProto.OPT_OFF, parsedCombined.notificationSetting?.onlyWear)
        assertEquals(true, parsedCombined.dndSyncEnabled)

        assertEquals(XiaomiProto.SYS_GET_BASIC_STATUS, XiaomiProto.parseFields(XiaomiProto.buildGetBasicStatus()).first { it.number == 2 }.varint.toInt())
        assertEquals(XiaomiProto.SYS_GET_WEAR_STATUS, XiaomiProto.parseFields(XiaomiProto.buildGetWearStatus()).first { it.number == 2 }.varint.toInt())
        val basicOff = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_SYSTEM)
            .writeVarint(2, XiaomiProto.SYS_GET_BASIC_STATUS)
            .writeMessage(4) { writeMessage(48) { writeBool(1, false); writeBool(3, false) } }
            .toByteArray()
        val parsedBasicOff = XiaomiProto.parseWearPacket(basicOff) as XiaomiProto.IncomingCommand.WearStatusReply
        assertTrue(!parsedBasicOff.isWearing && parsedBasicOff.sourceSubtype == XiaomiProto.SYS_GET_BASIC_STATUS)

        val repOn = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_SYSTEM)
            .writeVarint(2, XiaomiProto.SYS_REPORT_BASIC_STATUS)
            .writeMessage(4) { writeMessage(49) { writeVarint(2, XiaomiProto.WEARING_ON) } }
            .toByteArray()
        val parsedRepOn = XiaomiProto.parseWearPacket(repOn) as XiaomiProto.IncomingCommand.WearStatusReply
        assertTrue(parsedRepOn.isWearing && parsedRepOn.sourceSubtype == XiaomiProto.SYS_REPORT_BASIC_STATUS)

        val wearOff = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_SYSTEM)
            .writeVarint(2, XiaomiProto.SYS_GET_WEAR_STATUS)
            .writeMessage(4) { writeVarint(60, XiaomiProto.WEARING_OFF) }
            .toByteArray()
        val parsedWearOff = XiaomiProto.parseWearPacket(wearOff) as XiaomiProto.IncomingCommand.WearStatusReply
        assertTrue(!parsedWearOff.isWearing && parsedWearOff.sourceSubtype == XiaomiProto.SYS_GET_WEAR_STATUS)

        val camSet = XiaomiProto.buildSetCameraRemote(true)
        val camResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_SYSTEM)
            .writeVarint(2, XiaomiProto.SYS_HID_GET)
            .writeBytes(4, XiaomiProto.parseFields(camSet).first { it.number == 4 }.bytes!!)
            .toByteArray()
        assertTrue((XiaomiProto.parseWearPacket(camResp) as XiaomiProto.IncomingCommand.CameraRemoteReply).enabled)

        // Heart Rate, SpO2, Stress & Standing sensors encode + decode
        val hrCfg = XiaomiProto.HeartRateConfig(autoEnabled = false, frequencyMin = 0, warningHighEnabled = true, warningHighBpm = 160)
        val hrSet = XiaomiProto.buildSetHeartRateConfig(hrCfg)
        val hrResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_FITNESS)
            .writeVarint(2, XiaomiProto.FITNESS_HR_GET)
            .writeBytes(10, XiaomiProto.parseFields(hrSet).first { it.number == 10 }.bytes!!)
            .toByteArray()
        val parsedHr = (XiaomiProto.parseWearPacket(hrResp) as XiaomiProto.IncomingCommand.HeartRateConfigReply).config
        assertTrue(!parsedHr.autoEnabled)
        assertTrue(parsedHr.warningHighEnabled)
        assertEquals(160, parsedHr.warningHighBpm)

        val spo2Set = XiaomiProto.buildSetSpo2Config(XiaomiProto.Spo2Config(supportAllDay = true, mode = XiaomiProto.SPO2_MODE_SLEEP, warningEnabled = true, warningThreshold = 88))
        val spo2Resp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_FITNESS)
            .writeVarint(2, XiaomiProto.FITNESS_SPO2_GET)
            .writeBytes(10, XiaomiProto.parseFields(spo2Set).first { it.number == 10 }.bytes!!)
            .toByteArray()
        val parsedSpo2 = (XiaomiProto.parseWearPacket(spo2Resp) as XiaomiProto.IncomingCommand.Spo2ConfigReply).config
        assertEquals(XiaomiProto.SPO2_MODE_SLEEP, parsedSpo2.mode)
        assertEquals(88, parsedSpo2.warningThreshold)

        val stressSet = XiaomiProto.buildSetStressConfig(XiaomiProto.StressConfig(enabled = true, relaxReminderEnabled = true))
        val stressResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_FITNESS)
            .writeVarint(2, XiaomiProto.FITNESS_STRESS_GET)
            .writeBytes(10, XiaomiProto.parseFields(stressSet).first { it.number == 10 }.bytes!!)
            .toByteArray()
        assertTrue((XiaomiProto.parseWearPacket(stressResp) as XiaomiProto.IncomingCommand.StressConfigReply).config.enabled)

        val standSet = XiaomiProto.buildSetStandingReminderConfig(XiaomiProto.StandingReminderConfig(enabled = true, startHour = 9, endHour = 19))
        val standResp = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_FITNESS)
            .writeVarint(2, XiaomiProto.FITNESS_STANDING_GET)
            .writeBytes(10, XiaomiProto.parseFields(standSet).first { it.number == 10 }.bytes!!)
            .toByteArray()
        val parsedStand = (XiaomiProto.parseWearPacket(standResp) as XiaomiProto.IncomingCommand.StandingReminderReply).config
        assertTrue(parsedStand.enabled)
        assertEquals(9, parsedStand.startHour)
        assertEquals(19, parsedStand.endHour)

        // 8d. On-demand Notification App Icon protocol (APP_ICON_APPLY=16 -> PREPARE_APP_ICON=15 -> MASS type=50) & pixel encoders
        val iconApplyPkt = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_NOTIFICATION)
            .writeVarint(2, XiaomiProto.NOTIF_APP_ICON_APPLY)
            .writeMessage(9) {
                writeMessage(16) { writeString(1, "br.com.ifood.beneficios") }
            }
            .toByteArray()
        val iconQuery = XiaomiProto.parseWearPacket(iconApplyPkt) as XiaomiProto.IncomingCommand.WatchAppIconQuery
        assertEquals("br.com.ifood.beneficios", iconQuery.packageName)

        val prepReq = XiaomiProto.buildPrepareAppIconRequest("br.com.ifood.beneficios")
        val prepReqTop = XiaomiProto.parseFields(prepReq)
        assertEquals(XiaomiProto.NOTIF_PREPARE_APP_ICON, prepReqTop.first { it.number == 2 }.varint.toInt())
        val prepReqNotif = XiaomiProto.parseFields(prepReqTop.first { it.number == 9 }.bytes!!)
        assertEquals("br.com.ifood.beneficios", XiaomiProto.parseFields(prepReqNotif.first { it.number == 14 }.bytes!!).first { it.number == 1 }.bytes!!.toString(Charsets.UTF_8))

        val prepRespPkt = XiaomiProto.Writer()
            .writeVarint(1, XiaomiProto.TYPE_NOTIFICATION)
            .writeVarint(2, XiaomiProto.NOTIF_PREPARE_APP_ICON)
            .writeMessage(9) {
                writeMessage(15) {
                    writeVarint(1, 0) // READY
                    writeVarint(2, com.pimentel.band9uploader.features.NotificationIconEncoder.FMT_ARGB_8565_LE)
                    writeVarint(3, 48)
                    writeVarint(4, 0)
                    writeVarint(5, 2048)
                }
            }
            .toByteArray()
        val iconPrep = XiaomiProto.parseWearPacket(prepRespPkt) as XiaomiProto.IncomingCommand.WatchAppIconPrepareReply
        assertEquals(0, iconPrep.status)
        assertEquals(7, iconPrep.pixelFormat)
        assertEquals(48, iconPrep.size)

        // Verify RGB565 blue-channel shift fix (pure blue 0xFF0000FF -> 0x001F, pure red -> 0xF800) & ARGB8565 3B/px
        val samplePixels = intArrayOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt())
        val rgb565Le = com.pimentel.band9uploader.features.NotificationIconEncoder.encodePixels(
            samplePixels, com.pimentel.band9uploader.features.NotificationIconEncoder.FMT_RGB_565_LE
        )!!
        assertEquals(4, rgb565Le.size)
        assertEquals(0x00.toByte(), rgb565Le[0]); assertEquals(0xF8.toByte(), rgb565Le[1]) // red
        assertEquals(0x1F.toByte(), rgb565Le[2]); assertEquals(0x00.toByte(), rgb565Le[3]) // blue (0x001F)
        val argb8565 = com.pimentel.band9uploader.features.NotificationIconEncoder.encodePixels(
            samplePixels, com.pimentel.band9uploader.features.NotificationIconEncoder.FMT_ARGB_8565_LE
        )!!
        assertEquals(6, argb8565.size)
        assertEquals(0xFF.toByte(), argb8565[2]) // alpha=255

        // 8e. Configurable daily steps goal protobuf (type=8, sub=0 -> UserProfile.goal_step=7)
        val goalPkt = XiaomiProto.buildSetStepsGoal(10_000)
        val goalTop = XiaomiProto.parseFields(goalPkt)
        assertEquals(XiaomiProto.TYPE_FITNESS, goalTop.first { it.number == 1 }.varint.toInt())
        assertEquals(XiaomiProto.FITNESS_SET_USER_PROFILE, goalTop.first { it.number == 2 }.varint.toInt())
        val goalFit = XiaomiProto.parseFields(goalTop.first { it.number == 10 }.bytes!!)
        val goalProf = XiaomiProto.parseFields(goalFit.first { it.number == 1 }.bytes!!)
        assertEquals(10_000L, goalProf.first { it.number == 7 }.varint)

        // 9. All 55 Watchface Studio themes have >=4 palettes & valid customAnimRects (0 or 5 in-bounds entries)
        val themes = com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle.values()
        assertEquals(55, themes.size)
        for (t in themes) {
            assertTrue("${t.name} must have >=4 palettes", t.palettes.size >= 4)
            assertTrue(
                "${t.name} customAnimRects must be empty or 5 entries",
                t.customAnimRects.isEmpty() || t.customAnimRects.size == 5
            )
            for (r in t.customAnimRects) {
                assertTrue(r.x in 0..171 && r.y in 0..319 && r.w in 1..172 && r.h in 1..127)
            }
        }
    }

    @Test
    fun n69Cf25EncoderRespectsExactPaletteAndQuantizesPhotos() {
        // 1. Exact small palette (transparent + 2 colors) padded to 14 entries
        val smallPixels = intArrayOf(0x00000000, 0xFF181F16.toInt(), 0xFF9CA989.toInt(), 0xFF181F16.toInt())
        val encoded = com.pimentel.band9uploader.n69.N69ElfFace.encodeIndexedCf25(smallPixels, maxColors = 14, padTo = 14)
        assertEquals(4 + 14 * 4 + smallPixels.size, encoded.size)
        val nColors = ByteBuffer.wrap(encoded, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
        assertEquals(14, nColors)
        // Pixel 0 is transparent -> index 0
        assertEquals(0, encoded[4 + 14 * 4].toInt() and 0xFF)

        // 2. Gradient with 256 distinct colors quantized cleanly into 32 colors
        val grad = IntArray(256) { i -> (0xFF shl 24) or (i shl 16) or ((255 - i) shl 8) or ((i * 3) and 0xFF) }
        val qEncoded = com.pimentel.band9uploader.n69.N69ElfFace.encodeIndexedCf25(grad, maxColors = 32, padTo = 32)
        assertEquals(4 + 32 * 4 + grad.size, qEncoded.size)
        for (i in grad.indices) {
            val idx = qEncoded[4 + 32 * 4 + i].toInt() and 0xFF
            assertTrue("Index $idx out of palette bounds", idx in 1 until 32)
        }
    }

    @Test
    fun dial15LiveHookChecksumRgb565AndIdempotentPatch() {
        // Standard CRC-16/XMODEM check value for "123456789" is 0x31C3
        val xmodem = com.pimentel.band9uploader.n69.Dial15LiveHook.crc16Xmodem("123456789".toByteArray(Charsets.US_ASCII))
        assertEquals(0x31C3, xmodem)

        // Casio olive dark ink #181F16 -> RGB565 0x18E2
        assertEquals(0x18E2, com.pimentel.band9uploader.n69.Dial15LiveHook.argbToRgb565(0xFF181F16.toInt()))

        // Synthetic dial15_nine container with stock app.so signatures
        val fakeBin = ByteArray(0x9000)
        val bb = ByteBuffer.wrap(fakeBin).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0x0104, 0x1000) // appOff
        bb.putInt(0x0108, 0x7D6C) // appSize
        bb.putInt(0x0150, 0x8D6C) // resOff
        bb.putInt(0x0154, 0x0200) // resSize
        fakeBin[0x1000 + 0x43C2] = 0x6C
        fakeBin[0x1000 + 0x43C3] = 0x20
        bb.putInt(0x1000 + 0x5800, 0xFFFFF445.toInt())
        bb.putInt(0x1000 + 0x4EA4, 0xFFFFFD3B.toInt())

        assertTrue(com.pimentel.band9uploader.n69.Dial15LiveHook.canPatch(fakeBin))
        assertTrue(com.pimentel.band9uploader.n69.Dial15LiveHook.applyInPlace(fakeBin, 0xFF181F16.toInt()))
        assertEquals(0xF8, fakeBin[0x1000 + 0x43C2].toInt() and 0xFF)
        assertEquals(0x00000365, bb.getInt(0x1000 + 0x5800))
        assertEquals(0x00000E4B, bb.getInt(0x1000 + 0x4EA4))
        assertEquals(0x18E2, bb.getShort(0x1000 + 0x6750).toInt() and 0xFFFF)

        val expectedAppCrc = com.pimentel.band9uploader.n69.Dial15LiveHook.crc16Xmodem(fakeBin, 0x1000, 0x7D6C)
        assertEquals(expectedAppCrc, bb.getInt(0x0100))

        // Re-patching with STACKED_BIG + Amber ink (#FFAA2B -> 0xFD45) + animation mode 1 must succeed idempotently!
        assertTrue(
            com.pimentel.band9uploader.n69.Dial15LiveHook.applyInPlace(
                bin = fakeBin,
                inkArgb = 0xFFFFAA2B.toInt(),
                layout = com.pimentel.band9uploader.n69.WatchfaceThemes.LayoutMode.STACKED_BIG,
                animArgb = 0xFFC7F0DC.toInt(),
                enableLiveChrono = true,
                animMode = 1,
            )
        )
        assertEquals(0xFD45, bb.getShort(0x1000 + 0x6750).toInt() and 0xFFFF)
        assertEquals(36, bb.getShort(0x1000 + 0x6754).toInt() and 0xFFFF) // STACKED_BIG XXL time_y[0]
        assertEquals(118, bb.getShort(0x1000 + 0x6758).toInt() and 0xFFFF) // STACKED_BIG XXL time_y[2]
        assertEquals(1, fakeBin[0x1000 + 0x676E].toInt() and 0xFF) // anim_mode=1

        // Carousel identity sync: "dial_15\0" -> "dial_91\0", localized title slots, header 0x74 & N69 filename!
        "dial_15\u0000".toByteArray(Charsets.US_ASCII).copyInto(fakeBin, 0x1000 + 0x613C)
        assertTrue(com.pimentel.band9uploader.n69.Dial15LiveHook.patchDial15IdentityInPlace(fakeBin, 91, "Pocket Bot"))
        assertEquals("dial_91", String(fakeBin, 0x1000 + 0x613C, 7, Charsets.US_ASCII))
        assertEquals(0, fakeBin[0x1000 + 0x613C + 7].toInt())
        assertEquals("Pocket Bot", String(fakeBin, 0x1000 + 0x61DA, 10, Charsets.US_ASCII))
        assertEquals(91, bb.getInt(N69Watchface.ID_OFFSET))
        assertEquals("N69_id_91_005B_dial_nine_v1.bin", String(fakeBin, N69Watchface.NAME_OFFSET, 31, Charsets.US_ASCII))
    }

    @Test
    fun watchfaceStudioCatalogHasFiftyFiveThemesAndUniquePalettes() {
        val themes = com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle.entries
        assertEquals(55, themes.size)
        assertTrue("Expected >= 18 distinct digit styles", themes.map { it.digitStyle }.toSet().size >= 18)

        val allPalettes = themes.flatMap { it.palettes }
        assertTrue("Expected >= 222 palettes across 55 themes", allPalettes.size >= 222)
        assertEquals(allPalettes.size, allPalettes.map { it.id }.toSet().size)
        for (pal in allPalettes) {
            val rgb565 = com.pimentel.band9uploader.n69.Dial15LiveHook.argbToRgb565(pal.liveBarInk)
            assertTrue("RGB565 out of 16-bit range for ${pal.id}", rgb565 in 0..0xFFFF)
        }

        // Verify Ferroviário migrated to XXL STACKED_BIG (1 Hz Eco) and all gallery categories are non-empty
        assertEquals(
            com.pimentel.band9uploader.n69.WatchfaceThemes.LayoutMode.STACKED_BIG,
            com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle.RAILWAY_CHRONO.layoutMode,
        )
        assertTrue(com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeStyle.RAILWAY_CHRONO.isDefaultEco1Hz)
        for (cat in com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeCategory.entries) {
            if (cat != com.pimentel.band9uploader.n69.WatchfaceThemes.ThemeCategory.FAVORITES) {
                assertTrue("Category ${cat.name} must match >=1 theme", themes.any { it.matchesCategory(cat) })
            }
        }
    }

    @Test
    fun googleMapsNavigationParserExtractsTurnsDirectionsIconsAndThrottlesSpam() {
        // 1. PT-BR ongoing navigation with explicit direction in text + NBSP route summary
        val ptTurn = GoogleMapsNavigationParser.parse(
            GoogleMapsNavigationParser.RawInput(
                title = "250\u00A0m",
                text = "Vire à direita na Av. Paulista",
                subText = "12 min · 4,2\u00A0km · Chegada: 14:35",
                isOngoing = true,
                isLocalOnly = true,
            )
        )
        assertNotNull(ptTurn)
        assertEquals(GoogleMapsNavigationParser.Maneuver.RIGHT, ptTurn!!.maneuver)
        assertEquals(250, ptTurn.distanceMeters)
        assertEquals("250 m", ptTurn.distanceLabel)
        assertEquals("👉 250 m · Vire à direita", ptTurn.watchTitle())
        assertTrue(ptTurn.watchBody().contains("Av. Paulista"))
        assertTrue(ptTurn.watchBody().contains("12 min · 4,2 km · Chegada 14:35"))

        // 2. Street-only text where maneuver comes solely from 32x32 largeIcon left-turn silhouette
        val leftMask = intArrayOf(
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
            0x00000000, 0x00300000, 0x00780000, 0x00F80000,
            0x01F00000, 0x03E00000, 0x07C00000, 0x0FFFFF80,
            0x1FFFFFE0, 0x0FFFFFF0, 0x078001F8, 0x03C00078,
            0x03E00038, 0x01F00038, 0x00F80038, 0x00780038,
            0x00100038, 0x00000038, 0x00000038, 0x00000038,
            0x00000038, 0x00000038, 0x00000038, 0x00000038,
            0x00000000, 0x00000000, 0x00000000, 0x00000000,
        )
        val iconTurn = GoogleMapsNavigationParser.parse(
            GoogleMapsNavigationParser.RawInput(
                title = "1,2 km",
                text = "R. Augusta",
                subText = "8 min · 3,1 km · 14:40",
                isOngoing = true,
                iconMask32 = leftMask,
            )
        )
        assertNotNull(iconTurn)
        assertEquals(GoogleMapsNavigationParser.Maneuver.LEFT, iconTurn!!.maneuver)
        assertEquals(1200, iconTurn.distanceMeters)
        assertEquals("👈 1,2 km · Vire à esquerda", iconTurn.watchTitle())

        // 3. Roundabout, U-turn & Arrival detection
        assertEquals(GoogleMapsNavigationParser.Maneuver.ROUNDABOUT, GoogleMapsNavigationParser.detectManeuverFromText("Na rotatória, pegue a 2ª saída"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.UTURN, GoogleMapsNavigationParser.detectManeuverFromText("Faça o retorno à frente"))
        assertEquals(GoogleMapsNavigationParser.Maneuver.FINISH, GoogleMapsNavigationParser.detectManeuverFromText("O destino estará à direita"))

        // 4. Rejects non-navigation Maps promos & transient GPS rerouting noise
        assertNull(
            GoogleMapsNavigationParser.parse(
                GoogleMapsNavigationParser.RawInput(
                    title = "Avalie Padaria Central",
                    text = "Compartilhe sua experiência com outros usuários",
                    isOngoing = false,
                )
            )
        )
        assertNull(
            GoogleMapsNavigationParser.parse(
                GoogleMapsNavigationParser.RawInput(
                    title = "Recalculando...",
                    text = "Pesquisando rota",
                    isOngoing = true,
                )
            )
        )

        // 5. Smart anti-spam throttle: alerts on new street + milestones (500m / 200m / 50m), skips 1Hz ticks
        val throttle = GoogleMapsNavigationParser.AlertThrottle(sameTurnCooldownMs = 6_000L, newTurnCooldownMs = 1_500L)
        fun turnAt(dist: String, street: String) = GoogleMapsNavigationParser.parse(
            GoogleMapsNavigationParser.RawInput(title = dist, text = street, subText = "10 min · 3 km · 14:35", isOngoing = true)
        )!!
        assertTrue(throttle.shouldAlert(turnAt("900 m", "Vire à direita na Av. Paulista"), 10_000L))
        assertFalse("Must suppress 890m tick in same >500m bucket", throttle.shouldAlert(turnAt("890 m", "Vire à direita na Av. Paulista"), 11_000L))
        assertTrue("Must alert when crossing <=500m milestone after cooldown", throttle.shouldAlert(turnAt("480 m", "Vire à direita na Av. Paulista"), 20_000L))
        assertFalse("Must suppress 450m tick in same 500m bucket", throttle.shouldAlert(turnAt("450 m", "Vire à direita na Av. Paulista"), 28_000L))
        assertTrue("Must alert when crossing <=200m milestone", throttle.shouldAlert(turnAt("190 m", "Vire à direita na Av. Paulista"), 30_000L))
        assertFalse("Must respect cooldown even across milestone", throttle.shouldAlert(turnAt("40 m", "Vire à direita na Av. Paulista"), 32_000L))
        assertTrue("Must alert when crossing <=50m milestone after cooldown", throttle.shouldAlert(turnAt("40 m", "Vire à direita na Av. Paulista"), 37_000L))
        assertTrue("Must alert immediately on brand-new street", throttle.shouldAlert(turnAt("600 m", "Vire à esquerda na R. Augusta"), 39_000L))

        // 6. ConfigBackup preserves mapsNavigationEnabled + mapsNavOnlyScreenOff
        val snap = com.pimentel.band9uploader.features.ConfigBackup.Snapshot(
            mapsNavigationEnabled = true,
            mapsNavOnlyScreenOff = true,
        )
        val restored = com.pimentel.band9uploader.features.ConfigBackup.fromJson(
            com.pimentel.band9uploader.features.ConfigBackup.toJson(snap)
        )
        assertTrue(restored.mapsNavigationEnabled)
        assertTrue(restored.mapsNavOnlyScreenOff)

        // 7. Protocol Lab probe builders produce valid protobuf packets with expected types/subtypes/fields
        val f1Bytes = XiaomiProto.buildFocusNotificationProbe(790001, v2 = false, whenMs = 1700000000000L)
        val f1Summary = XiaomiProto.summarizePacketForProbe(f1Bytes)
        assertTrue(f1Summary.startsWith("t=7 s=0 "))
        assertTrue(f1Bytes.decodeToString().contains("FocusV1"))

        val f2Bytes = XiaomiProto.buildFocusNotificationProbe(790002, v2 = true, whenMs = 1700000000000L)
        assertTrue(XiaomiProto.summarizePacketForProbe(f2Bytes).startsWith("t=7 s=0 "))
        assertTrue(f2Bytes.decodeToString().contains("FocusV2"))

        val alarmBytes = XiaomiProto.buildPhoneAlarmAlertProbe()
        assertTrue(XiaomiProto.summarizePacketForProbe(alarmBytes).startsWith("t=17 s=16 "))
        assertTrue(alarmBytes.decodeToString().contains("Alarme Teste"))

        val storageBytes = XiaomiProto.buildSimpleQuery(2, 62)
        assertTrue(XiaomiProto.summarizePacketForProbe(storageBytes).startsWith("t=2 s=62 "))
    }

    @Test
    fun releaseLinksBuildsValidObtainiumAndPcBridgeUrls() {
        val json = com.pimentel.band9uploader.features.ReleaseLinks.obtainiumAppConfigJson()
        assertTrue(json.contains("\"id\":\"com.pimentel.band9uploader\""))
        assertTrue(json.contains("\"url\":\"https://github.com/pimentelleo/band9-custom-watchfaces\""))
        assertTrue(json.contains("\"author\":\"pimentelleo\""))
        assertTrue(json.contains("\"name\":\"Band 9 Companion\""))

        val appUri = com.pimentel.band9uploader.features.ReleaseLinks.obtainiumAppUri()
        assertTrue(appUri.startsWith("obtainium://app/%7B"))
        assertFalse("Obtainium URI must encode spaces as %20, not +", appUri.contains("+"))
        assertTrue(appUri.contains("Band%209%20Companion"))

        val redirectUrl = com.pimentel.band9uploader.features.ReleaseLinks.obtainiumRedirectUrl()
        assertTrue(redirectUrl.startsWith("https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/"))
        assertTrue(redirectUrl.endsWith(appUri))

        val releasePayload = """
            {
              "tag_name": "v2.15.0",
              "assets": [
                {
                  "name": "band9-companion-v2.15.0.apk",
                  "browser_download_url": "https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.15.0/band9-companion-v2.15.0.apk"
                },
                {
                  "name": "band9-pc-bridge-v2.15.0-windows-x64.exe.sha256",
                  "browser_download_url": "https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.15.0/band9-pc-bridge-v2.15.0-windows-x64.exe.sha256"
                },
                {
                  "name": "band9-pc-bridge-v2.15.0-windows-x64.exe",
                  "browser_download_url": "https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.15.0/band9-pc-bridge-v2.15.0-windows-x64.exe"
                }
              ]
            }
        """.trimIndent()
        assertEquals(
            "https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.15.0/band9-pc-bridge-v2.15.0-windows-x64.exe",
            com.pimentel.band9uploader.features.ReleaseLinks.extractLatestPcBridgeDownloadUrl(releasePayload),
        )

        val msixReleasePayload = """
            {
              "tag_name": "v2.17.0",
              "assets": [
                {
                  "name": "band9-pc-bridge-v2.17.0-windows-x64.msix",
                  "browser_download_url": "https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.17.0/band9-pc-bridge-v2.17.0-windows-x64.msix"
                },
                {
                  "name": "band9-pc-bridge-v2.17.0-msix-unpacked.zip",
                  "browser_download_url": "https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.17.0/band9-pc-bridge-v2.17.0-msix-unpacked.zip"
                }
              ]
            }
        """.trimIndent()
        assertEquals(
            "https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.17.0/band9-pc-bridge-v2.17.0-msix-unpacked.zip",
            com.pimentel.band9uploader.features.ReleaseLinks.extractLatestPcBridgeDownloadUrl(msixReleasePayload),
        )

        // Reject untrusted hosts or non-HTTPS URLs
        val untrustedPayload = """{"assets":[{"browser_download_url":"http://evil.example.com/band9-pc-bridge-v2.15.0-windows-x64.exe"}]}"""
        assertNull(com.pimentel.band9uploader.features.ReleaseLinks.extractLatestPcBridgeDownloadUrl(untrustedPayload))
        assertNull(com.pimentel.band9uploader.features.ReleaseLinks.extractLatestPcBridgeDownloadUrl("{}"))
    }
}
