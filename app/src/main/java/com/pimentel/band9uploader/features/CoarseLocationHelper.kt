package com.pimentel.band9uploader.features

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Zero-GPS, battery-free coarse location helper for automatic weather city detection.
 *
 * Battery guarantees:
 * - Uses ONLY ACCESS_COARSE_LOCATION (never FINE, never BACKGROUND, never GPS_PROVIDER).
 * - First reads Android's already-cached PASSIVE / NETWORK last-known fix (0 radio wakeups).
 * - Only performs a single 5-second bounded NETWORK_PROVIDER lookup if cache is absent or >2h old.
 * - Only reverse-geocodes city name if user moved >10 km from the saved weather coordinates.
 */
object CoarseLocationHelper {

    data class ResolvedCity(
        val cityName: String,
        val lat: Double,
        val lon: Double,
        val changedCity: Boolean,
    )

    private const val MAX_CACHE_AGE_MS = 2 * 3_600_000L
    private const val MOVE_THRESHOLD_KM = 10.0

    fun hasCoarsePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Haversine distance in kilometers between two WGS84 coordinates. */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2.0 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /**
     * Resolves coarse city coordinates on a background thread without ever turning on GPS.
     * Returns null if permission is missing or no network/passive fix is available.
     */
    @SuppressLint("MissingPermission")
    fun resolveCurrentCity(context: Context, prefs: AppPrefs): ResolvedCity? {
        if (!hasCoarsePermission(context)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null

        val fix = getCoarseFix(context, lm) ?: return null
        val lat = fix.latitude
        val lon = fix.longitude

        val alreadyHasCity = prefs.hasWeatherCity()
        val movedKm = if (alreadyHasCity) distanceKm(prefs.weatherLat, prefs.weatherLon, lat, lon) else Double.MAX_VALUE

        // If user is still within 10 km of the saved city, keep its name (zero reverse-geocode calls!)
        if (alreadyHasCity && movedKm < MOVE_THRESHOLD_KM) {
            return ResolvedCity(prefs.weatherCity, lat, lon, changedCity = false)
        }

        val city = reverseGeocodeCity(context, lat, lon)
            ?: prefs.weatherCity.ifBlank { String.format(Locale.ROOT, "%.2f, %.2f", lat, lon) }
        return ResolvedCity(city, lat, lon, changedCity = !city.equals(prefs.weatherCity, ignoreCase = true))
    }

    @SuppressLint("MissingPermission")
    private fun getCoarseFix(context: Context, lm: LocationManager): Location? {
        val now = System.currentTimeMillis()
        // 1. Free zero-radio read from Android's cached coarse/passive location first!
        val candidates = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { provider -> runCatching { lm.getLastKnownLocation(provider) }.getOrNull() }
            .sortedByDescending { it.time }

        val freshCached = candidates.firstOrNull { (now - it.time) in 0..MAX_CACHE_AGE_MS }
        if (freshCached != null) return freshCached

        // 2. One-shot bounded NETWORK_PROVIDER lookup (Wi-Fi/cell tower only, NEVER GPS!)
        if (runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
            val ref = AtomicReference<Location?>(null)
            val latch = CountDownLatch(1)
            val cancel = CancellationSignal()
            try {
                lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, cancel, context.mainExecutor) { loc ->
                    ref.set(loc)
                    latch.countDown()
                }
                if (!latch.await(5, TimeUnit.SECONDS)) {
                    cancel.cancel()
                }
            } catch (_: Exception) {
                cancel.cancel()
            }
            ref.get()?.let { return it }
        }

        // 3. Fall back to any cached coarse location even if >2h old
        return candidates.firstOrNull()
    }

    private fun reverseGeocodeCity(context: Context, lat: Double, lon: Double): String? {
        // 1. Native Android Geocoder (API 33+ async listener, no Google Play Services dependency)
        if (Geocoder.isPresent()) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                val ref = AtomicReference<String?>(null)
                val latch = CountDownLatch(1)
                geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        val a = addresses.firstOrNull()
                        val name = a?.locality?.takeIf { it.isNotBlank() }
                            ?: a?.subAdminArea?.takeIf { it.isNotBlank() }
                            ?: a?.adminArea?.takeIf { it.isNotBlank() }
                        ref.set(name)
                        latch.countDown()
                    }

                    override fun onError(errorMessage: String?) {
                        latch.countDown()
                    }
                })
                latch.await(3, TimeUnit.SECONDS)
                ref.get()?.let { return it }
            } catch (_: Exception) {
            }
        }

        // 2. Tiny FOSS fallback (OpenStreetMap Nominatim reverse lookup, only called when traveling >10 km)
        return try {
            val url = String.format(
                Locale.ROOT,
                "https://nominatim.openstreetmap.org/reverse?lat=%.4f&lon=%.4f&format=json&zoom=10&accept-language=pt",
                lat,
                lon,
            )
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                setRequestProperty("User-Agent", "Band9Companion/1.0 (https://github.com/pimentelleo/band9-custom-watchfaces)")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val addr = JSONObject(body).optJSONObject("address")
                    addr?.optString("city")?.takeIf { it.isNotBlank() }
                        ?: addr?.optString("town")?.takeIf { it.isNotBlank() }
                        ?: addr?.optString("municipality")?.takeIf { it.isNotBlank() }
                        ?: addr?.optString("village")?.takeIf { it.isNotBlank() }
                } else null
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }
}
