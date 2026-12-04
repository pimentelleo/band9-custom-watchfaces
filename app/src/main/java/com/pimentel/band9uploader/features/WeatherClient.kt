package com.pimentel.band9uploader.features

import com.pimentel.band9uploader.protocol.XiaomiProto
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Lightweight, zero-GPS, zero-API-key weather client backed by Open-Meteo.
 * Fetches city coordinates once and grabs current + 6-day forecast in a single ~1.5 KB JSON call.
 */
object WeatherClient {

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

    fun fetchWeather(cityName: String, lat: Double, lon: Double): XiaomiProto.WeatherSnapshot {
        val url = String.format(
            Locale.ROOT,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m,wind_direction_10m,surface_pressure" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max" +
                "&timezone=auto&forecast_days=6",
            lat,
            lon,
        )
        val json = JSONObject(httpGet(url))
        val cur = json.getJSONObject("current")
        val dailyObj = json.getJSONObject("daily")

        val codes = dailyObj.getJSONArray("weather_code")
        val maxs = dailyObj.getJSONArray("temperature_2m_max")
        val mins = dailyObj.getJSONArray("temperature_2m_min")
        val sunrises = dailyObj.getJSONArray("sunrise")
        val sunsets = dailyObj.getJSONArray("sunset")
        val uvs = dailyObj.optJSONArray("uv_index_max")

        val dailyList = mutableListOf<XiaomiProto.DailyWeatherDay>()
        val n = minOf(6, codes.length())
        for (i in 0 until n) {
            dailyList.add(
                XiaomiProto.DailyWeatherDay(
                    conditionCode = wmoToXiaomi(codes.getInt(i)),
                    minTempC = mins.getDouble(i).roundToInt(),
                    maxTempC = maxs.getDouble(i).roundToInt(),
                    sunriseIso = sunrises.optString(i, ""),
                    sunsetIso = sunsets.optString(i, ""),
                )
            )
        }

        val pubIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).format(Date())
        val windKmh = cur.optDouble("wind_speed_10m", 0.0)
        val uvToday = if (uvs != null && uvs.length() > 0) uvs.optDouble(0, 0.0).roundToInt() else 0

        return XiaomiProto.WeatherSnapshot(
            cityName = cityName,
            pubTimeIso = pubIso,
            conditionCode = wmoToXiaomi(cur.optInt("weather_code", 0)),
            tempC = cur.optDouble("temperature_2m", 0.0).roundToInt(),
            humidityPct = cur.optInt("relative_humidity_2m", 0),
            windBeaufort = kmhToBeaufort(windKmh),
            windDirDeg = cur.optInt("wind_direction_10m", 0),
            uvIndex = uvToday,
            pressurePa = (cur.optDouble("surface_pressure", 1013.0) * 100.0).toFloat(),
            daily = dailyList,
        )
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
