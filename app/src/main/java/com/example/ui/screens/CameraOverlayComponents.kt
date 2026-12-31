package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.LiveTelemetryResult
import com.example.camera.DeviceCameraReport
import com.example.camera.NormalizedFaceBox
import com.example.camera.OrientationState
import com.example.camera.ProManualState
import com.example.camera.WhiteBalanceMode
import com.example.camera.ZoomKind
import com.example.camera.ZoomPreset
import com.example.camera.ZoomTelemetry
import com.example.data.CameraMode
import com.example.data.CameraSettings
import com.example.data.GridMode
import com.example.data.PhotoResolutionTier
import com.example.data.PortraitLightingMode
import com.example.data.SlowMotionPreset
import com.example.data.VideoFps
import com.example.data.VideoResolution
import com.example.data.VideoStabilizationMode
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.NightIndigo
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.ProAmber
import com.example.ui.theme.RecordCrimson
import com.example.ui.theme.TitaniumBorder
import com.example.ui.theme.TitaniumSurface
import com.example.ui.theme.TitaniumTextSecondary
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun ViewfinderGridOverlay(gridMode: GridMode, modifier: Modifier = Modifier) {
    if (gridMode == GridMode.OFF) return
    Canvas(modifier = modifier.fillMaxSize()) {
        val stroke = 1.dp.toPx()
        val lineColor = Color.White.copy(alpha = 0.28f)
        when (gridMode) {
            GridMode.THIRDS -> {
                val w3 = size.width / 3f
                val h3 = size.height / 3f
                drawLine(lineColor, Offset(w3, 0f), Offset(w3, size.height), stroke)
                drawLine(lineColor, Offset(w3 * 2f, 0f), Offset(w3 * 2f, size.height), stroke)
                drawLine(lineColor, Offset(0f, h3), Offset(size.width, h3), stroke)
                drawLine(lineColor, Offset(0f, h3 * 2f), Offset(size.width, h3 * 2f), stroke)
            }
            GridMode.GOLDEN -> {
                val x1 = size.width * 0.382f
                val x2 = size.width * 0.618f
                val y1 = size.height * 0.382f
                val y2 = size.height * 0.618f
                drawLine(lineColor, Offset(x1, 0f), Offset(x1, size.height), stroke)
                drawLine(lineColor, Offset(x2, 0f), Offset(x2, size.height), stroke)
                drawLine(lineColor, Offset(0f, y1), Offset(size.width, y1), stroke)
                drawLine(lineColor, Offset(0f, y2), Offset(size.width, y2), stroke)
            }
            GridMode.CROSSHAIR -> {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val arm = 24.dp.toPx()
                drawLine(lineColor, Offset(cx - arm, cy), Offset(cx + arm, cy), 1.5.dp.toPx())
                drawLine(lineColor, Offset(cx, cy - arm), Offset(cx, cy + arm), 1.5.dp.toPx())
                drawCircle(lineColor, radius = 16.dp.toPx(), center = Offset(cx, cy), style = Stroke(stroke))
            }
            GridMode.OFF -> Unit
        }
    }
}

@Composable
fun HorizonLevelOverlay(
    orientation: OrientationState,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled) return
    val angleRad = Math.toRadians(orientation.rollDegrees.toDouble())
    val color = if (orientation.isLevel) EmeraldActive else Color.White.copy(alpha = 0.72f)
    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val halfLen = 54.dp.toPx()
        val dx = (cos(angleRad) * halfLen).toFloat()
        val dy = (sin(angleRad) * halfLen).toFloat()
        drawLine(
            color = color,
            start = Offset(cx - dx, cy - dy),
            end = Offset(cx + dx, cy + dy),
            strokeWidth = if (orientation.isLevel) 2.5.dp.toPx() else 1.5.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = color,
            radius = 3.dp.toPx(),
            center = Offset(cx, cy)
        )
    }
}

