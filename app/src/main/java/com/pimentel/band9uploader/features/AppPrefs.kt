package com.pimentel.band9uploader.features

import android.content.Context

class AppPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("band9_uploader_prefs", Context.MODE_PRIVATE)

    var mac: String
        get() = sp.getString("mac", "") ?: ""
        set(v) = sp.edit().putString("mac", v.trim()).apply()

    var authKey: String
        get() = sp.getString("auth_key", "") ?: ""
        set(v) = sp.edit().putString("auth_key", v.trim()).apply()

    var backgroundServiceEnabled: Boolean
        get() = sp.getBoolean("bg_service", true)
        set(v) = sp.edit().putBoolean("bg_service", v).apply()

    /**
     * Tracks whether the user intends the band to stay connected across process kills / reboots.
     * Set true on connect, false ONLY on explicit Disconnect or invalid Auth Key.
     * Defaults to true if credentials are already configured so existing installs seamlessly auto-restore.
     */
    var wantConnected: Boolean
        get() = sp.getBoolean("want_connected", mac.isNotBlank() && authKey.isNotBlank())
        set(v) = sp.edit().putBoolean("want_connected", v).apply()

    /** Diagnostic telemetry persisted across process kills to audit real background stability. */
    var lastConnectedAtMs: Long
        get() = sp.getLong("diag_last_connected_ms", 0L)
        set(v) = sp.edit().putLong("diag_last_connected_ms", v).apply()

    var backgroundRecoveries: Int
        get() = sp.getInt("diag_bg_recoveries", 0)
        set(v) = sp.edit().putInt("diag_bg_recoveries", v).apply()

    var notificationsEnabled: Boolean
        get() = sp.getBoolean("feat_notifications", true)
        set(v) = sp.edit().putBoolean("feat_notifications", v).apply()

    var notifOnlyWhenScreenOff: Boolean
        get() = sp.getBoolean("notif_only_screen_off", false)
        set(v) = sp.edit().putBoolean("notif_only_screen_off", v).apply()

    var notifScheduleEnabled: Boolean
        get() = sp.getBoolean("notif_sched_on", false)
        set(v) = sp.edit().putBoolean("notif_sched_on", v).apply()

    /** Allowed notification window start in minutes since midnight (default 08:00). */
    var notifStartMinutes: Int
        get() = sp.getInt("notif_start_min", 8 * 60)
        set(v) = sp.edit().putInt("notif_start_min", v.coerceIn(0, 1439)).apply()

    /** Allowed notification window end in minutes since midnight (default 22:00). */
    var notifEndMinutes: Int
        get() = sp.getInt("notif_end_min", 22 * 60)
        set(v) = sp.edit().putInt("notif_end_min", v.coerceIn(0, 1439)).apply()

    /** Allowed notification weekdays bitmask (Calendar.SUNDAY..SATURDAY -> bit 0..6, default all 7 days). */
    var notifDaysMask: Int
        get() = sp.getInt("notif_days_mask", NotificationSchedule.ALL_DAYS) and NotificationSchedule.ALL_DAYS
        set(v) = sp.edit().putInt("notif_days_mask", v and NotificationSchedule.ALL_DAYS).apply()

    /** Encoded per-app schedule overrides (one line per package). */
    var notifAppSchedulesRaw: String
        get() = sp.getString("notif_app_schedules", "") ?: ""
        set(v) = sp.edit().putString("notif_app_schedules", v).apply()

    fun getNotifAppSchedules(): Map<String, NotificationSchedule.Rule> =
        NotificationSchedule.decodeAppRules(notifAppSchedulesRaw)

    fun setNotifAppSchedules(rules: Map<String, NotificationSchedule.Rule>) {
        notifAppSchedulesRaw = NotificationSchedule.encodeAppRules(rules)
    }

    var studioFavoritesRaw: String
        get() = sp.getString("studio_favorites_json", "") ?: ""
        set(v) = sp.edit().putString("studio_favorites_json", v).apply()

    var watchfaceRotationConfigRaw: String
        get() = sp.getString("wf_rotation_config", "") ?: ""
        set(v) = sp.edit().putString("wf_rotation_config", v).apply()

    fun getWatchfaceRotationConfig(): WatchfaceRotation.Config =
        WatchfaceRotation.decodeConfig(watchfaceRotationConfigRaw)

    fun setWatchfaceRotationConfig(config: WatchfaceRotation.Config) {
        watchfaceRotationConfigRaw = WatchfaceRotation.encodeConfig(config)
    }

    var watchfaceRotationLastKey: String
        get() = sp.getString("wf_rot_last_key", "") ?: ""
        set(v) = sp.edit().putString("wf_rot_last_key", v).apply()

    var watchfaceRotationLastIdx: Int
        get() = sp.getInt("wf_rot_last_idx", -1)
        set(v) = sp.edit().putInt("wf_rot_last_idx", v).apply()

    var watchfaceRotationLastFaceId: String
        get() = sp.getString("wf_rot_last_face", "") ?: ""
        set(v) = sp.edit().putString("wf_rot_last_face", v).apply()

    var watchfaceRotationLastAtMs: Long
        get() = sp.getLong("wf_rot_last_ms", 0L)
        set(v) = sp.edit().putLong("wf_rot_last_ms", v).apply()

    var watchfaceRotationLastDynamicStudioId: String
        get() = sp.getString("wf_rot_dyn_studio_id", "") ?: ""
        set(v) = sp.edit().putString("wf_rot_dyn_studio_id", v).apply()

    fun getWatchfaceRotationState(): WatchfaceRotation.RuntimeState = WatchfaceRotation.RuntimeState(
        lastTriggerKey = watchfaceRotationLastKey,
        lastPoolIndex = watchfaceRotationLastIdx,
        lastAppliedFaceId = watchfaceRotationLastFaceId,
        lastAppliedAtMs = watchfaceRotationLastAtMs,
        lastDynamicStudioId = watchfaceRotationLastDynamicStudioId,
    )

    fun setWatchfaceRotationState(state: WatchfaceRotation.RuntimeState) {
        sp.edit()
            .putString("wf_rot_last_key", state.lastTriggerKey)
            .putInt("wf_rot_last_idx", state.lastPoolIndex)
            .putString("wf_rot_last_face", state.lastAppliedFaceId)
            .putLong("wf_rot_last_ms", state.lastAppliedAtMs)
            .putString("wf_rot_dyn_studio_id", state.lastDynamicStudioId)
            .apply()
    }

    var cachedWatchfacesRaw: String
        get() = sp.getString("wf_cached_faces", "") ?: ""
        set(v) = sp.edit().putString("wf_cached_faces", v).apply()

    fun getCachedWatchfaces(): List<WatchfaceRotation.CachedFace> =
        WatchfaceRotation.decodeCachedFaces(cachedWatchfacesRaw)

    fun setCachedWatchfaces(items: List<WatchfaceRotation.CachedFace>) {
        cachedWatchfacesRaw = WatchfaceRotation.encodeCachedFaces(items)
    }

    var callsEnabled: Boolean
        get() = sp.getBoolean("feat_calls", true)
        set(v) = sp.edit().putBoolean("feat_calls", v).apply()

    var musicEnabled: Boolean
        get() = sp.getBoolean("feat_music", true)
        set(v) = sp.edit().putBoolean("feat_music", v).apply()

    var callMuteEnabled: Boolean
        get() = sp.getBoolean("feat_call_mute", true)
        set(v) = sp.edit().putBoolean("feat_call_mute", v).apply()

    // Local-LAN Windows PC Bridge settings (PIN stored locally only — NEVER exported in ConfigBackup)
    var pcBridgeEnabled: Boolean
        get() = sp.getBoolean("feat_pc_bridge", false)
        set(v) = sp.edit().putBoolean("feat_pc_bridge", v).apply()

    var pcNotificationsEnabled: Boolean
        get() = sp.getBoolean("feat_pc_notifications", true)
        set(v) = sp.edit().putBoolean("feat_pc_notifications", v).apply()

    var pcBridgeHost: String
        get() = sp.getString("pc_bridge_host", "") ?: ""
        set(v) = sp.edit().putString("pc_bridge_host", v.trim()).apply()

    var pcBridgePort: Int
        get() = sp.getInt("pc_bridge_port", PcBridgeClient.DEFAULT_PORT).coerceIn(1, 65535)
        set(v) = sp.edit().putInt("pc_bridge_port", v.coerceIn(1, 65535)).apply()

    var pcBridgePin: String
        get() = sp.getString("pc_bridge_pin", "") ?: ""
        set(v) = sp.edit().putString("pc_bridge_pin", v.trim()).apply()

    var pcBridgeMode: String
        get() = sp.getString("pc_bridge_mode", PcBridgeClient.Mode.AUTO.prefValue) ?: PcBridgeClient.Mode.AUTO.prefValue
        set(v) = sp.edit().putString("pc_bridge_mode", v.trim()).apply()

    var pcBridgeMac: String
        get() = sp.getString("pc_bridge_mac", "") ?: ""
        set(v) = sp.edit().putString("pc_bridge_mac", PcBridgeClient.normalizeMac(v)).apply()

    var pcBridgeName: String
        get() = sp.getString("pc_bridge_name", "") ?: ""
        set(v) = sp.edit().putString("pc_bridge_name", v.trim()).apply()

    var allowedPackages: Set<String>
        get() = sp.getStringSet("allowed_pkgs", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("allowed_pkgs", v).apply()

    var blockedKeywords: Set<String>
        get() = sp.getStringSet("notif_blocked_keywords", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("notif_blocked_keywords", v).apply()

    /**
     * Monotonic epoch for Band 9 Active non-ROM notification icon cache keys (`i<epoch>.*`).
     * Starts at 2 so upgrading past the old two-part upload bug bypasses previously corrupted
     * flash icon slots cleanly without requiring a factory reset on the band.
     */
    var iconCacheEpoch: Int
        get() = sp.getInt("notif_icon_epoch", NotificationIconEncoder.DEFAULT_ICON_CACHE_EPOCH)
            .coerceAtLeast(NotificationIconEncoder.DEFAULT_ICON_CACHE_EPOCH)
        set(v) = sp.edit().putInt("notif_icon_epoch", v.coerceAtLeast(1)).apply()

    var weatherEnabled: Boolean
        get() = sp.getBoolean("feat_weather", false)
        set(v) = sp.edit().putBoolean("feat_weather", v).apply()

    var weatherAutoLocation: Boolean
        get() = sp.getBoolean("weather_auto_loc", false)
        set(v) = sp.edit().putBoolean("weather_auto_loc", v).apply()

    var weatherAutoHours: Int
        get() = sp.getInt("weather_auto_hours", 3)
        set(v) = sp.edit().putInt("weather_auto_hours", v).apply()

    var weatherCity: String
        get() = sp.getString("weather_city", "") ?: ""
        set(v) = sp.edit().putString("weather_city", v).apply()

    var weatherLat: Double
        get() = java.lang.Double.longBitsToDouble(sp.getLong("weather_lat", java.lang.Double.doubleToRawLongBits(0.0)))
        set(v) = sp.edit().putLong("weather_lat", java.lang.Double.doubleToRawLongBits(v)).apply()

    var weatherLon: Double
        get() = java.lang.Double.longBitsToDouble(sp.getLong("weather_lon", java.lang.Double.doubleToRawLongBits(0.0)))
        set(v) = sp.edit().putLong("weather_lon", java.lang.Double.doubleToRawLongBits(v)).apply()

    var weatherModel: String
        get() = WeatherClient.WeatherModel.fromPref(sp.getString("weather_model", "")).apiParam
        set(v) = sp.edit().putString("weather_model", WeatherClient.WeatherModel.fromPref(v).apiParam).apply()

    var lastWeatherSummary: String
        get() = sp.getString("weather_last_summary", "") ?: ""
        set(v) = sp.edit().putString("weather_last_summary", v).apply()

    var lastWeatherFetchMs: Long
        get() = sp.getLong("weather_last_ms", 0L)
        set(v) = sp.edit().putLong("weather_last_ms", v).apply()

    var calendarEnabled: Boolean
        get() = sp.getBoolean("feat_calendar", false)
        set(v) = sp.edit().putBoolean("feat_calendar", v).apply()

    var calendarScheduleEnabled: Boolean
        get() = sp.getBoolean("calendar_sched_on", true)
        set(v) = sp.edit().putBoolean("calendar_sched_on", v).apply()

    /** Minutes since midnight for daily sync slot #1 (default 00:00 = 0). */
    var calendarSlot1Minutes: Int
        get() = sp.getInt("calendar_slot1_min", 0)
        set(v) = sp.edit().putInt("calendar_slot1_min", v.coerceIn(0, 1439)).apply()

    /** Minutes since midnight for daily sync slot #2 (default 18:00 = 1080). */
    var calendarSlot2Minutes: Int
        get() = sp.getInt("calendar_slot2_min", 18 * 60)
        set(v) = sp.edit().putInt("calendar_slot2_min", v.coerceIn(0, 1439)).apply()

    var lastCalendarSummary: String
        get() = sp.getString("calendar_last_summary", "") ?: ""
        set(v) = sp.edit().putString("calendar_last_summary", v).apply()

    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) = sp.edit().putBoolean("onboarding_done", v).apply()

    var dailyStepsGoal: Int
        get() = sp.getInt("daily_steps_goal", 8000).coerceIn(1000, 50000)
        set(v) = sp.edit().putInt("daily_steps_goal", v.coerceIn(1000, 50000)).apply()

    var dndSyncEnabled: Boolean
        get() = sp.getBoolean("dnd_sync_enabled", false)
        set(v) = sp.edit().putBoolean("dnd_sync_enabled", v).apply()

    var notifyOnlyWhenWorn: Boolean
        get() = sp.getBoolean("notify_only_when_worn", false)
        set(v) = sp.edit().putBoolean("notify_only_when_worn", v).apply()

    var mapsNavigationEnabled: Boolean
        get() = sp.getBoolean("feat_maps_nav", false)
        set(v) = sp.edit().putBoolean("feat_maps_nav", v).apply()

    var mapsNavOnlyScreenOff: Boolean
        get() = sp.getBoolean("maps_nav_screen_off", false)
        set(v) = sp.edit().putBoolean("maps_nav_screen_off", v).apply()

    // User-owned GIF/Sticker search API keys (stored locally only — intentionally NEVER exported in ConfigBackup)
    var gifSearchProvider: String
        get() = sp.getString("gif_search_provider", "GIPHY") ?: "GIPHY"
        set(v) = sp.edit().putString("gif_search_provider", v.trim()).apply()

    var giphyApiKey: String
        get() = sp.getString("giphy_api_key", "") ?: ""
        set(v) = sp.edit().putString("giphy_api_key", v.trim()).apply()

    var klipyApiKey: String
        get() = sp.getString("klipy_api_key", "") ?: ""
        set(v) = sp.edit().putString("klipy_api_key", v.trim()).apply()

    fun hasWeatherCity(): Boolean = weatherCity.isNotBlank() && (weatherLat != 0.0 || weatherLon != 0.0)
}
