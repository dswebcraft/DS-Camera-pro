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
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.sqrt

class GpsTelemetryProvider(private val context: Context) {

    companion object {
        private const val TAG = "GpsTelemetryProvider"
        private const val WEATHER_REFRESH_INTERVAL_MS = 10 * 60 * 1000L
        private const val GEOCODE_MIN_DISTANCE_M = 35f
        private const val MAP_TILE_ZOOM = 16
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

    private val gravityValues = FloatArray(3)
    private val magneticValues = FloatArray(3)
    private var hasGravity = false
    private var hasMagnetic = false
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleNewLocation(location)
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

    @SuppressLint("MissingPermission")
    fun start() {
        if (isStarted) return
        isStarted = true

        // Always register compass/magnetometer/barometer sensors (no permission needed)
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
            val lastGps = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            val lastNet = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            val best = when {
                lastGps != null && lastNet != null -> if (lastGps.time >= lastNet.time) lastGps else lastNet
                lastGps != null -> lastGps
                else -> lastNet
            }
            if (best != null) {
                handleNewLocation(best)
            }
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    3000L,
                    5f,
                    locationListener,
                    Looper.getMainLooper()
                )
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    5000L,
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
                reverseGeocode(loc.latitude, loc.longitude)
            }
        }

        val now = System.currentTimeMillis()
        if (now - lastWeatherFetchMs >= WEATHER_REFRESH_INTERVAL_MS || _telemetry.value.temperatureC == null) {
            lastWeatherFetchMs = now
            scope.launch {
                fetchOpenMeteoWeather(loc.latitude, loc.longitude)
            }
        }

        val (tx, ty) = GpsTelemetryMath.latLonToTileXY(loc.latitude, loc.longitude, MAP_TILE_ZOOM)
        val tileKey = "$MAP_TILE_ZOOM/$ty/$tx"
        if (tileKey != lastTileKey) {
            lastTileKey = tileKey
            scope.launch {
                fetchSatelliteTile(MAP_TILE_ZOOM, ty, tx)
            }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun reverseGeocode(lat: Double, lon: Double) = withContext(Dispatchers.IO) {
        runCatching {
            val geocoder = Geocoder(context, Locale.getDefault())
            val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                geocoder.getFromLocation(lat, lon, 1)
            } else {
                geocoder.getFromLocation(lat, lon, 1)
            }
            val addr = addresses?.firstOrNull() ?: return@withContext
            val city = addr.locality ?: addr.subAdminArea ?: addr.subLocality ?: ""
            val state = addr.adminArea ?: ""
            val country = addr.countryName ?: ""
            val header = listOf(city, state, country)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
                .ifBlank { "Coordinates Fixed" }

            val street = addr.getAddressLine(0) ?: listOfNotNull(
                addr.featureName,
                addr.thoroughfare,
                addr.postalCode
            ).filter { it.isNotBlank() }.joinToString(", ")

            _telemetry.value = _telemetry.value.copy(
                cityStateCountry = header,
                streetAddress = street.ifBlank { header }
            )
        }.onFailure {
            Log.w(TAG, "Reverse geocode failed", it)
        }
    }

    private suspend fun fetchOpenMeteoWeather(lat: Double, lon: Double) = withContext(Dispatchers.IO) {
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
                val current = JSONObject(body).optJSONObject("current") ?: return@withContext
                val temp = if (current.has("temperature_2m")) current.optDouble("temperature_2m") else null
                val hum = if (current.has("relative_humidity_2m")) current.optInt("relative_humidity_2m") else null
                val wind = if (current.has("wind_speed_10m")) current.optDouble("wind_speed_10m") else null
                val pressHpa = if (current.has("surface_pressure")) current.optDouble("surface_pressure") else null
                _telemetry.value = _telemetry.value.copy(
                    temperatureC = temp?.takeIf { !it.isNaN() },
                    humidityPercent = hum,
                    windSpeedKmh = wind?.takeIf { !it.isNaN() },
                    // Prefer live hardware barometer if already reported
                    pressureInHg = _telemetry.value.pressureInHg
                        ?: pressHpa?.takeIf { !it.isNaN() && it > 300.0 }?.let { GpsTelemetryMath.hpaToInHg(it) }
                )
            }
        } catch (e: Exception) {
            Log.d(TAG, "Weather fetch skipped: ${e.message}")
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun fetchSatelliteTile(z: Int, y: Int, x: Int) = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val urlStr = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$y/$x"
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "DsCameraPro/1.0")
            }
            if (conn.responseCode in 200..299) {
                val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) {
                    _mapTileBitmap.value = bmp
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Map tile fetch skipped: ${e.message}")
        } finally {
            conn?.disconnect()
        }
    }
}
