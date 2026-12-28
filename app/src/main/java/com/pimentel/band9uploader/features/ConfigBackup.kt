package com.pimentel.band9uploader.features

/**
 * Watchface Studio saved favorite preset + pure-Kotlin portable settings backup serializer.
 *
 * Security guarantee: MAC address and Auth Key are intentionally NEVER included in backups.
 */
object ConfigBackup {

    data class StudioFavorite(
        val id: String,
        val themeName: String,
        val paletteId: String,
        val title: String,
        val subtitle: String,
        val liveArm: Boolean,
        val anim: Boolean,
        val ghosts: Boolean,
        val fontOverride: String = "",
        val inkOverride: Int = 0,
        val effectOverride: String = "",
        val dateDmy: Boolean = true,
    )

    data class Snapshot(
        val version: Int = 1,
        val backgroundServiceEnabled: Boolean = true,
        val notificationsEnabled: Boolean = true,
        val notifOnlyWhenScreenOff: Boolean = false,
        val notifScheduleEnabled: Boolean = false,
        val notifStartMinutes: Int = 8 * 60,
        val notifEndMinutes: Int = 22 * 60,
        val notifDaysMask: Int = NotificationSchedule.ALL_DAYS,
        val notifAppSchedules: Map<String, NotificationSchedule.Rule> = emptyMap(),
        val allowedPackages: List<String> = emptyList(),
        val blockedKeywords: List<String> = emptyList(),
        val callsEnabled: Boolean = true,
        val musicEnabled: Boolean = true,
        val callMuteEnabled: Boolean = true,
        val weatherEnabled: Boolean = false,
        val weatherAutoLocation: Boolean = false,
        val weatherCity: String = "",
        val weatherLat: Double = 0.0,
        val weatherLon: Double = 0.0,
        val weatherModel: String = "",
        val calendarEnabled: Boolean = false,
        val calendarScheduleEnabled: Boolean = true,
        val calendarSlot1Minutes: Int = 0,
        val calendarSlot2Minutes: Int = 18 * 60,
        val dailyStepsGoal: Int = 8000,
        val dndSyncEnabled: Boolean = false,
        val notifyOnlyWhenWorn: Boolean = false,
        val mapsNavigationEnabled: Boolean = false,
        val mapsNavOnlyScreenOff: Boolean = false,
        val watchfaceRotation: WatchfaceRotation.Config = WatchfaceRotation.Config(),
        val studioFavorites: List<StudioFavorite> = emptyList(),
    )

    fun fromPrefs(prefs: AppPrefs): Snapshot = Snapshot(
        backgroundServiceEnabled = prefs.backgroundServiceEnabled,
        notificationsEnabled = prefs.notificationsEnabled,
        notifOnlyWhenScreenOff = prefs.notifOnlyWhenScreenOff,
        notifScheduleEnabled = prefs.notifScheduleEnabled,
        notifStartMinutes = prefs.notifStartMinutes,
        notifEndMinutes = prefs.notifEndMinutes,
        notifDaysMask = prefs.notifDaysMask,
        notifAppSchedules = prefs.getNotifAppSchedules(),
        allowedPackages = prefs.allowedPackages.sorted(),
        blockedKeywords = NotificationKeywords.sortForDisplay(prefs.blockedKeywords),
        callsEnabled = prefs.callsEnabled,
        musicEnabled = prefs.musicEnabled,
        callMuteEnabled = prefs.callMuteEnabled,
        weatherEnabled = prefs.weatherEnabled,
        weatherAutoLocation = prefs.weatherAutoLocation,
        weatherCity = prefs.weatherCity,
        weatherLat = prefs.weatherLat,
        weatherLon = prefs.weatherLon,
        weatherModel = prefs.weatherModel,
        calendarEnabled = prefs.calendarEnabled,
        calendarScheduleEnabled = prefs.calendarScheduleEnabled,
        calendarSlot1Minutes = prefs.calendarSlot1Minutes,
        calendarSlot2Minutes = prefs.calendarSlot2Minutes,
        dailyStepsGoal = prefs.dailyStepsGoal,
        dndSyncEnabled = prefs.dndSyncEnabled,
        notifyOnlyWhenWorn = prefs.notifyOnlyWhenWorn,
        mapsNavigationEnabled = prefs.mapsNavigationEnabled,
        mapsNavOnlyScreenOff = prefs.mapsNavOnlyScreenOff,
        watchfaceRotation = prefs.getWatchfaceRotationConfig(),
        studioFavorites = decodeFavorites(prefs.studioFavoritesRaw),
    )

