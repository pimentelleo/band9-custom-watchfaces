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

    var notificationsEnabled: Boolean
        get() = sp.getBoolean("feat_notifications", true)
        set(v) = sp.edit().putBoolean("feat_notifications", v).apply()

    var callsEnabled: Boolean
        get() = sp.getBoolean("feat_calls", true)
        set(v) = sp.edit().putBoolean("feat_calls", v).apply()

    var musicEnabled: Boolean
        get() = sp.getBoolean("feat_music", true)
        set(v) = sp.edit().putBoolean("feat_music", v).apply()

    var allowedPackages: Set<String>
        get() = sp.getStringSet("allowed_pkgs", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("allowed_pkgs", v).apply()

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

    var lastWeatherSummary: String
        get() = sp.getString("weather_last_summary", "") ?: ""
        set(v) = sp.edit().putString("weather_last_summary", v).apply()

    var lastWeatherFetchMs: Long
        get() = sp.getLong("weather_last_ms", 0L)
        set(v) = sp.edit().putLong("weather_last_ms", v).apply()

    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) = sp.edit().putBoolean("onboarding_done", v).apply()

    fun hasWeatherCity(): Boolean = weatherCity.isNotBlank() && (weatherLat != 0.0 || weatherLon != 0.0)
}
