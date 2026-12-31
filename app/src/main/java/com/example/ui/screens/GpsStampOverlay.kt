package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.camera.QrScanResult
import com.example.data.GpsStampSettings
import com.example.location.GpsTelemetryMath
import com.example.location.GpsTelemetrySnapshot
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.ProAmber
import com.example.ui.theme.RecordCrimson
import kotlin.math.cos
import kotlin.math.sin

private val ReferenceGlassFill = Color(0x72181A17)
private val TextDropShadow = Shadow(
    color = Color.Black.copy(alpha = 0.68f),
    offset = Offset(0f, 1.5f),
    blurRadius = 4f
)

@Composable
fun GpsMapStampLiveOverlay(
    settings: GpsStampSettings,
    telemetry: GpsTelemetrySnapshot,
    mapTile: Bitmap?,
    showFreeWatermarkBadge: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    if (!settings.enabled) return

    val clickModifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }

    if (settings.timestampOnlyMode) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ReferenceGlassFill,
            modifier = modifier
                .then(clickModifier)
                .testTag("gps_stamp_timestamp_overlay")
        ) {
            val ts = GpsTelemetryMath.formatGmtTimestamp(telemetry.updatedAtMs)
            Text(
                text = if (showFreeWatermarkBadge) "$ts  •  DS Camera Pro" else ts,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    shadow = TextDropShadow
                ),
                color = Color.White,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        return
    }

    // Soft translucent frosted glass card matching the exact reference layout (no border, no divider)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ReferenceGlassFill,
        modifier = modifier
            .fillMaxWidth()
            .then(clickModifier)
            .testTag("gps_stamp_live_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (settings.showMap) {
                    Box(
                        modifier = Modifier
                            .size(78.dp)
                            .clip(RoundedCornerShape(6.dp))
                    ) {
                        if (mapTile != null && !mapTile.isRecycled) {
                            Image(
                                bitmap = mapTile.asImageBitmap(),
                                contentDescription = "Live satellite map preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            // Clean satellite terrain fallback with subtle trees, rooftops, and roads
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawRect(Color(0xFF334139))
                                drawCircle(
                                    color = Color(0xFF243129),
                                    radius = size.width * 0.22f,
                                    center = Offset(size.width * 0.20f, size.height * 0.20f)
                                )
                                drawCircle(
                                    color = Color(0xFF243129),
                                    radius = size.width * 0.25f,
                                    center = Offset(size.width * 0.84f, size.height * 0.78f)
                                )
                                drawCircle(
                                    color = Color(0xFF243129),
                                    radius = size.width * 0.18f,
                                    center = Offset(size.width * 0.25f, size.height * 0.82f)
                                )
                                drawRect(
                                    color = Color(0xFF6B7268),
                                    topLeft = Offset(size.width * 0.48f, size.height * 0.28f),
                                    size = Size(size.width * 0.24f, size.height * 0.20f)
                                )
                                drawRect(
                                    color = Color(0xFF6B7268),
                                    topLeft = Offset(size.width * 0.18f, size.height * 0.48f),
                                    size = Size(size.width * 0.18f, size.height * 0.24f)
                                )
                                drawLine(
                                    color = Color(0xFF9CA397),
                                    start = Offset(size.width * 0.08f, size.height),
                                    end = Offset(size.width * 0.88f, 0f),
                                    strokeWidth = size.width * 0.045f
                                )
                                drawLine(
                                    color = Color(0xFF878F83),
                                    start = Offset(0f, size.height * 0.56f),
                                    end = Offset(size.width, size.height * 0.78f),
                                    strokeWidth = size.width * 0.03f
                                )
                            }
                        }

                        // Bold red teardrop map pin with dark inner circle centered on thumbnail
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f - size.height * 0.05f
                            val pinR = size.width * 0.125f
                            val tipY = cy + pinR * 1.95f
                            val pinPath = Path().apply {
                                moveTo(cx, tipY)
                                cubicTo(
                                    cx - pinR * 0.28f, cy + pinR * 1.1f,
                                    cx - pinR * 1.1f, cy + pinR * 0.45f,
                                    cx - pinR, cy
                                )
                                arcTo(
                                    rect = Rect(cx - pinR, cy - pinR, cx + pinR, cy + pinR),
                                    startAngleDegrees = 180f,
                                    sweepAngleDegrees = 180f,
                                    forceMoveTo = false
                                )
                                cubicTo(
                                    cx + pinR * 1.1f, cy + pinR * 0.45f,
                                    cx + pinR * 0.28f, cy + pinR * 1.1f,
                                    cx, tipY
                                )
                                close()
                            }
                            drawOval(
                                color = Color.Black.copy(alpha = 0.45f),
                                topLeft = Offset(cx - pinR * 0.48f, tipY - pinR * 0.16f),
                                size = Size(pinR * 0.96f, pinR * 0.36f)
                            )
                            drawPath(pinPath, color = Color(0xFFE53935))
                            drawCircle(
                                color = Color(0xFF8E1C1A),
                                radius = pinR * 0.36f,
                                center = Offset(cx, cy)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (settings.showAddress) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = telemetry.cityStateCountry,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.2.sp,
                                    lineHeight = 13.sp,
                                    shadow = TextDropShadow
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            // Mini colorful map-pin badge matching the reference
                            Canvas(modifier = Modifier.size(13.dp)) {
                                drawMiniMapPinBadge(
                                    cx = size.width / 2f,
                                    cy = size.height / 2f,
                                    r = size.minDimension * 0.48f
                                )
                            }
                        }
                        val shortCode = telemetry.shortPlusCodeDisplay
                        val addr = if (shortCode.isNotBlank() && !telemetry.streetAddress.contains(shortCode)) {
                            "$shortCode, ${telemetry.streetAddress}"
                        } else {
                            telemetry.streetAddress
                        }
                        Text(
                            text = addr,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.4.sp,
                                lineHeight = 11.5.sp,
                                fontWeight = FontWeight.Normal,
                                shadow = TextDropShadow
                            ),
                            color = Color.White.copy(alpha = 0.97f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (settings.showLatLong) {
                        Text(
                            text = telemetry.latLongLine,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Normal,
                                fontSize = 9.5.sp,
                                lineHeight = 12.sp,
                                shadow = TextDropShadow
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (settings.showDateTime) {
                        Text(
                            text = GpsTelemetryMath.formatGmtTimestamp(telemetry.updatedAtMs),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Normal,
                                fontSize = 9.3.sp,
                                lineHeight = 12.sp,
                                shadow = TextDropShadow
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (settings.showCustomNote && settings.customNoteText.isNotBlank()) {
                        Text(
                            text = settings.customNoteText.trim(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 8.8.sp,
                                shadow = TextDropShadow
                            ),
                            color = Color(0xFFE0F2FE),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (settings.showWeatherSensors) {
                Spacer(modifier = Modifier.height(10.dp))
                // Row 1: Sun Temp, Compass, Cloud+Wind, Magnet
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TelemetryCanvasItem(telemetry.tempFormatted, Modifier.weight(1f)) { drawSunIconCanvas() }
                    TelemetryCanvasItem(telemetry.compassFormatted, Modifier.weight(1f)) { drawCompassIconCanvas() }
                    TelemetryCanvasItem(telemetry.windFormatted, Modifier.weight(1f)) { drawWindIconCanvas() }
                    TelemetryCanvasItem(telemetry.magneticFormatted, Modifier.weight(1f)) { drawMagnetIconCanvas() }
                }
                Spacer(modifier = Modifier.height(7.dp))
                // Row 2: Droplet Humidity, Heart Pressure, Satellite Altitude, Target Accuracy
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TelemetryCanvasItem(telemetry.humidityFormatted, Modifier.weight(1f)) { drawDropletIconCanvas() }
                    TelemetryCanvasItem(telemetry.pressureFormatted, Modifier.weight(1f)) { drawPressureHeartIconCanvas() }
                    TelemetryCanvasItem(telemetry.altitudeFormatted, Modifier.weight(1f)) { drawSatelliteIconCanvas() }
                    TelemetryCanvasItem(telemetry.accuracyFormatted, Modifier.weight(1f)) { drawTargetIconCanvas() }
                }
            }

            if (showFreeWatermarkBadge) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "DS Camera Pro",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 7.5.sp,
                        fontWeight = FontWeight.Bold,
                        shadow = TextDropShadow
                    ),
                    color = Color.White.copy(alpha = 0.68f),
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
    }
}

@Composable
private fun TelemetryCanvasItem(
    value: String,
    modifier: Modifier = Modifier,
    drawIcon: DrawScope.() -> Unit
) {
    Row(
        modifier = modifier.padding(end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Canvas(
            modifier = Modifier.size(13.dp),
            onDraw = drawIcon
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.9.sp,
                fontWeight = FontWeight.Normal,
                shadow = TextDropShadow
            ),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun DrawScope.drawMiniMapPinBadge(cx: Float, cy: Float, r: Float) {
    val pin = Path().apply {
        moveTo(cx, cy + r * 1.0f)
        cubicTo(cx - r * 0.35f, cy + r * 0.35f, cx - r * 0.9f, cy, cx - r * 0.78f, cy - r * 0.3f)
        arcTo(Rect(cx - r * 0.78f, cy - r * 1.08f, cx + r * 0.78f, cy + r * 0.48f), 180f, 180f, false)
        cubicTo(cx + r * 0.9f, cy, cx + r * 0.35f, cy + r * 0.35f, cx, cy + r * 1.0f)
        close()
    }
    drawPath(pin, color = Color(0xFF34A853))
    // Top colorful facets cleanly layered inside pin outline
    drawCircle(color = Color(0xFFEA4335), radius = r * 0.56f, center = Offset(cx - r * 0.14f, cy - r * 0.52f))
    drawCircle(color = Color(0xFF4285F4), radius = r * 0.40f, center = Offset(cx + r * 0.30f, cy - r * 0.25f))
    drawCircle(color = Color(0xFFFBBC04), radius = r * 0.34f, center = Offset(cx - r * 0.30f, cy + r * 0.02f))
    drawCircle(color = Color.White, radius = r * 0.30f, center = Offset(cx, cy - r * 0.30f))
}

private fun DrawScope.drawSunIconCanvas() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.48f
    drawCircle(color = Color(0xFFFFC107), radius = r * 0.48f, center = Offset(cx, cy))
    for (i in 0 until 8) {
        val a = i * Math.PI / 4.0
        drawLine(
            color = Color(0xFFFFB300),
            start = Offset(cx + (cos(a) * r * 0.66f).toFloat(), cy + (sin(a) * r * 0.66f).toFloat()),
            end = Offset(cx + (cos(a) * r * 0.96f).toFloat(), cy + (sin(a) * r * 0.96f).toFloat()),
            strokeWidth = r * 0.18f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawCompassIconCanvas() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.48f
    drawCircle(color = Color(0xFFE67E22), radius = r * 0.92f, center = Offset(cx, cy))
    drawCircle(color = Color(0xFFFDEBD0), radius = r * 0.72f, center = Offset(cx, cy))
    val redNeedle = Path().apply {
        moveTo(cx + r * 0.40f, cy - r * 0.40f)
        lineTo(cx - r * 0.14f, cy - r * 0.14f)
        lineTo(cx + r * 0.14f, cy + r * 0.14f)
        close()
    }
    val grayNeedle = Path().apply {
        moveTo(cx - r * 0.40f, cy + r * 0.40f)
        lineTo(cx - r * 0.14f, cy - r * 0.14f)
        lineTo(cx + r * 0.14f, cy + r * 0.14f)
        close()
    }
    drawPath(redNeedle, color = Color(0xFFE53935))
    drawPath(grayNeedle, color = Color(0xFF64748B))
}

private fun DrawScope.drawWindIconCanvas() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.48f
    val cloudColor = Color(0xFFE0E7FF)
    drawCircle(color = cloudColor, radius = r * 0.42f, center = Offset(cx - r * 0.24f, cy - r * 0.12f))
    drawCircle(color = cloudColor, radius = r * 0.34f, center = Offset(cx + r * 0.20f, cy - r * 0.22f))
    drawRoundRect(
        color = cloudColor,
        topLeft = Offset(cx - r * 0.60f, cy - r * 0.12f),
        size = Size(r * 1.15f, r * 0.44f),
        cornerRadius = CornerRadius(r * 0.2f, r * 0.2f)
    )
    drawLine(
        color = Color(0xFF93C5FD),
        start = Offset(cx - r * 0.58f, cy + r * 0.56f),
        end = Offset(cx + r * 0.58f, cy + r * 0.56f),
        strokeWidth = r * 0.17f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color(0xFF93C5FD),
        start = Offset(cx - r * 0.42f, cy + r * 0.82f),
        end = Offset(cx + r * 0.30f, cy + r * 0.82f),
        strokeWidth = r * 0.17f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawMagnetIconCanvas() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.48f
    val pinkRed = Color(0xFFEC407A)
    drawArc(
        color = pinkRed,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(cx - r * 0.58f, cy - r * 0.60f),
        size = Size(r * 1.16f, r * 1.16f),
        style = Stroke(width = r * 0.42f)
    )
    drawRect(
        color = pinkRed,
        topLeft = Offset(cx - r * 0.79f, cy - r * 0.02f),
        size = Size(r * 0.42f, r * 0.52f)
    )
    drawRect(
        color = pinkRed,
        topLeft = Offset(cx + r * 0.37f, cy - r * 0.02f),
        size = Size(r * 0.42f, r * 0.52f)
    )
    drawRect(
        color = Color(0xFFE2E8F0),
        topLeft = Offset(cx - r * 0.79f, cy + r * 0.46f),
        size = Size(r * 0.42f, r * 0.32f)
    )
    drawRect(
        color = Color(0xFFE2E8F0),
        topLeft = Offset(cx + r * 0.37f, cy + r * 0.46f),
        size = Size(r * 0.42f, r * 0.32f)
    )
}

private fun DrawScope.drawDropletIconCanvas() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.48f
    val path = Path().apply {
        moveTo(cx, cy - r * 0.90f)
        cubicTo(cx + r * 0.90f, cy - r * 0.04f, cx + r * 0.80f, cy + r * 0.86f, cx, cy + r * 0.90f)
        cubicTo(cx - r * 0.80f, cy + r * 0.86f, cx - r * 0.90f, cy - r * 0.04f, cx, cy - r * 0.90f)
        close()
    }
    drawPath(path, color = Color(0xFF38BDF8))
    drawCircle(
        color = Color.White.copy(alpha = 0.52f),
        radius = r * 0.16f,
        center = Offset(cx - r * 0.22f, cy + r * 0.24f)
    )
}

private fun DrawScope.drawPressureHeartIconCanvas() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.48f
    val heart = Path().apply {
        moveTo(cx, cy + r * 0.88f)
        cubicTo(cx - r * 1.12f, cy + r * 0.14f, cx - r * 0.98f, cy - r * 0.86f, cx, cy - r * 0.30f)
        cubicTo(cx + r * 0.98f, cy - r * 0.86f, cx + r * 1.12f, cy + r * 0.14f, cx, cy + r * 0.88f)
        close()
    }
    drawPath(heart, color = Color(0xFFF43F5E))
}

private fun DrawScope.drawSatelliteIconCanvas() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.48f
    drawArc(
        color = Color(0xFFE2E8F0),
        startAngle = 45f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(cx - r * 0.72f, cy - r * 0.72f),
        size = Size(r * 1.24f, r * 1.24f)
    )
    drawLine(
        color = Color.White,
        start = Offset(cx - r * 0.10f, cy - r * 0.10f),
        end = Offset(cx + r * 0.50f, cy - r * 0.50f),
        strokeWidth = r * 0.18f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color.White,
        start = Offset(cx - r * 0.22f, cy + r * 0.35f),
        end = Offset(cx - r * 0.50f, cy + r * 0.84f),
        strokeWidth = r * 0.18f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color.White,
        start = Offset(cx + r * 0.02f, cy + r * 0.35f),
        end = Offset(cx + r * 0.25f, cy + r * 0.84f),
        strokeWidth = r * 0.18f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawTargetIconCanvas() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = size.minDimension * 0.48f
    drawCircle(color = Color(0xFFEF4444), radius = r * 0.90f, center = Offset(cx, cy))
    drawCircle(color = Color.White, radius = r * 0.60f, center = Offset(cx, cy))
    drawCircle(color = Color(0xFFEF4444), radius = r * 0.30f, center = Offset(cx, cy))
    drawLine(
        color = Color(0xFF38BDF8),
        start = Offset(cx, cy),
        end = Offset(cx + r * 0.86f, cy - r * 0.86f),
        strokeWidth = r * 0.18f,
        cap = StrokeCap.Round
    )
}

@Composable
fun ManualGpsLocationDialog(
    initialTelemetry: GpsTelemetrySnapshot,
    onDismiss: () -> Unit,
    onUseLiveGps: () -> Unit,
    onApplyManual: (
        latitude: Double,
        longitude: Double,
        locationName: String,
        streetAddress: String
    ) -> Unit
) {
    var latText by remember {
        mutableStateOf(
            if (initialTelemetry.hasLocationFix) String.format(java.util.Locale.US, "%.6f", initialTelemetry.latitude) else ""
        )
    }
    var lonText by remember {
        mutableStateOf(
            if (initialTelemetry.hasLocationFix) String.format(java.util.Locale.US, "%.6f", initialTelemetry.longitude) else ""
        )
    }
    var locationName by remember {
        mutableStateOf(
            if (initialTelemetry.cityStateCountry.startsWith("Locating") ||
                initialTelemetry.cityStateCountry.startsWith("Resolving")
            ) "" else initialTelemetry.cityStateCountry
        )
    }
    var streetAddress by remember {
        mutableStateOf(
            if (initialTelemetry.streetAddress.startsWith("Tap GPS Edit") ||
                initialTelemetry.streetAddress.startsWith("Fetching")
            ) "" else initialTelemetry.streetAddress
        )
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GpsFixed, contentDescription = null, tint = EmeraldActive)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Set GPS Location & Name", style = MaterialTheme.typography.titleMedium)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Enter Latitude & Longitude with a custom location name to stamp live photos. Leave address blank to auto-fetch it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = {
                            latText = it
                            errorMsg = null
                        },
                        label = { Text("Latitude") },
                        placeholder = { Text("26.903") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_gps_lat_input")
                    )
                    OutlinedTextField(
                        value = lonText,
                        onValueChange = {
                            lonText = it
                            errorMsg = null
                        },
                        label = { Text("Longitude") },
                        placeholder = { Text("83.982") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_gps_lon_input")
                    )
                }
                OutlinedTextField(
                    value = locationName,
                    onValueChange = { locationName = it },
                    label = { Text("Location Name") },
                    placeholder = { Text("Padrauna, Uttar Pradesh, India") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_gps_name_input")
                )
                OutlinedTextField(
                    value = streetAddress,
                    onValueChange = { streetAddress = it },
                    label = { Text("Full Address (optional)") },
                    placeholder = { Text("Auto-filled from GPS coordinates") },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_gps_address_input")
                )
                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = RecordCrimson
                    )
                }
                TextButton(
                    onClick = {
                        onUseLiveGps()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("manual_gps_use_live_button")
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Use Current Live GPS")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lat = latText.trim().toDoubleOrNull()
                    val lon = lonText.trim().toDoubleOrNull()
                    when {
                        lat == null || lat !in -90.0..90.0 -> {
                            errorMsg = "Please enter a valid Latitude (-90 to 90)."
                        }
                        lon == null || lon !in -180.0..180.0 -> {
                            errorMsg = "Please enter a valid Longitude (-180 to 180)."
                        }
                        else -> {
                            onApplyManual(lat, lon, locationName.trim(), streetAddress.trim())
                            onDismiss()
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldActive,
                    contentColor = ObsidianBlack
                ),
                modifier = Modifier.testTag("manual_gps_apply_button")
            ) {
                Text("Apply Stamp", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun CustomWatermarkLiveBadge(
    text: String,
    modifier: Modifier = Modifier
) {
    if (text.isBlank()) return
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0xAA0A0C12),
        border = BorderStroke(1.dp, ProAmber.copy(alpha = 0.55f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(14.dp)
                    .background(ProAmber, RoundedCornerShape(2.dp))
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = text.trim(),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun QrScanResultBanner(
    result: QrScanResult,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isWebUrl = result.text.startsWith("https://", ignoreCase = true) ||
        result.text.startsWith("http://", ignoreCase = true)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianBlack.copy(alpha = 0.90f),
        border = BorderStroke(1.2.dp, OpticalCyan),
        modifier = modifier
            .fillMaxWidth()
            .testTag("qr_result_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = OpticalCyan, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.formatLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = OpticalCyan
                )
                Text(
                    text = result.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isWebUrl) {
                IconButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(result.text)))
                        }
                    }
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = "Open link", tint = EmeraldActive)
                }
            }
            IconButton(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Scanned Code", result.text))
                }
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy result", tint = ProAmber)
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Dismiss scan", tint = RecordCrimson)
            }
        }
    }
}
