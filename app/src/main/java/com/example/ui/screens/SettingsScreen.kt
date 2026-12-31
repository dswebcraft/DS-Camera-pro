package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AspectRatioOption
import com.example.data.CameraMode
import com.example.data.FlashPreference
import com.example.data.GridMode
import com.example.data.ImageFormatOption
import com.example.data.PhotoQualityProfile
import com.example.data.PhotoResolutionTier
import com.example.data.PhotographicStyle
import com.example.data.SlowMotionPreset
import com.example.data.TimerOption
import com.example.data.VideoFormatOption
import com.example.data.VideoFps
import com.example.data.VideoResolution
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.OutlinedTextField
import com.example.ads.AdBannerView
import com.example.data.DocumentScanFilter
import com.example.data.VideoStabilizationMode
import com.example.data.VolumeShutterAction
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.ProAmber
import com.example.ui.theme.TitaniumTextSecondary
import com.example.viewmodel.CameraViewModel
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: CameraViewModel,
    onBack: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenAccountPricing: () -> Unit = {}
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val report by viewModel.hardwareReport.collectAsStateWithLifecycle()
    val storage by viewModel.storageStats.collectAsStateWithLifecycle()
    val startupDiag by viewModel.startupDiagnostics.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val licenseState by viewModel.licenseState.collectAsStateWithLifecycle()
    val gpsTelemetry by viewModel.gpsTelemetry.collectAsStateWithLifecycle()
    var showManualGpsDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text("Camera Settings", style = MaterialTheme.typography.headlineMedium)
                }
                IconButton(onClick = onOpenAbout, modifier = Modifier.testTag("settings_about_button")) {
                    Icon(Icons.Rounded.Info, contentDescription = "About DS Camera Pro", tint = ProAmber)
                }
            }
        },
        bottomBar = {
            if (!licenseState.shouldHideAds()) {
                AdBannerView(
                    hideAds = false,
                    modifier = Modifier.navigationBarsPadding()
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val effPlan = licenseState.effectivePlan()
                val proActive = licenseState.isProActive()
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (proActive) EmeraldActive.copy(alpha = 0.14f) else ProAmber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, if (proActive) EmeraldActive else ProAmber),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .clickable(onClick = onOpenAccountPricing)
                        .testTag("settings_account_pricing_card")
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                Icons.Rounded.WorkspacePremium,
                                contentDescription = null,
                                tint = if (proActive) EmeraldActive else ProAmber
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (proActive) "${effPlan.displayName} Active" else "Upgrade to DS Camera Pro",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = if (licenseState.isSignedIn) "${licenseState.email} • Manage / Sync"
                                    else "7-Day Trial • ₹149/yr • ₹299 Lifetime • Ad-Free",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = effPlan.badgeLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (proActive) EmeraldActive else ProAmber
                        )
                    }
                }
            }
            item {
                SectionHeader("PHOTO QUALITY & COLOR SCIENCE")
                SettingsCycleRow(
                    title = "Photo Quality Profile",
                    value = settings.photoQualityProfile.label,
                    subtitle = settings.photoQualityProfile.description
                ) {
                    val entries = PhotoQualityProfile.entries
                    val next = entries[(entries.indexOf(settings.photoQualityProfile) + 1) % entries.size]
                    viewModel.updateSettings {
                        it.copy(
                            photoQualityProfile = next,
                            maximumQualityCapture = next.maximizeHardwarePipeline
                        )
                    }
                }
                SettingsCycleRow(
                    title = "Photo Resolution",
                    value = settings.photoResolution.label,
                    subtitle = if (report?.supports48MpOrHigher == true) "48MP+ sensor detected" else "Sensor max: ${report?.rearPrimary?.maxMegapixels ?: 12f} MP"
                ) {
                    val options = PhotoResolutionTier.entries.filter {
                        it != PhotoResolutionTier.MP_48 || (report?.supports48MpOrHigher == true)
                    }
                    val next = options[(options.indexOf(settings.photoResolution) + 1) % options.size]
                    viewModel.updateSettings { it.copy(photoResolution = next) }
                }
                SettingsCycleRow("Aspect Ratio", settings.aspectRatio.label) {
                    val entries = AspectRatioOption.entries
                    val next = entries[(entries.indexOf(settings.aspectRatio) + 1) % entries.size]
                    viewModel.updateSettings { it.copy(aspectRatio = next) }
                }
                SettingsCycleRow(
                    title = "Image Format",
                    value = settings.imageFormat.label,
                    subtitle = "RAW+JPEG: ${if (report?.supportsRawDng == true) "Supported" else "Unavailable on sensor"} • HEIF: ${if (report?.supportsHeif == true) "Supported" else "JPEG fallback"}"
                ) {
                    val opts = buildList {
                        add(ImageFormatOption.JPEG)
                        if (report?.supportsHeif == true) add(ImageFormatOption.HEIF)
                        if (report?.supportsRawDng == true) add(ImageFormatOption.RAW_DNG)
                    }
                    val next = opts[(opts.indexOf(settings.imageFormat) + 1) % opts.size]
                    viewModel.updateSettings { it.copy(imageFormat = next) }
                }
                SettingsCycleRow(
                    title = "Photographic Style",
                    value = settings.photographicStyle.label,
                    subtitle = "Natural preserves authentic hardware color science & skin hues"
                ) {
                    val entries = PhotographicStyle.entries
                    val next = entries[(entries.indexOf(settings.photographicStyle) + 1) % entries.size]
                    viewModel.updateSettings { it.copy(photographicStyle = next) }
                }
                SettingsSwitchRow(
                    title = "Natural Processing",
                    subtitle = "Prevent artificial oversharpening, haloing & oversaturated skin",
                    checked = settings.naturalProcessingEnabled
                ) { v -> viewModel.updateSettings { it.copy(naturalProcessingEnabled = v) } }
                SettingsSwitchRow(
                    title = "HDR Auto (Multi-Frame)",
                    subtitle = "3-frame exposure bracketing with 2D alignment & ghost rejection",
                    checked = settings.hdrEnabled
                ) { v -> viewModel.updateSettings { it.copy(hdrEnabled = v) } }
                SettingsSwitchRow(
                    title = "Chroma-Safe Noise Reduction",
                    subtitle = "Suppress color grain while preserving natural surface textures",
                    checked = settings.noiseReductionEnabled
                ) { v -> viewModel.updateSettings { it.copy(noiseReductionEnabled = v) } }
                SettingsSwitchRow(
                    title = "Detail Preservation",
                    subtitle = "Luminance-only multi-scale texture fidelity & aberration correction",
                    checked = settings.detailPreservationEnabled
                ) { v -> viewModel.updateSettings { it.copy(detailPreservationEnabled = v) } }
                SettingsSwitchRow(
                    title = "Optional Auto AI Enhancement",
                    subtitle = "Run non-destructive AI Master optimization at capture",
                    checked = settings.aiAutoEnhanceEnabled
                ) { v -> viewModel.updateSettings { it.copy(aiAutoEnhanceEnabled = v) } }
            }

            item {
                SectionHeader("VIDEO & STABILIZATION")
                SettingsCycleRow(
                    title = "Video Resolution",
                    value = settings.videoResolution.label,
                    subtitle = if (report?.supports4kVideo == true) "4K UHD supported" else "Max 1080p supported"
                ) {
                    val opts = VideoResolution.entries.filter {
                        it != VideoResolution.UHD_4K || (report?.supports4kVideo == true)
                    }
                    val next = opts[(opts.indexOf(settings.videoResolution) + 1) % opts.size]
                    viewModel.updateSettings { it.copy(videoResolution = next) }
                }
                SettingsCycleRow("Target Frame Rate", settings.videoFps.label) {
                    val opts = listOf(VideoFps.FPS_24, VideoFps.FPS_30) +
                        if (report?.supports60FpsVideo == true) listOf(VideoFps.FPS_60) else emptyList()
                    val next = opts[(opts.indexOf(settings.videoFps) + 1) % opts.size]
                    viewModel.updateSettings { it.copy(videoFps = next) }
                }
                SettingsCycleRow("Video Codec Format", settings.videoFormat.label) {
                    val entries = VideoFormatOption.entries
                    val next = entries[(entries.indexOf(settings.videoFormat) + 1) % entries.size]
                    viewModel.updateSettings { it.copy(videoFormat = next) }
                }
                SettingsCycleRow(
                    title = "Video Stabilization",
                    value = settings.videoStabilization.label,
                    subtitle = if (report?.supportsOis == true) "Optical OIS + EIS available" else "Software EIS active"
                ) {
                    val entries = VideoStabilizationMode.entries
                    val next = entries[(entries.indexOf(settings.videoStabilization) + 1) % entries.size]
                    viewModel.updateSettings { it.copy(videoStabilization = next) }
                }
                SettingsCycleRow(
                    title = "Slow Motion Preset",
                    value = settings.slowMotionPreset.label,
                    subtitle = if (report?.supportedSlowMotionPresets?.isNotEmpty() == true) {
                        "Hardware supported: ${report?.supportedSlowMotionPresets?.joinToString { it.shortLabel }}"
                    } else {
                        "Hardware max: ${report?.maxSlowMotionFps ?: 30} FPS"
                    }
                ) {
                    val supported = report?.supportedSlowMotionPresets.orEmpty().toList()
                    val opts = if (supported.isNotEmpty()) supported else listOf(settings.slowMotionPreset)
                    val next = opts[(opts.indexOf(settings.slowMotionPreset).coerceAtLeast(0) + 1) % opts.size]
                    viewModel.selectSlowMotionPreset(next)
                }
                if (report?.supportsHdr10Video == true) {
                    SettingsSwitchRow(
                        title = "10-Bit HLG HDR Video",
                        subtitle = "Hardware 10-bit dynamic range capture",
                        checked = settings.hdrVideoEnabled
                    ) { v -> viewModel.updateSettings { it.copy(hdrVideoEnabled = v) } }
                }
            }

            item {
                SectionHeader("VIEWFINDER & CONTROLS")
                SettingsCycleRow("Grid Lines", settings.gridMode.label) {
                    val entries = GridMode.entries
                    val next = entries[(entries.indexOf(settings.gridMode) + 1) % entries.size]
                    viewModel.updateSettings { it.copy(gridMode = next) }
                }
                SettingsSwitchRow(
                    title = "Horizon Level Indicator",
                    subtitle = "Live gyroscope / accelerometer roll gauge",
                    checked = settings.levelIndicatorEnabled
                ) { v -> viewModel.updateSettings { it.copy(levelIndicatorEnabled = v) } }
                SettingsCycleRow("Self-Timer", settings.timerOption.label) {
                    val entries = TimerOption.entries
                    val next = entries[(entries.indexOf(settings.timerOption) + 1) % entries.size]
                    viewModel.updateSettings { it.copy(timerOption = next) }
                }
                SettingsCycleRow("Flash Preference", settings.flashPreference.label) {
                    val entries = FlashPreference.entries
                    val next = entries[(entries.indexOf(settings.flashPreference) + 1) % entries.size]
                    viewModel.updateSettings { it.copy(flashPreference = next) }
                }
                SettingsCycleRow("Volume Button Action", settings.volumeShutterAction.label) {
                    val entries = VolumeShutterAction.entries
                    val next = entries[(entries.indexOf(settings.volumeShutterAction) + 1) % entries.size]
                    viewModel.updateSettings { it.copy(volumeShutterAction = next) }
                }
                SettingsCycleRow("Default Launch Mode", settings.defaultMode.displayName) {
                    val entries = CameraMode.entries
                    val next = entries[(entries.indexOf(settings.defaultMode) + 1) % entries.size]
                    viewModel.updateSettings { it.copy(defaultMode = next) }
                }
                SettingsSwitchRow(
                    title = "Camera Shutter Sound",
                    subtitle = "Play tactile shutter audio feedback",
                    checked = settings.shutterSoundEnabled
                ) { v -> viewModel.updateSettings { it.copy(shutterSoundEnabled = v) } }
                SettingsSwitchRow(
                    title = "Mirror Front Camera",
                    subtitle = "Save selfies as previewed",
                    checked = settings.frontMirroringEnabled
                ) { v -> viewModel.updateSettings { it.copy(frontMirroringEnabled = v) } }
                SettingsSwitchRow(
                    title = "Live Histogram Overlay",
                    subtitle = "Show real-time luminance & RGB exposure graph",
                    checked = settings.histogramOverlayEnabled
                ) { v -> viewModel.updateSettings { it.copy(histogramOverlayEnabled = v) } }
                SettingsSwitchRow(
                    title = "QR & Barcode Live Scanner",
                    subtitle = "Scan QR codes & barcodes directly inside viewfinder",
                    checked = settings.qrScannerEnabled
                ) { v -> viewModel.updateSettings { it.copy(qrScannerEnabled = v) } }
                SettingsSwitchRow(
                    title = "Document Scan Mode",
                    subtitle = "Auto-crop bright sheets & enhance text legibility",
                    checked = settings.documentScanEnabled
                ) { v -> viewModel.updateSettings { it.copy(documentScanEnabled = v) } }
                if (settings.documentScanEnabled) {
                    SettingsCycleRow("Document Filter", settings.documentScanFilter.label) {
                        val entries = DocumentScanFilter.entries
                        val next = entries[(entries.indexOf(settings.documentScanFilter) + 1) % entries.size]
                        viewModel.updateSettings { it.copy(documentScanFilter = next) }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                SectionHeader("THEME SWITCHER")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        val selected = settings.themeMode == mode
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) ProAmber else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, if (selected) ProAmber else MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .clickable { viewModel.updateSettings { it.copy(themeMode = mode) } }
                                .testTag("theme_chip_${mode.name}")
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = if (selected) ObsidianBlack else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }

            item {
                SectionHeader("GPS MAP & WATERMARK STAMP CUSTOMIZER")
                val gs = settings.gpsStamp
                SettingsSwitchRow(
                    title = "GPS Map & Weather Stamp",
                    subtitle = "Live overlay & permanently burned into captured photos",
                    checked = gs.enabled
                ) { v ->
                    viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(enabled = v)) }
                    if (v) viewModel.onLocationPermissionGranted()
                }
                SettingsSwitchRow(
                    title = "Timestamp-Only Quick Mode",
                    subtitle = "Compact date/time & timezone badge instead of full card",
                    checked = gs.timestampOnlyMode
                ) { v -> viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(timestampOnlyMode = v)) } }
                SettingsCycleRow(
                    title = "Manual Lat / Long & Location Name",
                    value = if (gpsTelemetry.isManualOverride) "Custom Active" else "Live GPS",
                    subtitle = if (gpsTelemetry.hasLocationFix) {
                        "${gpsTelemetry.cityStateCountry} • ${gpsTelemetry.latLongLine}"
                    } else {
                        "Tap to enter Latitude, Longitude & Location Name manually"
                    }
                ) {
                    showManualGpsDialog = true
                }
                if (gs.enabled && !gs.timestampOnlyMode) {
                    SettingsSwitchRow("Show Map Thumbnail", "Square satellite/map preview with red pin", gs.showMap) { v ->
                        viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(showMap = v)) }
                    }
                    SettingsSwitchRow("Show Address & Plus Code", "City, State, Country & street address", gs.showAddress) { v ->
                        viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(showAddress = v)) }
                    }
                    SettingsSwitchRow("Show Lat & Long", "Decimal GPS coordinates", gs.showLatLong) { v ->
                        viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(showLatLong = v)) }
                    }
                    SettingsSwitchRow("Show Date & Time", "Local date, time & GMT offset", gs.showDateTime) { v ->
                        viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(showDateTime = v)) }
                    }
                    SettingsSwitchRow("Show Weather & Sensors", "Temp, compass, wind, µT, humidity, pressure, alt, acc", gs.showWeatherSensors) { v ->
                        viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(showWeatherSensors = v)) }
                    }
                    SettingsSwitchRow("Show Custom Note", "Add inspection/site note on the GPS card", gs.showCustomNote) { v ->
                        viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(showCustomNote = v)) }
                    }
                    if (gs.showCustomNote) {
                        OutlinedTextField(
                            value = gs.customNoteText,
                            onValueChange = { txt ->
                                viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(customNoteText = txt)) }
                            },
                            label = { Text("GPS Stamp Note (e.g. Site #12)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        )
                    }
                }
                SettingsSwitchRow(
                    title = "Custom Brand / Shop Watermark",
                    subtitle = "Burn studio, shop or inspection label on top-left corner",
                    checked = settings.customWatermarkEnabled
                ) { v -> viewModel.updateSettings { it.copy(customWatermarkEnabled = v) } }
                if (settings.customWatermarkEnabled) {
                    OutlinedTextField(
                        value = settings.customWatermarkText,
                        onValueChange = { txt ->
                            viewModel.updateSettings { it.copy(customWatermarkText = txt) }
                        },
                        label = { Text("Watermark text (e.g. DS Studio)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    )
                }
            }

            item {
                SectionHeader("STORAGE & SAVE LOCATION")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Storage, contentDescription = null, tint = ProAmber)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(settings.saveLocationLabel, style = MaterialTheme.typography.titleMedium)
                        }
                        LinearProgressIndicator(
                            progress = { storage.usedPercent },
                            color = ProAmber,
                            modifier = Modifier.fillMaxWidth().height(6.dp)
                        )
                        val freeGb = storage.availableBytes / (1024f * 1024f * 1024f)
                        val appMb = storage.usedByAppEstimateBytes / (1024f * 1024f)
                        Text(
                            text = String.format(Locale.US, "%.1f GB device free • %.1f MB in DS Camera Pro", freeGb, appMb),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                SectionHeader("PHOTO IMAGE PIPELINE DIAGNOSTICS")
                val pReport = uiState.lastPhotoPipelineReport
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (pReport == null) {
                            Text(
                                text = "Profile: ${settings.photoQualityProfile.label} (${settings.photoQualityProfile.jpegQuality}% JPEG)",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "Capture a photo to inspect frame alignment, ghost rejection, sharpness, and noise reduction telemetry.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "Pipeline: ${pReport.pipelineModeLabel} • ${pReport.resolutionLabel} • ${pReport.jpegQuality}% JPEG",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ProAmber
                            )
                            Text(
                                text = "Focus: ${pReport.afStateLabel} • OIS: ${if (pReport.oisActive) "Active" else "EIS/Off"} • ISO ${pReport.iso} • ${pReport.shutterLabel}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "Frames: ${pReport.frameCount}× • Alignment Shift: ${pReport.alignmentShiftPx}px • Ghost Rejected: ${String.format(Locale.US, "%.1f%%", pReport.ghostRejectedPercent)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpticalCyan
                            )
                            if (pReport.inputSharpness > 0f || pReport.noiseBefore > 0f) {
                                Text(
                                    text = "Sharpness: ${String.format(Locale.US, "%.1f -> %.1f", pReport.inputSharpness, pReport.outputSharpness)} • Noise σ: ${String.format(Locale.US, "%.1f -> %.1f", pReport.noiseBefore, pReport.noiseAfter)} • ${pReport.processingTimeMs} ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldActive
                                )
                            }
                        }
                    }
                }
            }

            item {
                SectionHeader("CAMERA STARTUP & SLOW-MOTION DIAGNOSTICS")
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Provider Init: ${startupDiag.providerInitMs} ms • Preview Bind: ${startupDiag.previewBindMs} ms",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "First Live Frame: ${startupDiag.firstFrameMs} ms • Capability Scan: ${startupDiag.capabilityScanMs} ms",
                            style = MaterialTheme.typography.bodyMedium,
                            color = EmeraldActive
                        )
                        Text(
                            text = "Active Pipeline: ${startupDiag.activeSlowMoBackend} • Max Slow-Mo HW: ${report?.maxSlowMotionFps ?: 30} FPS",
                            style = MaterialTheme.typography.labelSmall,
                            color = OpticalCyan
                        )
                    }
                }
            }

            item {
                SectionHeader("HARDWARE COMPATIBILITY DIAGNOSTICS")
            }

            val sensors = report?.sensors.orEmpty()
            items(sensors) { sensor ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Memory, contentDescription = null, tint = OpticalCyan)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "ID ${sensor.cameraId} • ${sensor.role.label}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            Text(
                                text = "${sensor.maxMegapixels} MP",
                                style = MaterialTheme.typography.labelMedium,
                                color = ProAmber
                            )
                        }
                        Text(
                            text = "${sensor.equivalent35mm}mm eq • f/${sensor.aperture} • ${sensor.sensorSizeMm} • ${sensor.hardwareLevelLabel}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "RAW: ${if (sensor.supportsRaw) "Yes" else "No"} • OIS: ${if (sensor.supportsOis) "Yes" else "No"} • Manual ISO/Shutter: ${if (sensor.supportsManualSensor) "Yes" else "No"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldActive
                        )
                        if (sensor.highSpeedModes.isNotEmpty()) {
                            Text(
                                text = "High-Speed HW: ${sensor.highSpeedModes.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpticalCyan
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Powered by DS WebCraft",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showManualGpsDialog) {
        ManualGpsLocationDialog(
            initialTelemetry = gpsTelemetry,
            onDismiss = { showManualGpsDialog = false },
            onUseLiveGps = { viewModel.useLiveGpsLocation() },
            onApplyManual = { lat, lon, name, addr ->
                viewModel.applyManualGpsLocation(
                    latitude = lat,
                    longitude = lon,
                    locationName = name,
                    streetAddress = addr
                )
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = ProAmber,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun SettingsCycleRow(
    title: String,
    value: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(value, style = MaterialTheme.typography.labelMedium, color = ProAmber)
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(modifier = Modifier.width(10.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = ProAmber)
            )
        }
    }
}
