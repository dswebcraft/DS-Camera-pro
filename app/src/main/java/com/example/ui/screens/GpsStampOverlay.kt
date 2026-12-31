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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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

@Composable
fun GpsMapStampLiveOverlay(
    settings: GpsStampSettings,
    telemetry: GpsTelemetrySnapshot,
    mapTile: Bitmap?,
    showFreeWatermarkBadge: Boolean,
    modifier: Modifier = Modifier
) {
    if (!settings.enabled) return

    if (settings.timestampOnlyMode) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color(0xCC0A0D14),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
            modifier = modifier
        ) {
            val ts = GpsTelemetryMath.formatGmtTimestamp(telemetry.updatedAtMs)
            Text(
                text = if (showFreeWatermarkBadge) "$ts  •  DS Camera Pro" else ts,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                ),
                color = Color.White,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
        return
    }

    // Exact dark rounded glass card anchored at bottom of viewfinder
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xCC0B0E16),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (settings.showMap) {
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    ) {
                        if (mapTile != null && !mapTile.isRecycled) {
                            Image(
                                bitmap = mapTile.asImageBitmap(),
                                contentDescription = "Live satellite map preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            // Crisp dark satellite terrain fallback with road lines
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawRect(Color(0xFF1B2A32))
                                drawRect(
                                    color = Color(0xFF243A3A),
                                    topLeft = Offset(size.width * 0.08f, size.height * 0.12f),
                                    size = androidx.compose.ui.geometry.Size(size.width * 0.36f, size.height * 0.34f)
                                )
                                drawRect(
                                    color = Color(0xFF243A3A),
                                    topLeft = Offset(size.width * 0.54f, size.height * 0.52f),
                                    size = androidx.compose.ui.geometry.Size(size.width * 0.38f, size.height * 0.36f)
                                )
                                drawLine(
                                    Color(0xFF64748B),
                                    Offset(0f, size.height * 0.42f),
                                    Offset(size.width, size.height * 0.65f),
                                    2.5f
                                )
                                drawLine(
                                    Color(0xFFCBD5E1),
                                    Offset(0f, size.height * 0.88f),
                                    Offset(size.width, size.height * 0.25f),
                                    3f
                                )
                            }
                        }
                        // Bright red location pin marker
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = "Current GPS location pin",
                            tint = Color(0xFFEF4444),
                            modifier = Modifier
                                .size(24.dp)
                                .align(Alignment.Center)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    if (settings.showAddress) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = telemetry.cityStateCountry,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (showFreeWatermarkBadge) {
                                Text(
                                    text = "DS PRO",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                    color = ProAmber.copy(alpha = 0.85f)
                                )
                            }
                        }
                        val addr = if (telemetry.plusCode.isNotBlank()) {
                            "${telemetry.plusCode}, ${telemetry.streetAddress}"
                        } else {
                            telemetry.streetAddress
                        }
                        Text(
                            text = addr,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                            color = Color(0xFFE2E8F0),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (settings.showLatLong) {
                        Text(
                            text = telemetry.latLongLine,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.2.sp
                            ),
                            color = ProAmber,
                            maxLines = 1
                        )
                    }
                    if (settings.showDateTime) {
                        Text(
                            text = GpsTelemetryMath.formatGmtTimestamp(telemetry.updatedAtMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.8.sp),
                            color = Color(0xFFCBD5E1),
                            maxLines = 1
                        )
                    }
                    if (settings.showCustomNote && settings.customNoteText.isNotBlank()) {
                        Text(
                            text = settings.customNoteText.trim(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 9.sp),
                            color = OpticalCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (settings.showWeatherSensors) {
                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.18f), thickness = 0.75.dp)
                Spacer(modifier = Modifier.height(5.dp))

                // Row 1: Temperature (°C), Compass heading, Wind speed, Magnetic field (µT)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TelemetryMiniItem(Icons.Rounded.Thermostat, telemetry.tempFormatted, Color(0xFFFF9F43), Modifier.weight(1f))
                    TelemetryMiniItem(Icons.Rounded.Explore, telemetry.compassFormatted, OpticalCyan, Modifier.weight(1f))
                    TelemetryMiniItem(Icons.Rounded.Air, telemetry.windFormatted, Color(0xFFA5F3FC), Modifier.weight(1f))
                    TelemetryMiniItem(Icons.Rounded.TrackChanges, telemetry.magneticFormatted, Color(0xFFC084FC), Modifier.weight(1f))
                }
                Spacer(modifier = Modifier.height(3.dp))
                // Row 2: Humidity (%), Barometric pressure (inHg), Altitude (m), GPS accuracy (m)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TelemetryMiniItem(Icons.Rounded.WaterDrop, telemetry.humidityFormatted, Color(0xFF60A5FA), Modifier.weight(1f))
                    TelemetryMiniItem(Icons.Rounded.Speed, telemetry.pressureFormatted, EmeraldActive, Modifier.weight(1f))
                    TelemetryMiniItem(Icons.Rounded.Terrain, telemetry.altitudeFormatted, ProAmber, Modifier.weight(1f))
                    TelemetryMiniItem(Icons.Rounded.GpsFixed, telemetry.accuracyFormatted, Color(0xFFF87171), Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun TelemetryMiniItem(
    icon: ImageVector,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.4.sp, fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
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
