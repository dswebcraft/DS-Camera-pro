package com.example.location

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

data class GpsTelemetrySnapshot(
    val hasLocationFix: Boolean = false,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val cityStateCountry: String = "Locating GPS…",
    val plusCode: String = "",
    val streetAddress: String = "Enable Location permission for exact address",
    val altitudeMeters: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val compassHeadingDeg: Float = 0f,
    val magneticFieldUt: Float = 0f,
    val temperatureC: Double? = null,
    val windSpeedKmh: Double? = null,
    val humidityPercent: Int? = null,
    val pressureInHg: Double? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val latLongLine: String
        get() = if (hasLocationFix) {
            String.format(Locale.US, "Lat: %.3f°  Long: %.3f°", latitude, longitude)
        } else {
            "Lat: --.---°  Long: --.---°"
        }

    val compassFormatted: String
        get() = GpsTelemetryMath.formatCompass(compassHeadingDeg)

    val tempFormatted: String
        get() = temperatureC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "--°C"

    val windFormatted: String
        get() = windSpeedKmh?.let { String.format(Locale.US, "%.1f km/h", it) } ?: "-- km/h"

    val magneticFormatted: String
        get() = if (magneticFieldUt > 0.1f) {
            String.format(Locale.US, "%.1f µT", magneticFieldUt)
        } else "-- µT"

    val humidityFormatted: String
        get() = humidityPercent?.let { "$it%" } ?: "--%"

    val pressureFormatted: String
        get() = pressureInHg?.let { String.format(Locale.US, "%.2f inHg", it) } ?: "-- inHg"

    val altitudeFormatted: String
        get() = if (hasLocationFix) String.format(Locale.US, "%.0f m", altitudeMeters) else "-- m"

    val accuracyFormatted: String
        get() = if (hasLocationFix && accuracyMeters > 0f) {
            String.format(Locale.US, "±%.0f m", accuracyMeters)
        } else "-- m"
}

object GpsTelemetryMath {
    private const val OLC_ALPHABET = "23456789CFGHJMPQRVWX"
    private val PAIR_RESOLUTIONS = doubleArrayOf(20.0, 1.0, 0.05, 0.0025, 0.000125)

    fun compassCardinal(degrees: Float): String {
        val normalized = ((degrees % 360f) + 360f) % 360f
        val directions = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((normalized + 22.5f) / 45f).toInt()) % 8
        return directions[idx]
    }

    fun formatCompass(degrees: Float): String {
        val normalized = ((degrees % 360f) + 360f) % 360f
        val rounded = normalized.toInt() % 360
        return "$rounded° ${compassCardinal(normalized)}"
    }

    fun hpaToInHg(hpa: Double): Double = hpa * 0.029529983071445

    fun formatGmtTimestamp(
        epochMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val fmt = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.US).apply {
            this.timeZone = timeZone
        }
        val offsetMs = timeZone.getOffset(epochMillis)
        val sign = if (offsetMs >= 0) "+" else "-"
        val absMinutes = kotlin.math.abs(offsetMs) / 60_000
        val hh = absMinutes / 60
        val mm = absMinutes % 60
        val tzString = String.format(Locale.US, "GMT%s%02d%02d", sign, hh, mm)
        return "${fmt.format(Date(epochMillis))} $tzString"
    }

    /**
     * Pure-Kotlin Open Location Code (Plus Code) 10-character encoder (e.g. 7MRQJX3J+6V).
     */
    fun encodePlusCode(latitude: Double, longitude: Double): String {
        val lat = latitude.coerceIn(-89.9999, 89.9999) + 90.0
        var lon = longitude
        while (lon < -180.0) lon += 360.0
        while (lon >= 180.0) lon -= 360.0
        val adjLon = lon + 180.0

        val sb = StringBuilder()
        var remLat = lat
        var remLon = adjLon
        for (i in PAIR_RESOLUTIONS.indices) {
            val res = PAIR_RESOLUTIONS[i]
            val latDigit = floor(remLat / res).toInt().coerceIn(0, 19)
            val lonDigit = floor(remLon / res).toInt().coerceIn(0, 19)
            remLat -= latDigit * res
            remLon -= lonDigit * res
            sb.append(OLC_ALPHABET[latDigit])
            sb.append(OLC_ALPHABET[lonDigit])
            if (i == 3) sb.append('+')
        }
        return sb.toString()
    }

    fun latLonToTileXY(latitude: Double, longitude: Double, zoom: Int): Pair<Int, Int> {
        val n = 2.0.pow(zoom)
        val clampedLat = latitude.coerceIn(-85.05112878, 85.05112878)
        val x = floor(((longitude + 180.0) / 360.0) * n).toInt().coerceIn(0, n.toInt() - 1)
        val latRad = clampedLat * PI / 180.0
        val y = floor((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt()
            .coerceIn(0, n.toInt() - 1)
        return x to y
    }
}