@Composable
fun FocusPeakingAndZebraOverlay(
    telemetry: LiveTelemetryResult?,
    showPeaking: Boolean,
    showZebra: Boolean,
    modifier: Modifier = Modifier
) {
    if (telemetry == null || (!showPeaking && !showZebra)) return
    Canvas(modifier = modifier.fillMaxSize()) {
        if (showPeaking) {
            telemetry.peakingPoints.forEach { (nx, ny) ->
                drawCircle(
                    color = OpticalCyan.copy(alpha = 0.75f),
                    radius = 2.5.dp.toPx(),
                    center = Offset(nx * size.width, ny * size.height)
                )
            }
        }
        if (showZebra) {
            telemetry.zebraPoints.forEach { (nx, ny) ->
                val px = nx * size.width
                val py = ny * size.height
                drawLine(
                    color = RecordCrimson.copy(alpha = 0.75f),
                    start = Offset(px - 4.dp.toPx(), py - 4.dp.toPx()),
                    end = Offset(px + 4.dp.toPx(), py + 4.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )
            }
        }
    }
}

@Composable
fun LiveHistogramCard(
    telemetry: LiveTelemetryResult?,
    modifier: Modifier = Modifier
) {
    val luma = telemetry?.lumaHistogram ?: List(32) { 0.1f }
    val red = telemetry?.redHistogram ?: List(32) { 0.05f }
    val blue = telemetry?.blueHistogram ?: List(32) { 0.05f }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianBlack.copy(alpha = 0.68f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = modifier
            .width(136.dp)
            .height(62.dp)
    ) {
        Column(modifier = Modifier.padding(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("HIST", style = MaterialTheme.typography.labelSmall, color = ProAmber)
                val clipPct = telemetry?.highlightClipPercent ?: 0f
                Text(
                    text = if (clipPct > 3f) "CLIP ${clipPct.roundToInt()}%" else "DR OK",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (clipPct > 3f) RecordCrimson else EmeraldActive
                )
            }
            Spacer(modifier = Modifier.height(3.dp))
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val step = w / (luma.size - 1).coerceAtLeast(1)

                fun drawChannel(values: List<Float>, color: Color, fillAlpha: Float) {
                    val path = Path()
                    path.moveTo(0f, h)
                    values.forEachIndexed { idx, v ->
                        val x = idx * step
                        val y = h - (v.coerceIn(0f, 1f) * h)
                        path.lineTo(x, y)
                    }
                    path.lineTo(w, h)
                    path.close()
                    drawPath(path, color.copy(alpha = fillAlpha))
                }

                drawChannel(red, RecordCrimson, 0.25f)
                drawChannel(blue, OpticalCyan, 0.25f)
                drawChannel(luma, Color.White, 0.45f)
            }
        }
    }
}

@Composable
fun ZoomControlStrip(
    currentZoom: Float,
    presets: List<ZoomPreset>,
    telemetry: ZoomTelemetry?,
    onSelectZoom: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var expandedExtremeBar by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedVisibility(visible = expandedExtremeBar) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianBlack.copy(alpha = 0.80f),
                border = BorderStroke(1.dp, TitaniumBorder),
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val badgeColor = when (telemetry?.kind) {
                            ZoomKind.OPTICAL -> EmeraldActive
                            ZoomKind.IN_SENSOR_HYBRID -> OpticalCyan
                            else -> ProAmber
                        }
                        Text(
                            text = "${telemetry?.activeLensLabel ?: "Main"} • ${telemetry?.equivalentMm ?: 24}mm",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = badgeColor.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = telemetry?.kind?.badgeLabel ?: "OPTICAL",
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { preset ->
                            val selected = kotlin.math.abs(currentZoom - preset.factor) < 0.12f
                            Surface(
                                shape = CircleShape,
                                color = if (selected) ProAmber else TitaniumSurface,
                                modifier = Modifier
                                    .clickable { onSelectZoom(preset.factor) }
                                    .testTag("zoom_preset_${preset.label}")
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) ObsidianBlack else Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Primary iPhone-style compact zoom pill bar
        val primaryFactors = remember(presets) {
            val quick = presets.filter { it.factor in listOf(0.5f, 1f, 2f, 3f, 5f, 10f) }
            if (quick.isNotEmpty()) quick.take(5) else presets.take(4)
        }

        Surface(
            shape = RoundedCornerShape(28.dp),
            color = ObsidianBlack.copy(alpha = 0.62f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                primaryFactors.forEach { preset ->
                    val isSelected = kotlin.math.abs(currentZoom - preset.factor) < 0.15f
                    val bg by animateColorAsState(
                        if (isSelected) Color.White.copy(alpha = 0.22f) else Color.Transparent,
                        label = "zoomPillBg"
                    )
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(bg)
                            .clickable { onSelectZoom(preset.factor) }
                            .testTag("quick_zoom_${preset.label}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isSelected) {
                                if (currentZoom < 1f) String.format(Locale.US, "%.1f×", currentZoom)
                                else "${currentZoom.roundToInt()}×"
                            } else {
                                preset.label.replace("×", "")
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (isSelected) ProAmber else Color.White
                        )
                    }
                }

                // 100x Super-Res drawer toggle button
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (expandedExtremeBar) ProAmber else TitaniumSurface.copy(alpha = 0.85f))
                        .clickable { expandedExtremeBar = !expandedExtremeBar }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("toggle_100x_zoom_drawer"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (expandedExtremeBar) "Hide" else "100×",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (expandedExtremeBar) ObsidianBlack else ProAmber
                    )
                }
            }
        }
    }
}

