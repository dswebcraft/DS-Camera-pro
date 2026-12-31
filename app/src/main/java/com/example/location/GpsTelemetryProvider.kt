package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.sqrt

class GpsTelemetryProvider(private val context: Context) {

    companion object {
        private const val TAG = "GpsTelemetryProvider"
        private const val WEATHER_REFRESH_INTERVAL_MS = 10 * 60 * 1000L
        private const val GEOCODE_MIN_DISTANCE_M = 25f
        private const val MAP_TILE_ZOOM = 17
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val _telemetry = MutableStateFlow(GpsTelemetrySnapshot())
    val telemetry: StateFlow<GpsTelemetrySnapshot> = _telemetry.asStateFlow()

    private val _mapTileBitmap = MutableStateFlow<Bitmap?>(null)
    val mapTileBitmap: StateFlow<Bitmap?> = _mapTileBitmap.asStateFlow()

    private var lastGeocodedLocation: Location? = null
    private var lastWeatherFetchMs: Long = 0L
    private var lastTileKey: String? = null
    private var isStarted = false
    private var manualOverrideActive = false

    private val gravityValues = FloatArray(3)
    private val magneticValues = FloatArray(3)
    private var hasGravity = false
    private var hasMagnetic = false
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (!manualOverrideActive) {
                handleNewLocation(location)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    System.arraycopy(event.values, 0, gravityValues, 0, 3)
                    hasGravity = true
                    updateCompassHeading()
                }
                Sensor.TYPE_MAGNETIC_FIELD -> {
                    System.arraycopy(event.values, 0, magneticValues, 0, 3)
                    hasMagnetic = true
                    val mx = event.values[0]
                    val my = event.values[1]
                    val mz = event.values[2]
                    val ut = sqrt((mx * mx + my * my + mz * mz).toDouble()).toFloat()
                    _telemetry.value = _telemetry.value.copy(magneticFieldUt = ut)
                    updateCompassHeading()
                }
                Sensor.TYPE_PRESSURE -> {
                    val hpa = event.values[0].toDouble()
                    if (hpa in 300.0..1200.0) {
                        _telemetry.value = _telemetry.value.copy(
                            pressureInHg = GpsTelemetryMath.hpaToInHg(hpa)
                        )
                    }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private fun updateCompassHeading() {
        if (!hasGravity || !hasMagnetic) return
        val ok = SensorManager.getRotationMatrix(rotationMatrix, null, gravityValues, magneticValues)
        if (!ok) return
        SensorManager.getOrientation(rotationMatrix, orientationAngles)
        val azimuthDeg = ((Math.toDegrees(orientationAngles[0].toDouble()).toFloat()) + 360f) % 360f
        _telemetry.value = _telemetry.value.copy(compassHeadingDeg = azimuthDeg)
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    /**
     * Allows user to manually set exact Latitude, Longitude, Location Name, and Address
     * (useful indoors, in emulators, or when stamping/sharing any location photo).
     * Automatically fetches the real satellite tile, live weather, and reverse-geocoded address if blank.
     */
    fun applyManualLocation(
        latitude: Double,
        longitude: Double,
        locationName: String = "",
        streetAddress: String = "",
        altitudeMeters: Double = 0.0
    ) {
        val lat = latitude.coerceIn(-89.99, 89.99)
        val lon = longitude.coerceIn(-180.0, 180.0)
        manualOverrideActive = true
        val fullPlusCode = GpsTelemetryMath.encodePlusCode(lat, lon)
        val current = _telemetry.value
        _telemetry.value = current.copy(
            hasLocationFix = true,
            isManualOverride = true,
            latitude = lat,
            longitude = lon,
            plusCode = fullPlusCode,
            cityStateCountry = locationName.trim().ifBlank { "Resolving location…" },
            streetAddress = streetAddress.trim().ifBlank { "Fetching street address…" },
            altitudeMeters = if (altitudeMeters != 0.0) altitudeMeters else current.altitudeMeters,
            accuracyMeters = if (current.accuracyMeters > 0f) current.accuracyMeters else 10f,
            updatedAtMs = System.currentTimeMillis()
        )
        scope.launch {
            fetchSatelliteTileForCoords(lat, lon)
            fetchOpenMeteoWeather(lat, lon)
            if (locationName.isBlank() || streetAddress.isBlank()) {
                val resolved = reverseGeocodeWithFallback(lat, lon)
                if (resolved != null) {
                    val (hdr, addr) = resolved
                    _telemetry.value = _telemetry.value.copy(
                        cityStateCountry = locationName.trim().ifBlank { hdr },
                        streetAddress = streetAddress.trim().ifBlank { addr }
                    )
                }
            }
        }
    }

    fun clearManualLocationAndUseLiveGps() {
        manualOverrideActive = false
        lastGeocodedLocation = null
        lastTileKey = null
        lastWeatherFetchMs = 0L
        _telemetry.value = _telemetry.value.copy(isManualOverride = false)
        refreshLocationSubscription()
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (isStarted) return
        isStarted = true

        sensorManager?.let { sm ->
            sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                sm.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI)
            }
            sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)?.let {
                sm.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI)
            }
            sm.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
                sm.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI)
            }
        }

        refreshLocationSubscription()
    }

    @SuppressLint("MissingPermission")
    fun refreshLocationSubscription() {
        if (!hasLocationPermission()) return
        val lm = locationManager ?: return
        runCatching {
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            val best = providers.mapNotNull { p ->
                runCatching { lm.getLastKnownLocation(p) }.getOrNull()
            }.maxByOrNull { it.time }

            if (best != null && !manualOverrideActive) {
                handleNewLocation(best)
            }
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    2500L,
                    5f,
                    locationListener,
                    Looper.getMainLooper()
                )
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    4000L,
                    15f,
                    locationListener,
                    Looper.getMainLooper()
                )
            }
        }.onFailure {
            Log.w(TAG, "Location subscription unavailable", it)
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        runCatching { locationManager?.removeUpdates(locationListener) }
        runCatching { sensorManager?.unregisterListener(sensorListener) }
    }

    fun dispose() {
        stop()
        scope.cancel()
    }

    private fun handleNewLocation(loc: Location) {
        val plusCode = GpsTelemetryMath.encodePlusCode(loc.latitude, loc.longitude)
        _telemetry.value = _telemetry.value.copy(
            hasLocationFix = true,
            isManualOverride = false,
            latitude = loc.latitude,
            longitude = loc.longitude,
            plusCode = plusCode,
            altitudeMeters = loc.altitude,
            accuracyMeters = loc.accuracy,
            updatedAtMs = System.currentTimeMillis()
        )

        val prev = lastGeocodedLocation
        if (prev == null || loc.distanceTo(prev) >= GEOCODE_MIN_DISTANCE_M) {
            lastGeocodedLocation = Location(loc)
            scope.launch {
                val resolved = reverseGeocodeWithFallback(loc.latitude, loc.longitude)
                if (resolved != null && !manualOverrideActive) {
                    _telemetry.value = _telemetry.value.copy(
                        cityStateCountry = resolved.first,
                        streetAddress = resolved.second
                    )
                }
            }
        }

        val now = System.currentTimeMillis()
        if (now - lastWeatherFetchMs >= WEATHER_REFRESH_INTERVAL_MS || _telemetry.value.temperatureC == null) {
            lastWeatherFetchMs = now
            scope.launch {
                fetchOpenMeteoWeather(loc.latitude, loc.longitude)
            }
        }

        scope.launch {
            fetchSatelliteTileForCoords(loc.latitude, loc.longitude)
        }
    }

    /**
     * Resolves a full GpsTelemetrySnapshot + satellite map tile for ANY coordinates
     * (used by the Gallery GPS Stamp Studio as well as live camera).
     */
    suspend fun fetchSnapshotForCoordinates(
        latitude: Double,
        longitude: Double,
        customLocationName: String = "",
        customStreetAddress: String = ""
    ): Pair<GpsTelemetrySnapshot, Bitmap?> = withContext(Dispatchers.IO) {
        val lat = latitude.coerceIn(-89.99, 89.99)
        val lon = longitude.coerceIn(-180.0, 180.0)
        val fullPlus = GpsTelemetryMath.encodePlusCode(lat, lon)
        val geo = if (customLocationName.isBlank() || customStreetAddress.isBlank()) {
            reverseGeocodeWithFallback(lat, lon)
        } else null
        val weather = fetchWeatherValues(lat, lon)
        val tile = downloadSatelliteTile(lat, lon)
        val cur = _telemetry.value
        val snap = GpsTelemetrySnapshot(
            hasLocationFix = true,
            isManualOverride = true,
            latitude = lat,
            longitude = lon,
            cityStateCountry = customLocationName.trim().ifBlank { geo?.first ?: "Pinned Location" },
            plusCode = fullPlus,
            streetAddress = customStreetAddress.trim().ifBlank { geo?.second ?: String.format(Locale.US, "%.5f, %.5f", lat, lon) },
            altitudeMeters = weather?.elevation ?: cur.altitudeMeters,
            accuracyMeters = if (cur.accuracyMeters > 0f) cur.accuracyMeters else 12f,
            compassHeadingDeg = cur.compassHeadingDeg,
            magneticFieldUt = if (cur.magneticFieldUt > 0.1f) cur.magneticFieldUt else 48f,
            temperatureC = weather?.tempC ?: cur.temperatureC,
            windSpeedKmh = weather?.windKmh ?: cur.windSpeedKmh,
            humidityPercent = weather?.humidity ?: cur.humidityPercent,
            pressureInHg = cur.pressureInHg ?: weather?.pressureInHg,
            updatedAtMs = System.currentTimeMillis()
        )
        snap to tile
    }

    private suspend fun reverseGeocodeWithFallback(lat: Double, lon: Double): Pair<String, String>? {
        val androidGeo = reverseGeocodeAndroid(lat, lon)
        if (androidGeo != null) return androidGeo
        return reverseGeocodeNominatim(lat, lon)
    }

    @Suppress("DEPRECATION")
    private suspend fun reverseGeocodeAndroid(lat: Double, lon: Double): Pair<String, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val geocoder = Geocoder(context, Locale.getDefault())
            val addresses: List<Address> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(lat, lon, 1) { list ->
                        if (cont.isActive) cont.resume(list)
                    }
                }
            } else {
                geocoder.getFromLocation(lat, lon, 1).orEmpty()
            }
            val addr = addresses.firstOrNull() ?: return@withContext null
            val city = addr.locality ?: addr.subAdminArea ?: addr.subLocality ?: ""
            val state = addr.adminArea ?: ""
            val country = addr.countryName ?: ""
            val header = listOf(city, state, country)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
                .ifBlank { return@withContext null }

            val street = addr.getAddressLine(0)?.trim()
                ?: listOfNotNull(addr.subLocality, addr.thoroughfare, addr.adminArea, addr.postalCode, addr.countryName)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(", ")

            header to street.ifBlank { header }
        }.getOrNull()
    }

    /**
     * Free OpenStreetMap Nominatim reverse geocoding fallback when Android Geocoder
     * is unavailable (e.g. emulators or devices without Play Services geocoder backend).
     */
    private suspend fun reverseGeocodeNominatim(lat: Double, lon: Double): Pair<String, String>? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val urlStr = String.format(
                Locale.US,
                "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%.6f&lon=%.6f&zoom=18&addressdetails=1",
                lat,
                lon
            )
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("User-Agent", "DSCameraPro/1.0 (DSWebCraft)")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val addr = json.optJSONObject("address")
                val city = addr?.optString("city")
                    ?.ifBlank { addr.optString("town") }
                    ?.ifBlank { addr.optString("village") }
                    ?.ifBlank { addr.optString("county") }
                    .orEmpty()
                val state = addr?.optString("state").orEmpty()
                val country = addr?.optString("country").orEmpty()
                val header = listOf(city, state, country)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(", ")
                    .ifBlank { json.optString("name").ifBlank { "Location Fixed" } }
                val displayName = json.optString("display_name").ifBlank { header }
                header to displayName
            } else null
        } catch (e: Exception) {
            Log.d(TAG, "Nominatim fallback skipped: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private data class WeatherValues(
        val tempC: Double?,
        val humidity: Int?,
        val windKmh: Double?,
        val pressureInHg: Double?,
        val elevation: Double?
    )

    private suspend fun fetchWeatherValues(lat: Double, lon: Double): WeatherValues? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val urlStr = String.format(
                Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,relative_humidity_2m,surface_pressure,wind_speed_10m",
                lat,
                lon
            )
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                val elev = if (root.has("elevation")) root.optDouble("elevation").takeIf { !it.isNaN() } else null
                val current = root.optJSONObject("current") ?: return@withContext null
                val temp = if (current.has("temperature_2m")) current.optDouble("temperature_2m").takeIf { !it.isNaN() } else null
                val hum = if (current.has("relative_humidity_2m")) current.optInt("relative_humidity_2m") else null
                val wind = if (current.has("wind_speed_10m")) current.optDouble("wind_speed_10m").takeIf { !it.isNaN() } else null
                val pressHpa = if (current.has("surface_pressure")) current.optDouble("surface_pressure").takeIf { !it.isNaN() && it > 300.0 } else null
                WeatherValues(
                    tempC = temp,
                    humidity = hum,
                    windKmh = wind,
                    pressureInHg = pressHpa?.let { GpsTelemetryMath.hpaToInHg(it) },
                    elevation = elev
                )
            } else null
        } catch (e: Exception) {
            Log.d(TAG, "Weather fetch skipped: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun fetchOpenMeteoWeather(lat: Double, lon: Double) {
        val w = fetchWeatherValues(lat, lon) ?: return
        val cur = _telemetry.value
        _telemetry.value = cur.copy(
            temperatureC = w.tempC ?: cur.temperatureC,
            humidityPercent = w.humidity ?: cur.humidityPercent,
            windSpeedKmh = w.windKmh ?: cur.windSpeedKmh,
            pressureInHg = cur.pressureInHg ?: w.pressureInHg,
            altitudeMeters = if (cur.altitudeMeters == 0.0 && w.elevation != null) w.elevation else cur.altitudeMeters
        )
    }

    private suspend fun fetchSatelliteTileForCoords(lat: Double, lon: Double) {
        val (tx, ty) = GpsTelemetryMath.latLonToTileXY(lat, lon, MAP_TILE_ZOOM)
        val tileKey = "$MAP_TILE_ZOOM/$ty/$tx"
        if (tileKey == lastTileKey && _mapTileBitmap.value != null) return
        lastTileKey = tileKey
        val bmp = downloadSatelliteTile(lat, lon)
        if (bmp != null) {
            _mapTileBitmap.value = bmp
        }
    }

    private suspend fun downloadSatelliteTile(lat: Double, lon: Double): Bitmap? = withContext(Dispatchers.IO) {
        val (tx, ty) = GpsTelemetryMath.latLonToTileXY(lat, lon, MAP_TILE_ZOOM)
        var conn: HttpURLConnection? = null
        try {
            val urlStr = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$MAP_TILE_ZOOM/$ty/$tx"
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("User-Agent", "DSCameraPro/1.0")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            } else null
        } catch (e: Exception) {
            Log.d(TAG, "Map tile fetch skipped: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }
}
