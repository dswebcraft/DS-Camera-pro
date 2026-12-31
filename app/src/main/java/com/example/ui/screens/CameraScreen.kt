package com.example.ui.screens

import android.view.HapticFeedbackConstants
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.HdrOn
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.rememberAsyncImagePainter
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.example.ads.AdsManager
import com.example.data.AspectRatioOption
import com.example.data.CameraMode
import com.example.data.DocumentScanFilter
import com.example.data.FlashPreference
import com.example.data.PhotoQualityProfile
import com.example.data.PhotographicStyle
import com.example.data.TimerOption
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.NightIndigo
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.ProAmber
import com.example.ui.theme.RecordCrimson
import com.example.ui.theme.TitaniumBorder
import com.example.ui.theme.TitaniumSurface
import com.example.ui.theme.TitaniumTextSecondary
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAiStudio: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val report by viewModel.hardwareReport.collectAsStateWithLifecycle()
    val orientation by viewModel.orientationState.collectAsStateWithLifecycle()
    val mediaItems by viewModel.mediaItems.collectAsStateWithLifecycle()
    val gpsTelemetry by viewModel.gpsTelemetry.collectAsStateWithLifecycle()
    val mapTileBitmap by viewModel.mapTileBitmap.collectAsStateWithLifecycle()
    val lastQrResult by viewModel.lastQrResult.collectAsStateWithLifecycle()
    val licenseState by viewModel.licenseState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            viewModel.onLocationPermissionGranted()
        }
    }

    // Track new saves for frequency-capped interstitial ads (free users only)
    var previousSavedUri by remember { mutableStateOf(uiState.lastCapturedUri) }
    LaunchedEffect(uiState.lastCapturedUri) {
        val currentUri = uiState.lastCapturedUri
        if (currentUri != null && currentUri != previousSavedUri) {
            previousSavedUri = currentUri
            AdsManager.onMediaSavedOrExported(context, licenseState.shouldHideAds())
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var showQuickDrawer by remember { mutableStateOf(false) }
    var showManualGpsDialog by remember { mutableStateOf(false) }
    var measuredScreenRatio by remember { mutableFloatStateOf(9f / 20f) }

    // Prompt once on launch if GPS stamp is ON by default and permission is not yet granted
    LaunchedEffect(Unit) {
        if (settings.gpsStamp.enabled && !viewModel.gpsTelemetryProvider.hasLocationPermission()) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } else if (settings.gpsStamp.enabled) {
            viewModel.onLocationPermissionGranted()
        }
    }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(2500L)
            focusPoint = null
        }
    }

    LaunchedEffect(uiState.statusMessage, uiState.errorMessage) {
        if (uiState.statusMessage != null || uiState.errorMessage != null) {
            delay(2800L)
            viewModel.clearTransientBanner()
        }
    }

    LaunchedEffect(
        uiState.isInitialized,
        uiState.activeMode,
        uiState.isFrontCamera,
        settings.aspectRatio,
        settings.videoResolution,
        settings.videoFps,
        settings.slowMotionPreset,
        settings.hdrVideoEnabled,
        settings.hdrEnabled,
        settings.photoQualityProfile,
        settings.photoResolution,
        settings.maximumQualityCapture,
        settings.noiseReductionEnabled,
        settings.detailPreservationEnabled,
        settings.imageFormat,
        settings.videoStabilization,
        settings.frontMirroringEnabled,
        uiState.proState.rawDngEnabled,
        measuredScreenRatio
    ) {
        if (uiState.isInitialized) {
            viewModel.bindViewfinder(
                lifecycleOwner = lifecycleOwner,
                previewView = previewView,
                fullScreenRatio = measuredScreenRatio
            )
        }
    }

    DisposableEffect(previewView) {
        val observer = Observer<PreviewView.StreamState> { streamState ->
            if (streamState == PreviewView.StreamState.STREAMING) {
                viewModel.onPreviewFirstFrame()
            }
        }
        previewView.previewStreamState.observeForever(observer)
        onDispose {
            previewView.previewStreamState.removeObserver(observer)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> viewModel.onAppBackgroundedOrInterrupted()
                Lifecycle.Event.ON_RESUME -> viewModel.onAppResumed()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        val containerW = maxWidth.value.coerceAtLeast(1f)
        val containerH = maxHeight.value.coerceAtLeast(1f)
        val containerRatio = (containerW / containerH).coerceIn(0.35f, 2.85f)
        val isPortraitScreen = containerH >= containerW
        if (kotlin.math.abs(measuredScreenRatio - containerRatio) > 0.02f) {
            measuredScreenRatio = containerRatio
        }
        val targetAspect = settings.aspectRatio.targetRatioFloat(isPortraitScreen, containerRatio)

        val viewportModifier = if (settings.aspectRatio == AspectRatioOption.RATIO_FULL) {
            Modifier.fillMaxSize()
        } else if (targetAspect >= containerRatio) {
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .aspectRatio(targetAspect)
                .clipToBounds()
        } else {
            Modifier
                .align(Alignment.Center)
                .fillMaxHeight()
                .aspectRatio(targetAspect)
                .clipToBounds()
        }

        // Exact aspect-ratio framed hardware viewfinder + synced overlays
        Box(modifier = viewportModifier) {
            AndroidView(
                factory = { previewView },
                update = { pv ->
                    val shouldUnmirrorPreview = uiState.isFrontCamera && !settings.frontMirroringEnabled
                    val targetImpl = if (shouldUnmirrorPreview) {
                        PreviewView.ImplementationMode.COMPATIBLE
                    } else {
                        PreviewView.ImplementationMode.PERFORMANCE
                    }
                    if (pv.implementationMode != targetImpl) {
                        pv.implementationMode = targetImpl
                    }
                    pv.scaleX = if (shouldUnmirrorPreview) -1f else 1f
                },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            if (zoom != 1f) {
                                viewModel.stepZoomByDelta(zoom)
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { offset ->
                                focusPoint = offset
                                viewModel.tapToFocus(previewView, offset.x, offset.y, lockAfAe = false)
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            },
                            onLongPress = { offset ->
                                focusPoint = offset
                                viewModel.tapToFocus(previewView, offset.x, offset.y, lockAfAe = true)
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            }
                        )
                    }
            )

            // Overlays sized identically to the active capture composition frame
            ViewfinderGridOverlay(gridMode = settings.gridMode)
            HorizonLevelOverlay(orientation = orientation, enabled = settings.levelIndicatorEnabled)
            FocusPeakingAndZebraOverlay(
                telemetry = uiState.liveTelemetry,
                showPeaking = uiState.activeMode == CameraMode.PRO && uiState.proState.focusPeakingEnabled,
                showZebra = uiState.activeMode == CameraMode.PRO && uiState.proState.zebraStripesEnabled
            )
            FaceDetectionBracketsOverlay(faces = uiState.hardwareTelemetry.detectedFaces)
            FocusReticleOverlay(
                position = focusPoint,
                evIndex = uiState.proState.evIndex,
                isAeAfLocked = uiState.proState.aeAfLocked,
                onEvDrag = { viewModel.setEvOffset(it) }
            )

            // Custom Brand / Shop Watermark Live Preview (top-left of capture frame)
            if (settings.customWatermarkEnabled && settings.customWatermarkText.isNotBlank()) {
                CustomWatermarkLiveBadge(
                    text = settings.customWatermarkText,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 12.dp, top = 12.dp)
                )
            }

            // Live GPS Map & Weather Watermark Stamp Card (tap card to edit Lat/Long & Location Name)
            if (settings.gpsStamp.enabled) {
                GpsMapStampLiveOverlay(
                    settings = settings.gpsStamp,
                    telemetry = gpsTelemetry,
                    mapTile = mapTileBitmap,
                    showFreeWatermarkBadge = licenseState.shouldShowGpsWatermarkBadge(),
                    onClick = { showManualGpsDialog = true },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                )
            }

            // Subtle hairline border around cropped viewports (4:3, 16:9, 1:1)
            if (settings.aspectRatio != AspectRatioOption.RATIO_FULL) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(0.75.dp, Color.White.copy(alpha = 0.16f))
                )
            }

            // Shutter Flash Animation inside the viewfinder frame
            AnimatedVisibility(
                visible = uiState.shutterFlashVisible,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.55f))
                )
            }
        }

        // Top Ambient Scrim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(ObsidianBlack.copy(alpha = 0.85f), Color.Transparent)
                    )
                )
        )

        // Top HUD Controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = ObsidianBlack.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val flashIcon = when (settings.flashPreference) {
                        FlashPreference.OFF -> Icons.Rounded.FlashOff
                        FlashPreference.AUTO -> Icons.Rounded.FlashAuto
                        FlashPreference.ON -> Icons.Rounded.FlashOn
                        FlashPreference.TORCH -> Icons.Rounded.FlashlightOn
                    }
                    IconButton(
                        onClick = { viewModel.cycleFlash() },
                        modifier = Modifier.testTag("flash_cycle_button")
                    ) {
                        Icon(
                            imageVector = flashIcon,
                            contentDescription = "Flash mode ${settings.flashPreference.label}",
                            tint = if (settings.flashPreference == FlashPreference.OFF) Color.White else ProAmber
                        )
                    }

                    // HDR toggle pill
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (settings.hdrEnabled) ProAmber.copy(alpha = 0.18f) else Color.Transparent,
                        modifier = Modifier
                            .clickable { viewModel.updateSettings { it.copy(hdrEnabled = !it.hdrEnabled) } }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("hdr_toggle_button")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.HdrOn,
                                contentDescription = "HDR toggle",
                                tint = if (settings.hdrEnabled) ProAmber else TitaniumTextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (settings.hdrEnabled) "HDR" else "SDR",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (settings.hdrEnabled) ProAmber else TitaniumTextSecondary
                            )
                        }
                    }

                    // Live Photo style toggle
                    IconButton(
                        onClick = { viewModel.updateSettings { it.copy(livePhotoEnabled = !it.livePhotoEnabled) } },
                        modifier = Modifier.testTag("live_photo_toggle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MotionPhotosOn,
                            contentDescription = "Live capture toggle",
                            tint = if (settings.livePhotoEnabled) ProAmber else TitaniumTextSecondary
                        )
                    }

                    // Night Mode shortcut (lights up automatically in low light)
                    val lowLight = uiState.liveTelemetry?.lowLightRecommended == true
                    IconButton(
                        onClick = {
                            val target = if (uiState.activeMode == CameraMode.NIGHT) CameraMode.PHOTO else CameraMode.NIGHT
                            viewModel.selectMode(target)
                        },
                        modifier = Modifier.testTag("night_shortcut_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NightsStay,
                            contentDescription = "Night mode shortcut",
                            tint = when {
                                uiState.activeMode == CameraMode.NIGHT -> NightIndigo
                                lowLight -> ProAmber
                                else -> Color.White
                            }
                        )
                    }

                    // AI Enhance Studio quick launch
                    IconButton(
                        onClick = onOpenAiStudio,
                        modifier = Modifier.testTag("hud_ai_enhance_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "AI Photo Enhance",
                            tint = OpticalCyan
                        )
                    }

                    // Quick Drawer (Styles, Aspect, Timer, Burst, AI Studio)
                    IconButton(
                        onClick = { showQuickDrawer = true },
                        modifier = Modifier.testTag("quick_drawer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Quick camera controls",
                            tint = Color.White
                        )
                    }

                    // Settings
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("open_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Camera settings",
                            tint = Color.White
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Direct Aspect Ratio & Selfie Mirroring Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AspectRatioOption.entries.forEach { ar ->
                    val selected = settings.aspectRatio == ar
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) ProAmber else ObsidianBlack.copy(alpha = 0.60f),
                        border = BorderStroke(
                            1.dp,
                            if (selected) ProAmber else Color.White.copy(alpha = 0.18f)
                        ),
                        modifier = Modifier
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                viewModel.setAspectRatio(ar)
                            }
                            .testTag("hud_aspect_${ar.name}")
                    ) {
                        Text(
                            text = ar.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (selected) ObsidianBlack else Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                if (uiState.isFrontCamera) {
                    val mirrored = settings.frontMirroringEnabled
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (mirrored) OpticalCyan.copy(alpha = 0.22f) else ObsidianBlack.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, if (mirrored) OpticalCyan else TitaniumBorder),
                        modifier = Modifier
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                viewModel.toggleFrontMirroring()
                            }
                            .testTag("mirror_selfie_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Flip,
                                contentDescription = "Toggle selfie mirroring",
                                tint = if (mirrored) OpticalCyan else Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (mirrored) "Mirror ON" else "Mirror OFF",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (mirrored) OpticalCyan else Color.White
                            )
                        }
                    }
                }

                // GPS Map Stamp quick toggle pill
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (settings.gpsStamp.enabled) EmeraldActive else ObsidianBlack.copy(alpha = 0.60f),
                    border = BorderStroke(1.dp, if (settings.gpsStamp.enabled) EmeraldActive else Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier
                        .clickable {
                            val enable = !settings.gpsStamp.enabled
                            viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(enabled = enable)) }
                            if (enable && !viewModel.gpsTelemetryProvider.hasLocationPermission()) {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            } else if (enable) {
                                viewModel.onLocationPermissionGranted()
                            }
                        }
                        .testTag("hud_gps_stamp_toggle")
                ) {
                    Text(
                        text = if (settings.gpsStamp.enabled) "GPS ON" else "GPS",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (settings.gpsStamp.enabled) ObsidianBlack else Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                // GPS Manual Lat/Long & Location Name Editor pill
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (gpsTelemetry.isManualOverride) ProAmber.copy(alpha = 0.25f) else ObsidianBlack.copy(alpha = 0.60f),
                    border = BorderStroke(
                        1.dp,
                        if (gpsTelemetry.isManualOverride) ProAmber else Color.White.copy(alpha = 0.22f)
                    ),
                    modifier = Modifier
                        .clickable { showManualGpsDialog = true }
                        .testTag("hud_gps_edit_button")
                ) {
                    Text(
                        text = if (gpsTelemetry.isManualOverride) "GPS Edit*" else "GPS Edit",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (gpsTelemetry.isManualOverride) ProAmber else Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                // QR / Barcode Live Scanner toggle pill
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (settings.qrScannerEnabled) OpticalCyan else ObsidianBlack.copy(alpha = 0.60f),
                    border = BorderStroke(1.dp, if (settings.qrScannerEnabled) OpticalCyan else Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier
                        .clickable {
                            viewModel.updateSettings { it.copy(qrScannerEnabled = !it.qrScannerEnabled) }
                        }
                        .testTag("hud_qr_toggle")
                ) {
                    Text(
                        text = if (settings.qrScannerEnabled) "QR ON" else "QR",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (settings.qrScannerEnabled) ObsidianBlack else Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                // Document Scan toggle pill
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (settings.documentScanEnabled) ProAmber else ObsidianBlack.copy(alpha = 0.60f),
                    border = BorderStroke(1.dp, if (settings.documentScanEnabled) ProAmber else Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier
                        .clickable {
                            viewModel.updateSettings { it.copy(documentScanEnabled = !it.documentScanEnabled) }
                        }
                        .testTag("hud_doc_scan_toggle")
                ) {
                    Text(
                        text = if (settings.documentScanEnabled) "DOC ON" else "DOC",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (settings.documentScanEnabled) ObsidianBlack else Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Recording timer / Audio meter / Live Histogram row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                if (uiState.isRecording) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = RecordCrimson,
                        modifier = Modifier.padding(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val totalSec = uiState.recordingDurationMs / 1000
                            val mm = totalSec / 60
                            val ss = totalSec % 60
                            Text(
                                text = String.format(Locale.US, "REC %02d:%02d", mm, ss),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val meterBars = (uiState.audioAmplitude * 5).toInt().coerceIn(1, 5)
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                repeat(5) { idx ->
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height((6 + idx * 2).dp)
                                            .background(
                                                if (idx < meterBars) Color.White else Color.White.copy(alpha = 0.25f),
                                                RoundedCornerShape(2.dp)
                                            )
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Branding + Active Optical Telemetry + AE/AF Lock + Live 3A/OIS + Stability warnings
                    val hw = uiState.hardwareTelemetry
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianBlack.copy(alpha = 0.55f)
                            ) {
                                val zTel = uiState.zoomTelemetry
                                Text(
                                    text = "DS PRO • ${zTel?.activeLensLabel ?: "Wide"} • ${settings.photoResolution.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            val aeAfLocked = uiState.proState.aeAfLocked
                            val afColor = when {
                                aeAfLocked -> ObsidianBlack
                                hw.isAfFailed -> RecordCrimson
                                else -> EmeraldActive
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (aeAfLocked) ProAmber else ObsidianBlack.copy(alpha = 0.55f),
                                border = BorderStroke(
                                    1.dp,
                                    when {
                                        aeAfLocked -> ProAmber
                                        hw.isAfFailed -> RecordCrimson
                                        else -> Color.White.copy(alpha = 0.16f)
                                    }
                                ),
                                modifier = Modifier
                                    .clickable { viewModel.toggleAeAfLock() }
                                    .testTag("ae_af_lock_pill")
                            ) {
                                Text(
                                    text = if (aeAfLocked) "AE/AF LOCK" else hw.afStateLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = afColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        // Compact live ISO / Shutter / OIS / Quality badge
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ObsidianBlack.copy(alpha = 0.52f)
                        ) {
                            val oisTag = if (hw.oisActive) " • OIS" else ""
                            Text(
                                text = "ISO ${hw.iso} • ${hw.shutterLabel}$oisTag • ${settings.photoQualityProfile.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TitaniumTextSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }

                        if (hw.isAfFailed && !uiState.proState.aeAfLocked) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = RecordCrimson.copy(alpha = 0.86f)
                            ) {
                                Text(
                                    text = "Soft Focus — Tap subject to lock AF",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        } else if ((orientation.isCameraShaking || hw.isSlowShutterRisk) && uiState.activeMode != CameraMode.VIDEO && uiState.activeMode != CameraMode.SLOW_MOTION) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = RecordCrimson.copy(alpha = 0.82f)
                            ) {
                                Text(
                                    text = if (hw.isSlowShutterRisk) "Slow Shutter ${hw.shutterLabel} — Hold Steady" else "Hold Steady — Motion Blur Risk",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        } else if (uiState.liveTelemetry?.lowLightRecommended == true && uiState.activeMode == CameraMode.PHOTO) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = NightIndigo.copy(alpha = 0.80f),
                                modifier = Modifier.clickable { viewModel.selectMode(CameraMode.NIGHT) }
                            ) {
                                Text(
                                    text = "Low Light • Tap for Night Mode",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                if (settings.histogramOverlayEnabled || (uiState.activeMode == CameraMode.PRO && uiState.proState.histogramVisible)) {
                    LiveHistogramCard(telemetry = uiState.liveTelemetry)
                }
            }

            // Live QR / Barcode decoded result card
            lastQrResult?.let { decoded ->
                Spacer(modifier = Modifier.height(6.dp))
                QrScanResultBanner(
                    result = decoded,
                    onDismiss = { viewModel.dismissQrResult() }
                )
            }
        }

        // Timer Countdown Display
        if (uiState.timerCountdownSec > 0) {
            Box(modifier = Modifier.align(Alignment.Center)) {
                Text(
                    text = "${uiState.timerCountdownSec}",
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 84.sp),
                    color = ProAmber
                )
            }
        }

        // Transient Status / Error Banner
        val bannerText = uiState.errorMessage ?: uiState.statusMessage
        if (bannerText != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (uiState.errorMessage != null) RecordCrimson else ObsidianBlack.copy(alpha = 0.84f),
                border = BorderStroke(1.dp, if (uiState.errorMessage != null) RecordCrimson else ProAmber.copy(alpha = 0.5f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
            ) {
                Text(
                    text = bannerText,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        // Bottom Camera Control Deck
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, ObsidianBlack.copy(alpha = 0.88f), ObsidianBlack)
                    )
                )
                .navigationBarsPadding()
                .padding(bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Pro Manual Deck OR Mode-Specific Controls
            if (uiState.activeMode == CameraMode.PRO) {
                ProManualControlDeck(
                    proState = uiState.proState,
                    report = report,
                    settings = settings,
                    onUpdatePro = { viewModel.updateProState(it) },
                    onUpdateSettings = { viewModel.updateSettings(it) },
                    onSelectLensZoom = { viewModel.setZoom(it) }
                )
                Spacer(modifier = Modifier.height(10.dp))
            } else {
                ModeSpecificControlStrip(
                    mode = uiState.activeMode,
                    portraitFStop = uiState.portraitFStop,
                    nightDuration = uiState.nightDurationLabel,
                    timeLapseIntervalMs = uiState.timeLapseIntervalMs,
                    timeLapseRunning = uiState.isTimeLapseRunning,
                    timeLapseFrames = uiState.timeLapseFrameCount,
                    panoRunning = uiState.isPanoRunning,
                    panoFrames = uiState.panoFrameCount,
                    slowMoBackendLabel = uiState.slowMoBackendLabel,
                    activeSlowMoFps = uiState.activeSlowMoFps,
                    settings = settings,
                    report = report,
                    onPortraitFStopChange = { viewModel.setPortraitFStop(it) },
                    onLightingChange = { lm -> viewModel.updateSettings { it.copy(portraitLighting = lm) } },
                    onNightDurationChange = { viewModel.setNightDuration(it) },
                    onTimeLapseIntervalChange = { viewModel.setTimeLapseInterval(it) },
                    onSelectSlowMoPreset = { viewModel.selectSlowMotionPreset(it) },
                    onFinishPano = { viewModel.finishPanorama() },
                    onUpdateSettings = { viewModel.updateSettings(it) }
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            // Zoom Bar (0.5x .. 100x)
            ZoomControlStrip(
                currentZoom = uiState.zoomRatio,
                presets = uiState.zoomPresets,
                telemetry = uiState.zoomTelemetry,
                onSelectZoom = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    viewModel.setZoom(it)
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Horizontal Mode Carousel
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)
            ) {
                items(CameraMode.entries) { mode ->
                    val selected = uiState.activeMode == mode
                    Text(
                        text = mode.shortLabel,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = 1.sp
                        ),
                        color = if (selected) ProAmber else Color.White.copy(alpha = 0.65f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                viewModel.selectMode(mode)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("mode_${mode.name}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Primary Capture Row: Gallery Thumbnail | Shutter | Switch Camera / Pause Video
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery Thumbnail Shortcut
                val thumbUri = uiState.lastCapturedUri ?: mediaItems.firstOrNull()?.uri
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(TitaniumSurface)
                        .border(1.5.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenGallery)
                        .testTag("open_gallery_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumbUri != null) {
                        Image(
                            painter = rememberAsyncImagePainter(thumbUri),
                            contentDescription = "Open Gallery",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = "Open Gallery",
                            tint = Color.White
                        )
                    }
                }

                // Tactile Main Shutter
                TactileShutterButton(
                    mode = uiState.activeMode,
                    isRecording = uiState.isRecording,
                    isTimeLapseRunning = uiState.isTimeLapseRunning,
                    isCapturing = uiState.isCapturing,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        viewModel.onShutterPressed()
                    }
                )

                // Right Action: Pause/Resume during video OR Flip Camera / Burst
                if (uiState.isRecording) {
                    IconButton(
                        onClick = { viewModel.togglePauseVideo() },
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(TitaniumSurface)
                            .testTag("pause_resume_video_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.isRecordingPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (uiState.isRecordingPaused) "Resume recording" else "Pause recording",
                            tint = Color.White
                        )
                    }
                } else {
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            viewModel.toggleFrontRearCamera()
                        },
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(TitaniumSurface)
                            .testTag("flip_camera_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cameraswitch,
                            contentDescription = "Switch front and rear camera",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }

    if (showQuickDrawer) {
        ModalBottomSheet(
            onDismissRequest = { showQuickDrawer = false },
            containerColor = TitaniumSurface,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding()
            ) {
                Text("Quick Camera Controls", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Spacer(modifier = Modifier.height(14.dp))

                Text("Photo Quality Tier", style = MaterialTheme.typography.labelMedium, color = EmeraldActive)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PhotoQualityProfile.entries.forEach { profile ->
                        val sel = settings.photoQualityProfile == profile
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) EmeraldActive else ObsidianBlack,
                            border = BorderStroke(1.dp, if (sel) EmeraldActive else TitaniumBorder),
                            modifier = Modifier
                                .clickable {
                                    viewModel.updateSettings {
                                        it.copy(
                                            photoQualityProfile = profile,
                                            maximumQualityCapture = profile.maximizeHardwarePipeline
                                        )
                                    }
                                }
                                .testTag("quick_quality_${profile.name}")
                        ) {
                            Text(
                                text = profile.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sel) ObsidianBlack else Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text("Photographic Styles", style = MaterialTheme.typography.labelMedium, color = ProAmber)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PhotographicStyle.entries.forEach { style ->
                        val sel = settings.photographicStyle == style
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) ProAmber else ObsidianBlack,
                            border = BorderStroke(1.dp, if (sel) ProAmber else TitaniumBorder),
                            modifier = Modifier.clickable {
                                viewModel.updateSettings { it.copy(photographicStyle = style) }
                            }
                        ) {
                            Text(
                                text = style.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sel) ObsidianBlack else Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text("Aspect Ratio & Self-Timer", style = MaterialTheme.typography.labelMedium, color = OpticalCyan)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AspectRatioOption.entries.forEach { ar ->
                        val sel = settings.aspectRatio == ar
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) OpticalCyan else ObsidianBlack,
                            modifier = Modifier.clickable {
                                viewModel.updateSettings { it.copy(aspectRatio = ar) }
                            }
                        ) {
                            Text(
                                text = ar.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sel) ObsidianBlack else Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                    TimerOption.entries.forEach { tm ->
                        val sel = settings.timerOption == tm
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) ProAmber else ObsidianBlack,
                            modifier = Modifier.clickable {
                                viewModel.updateSettings { it.copy(timerOption = tm) }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Timer, contentDescription = null, tint = if (sel) ObsidianBlack else Color.White, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(tm.label, style = MaterialTheme.typography.labelMedium, color = if (sel) ObsidianBlack else Color.White)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianBlack,
                        border = BorderStroke(1.dp, TitaniumBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                showQuickDrawer = false
                                viewModel.captureBurstSequence(5)
                            }
                            .testTag("burst_5_shots_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Rounded.BurstMode, contentDescription = null, tint = ProAmber)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Burst (5×)", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianBlack,
                        border = BorderStroke(1.dp, ProAmber.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                showQuickDrawer = false
                                onOpenAiStudio()
                            }
                            .testTag("quick_ai_studio_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = ProAmber)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("AI Studio", style = MaterialTheme.typography.titleMedium, color = ProAmber)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianBlack,
                    border = BorderStroke(1.dp, if (settings.maximumQualityCapture) EmeraldActive else TitaniumBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.updateSettings { it.copy(maximumQualityCapture = !it.maximumQualityCapture) }
                        }
                        .testTag("quick_max_clarity_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Max Clarity Photo Pipeline", style = MaterialTheme.typography.titleMedium, color = Color.White)
                            Text(
                                "OIS + high-quality demosaic + 98% JPEG",
                                style = MaterialTheme.typography.labelSmall,
                                color = TitaniumTextSecondary
                            )
                        }
                        Text(
                            text = if (settings.maximumQualityCapture) "ON" else "SPEED",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (settings.maximumQualityCapture) EmeraldActive else ProAmber
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Pro Stamp & Tools", style = MaterialTheme.typography.labelMedium, color = EmeraldActive)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (settings.gpsStamp.enabled) EmeraldActive else ObsidianBlack,
                        border = BorderStroke(1.dp, if (settings.gpsStamp.enabled) EmeraldActive else TitaniumBorder),
                        modifier = Modifier.clickable {
                            val enable = !settings.gpsStamp.enabled
                            viewModel.updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(enabled = enable)) }
                            if (enable && !viewModel.gpsTelemetryProvider.hasLocationPermission()) {
                                locationPermissionLauncher.launch(
                                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                                )
                            }
                        }
                    ) {
                        Text(
                            text = if (settings.gpsStamp.enabled) "GPS Card: ON" else "GPS Card",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (settings.gpsStamp.enabled) ObsidianBlack else Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (gpsTelemetry.isManualOverride) ProAmber else ObsidianBlack,
                        border = BorderStroke(1.dp, if (gpsTelemetry.isManualOverride) ProAmber else TitaniumBorder),
                        modifier = Modifier.clickable {
                            showQuickDrawer = false
                            showManualGpsDialog = true
                        }
                    ) {
                        Text(
                            text = "Edit Lat/Long",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (gpsTelemetry.isManualOverride) ObsidianBlack else Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (settings.gpsStamp.timestampOnlyMode) ProAmber else ObsidianBlack,
                        border = BorderStroke(1.dp, if (settings.gpsStamp.timestampOnlyMode) ProAmber else TitaniumBorder),
                        modifier = Modifier.clickable {
                            viewModel.updateSettings {
                                it.copy(
                                    gpsStamp = it.gpsStamp.copy(
                                        enabled = true,
                                        timestampOnlyMode = !it.gpsStamp.timestampOnlyMode
                                    )
                                )
                            }
                        }
                    ) {
                        Text(
                            text = "Timestamp Only",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (settings.gpsStamp.timestampOnlyMode) ObsidianBlack else Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (settings.histogramOverlayEnabled) OpticalCyan else ObsidianBlack,
                        border = BorderStroke(1.dp, if (settings.histogramOverlayEnabled) OpticalCyan else TitaniumBorder),
                        modifier = Modifier.clickable {
                            viewModel.updateSettings { it.copy(histogramOverlayEnabled = !it.histogramOverlayEnabled) }
                        }
                    ) {
                        Text(
                            text = if (settings.histogramOverlayEnabled) "Histogram: ON" else "Histogram",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (settings.histogramOverlayEnabled) ObsidianBlack else Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    DocumentScanFilter.entries.forEach { df ->
                        val sel = settings.documentScanEnabled && settings.documentScanFilter == df
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) ProAmber else ObsidianBlack,
                            border = BorderStroke(1.dp, if (sel) ProAmber else TitaniumBorder),
                            modifier = Modifier.clickable {
                                viewModel.updateSettings { it.copy(documentScanEnabled = true, documentScanFilter = df) }
                            }
                        ) {
                            Text(
                                text = "Doc: ${df.label}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sel) ObsidianBlack else Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianBlack,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showQuickDrawer = false
                            onOpenAbout()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = TitaniumTextSecondary)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("About DS Camera Pro • DS WebCraft", style = MaterialTheme.typography.bodyLarge, color = Color.White)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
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