@Composable
fun ProManualControlDeck(
    proState: ProManualState,
    report: DeviceCameraReport?,
    settings: CameraSettings,
    onUpdatePro: ((ProManualState) -> ProManualState) -> Unit,
    onUpdateSettings: ((CameraSettings) -> CameraSettings) -> Unit,
    onSelectLensZoom: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0: ISO, 1: Shutter, 2: EV, 3: Focus, 4: WB, 5: Tools
    val isoRange = report?.rearPrimary?.isoRange
    val minIso = isoRange?.lower ?: 50
    val maxIso = (isoRange?.upper ?: 3200).coerceAtMost(12800)

    val shutterOptionsNs = listOf(
        125_000L to "1/8000",
        250_000L to "1/4000",
        1_000_000L to "1/1000",
        4_000_000L to "1/250",
        8_333_333L to "1/120",
        16_666_666L to "1/60",
        33_333_333L to "1/30",
        100_000_000L to "1/10",
        500_000_000L to "1/2",
        1_000_000_000L to "1s"
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ObsidianBlack.copy(alpha = 0.82f),
        border = BorderStroke(1.dp, TitaniumBorder),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tabs = listOf(
                    0 to "ISO ${if (proState.isManualExposure) proState.iso else "AUTO"}",
                    1 to "S ${if (proState.isManualExposure) (shutterOptionsNs.minByOrNull { kotlin.math.abs(it.first - proState.shutterSpeedNs) }?.second ?: "1/60") else "AUTO"}",
                    2 to "EV ${if (proState.evIndex >= 0) "+${proState.evIndex}" else "${proState.evIndex}"}",
                    3 to "MF ${if (proState.isManualFocus) "${(proState.focusDistanceNormalized * 100).roundToInt()}%" else "AF"}",
                    4 to if (proState.whiteBalanceMode == WhiteBalanceMode.KELVIN) "${proState.kelvinTemp}K" else proState.whiteBalanceMode.label,
                    5 to "TOOLS"
                )
                tabs.forEach { (idx, label) ->
                    val active = selectedTab == idx
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) ProAmber else TitaniumSurface,
                        modifier = Modifier
                            .clickable { selectedTab = idx }
                            .testTag("pro_tab_$idx")
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) ObsidianBlack else Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            when (selectedTab) {
                0 -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ProToggleChip("AUTO", !proState.isManualExposure) {
                            onUpdatePro { it.copy(isManualExposure = false) }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Slider(
                            value = proState.iso.toFloat().coerceIn(minIso.toFloat(), maxIso.toFloat()),
                            onValueChange = { v ->
                                onUpdatePro { it.copy(isManualExposure = true, iso = v.roundToInt()) }
                            },
                            valueRange = minIso.toFloat()..maxIso.toFloat(),
                            colors = SliderDefaults.colors(thumbColor = ProAmber, activeTrackColor = ProAmber),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                1 -> {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProToggleChip("AUTO", !proState.isManualExposure) {
                            onUpdatePro { it.copy(isManualExposure = false) }
                        }
                        shutterOptionsNs.forEach { (ns, label) ->
                            val selected = proState.isManualExposure && proState.shutterSpeedNs == ns
                            ProToggleChip(label, selected) {
                                onUpdatePro { it.copy(isManualExposure = true, shutterSpeedNs = ns) }
                            }
                        }
                    }
                }
                2 -> {
                    val evMin = report?.rearPrimary?.evRange?.lower ?: -12
                    val evMax = report?.rearPrimary?.evRange?.upper ?: 12
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("EV", style = MaterialTheme.typography.labelMedium, color = ProAmber)
                        Spacer(modifier = Modifier.width(8.dp))
                        Slider(
                            value = proState.evIndex.toFloat().coerceIn(evMin.toFloat(), evMax.toFloat()),
                            onValueChange = { v ->
                                onUpdatePro { it.copy(isManualExposure = false, evIndex = v.roundToInt()) }
                            },
                            valueRange = evMin.toFloat()..evMax.toFloat(),
                            colors = SliderDefaults.colors(thumbColor = ProAmber, activeTrackColor = ProAmber),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                3 -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ProToggleChip("AF", !proState.isManualFocus) {
                            onUpdatePro { it.copy(isManualFocus = false) }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Slider(
                            value = proState.focusDistanceNormalized,
                            onValueChange = { v ->
                                onUpdatePro { it.copy(isManualFocus = true, focusDistanceNormalized = v) }
                            },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(thumbColor = OpticalCyan, activeTrackColor = OpticalCyan),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (proState.focusDistanceNormalized > 0.7f) "Macro" else if (proState.focusDistanceNormalized < 0.1f) "∞" else "Near",
                            style = MaterialTheme.typography.labelSmall,
                            color = OpticalCyan
                        )
                    }
                }
                4 -> {
                    Column {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            WhiteBalanceMode.entries.forEach { wb ->
                                ProToggleChip(wb.label, proState.whiteBalanceMode == wb) {
                                    onUpdatePro { it.copy(whiteBalanceMode = wb) }
                                }
                            }
                        }
                        if (proState.whiteBalanceMode == WhiteBalanceMode.KELVIN) {
                            Slider(
                                value = proState.kelvinTemp.toFloat(),
                                onValueChange = { v ->
                                    onUpdatePro { it.copy(kelvinTemp = (v / 100f).roundToInt() * 100) }
                                },
                                valueRange = 2400f..8500f,
                                colors = SliderDefaults.colors(thumbColor = ProAmber, activeTrackColor = ProAmber)
                            )
                        }
                    }
                }
                5 -> {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ProToggleChip("Peaking", proState.focusPeakingEnabled) {
                            onUpdatePro { it.copy(focusPeakingEnabled = !it.focusPeakingEnabled) }
                        }
                        ProToggleChip("Zebra", proState.zebraStripesEnabled) {
                            onUpdatePro { it.copy(zebraStripesEnabled = !it.zebraStripesEnabled) }
                        }
                        ProToggleChip("Histogram", proState.histogramVisible) {
                            onUpdatePro { it.copy(histogramVisible = !it.histogramVisible) }
                        }
                        if (report?.supportsRawDng == true) {
                            ProToggleChip("RAW/DNG", proState.rawDngEnabled) {
                                onUpdatePro { it.copy(rawDngEnabled = !it.rawDngEnabled) }
                            }
                        }
                        if (report?.hasUltraWide == true) {
                            ProToggleChip("Lens: UW", false) { onSelectLensZoom(0.5f) }
                        }
                        ProToggleChip("Lens: Wide", false) { onSelectLensZoom(1.0f) }
                        if (report?.hasTelephoto == true) {
                            ProToggleChip("Lens: Tele", false) { onSelectLensZoom(report.maxOpticalZoomFactor) }
                        }
                        val nextRes = when (settings.photoResolution) {
                            PhotoResolutionTier.MP_12 -> PhotoResolutionTier.MP_24
                            PhotoResolutionTier.MP_24 -> PhotoResolutionTier.MP_48
                            else -> PhotoResolutionTier.MP_12
                        }
                        ProToggleChip(settings.photoResolution.label, true) {
                            onUpdateSettings { it.copy(photoResolution = nextRes) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) ProAmber.copy(alpha = 0.22f) else TitaniumSurface,
        border = BorderStroke(1.dp, if (selected) ProAmber else TitaniumBorder),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) ProAmber else Color.White,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
        )
    }
}

@Composable
fun ModeSpecificControlStrip(
    mode: CameraMode,
    portraitFStop: Float,
    nightDuration: String,
    timeLapseIntervalMs: Long,
    timeLapseRunning: Boolean,
    timeLapseFrames: Int,
    panoRunning: Boolean,
    panoFrames: Int,
    slowMoBackendLabel: String,
    activeSlowMoFps: Int,
    settings: CameraSettings,
    report: DeviceCameraReport?,
    onPortraitFStopChange: (Float) -> Unit,
    onLightingChange: (PortraitLightingMode) -> Unit,
    onNightDurationChange: (String) -> Unit,
    onTimeLapseIntervalChange: (Long) -> Unit,
    onSelectSlowMoPreset: (SlowMotionPreset) -> Unit,
    onFinishPano: () -> Unit,
    onUpdateSettings: ((CameraSettings) -> CameraSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    when (mode) {
        CameraMode.PORTRAIT -> {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianBlack.copy(alpha = 0.76f),
                border = BorderStroke(1.dp, TitaniumBorder),
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.BlurOn, contentDescription = null, tint = ProAmber, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Depth f/${String.format(Locale.US, "%.1f", portraitFStop)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = ProAmber
                            )
                        }
                        Text(
                            text = if (report?.supportsBokehExtension == true) "HW Bokeh + AI" else "AI Depth Bokeh",
                            style = MaterialTheme.typography.labelSmall,
                            color = TitaniumTextSecondary
                        )
                    }
                    Slider(
                        value = portraitFStop,
                        onValueChange = onPortraitFStopChange,
                        valueRange = 1.4f..16f,
                        colors = SliderDefaults.colors(thumbColor = ProAmber, activeTrackColor = ProAmber)
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PortraitLightingMode.entries.forEach { light ->
                            ProToggleChip(light.label, settings.portraitLighting == light) {
                                onLightingChange(light)
                            }
                        }
                    }
                }
            }
        }
        CameraMode.NIGHT -> {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianBlack.copy(alpha = 0.76f),
                border = BorderStroke(1.dp, NightIndigo.copy(alpha = 0.5f)),
                modifier = modifier.padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("NIGHT", style = MaterialTheme.typography.labelSmall, color = NightIndigo)
                    listOf("Auto", "1s", "3s", "5s").forEach { d ->
                        ProToggleChip(d, nightDuration == d) { onNightDurationChange(d) }
                    }
                }
            }
        }
        CameraMode.VIDEO -> {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianBlack.copy(alpha = 0.76f),
                border = BorderStroke(1.dp, TitaniumBorder),
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(VideoResolution.HD_720P, VideoResolution.FHD_1080P, VideoResolution.UHD_4K).forEach { res ->
                        val enabled = res != VideoResolution.UHD_4K || (report?.supports4kVideo != false)
                        if (enabled) {
                            ProToggleChip(res.label.substringBefore(" "), settings.videoResolution == res) {
                                onUpdateSettings { it.copy(videoResolution = res) }
                            }
                        }
                    }
                    listOf(VideoFps.FPS_24, VideoFps.FPS_30, VideoFps.FPS_60).forEach { fps ->
                        val enabled = fps != VideoFps.FPS_60 || (report?.supports60FpsVideo != false)
                        if (enabled) {
                            ProToggleChip("${fps.fps}fps", settings.videoFps == fps) {
                                onUpdateSettings { it.copy(videoFps = fps) }
                            }
                        }
                    }
                    ProToggleChip("Action", settings.videoStabilization == VideoStabilizationMode.ACTION) {
                        val next = if (settings.videoStabilization == VideoStabilizationMode.ACTION) {
                            VideoStabilizationMode.STANDARD
                        } else VideoStabilizationMode.ACTION
                        onUpdateSettings { it.copy(videoStabilization = next) }
                    }
                    if (report?.supportsHdr10Video == true) {
                        ProToggleChip("HDR10", settings.hdrVideoEnabled) {
                            onUpdateSettings { it.copy(hdrVideoEnabled = !it.hdrVideoEnabled) }
                        }
                    }
                }
            }
        }
        CameraMode.SLOW_MOTION -> {
            val supportedPresets = report?.supportedSlowMotionPresets.orEmpty()
            val maxHwFps = report?.maxSlowMotionFps ?: activeSlowMoFps
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianBlack.copy(alpha = 0.80f),
                border = BorderStroke(1.dp, if (supportedPresets.isNotEmpty()) OpticalCyan.copy(alpha = 0.45f) else TitaniumBorder),
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (supportedPresets.isNotEmpty()) {
                                "HW SLO-MO • $activeSlowMoFps FPS"
                            } else {
                                "MAX SENSOR RATE • $maxHwFps FPS"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (supportedPresets.isNotEmpty()) OpticalCyan else ProAmber
                        )
                        Text(
                            text = slowMoBackendLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = TitaniumTextSecondary
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SlowMotionPreset.entries.forEach { preset ->
                            val isSupported = supportedPresets.contains(preset)
                            val isSelected = settings.slowMotionPreset == preset
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = when {
                                    isSelected && isSupported -> ProAmber.copy(alpha = 0.24f)
                                    isSelected -> ProAmber.copy(alpha = 0.14f)
                                    isSupported -> TitaniumSurface
                                    else -> ObsidianBlack.copy(alpha = 0.5f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    when {
                                        isSelected -> ProAmber
                                        isSupported -> TitaniumBorder
                                        else -> Color.White.copy(alpha = 0.10f)
                                    }
                                ),
                                modifier = Modifier
                                    .clickable(enabled = isSupported) { onSelectSlowMoPreset(preset) }
                                    .testTag("slowmo_preset_${preset.name}")
                            ) {
                                Text(
                                    text = if (isSupported) preset.shortLabel else "${preset.shortLabel} (N/A)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        isSelected -> ProAmber
                                        isSupported -> Color.White
                                        else -> TitaniumTextSecondary.copy(alpha = 0.42f)
                                    },
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        CameraMode.TIME_LAPSE -> {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianBlack.copy(alpha = 0.76f),
                border = BorderStroke(1.dp, TitaniumBorder),
                modifier = modifier.padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (timeLapseRunning) {
                        Text(
                            text = "Frames: $timeLapseFrames • Clip: ${String.format(Locale.US, "%.1fs", timeLapseFrames / 30f)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = RecordCrimson
                        )
                    } else {
                        Text("INT", style = MaterialTheme.typography.labelSmall, color = ProAmber)
                        listOf(500L to "0.5s", 1000L to "1s", 2000L to "2s", 5000L to "5s", 10000L to "10s").forEach { (ms, lbl) ->
                            ProToggleChip(lbl, timeLapseIntervalMs == ms) { onTimeLapseIntervalChange(ms) }
                        }
                    }
                }
            }
        }
        CameraMode.PANORAMA -> {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianBlack.copy(alpha = 0.80f),
                border = BorderStroke(1.dp, ProAmber.copy(alpha = 0.6f)),
                modifier = modifier.padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (panoRunning) "Frame $panoFrames / 6 • Pan right smoothly" else "Tap shutter to begin 180° Panorama",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                    if (panoRunning && panoFrames >= 2) {
                        Button(
                            onClick = onFinishPano,
                            colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = ObsidianBlack),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Stitch", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}

@Composable
fun TactileShutterButton(
    mode: CameraMode,
    isRecording: Boolean,
    isTimeLapseRunning: Boolean,
    isCapturing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isVideoActive = isRecording || isTimeLapseRunning
    val isVideoMode = mode == CameraMode.VIDEO || mode == CameraMode.SLOW_MOTION || mode == CameraMode.TIME_LAPSE
    val innerCorner by animateDpAsState(if (isVideoActive) 8.dp else 30.dp, spring(), label = "shutterCorner")
    val innerSize by animateDpAsState(if (isVideoActive) 28.dp else 58.dp, spring(), label = "shutterSize")
    val scale by animateFloatAsState(if (isCapturing) 0.90f else 1f, spring(), label = "shutterScale")

    val innerColor = when {
        isVideoMode || isVideoActive -> RecordCrimson
        mode == CameraMode.NIGHT -> NightIndigo
        mode == CameraMode.PRO -> ProAmber
        else -> Color.White
    }

    Box(
        modifier = modifier
            .size(78.dp)
            .clip(CircleShape)
            .border(3.5.dp, Color.White, CircleShape)
            .clickable(onClick = onClick)
            .testTag("camera_shutter_button"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size((innerSize.value * scale).dp)
                .clip(RoundedCornerShape(innerCorner))
                .background(innerColor)
        )
    }
}

@Composable
fun FocusReticleOverlay(
    position: Offset?,
    evIndex: Int,
    isAeAfLocked: Boolean = false,
    onEvDrag: (Int) -> Unit
) {
    if (position == null) return
    Box(
        modifier = Modifier
            .fillMaxSize()
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val boxHalf = 36.dp.toPx()
            val reticleColor = if (isAeAfLocked) ProAmber else OpticalCyan
            drawRect(
                color = reticleColor,
                topLeft = Offset(position.x - boxHalf, position.y - boxHalf),
                size = androidx.compose.ui.geometry.Size(boxHalf * 2, boxHalf * 2),
                style = Stroke(width = if (isAeAfLocked) 2.4.dp.toPx() else 1.8.dp.toPx())
            )
            val tick = 7.dp.toPx()
            drawLine(reticleColor, Offset(position.x, position.y - boxHalf), Offset(position.x, position.y - boxHalf + tick), 2.dp.toPx())
            drawLine(reticleColor, Offset(position.x, position.y + boxHalf - tick), Offset(position.x, position.y + boxHalf), 2.dp.toPx())
            drawLine(reticleColor, Offset(position.x - boxHalf, position.y), Offset(position.x - boxHalf + tick, position.y), 2.dp.toPx())
            drawLine(reticleColor, Offset(position.x + boxHalf - tick, position.y), Offset(position.x + boxHalf, position.y), 2.dp.toPx())
        }
    }
}

@Composable
fun FaceDetectionBracketsOverlay(
    faces: List<NormalizedFaceBox>,
    modifier: Modifier = Modifier
) {
    if (faces.isEmpty()) return
    Canvas(modifier = modifier.fillMaxSize()) {
        val stroke = 2.dp.toPx()
        val cornerLen = 14.dp.toPx()
        faces.forEachIndexed { idx, box ->
            val l = box.left * size.width
            val t = box.top * size.height
            val r = box.right * size.width
            val b = box.bottom * size.height
            val color = if (idx == 0) ProAmber else Color.White.copy(alpha = 0.72f)
            val cw = kotlin.math.min(cornerLen, (r - l) * 0.35f)
            val ch = kotlin.math.min(cornerLen, (b - t) * 0.35f)
            // Top-left corner
            drawLine(color, Offset(l, t), Offset(l + cw, t), stroke)
            drawLine(color, Offset(l, t), Offset(l, t + ch), stroke)
            // Top-right corner
            drawLine(color, Offset(r - cw, t), Offset(r, t), stroke)
            drawLine(color, Offset(r, t), Offset(r, t + ch), stroke)
            // Bottom-left corner
            drawLine(color, Offset(l, b - ch), Offset(l, b), stroke)
            drawLine(color, Offset(l, b), Offset(l + cw, b), stroke)
            // Bottom-right corner
            drawLine(color, Offset(r - cw, b), Offset(r, b), stroke)
            drawLine(color, Offset(r, b - ch), Offset(r, b), stroke)
        }
    }
}

