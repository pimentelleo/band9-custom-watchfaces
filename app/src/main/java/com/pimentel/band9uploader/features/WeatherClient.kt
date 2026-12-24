package com.pimentel.band9uploader.features

import com.pimentel.band9uploader.protocol.XiaomiProto
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Lightweight, zero-GPS, zero-API-key weather client backed by Open-Meteo.
 * Fetches city coordinates once and grabs current + 6-day forecast in a single ~1.5 KB JSON call.
 */
object WeatherClient {

    enum class WeatherModel(
        val apiParam: String,
        val label: String,
        val shortTag: String,
        val description: String,
    ) {
        BEST_MATCH(
            apiParam = "",
            label = "Auto (Best Match)",
            shortTag = "Auto",
            description = "Open-Meteo combina o melhor modelo para a região",
        ),
        ECMWF_IFS(
            apiParam = "ecmwf_ifs025",
            label = "ECMWF (Europeu)",
            shortTag = "ECMWF",
            description = "Referência global em temperatura e frentes frias",
        ),
        DWD_ICON(
            apiParam = "icon_seamless",
            label = "ICON (Alemão)",
            shortTag = "ICON",
            description = "Alta precisão em nuvens e chuva localizada",
        ),
        NOAA_GFS(
            apiParam = "gfs_seamless",
            label = "GFS (NOAA EUA)",
            shortTag = "GFS",
            description = "Atualização frequente + índice UV completo",
        ),
        GEM_GLOBAL(
            apiParam = "gem_seamless",
            label = "GEM (Canadá)",
            shortTag = "GEM",
            description = "Modelo global estável para as Américas",
        ),
        ;

        companion object {
            fun fromPref(raw: String?): WeatherModel {
                val cleaned = raw?.trim().orEmpty()
                if (cleaned.isEmpty() || cleaned.equals("best_match", ignoreCase = true)) {
                    return BEST_MATCH
                }
                return entries.firstOrNull {
                    it.apiParam.equals(cleaned, ignoreCase = true) ||
                        it.name.equals(cleaned, ignoreCase = true)
                } ?: BEST_MATCH
            }
        }
    }

    data class GeoCity(
        val name: String,
        val admin: String,
        val country: String,
        val lat: Double,
        val lon: Double,
    ) {
        val displayName: String
            get() = listOf(name, admin, country).filter { it.isNotBlank() }.distinct().joinToString(", ")
    }

    fun buildForecastUrl(
        lat: Double,
        lon: Double,
        model: WeatherModel = WeatherModel.BEST_MATCH,
    ): String {
        val base = String.format(
            Locale.ROOT,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m,wind_direction_10m,surface_pressure" +
                "&hourly=temperature_2m,weather_code,wind_speed_10m,wind_direction_10m" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max" +
                "&timezone=auto&forecast_days=6&forecast_hours=24",
            lat,
            lon,
        )
        return if (model.apiParam.isNotEmpty()) "$base&models=${model.apiParam}" else base
    }