    fun applyToPrefs(snapshot: Snapshot, prefs: AppPrefs) {
        prefs.backgroundServiceEnabled = snapshot.backgroundServiceEnabled
        prefs.notificationsEnabled = snapshot.notificationsEnabled
        prefs.notifOnlyWhenScreenOff = snapshot.notifOnlyWhenScreenOff
        prefs.notifScheduleEnabled = snapshot.notifScheduleEnabled
        prefs.notifStartMinutes = snapshot.notifStartMinutes
        prefs.notifEndMinutes = snapshot.notifEndMinutes
        prefs.notifDaysMask = snapshot.notifDaysMask
        prefs.setNotifAppSchedules(snapshot.notifAppSchedules)
        prefs.allowedPackages = snapshot.allowedPackages.toSet()
        prefs.blockedKeywords = snapshot.blockedKeywords.toSet()
        prefs.callsEnabled = snapshot.callsEnabled
        prefs.musicEnabled = snapshot.musicEnabled
        prefs.callMuteEnabled = snapshot.callMuteEnabled
        prefs.weatherEnabled = snapshot.weatherEnabled
        prefs.weatherAutoLocation = snapshot.weatherAutoLocation
        prefs.weatherCity = snapshot.weatherCity
        prefs.weatherLat = snapshot.weatherLat
        prefs.weatherLon = snapshot.weatherLon
        prefs.weatherModel = snapshot.weatherModel
        prefs.calendarEnabled = snapshot.calendarEnabled
        prefs.calendarScheduleEnabled = snapshot.calendarScheduleEnabled
        prefs.calendarSlot1Minutes = snapshot.calendarSlot1Minutes
        prefs.calendarSlot2Minutes = snapshot.calendarSlot2Minutes
        prefs.dailyStepsGoal = snapshot.dailyStepsGoal
        prefs.dndSyncEnabled = snapshot.dndSyncEnabled
        prefs.notifyOnlyWhenWorn = snapshot.notifyOnlyWhenWorn
        prefs.mapsNavigationEnabled = snapshot.mapsNavigationEnabled
        prefs.mapsNavOnlyScreenOff = snapshot.mapsNavOnlyScreenOff
        prefs.setWatchfaceRotationConfig(snapshot.watchfaceRotation)
        prefs.studioFavoritesRaw = encodeFavorites(snapshot.studioFavorites)
    }

    fun encodeFavorites(items: List<StudioFavorite>): String = buildString {
        append('[')
        items.forEachIndexed { idx, f ->
            if (idx > 0) append(',')
            append('{')
            append("\"id\":\"").append(esc(f.id)).append("\",")
            append("\"theme\":\"").append(esc(f.themeName)).append("\",")
            append("\"palette\":\"").append(esc(f.paletteId)).append("\",")
            append("\"title\":\"").append(esc(f.title)).append("\",")
            append("\"subtitle\":\"").append(esc(f.subtitle)).append("\",")
            append("\"liveArm\":").append(f.liveArm).append(',')
            append("\"anim\":").append(f.anim).append(',')
            append("\"ghosts\":").append(f.ghosts)
            if (f.fontOverride.isNotBlank()) append(",\"font\":\"").append(esc(f.fontOverride)).append("\"")
            if (f.inkOverride != 0) append(",\"ink\":").append(f.inkOverride)
            if (f.effectOverride.isNotBlank()) append(",\"effect\":\"").append(esc(f.effectOverride)).append("\"")
            if (!f.dateDmy) append(",\"dateDmy\":false")
            append('}')
        }
        append(']')
    }

