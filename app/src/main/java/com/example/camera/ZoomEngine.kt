package com.example.camera

import kotlin.math.abs

enum class ZoomKind(val badgeLabel: String) {
    OPTICAL("OPTICAL"),
    IN_SENSOR_HYBRID("HYBRID CROP"),
    DIGITAL_AI("AI SUPER-RES")
}

data class ZoomPreset(
    val factor: Float,
    val label: String,
    val kind: ZoomKind,
    val isHardwareSupported: Boolean
)

data class ZoomTelemetry(
    val requestedZoom: Float,
    val hardwareZoomRatio: Float,
    val softwareCropScale: Float,
    val kind: ZoomKind,
    val activeLensLabel: String,
    val equivalentMm: Int
)

object ZoomEngine {
    val ALL_PRESETS = listOf(0.5f, 1f, 2f, 3f, 4f, 5f, 8f, 10f, 20f, 30f, 50f, 100f)

    fun buildPresets(
        minHardwareZoom: Float,
        maxHardwareZoom: Float,
        report: DeviceCameraReport,
        isFrontCamera: Boolean
    ): List<ZoomPreset> {
        if (isFrontCamera) {
            return listOf(
                ZoomPreset(1f, "1×", ZoomKind.OPTICAL, true),
                ZoomPreset(2f, "2×", ZoomKind.DIGITAL_AI, maxHardwareZoom >= 2f)
            )
        }
        val mainEq = report.rearPrimary?.equivalent35mm ?: 24
        val opticalFactors = report.rearPhysicalLenses.map {
            (it.equivalent35mm.toFloat() / mainEq.toFloat())
        }

        return ALL_PRESETS.mapNotNull { factor ->
            if (factor < minHardwareZoom && !report.hasUltraWide) return@mapNotNull null
            val matchesOptical = opticalFactors.any { abs(it - factor) < 0.22f }
            val kind = when {
                factor == 1f -> ZoomKind.OPTICAL
                factor < 1f && (report.hasUltraWide || minHardwareZoom <= 0.65f) -> ZoomKind.OPTICAL
                matchesOptical -> ZoomKind.OPTICAL
                factor <= 2.2f && (report.rearPrimary?.maxMegapixels ?: 12f) >= 24f -> ZoomKind.IN_SENSOR_HYBRID
                factor <= maxHardwareZoom -> ZoomKind.DIGITAL_AI
                else -> ZoomKind.DIGITAL_AI
            }
            val label = if (factor < 1f) String.format("%.1f×", factor) else "${factor.toInt()}×"
            ZoomPreset(
                factor = factor,
                label = label,
                kind = kind,
                isHardwareSupported = factor <= maxHardwareZoom || factor <= 100f
            )
        }
    }

    fun resolveTelemetry(
        requestedZoom: Float,
        minHardwareZoom: Float,
        maxHardwareZoom: Float,
        report: DeviceCameraReport,
        isFrontCamera: Boolean
    ): ZoomTelemetry {
        val clampedRequested = requestedZoom.coerceIn(minHardwareZoom, 100f)
        val hwZoom = clampedRequested.coerceIn(minHardwareZoom, maxHardwareZoom.coerceAtLeast(1f))
        val softwareScale = if (clampedRequested > hwZoom && hwZoom > 0f) {
            (clampedRequested / hwZoom).coerceAtLeast(1f)
        } else {
            1f
        }

        if (isFrontCamera) {
            return ZoomTelemetry(
                requestedZoom = clampedRequested,
                hardwareZoomRatio = hwZoom,
                softwareCropScale = softwareScale,
                kind = if (clampedRequested <= 1.05f) ZoomKind.OPTICAL else ZoomKind.DIGITAL_AI,
                activeLensLabel = "Front",
                equivalentMm = (24 * clampedRequested).toInt()
            )
        }

        val mainEq = report.rearPrimary?.equivalent35mm ?: 24
        val opticalFactors = report.rearPhysicalLenses.map {
            (it.equivalent35mm.toFloat() / mainEq.toFloat()) to it.role.label
        }
        val opticalMatch = opticalFactors.firstOrNull { abs(it.first - clampedRequested) < 0.22f }

        val kind = when {
            abs(clampedRequested - 1f) < 0.08f -> ZoomKind.OPTICAL
            clampedRequested < 0.9f && minHardwareZoom <= 0.7f -> ZoomKind.OPTICAL
            opticalMatch != null -> ZoomKind.OPTICAL
            clampedRequested <= 2.2f && (report.rearPrimary?.maxMegapixels ?: 12f) >= 24f -> ZoomKind.IN_SENSOR_HYBRID
            else -> ZoomKind.DIGITAL_AI
        }

        val lensLabel = when {
            clampedRequested < 0.9f && report.hasUltraWide -> "Ultra-Wide"
            opticalMatch != null -> opticalMatch.second
            clampedRequested >= 2.8f && report.hasTelephoto -> "Telephoto"
            else -> "Main Wide"
        }

        return ZoomTelemetry(
            requestedZoom = clampedRequested,
            hardwareZoomRatio = hwZoom,
            softwareCropScale = softwareScale,
            kind = kind,
            activeLensLabel = lensLabel,
            equivalentMm = (mainEq * clampedRequested).toInt()
        )
    }
}