    fun searchCities(query: String): List<GeoCity> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=6&language=pt&format=json"
        val json = JSONObject(httpGet(url))
        val results = json.optJSONArray("results") ?: return emptyList()
        val list = mutableListOf<GeoCity>()
        for (i in 0 until results.length()) {
            val o = results.getJSONObject(i)
            list.add(
                GeoCity(
                    name = o.optString("name"),
                    admin = o.optString("admin1"),
                    country = o.optString("country_code"),
                    lat = o.getDouble("latitude"),
                    lon = o.getDouble("longitude"),
                )
            )
        }
        return list
    }

    fun fetchWeather(
        cityName: String,
        lat: Double,
        lon: Double,
        model: WeatherModel = WeatherModel.BEST_MATCH,
    ): XiaomiProto.WeatherSnapshot {
        val url = buildForecastUrl(lat, lon, model)
        val json = JSONObject(httpGet(url))
        val cur = json.getJSONObject("current")
        val dailyObj = json.getJSONObject("daily")
        val utcOffsetSec = json.optInt("utc_offset_seconds", java.util.TimeZone.getDefault().rawOffset / 1000)
        val tzSuffix = formatOffsetWithColon(utcOffsetSec)

        val codes = dailyObj.getJSONArray("weather_code")
        val maxs = dailyObj.getJSONArray("temperature_2m_max")
        val mins = dailyObj.getJSONArray("temperature_2m_min")
        val sunrises = dailyObj.getJSONArray("sunrise")
        val sunsets = dailyObj.getJSONArray("sunset")
        val uvs = dailyObj.optJSONArray("uv_index_max")

        val dailyList = mutableListOf<XiaomiProto.DailyWeatherDay>()
        val n = minOf(6, codes.length(), maxs.length(), mins.length())
        for (i in 0 until n) {
            if (codes.isNull(i) || maxs.isNull(i) || mins.isNull(i)) continue
            val minVal = safeArrDouble(mins, i, Double.NaN)
            val maxVal = safeArrDouble(maxs, i, Double.NaN)
            if (minVal.isNaN() || maxVal.isNaN()) continue
            dailyList.add(
                XiaomiProto.DailyWeatherDay(
                    conditionCode = wmoToXiaomi(codes.optInt(i, 1)),
                    minTempC = minVal.roundToInt(),
                    maxTempC = maxVal.roundToInt(),
                    sunriseIso = normalizeIsoTimestamp(if (sunrises.isNull(i)) "" else sunrises.optString(i, ""), tzSuffix),
                    sunsetIso = normalizeIsoTimestamp(if (sunsets.isNull(i)) "" else sunsets.optString(i, ""), tzSuffix),
                )
            )
        }

        val hourlyList = mutableListOf<XiaomiProto.HourlyWeatherItem>()
        val hourlyObj = json.optJSONObject("hourly")
        if (hourlyObj != null) {
            val hTemps = hourlyObj.optJSONArray("temperature_2m")
            val hCodes = hourlyObj.optJSONArray("weather_code")
            val hWinds = hourlyObj.optJSONArray("wind_speed_10m")
            val hDirs = hourlyObj.optJSONArray("wind_direction_10m")
            val hCount = minOf(24, hTemps?.length() ?: 0, hCodes?.length() ?: 0)
            for (i in 0 until hCount) {
                if (hTemps!!.isNull(i) || hCodes!!.isNull(i)) continue
                val tempVal = safeArrDouble(hTemps, i, Double.NaN)
                if (tempVal.isNaN()) continue
                val windVal = if (hWinds != null && i < hWinds.length() && !hWinds.isNull(i)) {
                    safeArrDouble(hWinds, i, 0.0)
                } else {
                    0.0
                }
                val dirVal = if (hDirs != null && i < hDirs.length() && !hDirs.isNull(i)) {
                    hDirs.optInt(i, 0)
                } else {
                    0
                }
                hourlyList.add(
                    XiaomiProto.HourlyWeatherItem(
                        conditionCode = wmoToXiaomi(hCodes.optInt(i, 1)),
                        tempC = tempVal.roundToInt(),
                        windBeaufort = kmhToBeaufort(windVal),
                        windDirDeg = dirVal,
                    )
                )
            }
        }

        val pubIso = XiaomiProto.formatIsoWithColonOffset(System.currentTimeMillis())
        val windKmh = safeDouble(cur, "wind_speed_10m", 0.0)
        val uvToday = if (uvs != null && uvs.length() > 0 && !uvs.isNull(0)) {
            safeArrDouble(uvs, 0, 0.0).roundToInt()
        } else {
            0
        }

        return XiaomiProto.WeatherSnapshot(
            cityName = cityName,
            pubTimeIso = pubIso,
            conditionCode = wmoToXiaomi(cur.optInt("weather_code", 0)),
            tempC = safeDouble(cur, "temperature_2m", 0.0).roundToInt(),
            humidityPct = cur.optInt("relative_humidity_2m", 0),
            windBeaufort = kmhToBeaufort(windKmh),
            windDirDeg = cur.optInt("wind_direction_10m", 0),
            uvIndex = uvToday,
            pressurePa = (safeDouble(cur, "surface_pressure", 1013.0) * 100.0).toFloat(),
            daily = dailyList,
            hourly = hourlyList,
        )
    }

    private fun safeDouble(obj: JSONObject, key: String, fallback: Double): Double {
        if (obj.isNull(key)) return fallback
        val v = obj.optDouble(key, fallback)
        return if (v.isNaN() || v.isInfinite()) fallback else v
    }

    private fun safeArrDouble(arr: org.json.JSONArray, index: Int, fallback: Double): Double {
        if (arr.isNull(index)) return fallback
        val v = arr.optDouble(index, fallback)
        return if (v.isNaN() || v.isInfinite()) fallback else v
    }

    private fun formatOffsetWithColon(offsetSec: Int): String {
        val sign = if (offsetSec >= 0) "+" else "-"
        val absMin = kotlin.math.abs(offsetSec) / 60
        return String.format(Locale.ROOT, "%s%02d:%02d", sign, absMin / 60, absMin % 60)
    }

    /** Ensures Open-Meteo timestamps like "2026-12-04T05:14" become full ISO-8601 "2026-12-04T05:14:00-03:00". */
    private fun normalizeIsoTimestamp(raw: String, tzSuffix: String): String {
        if (raw.isBlank()) return ""
        val withSec = if (raw.length == 16) "$raw:00" else raw
        return if (withSec.length >= 20 && (withSec[19] == '+' || withSec[19] == '-' || withSec[19] == 'Z')) {
            withSec
        } else {
            withSec + tzSuffix
        }
    }

    /** Maps Open-Meteo WMO codes to Xiaomi's safe 0..33 condition icon table. */
    fun wmoToXiaomi(wmo: Int): Int = when (wmo) {
        0 -> 0          // Clear sky
        1, 2 -> 1       // Partly cloudy
        3 -> 2          // Overcast
        45, 48 -> 18    // Fog / mist
        51, 53, 55 -> 7 // Drizzle -> light rain
        56, 57 -> 19    // Freezing drizzle -> freezing rain
        61 -> 7         // Slight rain
        63 -> 8         // Moderate rain
        65 -> 9         // Heavy rain
        66, 67 -> 19    // Freezing rain
        71 -> 14        // Slight snow
        73 -> 15        // Moderate snow
        75 -> 16        // Heavy snow
        77 -> 14        // Snow grains
        80 -> 3         // Rain showers slight
        81 -> 8         // Rain showers moderate
        82 -> 10        // Rain showers violent
        85, 86 -> 13    // Snow showers
        95, 96, 99 -> 4 // Thunderstorm
        else -> 1
    }

    fun wmoDescriptionPt(xiaomiCode: Int): String = when (xiaomiCode) {
        0 -> "Céu limpo"
        1 -> "Parcialmente nublado"
        2 -> "Nublado"
        3, 7 -> "Chuva leve"
        4 -> "Tempestade"
        8 -> "Chuva moderada"
        9, 10 -> "Chuva forte"
        18 -> "Neblina"
        19 -> "Chuva congelante"
        13, 14, 15, 16 -> "Neve"
        else -> "Nublado"
    }

    private fun kmhToBeaufort(kmh: Double): Int = when {
        kmh < 1 -> 0
        kmh < 6 -> 1
        kmh < 12 -> 2
        kmh < 20 -> 3
        kmh < 29 -> 4
        kmh < 39 -> 5
        kmh < 50 -> 6
        kmh < 62 -> 7
        kmh < 75 -> 8
        kmh < 89 -> 9
        kmh < 103 -> 10
        kmh < 118 -> 11
        else -> 12
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Band9Companion/1.0")
        }
        try {
            val code = conn.responseCode
            require(code in 200..299) { "HTTP $code ao consultar Open-Meteo" }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