    fun decodeFavorites(raw: String): List<StudioFavorite> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JsonReader(raw).readAny() as? List<*> ?: return emptyList()
            arr.mapNotNull { entry ->
                val m = entry as? Map<*, *> ?: return@mapNotNull null
                val theme = m["theme"] as? String ?: return@mapNotNull null
                val pal = m["palette"] as? String ?: return@mapNotNull null
                StudioFavorite(
                    id = (m["id"] as? String)?.ifBlank { "$theme:$pal" } ?: "$theme:$pal",
                    themeName = theme,
                    paletteId = pal,
                    title = (m["title"] as? String).orEmpty(),
                    subtitle = (m["subtitle"] as? String).orEmpty(),
                    liveArm = (m["liveArm"] as? Boolean) ?: true,
                    anim = (m["anim"] as? Boolean) ?: false,
                    ghosts = (m["ghosts"] as? Boolean) ?: true,
                    fontOverride = (m["font"] as? String).orEmpty(),
                    inkOverride = (m["ink"] as? Number)?.toInt() ?: 0,
                    effectOverride = (m["effect"] as? String).orEmpty(),
                    dateDmy = (m["dateDmy"] as? Boolean) ?: true,
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun toJson(s: Snapshot): String = buildString {
        appendLine("{")
        appendLine("  \"app\": \"Band 9 Companion\",")
        appendLine("  \"version\": ${s.version},")
        appendLine("  \"backgroundServiceEnabled\": ${s.backgroundServiceEnabled},")
        appendLine("  \"notificationsEnabled\": ${s.notificationsEnabled},")
        appendLine("  \"notifOnlyWhenScreenOff\": ${s.notifOnlyWhenScreenOff},")
        appendLine("  \"notifScheduleEnabled\": ${s.notifScheduleEnabled},")
        appendLine("  \"notifStartMinutes\": ${s.notifStartMinutes},")
        appendLine("  \"notifEndMinutes\": ${s.notifEndMinutes},")
        appendLine("  \"notifDaysMask\": ${s.notifDaysMask and NotificationSchedule.ALL_DAYS},")
        append("  \"notifAppSchedules\": [")
        s.notifAppSchedules.entries
            .filter { it.key.isNotBlank() }
            .sortedBy { it.key }
            .forEachIndexed { idx, (pkg, r) ->
                if (idx > 0) append(", ")
                append('{')
                append("\"pkg\":\"").append(esc(pkg)).append("\",")
                append("\"enabled\":").append(r.enabled).append(',')
                append("\"start\":").append(r.startMinutes.coerceIn(0, 1439)).append(',')
                append("\"end\":").append(r.endMinutes.coerceIn(0, 1439)).append(',')
                append("\"daysMask\":").append(r.daysMask and NotificationSchedule.ALL_DAYS)
                append('}')
            }
        appendLine("],")
        append("  \"allowedPackages\": [")
        s.allowedPackages.forEachIndexed { idx, pkg ->
            if (idx > 0) append(", ")
            append('"').append(esc(pkg)).append('"')
        }
        appendLine("],")
        append("  \"blockedKeywords\": [")
        s.blockedKeywords.forEachIndexed { idx, kw ->
            if (idx > 0) append(", ")
            append('"').append(esc(kw)).append('"')
        }
        appendLine("],")
        appendLine("  \"callsEnabled\": ${s.callsEnabled},")
        appendLine("  \"musicEnabled\": ${s.musicEnabled},")
        appendLine("  \"callMuteEnabled\": ${s.callMuteEnabled},")
        appendLine("  \"weatherEnabled\": ${s.weatherEnabled},")
        appendLine("  \"weatherAutoLocation\": ${s.weatherAutoLocation},")
        appendLine("  \"weatherCity\": \"${esc(s.weatherCity)}\",")
        appendLine("  \"weatherLat\": ${s.weatherLat},")
        appendLine("  \"weatherLon\": ${s.weatherLon},")
        appendLine("  \"weatherModel\": \"${esc(s.weatherModel)}\",")
        appendLine("  \"calendarEnabled\": ${s.calendarEnabled},")
        appendLine("  \"calendarScheduleEnabled\": ${s.calendarScheduleEnabled},")
        appendLine("  \"calendarSlot1Minutes\": ${s.calendarSlot1Minutes},")
        appendLine("  \"calendarSlot2Minutes\": ${s.calendarSlot2Minutes},")
        appendLine("  \"dailyStepsGoal\": ${s.dailyStepsGoal},")
        appendLine("  \"dndSyncEnabled\": ${s.dndSyncEnabled},")
        appendLine("  \"notifyOnlyWhenWorn\": ${s.notifyOnlyWhenWorn},")
        appendLine("  \"mapsNavigationEnabled\": ${s.mapsNavigationEnabled},")
        appendLine("  \"mapsNavOnlyScreenOff\": ${s.mapsNavOnlyScreenOff},")
        appendLine("  \"watchfaceRotation\": ${encodeWatchfaceRotationJson(s.watchfaceRotation)},")
        appendLine("  \"studioFavorites\": ${encodeFavorites(s.studioFavorites)}")
        append("}")
    }

    fun fromJson(json: String): Snapshot {
        val root = JsonReader(json).readAny() as? Map<*, *>
            ?: throw IllegalArgumentException("JSON inválido (objeto raiz esperado).")
        fun bool(k: String, def: Boolean): Boolean = (root[k] as? Boolean) ?: def
        fun int(k: String, def: Int): Int = (root[k] as? Number)?.toInt() ?: def
        fun dbl(k: String, def: Double): Double = (root[k] as? Number)?.toDouble() ?: def
        fun str(k: String, def: String = ""): String = (root[k] as? String) ?: def

        val appSchedules = LinkedHashMap<String, NotificationSchedule.Rule>()
        (root["notifAppSchedules"] as? List<*>)?.forEach { entry ->
            val m = entry as? Map<*, *> ?: return@forEach
            val pkg = (m["pkg"] as? String)?.trim().orEmpty()
            if (pkg.isEmpty()) return@forEach
            appSchedules[pkg] = NotificationSchedule.Rule(
                enabled = (m["enabled"] as? Boolean) ?: true,
                startMinutes = ((m["start"] as? Number)?.toInt() ?: (8 * 60)).coerceIn(0, 1439),
                endMinutes = ((m["end"] as? Number)?.toInt() ?: (22 * 60)).coerceIn(0, 1439),
                daysMask = ((m["daysMask"] as? Number)?.toInt() ?: NotificationSchedule.ALL_DAYS) and NotificationSchedule.ALL_DAYS,
            )
        }

        val pkgs = (root["allowedPackages"] as? List<*>)
            ?.mapNotNull { it as? String }
            ?.filter { it.isNotBlank() }
            ?: emptyList()

        val blockedKw = (root["blockedKeywords"] as? List<*>)
            ?.mapNotNull { it as? String }
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

        val wfRot = (root["watchfaceRotation"] as? Map<*, *>)?.let { decodeWatchfaceRotationMap(it) }
            ?: WatchfaceRotation.Config()

        val favs = (root["studioFavorites"] as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            val theme = m["theme"] as? String ?: return@mapNotNull null
            val pal = m["palette"] as? String ?: return@mapNotNull null
            StudioFavorite(
                id = (m["id"] as? String)?.ifBlank { "$theme:$pal" } ?: "$theme:$pal",
                themeName = theme,
                paletteId = pal,
                title = (m["title"] as? String).orEmpty(),
                subtitle = (m["subtitle"] as? String).orEmpty(),
                liveArm = (m["liveArm"] as? Boolean) ?: true,
                anim = (m["anim"] as? Boolean) ?: false,
                ghosts = (m["ghosts"] as? Boolean) ?: true,
            )
        } ?: emptyList()

        return Snapshot(
            version = int("version", 1),
            backgroundServiceEnabled = bool("backgroundServiceEnabled", true),
            notificationsEnabled = bool("notificationsEnabled", true),
            notifOnlyWhenScreenOff = bool("notifOnlyWhenScreenOff", false),
            notifScheduleEnabled = bool("notifScheduleEnabled", false),
            notifStartMinutes = int("notifStartMinutes", 8 * 60).coerceIn(0, 1439),
            notifEndMinutes = int("notifEndMinutes", 22 * 60).coerceIn(0, 1439),
            notifDaysMask = int("notifDaysMask", NotificationSchedule.ALL_DAYS) and NotificationSchedule.ALL_DAYS,
            notifAppSchedules = appSchedules,
            allowedPackages = pkgs,
            blockedKeywords = blockedKw,
            callsEnabled = bool("callsEnabled", true),
            musicEnabled = bool("musicEnabled", true),
            callMuteEnabled = bool("callMuteEnabled", true),
            weatherEnabled = bool("weatherEnabled", false),
            weatherAutoLocation = bool("weatherAutoLocation", false),
            weatherCity = str("weatherCity"),
            weatherLat = dbl("weatherLat", 0.0),
            weatherLon = dbl("weatherLon", 0.0),
            weatherModel = str("weatherModel"),
            calendarEnabled = bool("calendarEnabled", false),
            calendarScheduleEnabled = bool("calendarScheduleEnabled", true),
            calendarSlot1Minutes = int("calendarSlot1Minutes", 0).coerceIn(0, 1439),
            calendarSlot2Minutes = int("calendarSlot2Minutes", 18 * 60).coerceIn(0, 1439),
            dailyStepsGoal = int("dailyStepsGoal", 8000).coerceIn(1000, 50000),
            dndSyncEnabled = bool("dndSyncEnabled", false),
            notifyOnlyWhenWorn = bool("notifyOnlyWhenWorn", false),
            mapsNavigationEnabled = bool("mapsNavigationEnabled", false),
            mapsNavOnlyScreenOff = bool("mapsNavOnlyScreenOff", false),
            watchfaceRotation = wfRot,
            studioFavorites = favs,
        )
    }

    private fun encodeWatchfaceRotationJson(c: WatchfaceRotation.Config): String = buildString {
        append('{')
        append("\"enabled\":").append(c.enabled).append(',')
        append("\"mode\":\"").append(esc(c.mode.wire)).append("\",")
        append("\"cycleFaceIds\":[")
        c.cycleFaceIds.filter { it.isNotBlank() }.distinct().forEachIndexed { idx, id ->
            if (idx > 0) append(',')
            append('"').append(esc(id)).append('"')
        }
        append("],")
        append("\"cycleDaysMask\":").append(c.cycleDaysMask and NotificationSchedule.ALL_DAYS).append(',')
        append("\"cycleMinutes\":").append(c.cycleMinutes.coerceIn(0, 1439)).append(',')
        append("\"cycleShuffle\":").append(c.cycleShuffle).append(',')
        append("\"weeklyMinutes\":").append(c.weeklyMinutes.coerceIn(0, 1439)).append(',')
        append("\"autoFreeSlot\":").append(c.autoFreeSlot).append(',')
        append("\"protectedFaceIds\":[")
        c.protectedFaceIds.filter { it.isNotBlank() }.sorted().forEachIndexed { idx, id ->
            if (idx > 0) append(',')
            append('"').append(esc(id)).append('"')
        }
        append("],")
        append("\"weeklyMap\":{")
        c.weeklyMap.entries
            .filter { (d, id) -> d in java.util.Calendar.SUNDAY..java.util.Calendar.SATURDAY && id.isNotBlank() }
            .sortedBy { it.key }
            .forEachIndexed { idx, (day, id) ->
                if (idx > 0) append(',')
                append('"').append(day).append("\":\"").append(esc(id)).append('"')
            }
        append("},")
        append("\"routines\":[")
        c.routines.filter { it.faceId.isNotBlank() }.forEachIndexed { idx, slot ->
            if (idx > 0) append(',')
            append('{')
            append("\"id\":\"").append(esc(slot.id)).append("\",")
            append("\"faceId\":\"").append(esc(slot.faceId)).append("\",")
            append("\"daysMask\":").append(slot.daysMask and NotificationSchedule.ALL_DAYS).append(',')
            append("\"triggerMinutes\":").append(slot.triggerMinutes.coerceIn(0, 1439)).append(',')
            append("\"enabled\":").append(slot.enabled)
            append('}')
        }
        append("]}")
    }

    private fun decodeWatchfaceRotationMap(m: Map<*, *>): WatchfaceRotation.Config {
        val cycleIds = (m["cycleFaceIds"] as? List<*>)
            ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.distinct()
            ?: emptyList()
        val weekly = LinkedHashMap<Int, String>()
        (m["weeklyMap"] as? Map<*, *>)?.forEach { (k, v) ->
            val day = (k as? String)?.toIntOrNull()
            val fid = (v as? String)?.trim().orEmpty()
            if (day != null && day in java.util.Calendar.SUNDAY..java.util.Calendar.SATURDAY && fid.isNotEmpty()) {
                weekly[day] = fid
            }
        }
        val routines = (m["routines"] as? List<*>)?.mapNotNull { entry ->
            val rm = entry as? Map<*, *> ?: return@mapNotNull null
            val fid = (rm["faceId"] as? String)?.trim().orEmpty()
            if (fid.isEmpty()) return@mapNotNull null
            WatchfaceRotation.RoutineSlot(
                id = (rm["id"] as? String)?.trim().orEmpty().ifEmpty { "slot_${fid}" },
                faceId = fid,
                daysMask = ((rm["daysMask"] as? Number)?.toInt() ?: NotificationSchedule.ALL_DAYS) and NotificationSchedule.ALL_DAYS,
                triggerMinutes = ((rm["triggerMinutes"] as? Number)?.toInt() ?: (8 * 60)).coerceIn(0, 1439),
                enabled = (rm["enabled"] as? Boolean) ?: true,
            )
        } ?: emptyList()

        val protectedIds = (m["protectedFaceIds"] as? List<*>)
            ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.toSet()
            ?: emptySet()

        return WatchfaceRotation.Config(
            enabled = (m["enabled"] as? Boolean) ?: false,
            mode = WatchfaceRotation.Mode.fromWire(m["mode"] as? String),
            cycleFaceIds = cycleIds,
            cycleDaysMask = ((m["cycleDaysMask"] as? Number)?.toInt() ?: NotificationSchedule.ALL_DAYS) and NotificationSchedule.ALL_DAYS,
            cycleMinutes = ((m["cycleMinutes"] as? Number)?.toInt() ?: (7 * 60)).coerceIn(0, 1439),
            cycleShuffle = (m["cycleShuffle"] as? Boolean) ?: false,
            weeklyMinutes = ((m["weeklyMinutes"] as? Number)?.toInt() ?: (7 * 60)).coerceIn(0, 1439),
            weeklyMap = weekly,
            routines = routines,
            autoFreeSlot = (m["autoFreeSlot"] as? Boolean) ?: true,
            protectedFaceIds = protectedIds,
        )
    }

    private fun esc(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    /** Minimal strict recursive-descent JSON reader (pure Kotlin, zero deps, unit-testable on JVM). */
    private class JsonReader(private val s: String) {
        private var pos = 0

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun readAny(): Any? {
            skipWs()
            if (pos >= s.length) throw IllegalArgumentException("JSON truncado")
            return when (val c = s[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                '-', in '0'..'9' -> readNumber()
                else -> throw IllegalArgumentException("Token inesperado '$c' em $pos")
            }
        }

        private fun expect(lit: String) {
            if (!s.startsWith(lit, pos)) throw IllegalArgumentException("Esperado '$lit' em $pos")
            pos += lit.length
        }

        private fun readObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') { pos++; return map }
            while (pos < s.length) {
                skipWs()
                val key = readString()
                skipWs()
                if (pos >= s.length || s[pos] != ':') throw IllegalArgumentException("Esperado ':' em $pos")
                pos++
                map[key] = readAny()
                skipWs()
                if (pos < s.length && s[pos] == ',') { pos++; continue }
                if (pos < s.length && s[pos] == '}') { pos++; return map }
                throw IllegalArgumentException("Esperado ',' ou '}' em $pos")
            }
            throw IllegalArgumentException("Objeto JSON não fechado")
        }

        private fun readArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') { pos++; return list }
            while (pos < s.length) {
                list.add(readAny())
                skipWs()
                if (pos < s.length && s[pos] == ',') { pos++; continue }
                if (pos < s.length && s[pos] == ']') { pos++; return list }
                throw IllegalArgumentException("Esperado ',' ou ']' em $pos")
            }
            throw IllegalArgumentException("Array JSON não fechado")
        }

        private fun readString(): String {
            if (pos >= s.length || s[pos] != '"') throw IllegalArgumentException("Esperado '\"' em $pos")
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\' && pos < s.length) {
                    when (val e = s[pos++]) {
                        '"', '\\', '/' -> sb.append(e)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            val hex = s.substring(pos, minOf(pos + 4, s.length))
                            pos += 4
                            sb.append(hex.toInt(16).toChar())
                        }
                        else -> sb.append(e)
                    }
                } else {
                    sb.append(c)
                }
            }
            throw IllegalArgumentException("String JSON não fechada")
        }

        private fun readNumber(): Number {
            val start = pos
            if (pos < s.length && s[pos] == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] in ".eE+-")) pos++
            val token = s.substring(start, pos)
            return if (token.contains('.') || token.contains('e', true)) token.toDouble() else token.toLong()
        }
    }
}
