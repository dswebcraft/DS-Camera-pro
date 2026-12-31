package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaActionSound
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.camera.view.PreviewView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.example.ai.AiEnhancementConfig
import com.example.ai.AiEnhancementMode
import com.example.ai.ComputationalPhotoEngine
import com.example.ai.LiveTelemetryResult
import com.example.ai.PhotoPipelineReport
import com.example.camera.DeviceCameraReport
import com.example.camera.DsCameraController
import com.example.camera.HardwareCaptureTelemetry
import com.example.camera.OrientationLevelSensor
import com.example.camera.OrientationState
import com.example.camera.ProManualState
import com.example.camera.QrBarcodeScanner
import com.example.camera.QrScanResult
import com.example.camera.StartupDiagnostics
import com.example.camera.ZoomEngine
import com.example.camera.ZoomPreset
import com.example.camera.ZoomTelemetry
import com.example.data.AspectRatioOption
import com.example.data.CameraMode
import com.example.data.CameraSettings
import com.example.data.FlashPreference
import com.example.data.ImageFormatOption
import com.example.data.PhotoQualityProfile
import com.example.data.PhotographicStyle
import com.example.data.SettingsRepository
import com.example.data.SlowMotionPreset
import com.example.data.StorageStats
import com.example.licensing.LicenseAccountState
import com.example.licensing.LicenseRepository
import com.example.location.GpsStampRenderer
import com.example.location.GpsTelemetryProvider
import com.example.location.GpsTelemetrySnapshot
import com.example.media.DocumentScanEngine
import com.example.media.MediaItem
import com.example.media.MediaRepository
import com.example.media.VideoEditorEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

data class CameraUiState(
    val isInitialized: Boolean = false,
    val activeMode: CameraMode = CameraMode.PHOTO,
    val isFrontCamera: Boolean = false,
    val zoomRatio: Float = 1.0f,
    val minHardwareZoom: Float = 1.0f,
    val maxHardwareZoom: Float = 8.0f,
    val zoomTelemetry: ZoomTelemetry? = null,
    val zoomPresets: List<ZoomPreset> = emptyList(),
    val proState: ProManualState = ProManualState(),
    val liveTelemetry: LiveTelemetryResult? = null,
    val hardwareTelemetry: HardwareCaptureTelemetry = HardwareCaptureTelemetry(),
    val lastPhotoPipelineReport: PhotoPipelineReport? = null,
    val portraitFStop: Float = 2.8f,
    val nightDurationLabel: String = "Auto",
    val timeLapseIntervalMs: Long = 1000L,
    val isTimeLapseRunning: Boolean = false,
    val timeLapseFrameCount: Int = 0,
    val isPanoRunning: Boolean = false,
    val panoFrameCount: Int = 0,
    val isRecording: Boolean = false,
    val isRecordingPaused: Boolean = false,
    val recordingDurationMs: Long = 0L,
    val audioAmplitude: Double = 0.0,
    val isCapturing: Boolean = false,
    val burstCount: Int = 0,
    val timerCountdownSec: Int = 0,
    val shutterFlashVisible: Boolean = false,
    val slowMoBackendLabel: String = "Standby",
    val activeSlowMoFps: Int = 30,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val lastCapturedUri: Uri? = null
)

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "CameraViewModel"
        private const val MIN_REQUIRED_FREE_BYTES = 50L * 1024L * 1024L
        private const val LOW_STORAGE_WARN_BYTES = 200L * 1024L * 1024L
    }

    val settingsRepository = SettingsRepository(application)
    val mediaRepository = MediaRepository(application)
    val licenseRepository = LicenseRepository(application)
    val gpsTelemetryProvider = GpsTelemetryProvider(application)
    private val cameraController = DsCameraController(application, mediaRepository)
    private val orientationSensor = OrientationLevelSensor(application)
    private val shutterSound = MediaActionSound()

    val licenseState: StateFlow<LicenseAccountState> = licenseRepository.state
    val gpsTelemetry: StateFlow<GpsTelemetrySnapshot> = gpsTelemetryProvider.telemetry
    val mapTileBitmap: StateFlow<Bitmap?> = gpsTelemetryProvider.mapTileBitmap

    private val _lastQrResult = MutableStateFlow<QrScanResult?>(null)
    val lastQrResult: StateFlow<QrScanResult?> = _lastQrResult.asStateFlow()

    val settings: StateFlow<CameraSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, CameraSettings())

    val favoriteUris: StateFlow<Set<String>> = settingsRepository.favoriteUrisFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val mediaItems: StateFlow<List<MediaItem>> = mediaRepository.observeDeviceMedia()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val orientationState: StateFlow<OrientationState> = orientationSensor.observeOrientation()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OrientationState())

    private val _hardwareReport = MutableStateFlow<DeviceCameraReport?>(null)
    val hardwareReport: StateFlow<DeviceCameraReport?> = _hardwareReport.asStateFlow()

    private val _startupDiagnostics = MutableStateFlow(StartupDiagnostics())
    val startupDiagnostics: StateFlow<StartupDiagnostics> = _startupDiagnostics.asStateFlow()

    private val _uiState = MutableStateFlow(
        CameraUiState(activeMode = settingsRepository.getDefaultModeFast())
    )
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    val storageStats: StateFlow<StorageStats> = mediaItems.combine(settings) { items, _ ->
        val appUsed = items.sumOf { it.sizeBytes }
        settingsRepository.getStorageStats(appUsed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), settingsRepository.getStorageStats())

    private var timerJob: Job? = null
    private var timeLapseJob: Job? = null
    private var zoomAnimJob: Job? = null
    private var directSlowMoTimerJob: Job? = null
    private val timeLapseFrames = mutableListOf<Bitmap>()
    private val panoFrames = mutableListOf<Bitmap>()

    private var lastLifecycleOwner: LifecycleOwner? = null
    private var lastPreviewView: PreviewView? = null
    private var lastFullScreenRatio: Float = 9f / 20f
    private var lastShutterElapsedMs: Long = 0L

    init {
        // Phase 1: Acquire CameraProvider immediately so viewfinder opens sub-second
        viewModelScope.launch {
            try {
                cameraController.initializeProviderFast()
                _uiState.value = _uiState.value.copy(
                    isInitialized = true,
                    activeMode = settingsRepository.getDefaultModeFast()
                )
                _startupDiagnostics.value = cameraController.lastDiagnostics

                // Phase 2: Async hardware scan + extension init without blocking live preview
                val report = cameraController.detectCapabilitiesAsync()
                _hardwareReport.value = report
                _startupDiagnostics.value = cameraController.lastDiagnostics
                refreshZoomTelemetry(_uiState.value.zoomRatio)

                // Ensure selected slow-motion preset matches real device hardware
                val currentSlowMo = settings.value.slowMotionPreset
                val nearest = report.nearestSlowMotionPreset(currentSlowMo)
                if (nearest != null && nearest != currentSlowMo) {
                    settingsRepository.updateSettings { it.copy(slowMotionPreset = nearest) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Hardware initialization error", e)
                _uiState.value = _uiState.value.copy(
                    isInitialized = true,
                    errorMessage = e.localizedMessage ?: "Failed to detect camera sensors."
                )
            }
        }

        // Load tactile audio feedback asynchronously so it never slows startup
        viewModelScope.launch {
            runCatching { shutterSound.load(MediaActionSound.SHUTTER_CLICK) }
            runCatching { shutterSound.load(MediaActionSound.START_VIDEO_RECORDING) }
            runCatching { shutterSound.load(MediaActionSound.STOP_VIDEO_RECORDING) }
        }

        // Attach QR / Barcode live scanner hook dynamically when enabled in settings
        viewModelScope.launch {
            settings.collect { s ->
                if (s.gpsStamp.enabled) {
                    gpsTelemetryProvider.start()
                } else {
                    gpsTelemetryProvider.stop()
                }
                cameraController.onQrFrameAnalyzer = if (s.qrScannerEnabled) {
                    { proxy ->
                        val decoded = QrBarcodeScanner.scanFrameIfDue(proxy)
                        if (decoded != null) {
                            _lastQrResult.value = decoded
                        }
                    }
                } else {
                    null
                }
            }
        }
    }

    fun dismissQrResult() {
        _lastQrResult.value = null
    }

    fun onLocationPermissionGranted() {
        gpsTelemetryProvider.refreshLocationSubscription()
        gpsTelemetryProvider.start()
    }

    fun applyManualGpsLocation(
        latitude: Double,
        longitude: Double,
        locationName: String = "",
        streetAddress: String = ""
    ) {
        gpsTelemetryProvider.applyManualLocation(
            latitude = latitude,
            longitude = longitude,
            locationName = locationName,
            streetAddress = streetAddress
        )
        updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(enabled = true)) }
    }

    fun useLiveGpsLocation() {
        gpsTelemetryProvider.clearManualLocationAndUseLiveGps()
        updateSettings { it.copy(gpsStamp = it.gpsStamp.copy(enabled = true)) }
    }

    private fun applyPostCaptureOverlays(
        source: Bitmap,
        currentSettings: CameraSettings
    ): Bitmap {
        var working = source
        if (currentSettings.documentScanEnabled) {
            val scanned = DocumentScanEngine.processDocumentScan(working, currentSettings.documentScanFilter)
            if (scanned !== working) {
                working.recycle()
                working = scanned
            }
        }
        val showFreeBadge = licenseState.value.shouldShowGpsWatermarkBadge()
        val stamped = GpsStampRenderer.applyOverlaysToBitmap(
            source = working,
            gpsSettings = currentSettings.gpsStamp,
            telemetry = gpsTelemetry.value,
            mapTile = mapTileBitmap.value,
            customWatermarkEnabled = currentSettings.customWatermarkEnabled,
            customWatermarkText = currentSettings.customWatermarkText,
            showFreeAppWatermark = showFreeBadge
        )
        if (stamped !== working) {
            working.recycle()
            working = stamped
        }
        return working
    }

    fun bindViewfinder(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        fullScreenRatio: Float = lastFullScreenRatio,
        forceRebind: Boolean = false
    ) {
        lastLifecycleOwner = lifecycleOwner
        lastPreviewView = previewView
        if (fullScreenRatio > 0.2f) {
            lastFullScreenRatio = fullScreenRatio
        }
        if (!_uiState.value.isInitialized) return
        val current = _uiState.value
        cameraController.bindCamera(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            mode = current.activeMode,
            isFrontCamera = current.isFrontCamera,
            settings = settings.value,
            proState = current.proState,
            zoomRatio = current.zoomRatio,
            fullScreenRatio = lastFullScreenRatio,
            forceRebind = forceRebind,
            onTelemetry = { telemetry ->
                _uiState.value = _uiState.value.copy(liveTelemetry = telemetry)
            },
            onHardwareTelemetry = { hwTelemetry ->
                _uiState.value = _uiState.value.copy(hardwareTelemetry = hwTelemetry)
            },
            onZoomBoundsChanged = { minZ, maxZ ->
                _uiState.value = _uiState.value.copy(
                    minHardwareZoom = minZ,
                    maxHardwareZoom = maxZ
                )
                refreshZoomTelemetry(_uiState.value.zoomRatio)
            },
            onSlowMoBackendResolved = { label, fps ->
                _uiState.value = _uiState.value.copy(
                    slowMoBackendLabel = label,
                    activeSlowMoFps = fps
                )
            },
            onError = { err ->
                _uiState.value = _uiState.value.copy(errorMessage = err)
            }
        )
        _startupDiagnostics.value = cameraController.lastDiagnostics
    }

    fun onPreviewFirstFrame() {
        cameraController.markFirstFrameRendered()
        _startupDiagnostics.value = cameraController.lastDiagnostics
    }

    fun onAppBackgroundedOrInterrupted() {
        // Safely finalize active video/slow-motion/time-lapse capture on incoming call or background
        if (_uiState.value.isRecording) {
            stopVideoRecording()
        }
        if (_uiState.value.isTimeLapseRunning) {
            stopTimeLapse()
        }
        timerJob?.cancel()
        gpsTelemetryProvider.stop()
        cameraController.invalidateBindCache()
    }

    fun onAppResumed() {
        if (settings.value.gpsStamp.enabled) {
            gpsTelemetryProvider.start()
        }
        if (_uiState.value.isInitialized && !_uiState.value.isRecording) {
            rebindIfAttached(force = false)
        }
    }

    private fun rebindIfAttached(force: Boolean = false) {
        val owner = lastLifecycleOwner ?: return
        val pv = lastPreviewView ?: return
        bindViewfinder(owner, pv, fullScreenRatio = lastFullScreenRatio, forceRebind = force)
    }

    fun selectMode(mode: CameraMode) {
        if (_uiState.value.isRecording || _uiState.value.isTimeLapseRunning) return
        _uiState.value = _uiState.value.copy(
            activeMode = mode,
            zoomRatio = if (mode == CameraMode.MACRO) 2.0f else 1.0f,
            statusMessage = null,
            errorMessage = null
        )
        refreshZoomTelemetry(_uiState.value.zoomRatio)
        rebindIfAttached(force = false)
    }

    fun selectSlowMotionPreset(preset: SlowMotionPreset) {
        if (_uiState.value.isRecording) return
        val report = _hardwareReport.value
        if (report != null && report.supportedSlowMotionPresets.isNotEmpty() && !report.supportedSlowMotionPresets.contains(preset)) {
            val nearest = report.nearestSlowMotionPreset(preset)
            _uiState.value = _uiState.value.copy(
                statusMessage = "${preset.label} unsupported — using ${nearest?.label ?: "${report.maxSlowMotionFps} FPS"}"
            )
            if (nearest != null) {
                viewModelScope.launch {
                    settingsRepository.updateSettings { it.copy(slowMotionPreset = nearest) }
                    rebindIfAttached(force = false)
                }
            }
            return
        }
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(slowMotionPreset = preset) }
            rebindIfAttached(force = false)
        }
    }

    fun toggleFrontRearCamera() {
        if (_uiState.value.isRecording) return
        val nextFront = !_uiState.value.isFrontCamera
        _uiState.value = _uiState.value.copy(
            isFrontCamera = nextFront,
            zoomRatio = 1.0f,
            statusMessage = null,
            errorMessage = null
        )
        refreshZoomTelemetry(1.0f)
        rebindIfAttached(force = false)
    }

    fun setAspectRatio(aspectRatio: AspectRatioOption) {
        if (_uiState.value.isRecording) return
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(aspectRatio = aspectRatio) }
            rebindIfAttached(force = false)
        }
    }

    fun toggleFrontMirroring() {
        val next = !settings.value.frontMirroringEnabled
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(frontMirroringEnabled = next) }
            _uiState.value = _uiState.value.copy(
                statusMessage = if (next) "Mirror Selfies: ON" else "Mirror Selfies: OFF (True View)"
            )
            rebindIfAttached(force = false)
        }
    }

    fun setZoom(zoom: Float, smooth: Boolean = true) {
        val minZ = _uiState.value.minHardwareZoom
        val target = zoom.coerceIn(minZ, 100f)
        if (!smooth || abs(target - _uiState.value.zoomRatio) < 0.15f) {
            zoomAnimJob?.cancel()
            cameraController.setZoom(target)
            _uiState.value = _uiState.value.copy(zoomRatio = target)
            refreshZoomTelemetry(target)
            return
        }
        zoomAnimJob?.cancel()
        zoomAnimJob = viewModelScope.launch {
            val start = _uiState.value.zoomRatio
            val steps = 8
            for (i in 1..steps) {
                val frac = i / steps.toFloat()
                val eased = 1f - (1f - frac) * (1f - frac)
                val z = start + (target - start) * eased
                cameraController.setZoom(z)
                _uiState.value = _uiState.value.copy(zoomRatio = z)
                refreshZoomTelemetry(z)
                delay(16L)
            }
        }
    }

    fun stepZoomByDelta(scaleFactor: Float) {
        setZoom(_uiState.value.zoomRatio * scaleFactor, smooth = false)
    }

    private fun refreshZoomTelemetry(requested: Float) {
        val report = _hardwareReport.value ?: return
        val state = _uiState.value
        val presets = ZoomEngine.buildPresets(
            minHardwareZoom = state.minHardwareZoom,
            maxHardwareZoom = state.maxHardwareZoom,
            report = report,
            isFrontCamera = state.isFrontCamera
        )
        val telemetry = ZoomEngine.resolveTelemetry(
            requestedZoom = requested,
            minHardwareZoom = state.minHardwareZoom,
            maxHardwareZoom = state.maxHardwareZoom,
            report = report,
            isFrontCamera = state.isFrontCamera
        )
        _uiState.value = _uiState.value.copy(
            zoomPresets = presets,
            zoomTelemetry = telemetry
        )
    }

    fun tapToFocus(previewView: PreviewView, x: Float, y: Float, lockAfAe: Boolean = false) {
        cameraController.tapToFocus(previewView, x, y, lockAfAe)
        if (lockAfAe) {
            _uiState.value = _uiState.value.copy(
                proState = _uiState.value.proState.copy(aeAfLocked = true),
                statusMessage = "AE/AF Locked"
            )
        } else if (_uiState.value.proState.aeAfLocked) {
            _uiState.value = _uiState.value.copy(
                proState = _uiState.value.proState.copy(aeAfLocked = false)
            )
            cameraController.setAeAfLock(false)
        }
    }

    fun toggleAeAfLock() {
        val next = !_uiState.value.proState.aeAfLocked
        _uiState.value = _uiState.value.copy(
            proState = _uiState.value.proState.copy(aeAfLocked = next),
            statusMessage = if (next) "AE/AF Locked" else "AE/AF Unlocked"
        )
        cameraController.setAeAfLock(next)
    }

    fun setEvOffset(evIndex: Int) {
        cameraController.setExposureCompensation(evIndex)
        updateProState { it.copy(evIndex = evIndex) }
    }

    fun cycleFlash() {
        val order = listOf(FlashPreference.OFF, FlashPreference.AUTO, FlashPreference.ON, FlashPreference.TORCH)
        val current = settings.value.flashPreference
        val next = order[(order.indexOf(current) + 1) % order.size]
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(flashPreference = next) }
            cameraController.applyFlashAndTorch(next)
        }
    }

    fun updateSettings(transform: (CameraSettings) -> CameraSettings) {
        viewModelScope.launch {
            settingsRepository.updateSettings(transform)
            delay(30)
            rebindIfAttached(force = false)
        }
    }

    fun updateProState(transform: (ProManualState) -> ProManualState) {
        val next = transform(_uiState.value.proState)
        _uiState.value = _uiState.value.copy(proState = next)
        val maxDiopters = _hardwareReport.value?.rearPrimary?.minFocusDistanceDiopters ?: 10f
        cameraController.applyProManualControls(next, maxDiopters)
    }

    fun setPortraitFStop(fStop: Float) {
        _uiState.value = _uiState.value.copy(portraitFStop = fStop.coerceIn(1.4f, 16f))
    }

    fun setNightDuration(label: String) {
        _uiState.value = _uiState.value.copy(nightDurationLabel = label)
    }

    fun setTimeLapseInterval(intervalMs: Long) {
        _uiState.value = _uiState.value.copy(timeLapseIntervalMs = intervalMs)
    }

    private fun hasSufficientStorageForCapture(): Boolean {
        val stats = settingsRepository.getStorageStats()
        if (stats.availableBytes in 1L until MIN_REQUIRED_FREE_BYTES) {
            _uiState.value = _uiState.value.copy(
                errorMessage = "Insufficient storage (<50 MB free). Free up space to continue."
            )
            return false
        }
        if (stats.availableBytes in MIN_REQUIRED_FREE_BYTES until LOW_STORAGE_WARN_BYTES) {
            _uiState.value = _uiState.value.copy(
                statusMessage = "Low storage warning: <200 MB remaining"
            )
        }
        return true
    }

    fun onShutterPressed() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastShutterElapsedMs < 240L) return // Duplicate capture debounce
        lastShutterElapsedMs = now

        val state = _uiState.value
        when (state.activeMode) {
            CameraMode.VIDEO, CameraMode.SLOW_MOTION -> {
                if (state.isRecording) stopVideoRecording() else startVideoRecording()
            }
            CameraMode.TIME_LAPSE -> {
                if (state.isTimeLapseRunning) stopTimeLapse() else startTimeLapse()
            }
            CameraMode.PANORAMA -> {
                startOrAddPanoFrame()
            }
            else -> {
                triggerPhotoCaptureWithTimer()
            }
        }
    }

    private fun triggerPhotoCaptureWithTimer() {
        if (!hasSufficientStorageForCapture()) return
        val timerSec = settings.value.timerOption.seconds
        if (timerSec <= 0) {
            executePhotoCapture()
            return
        }
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            for (s in timerSec downTo 1) {
                _uiState.value = _uiState.value.copy(timerCountdownSec = s)
                delay(1000L)
            }
            _uiState.value = _uiState.value.copy(timerCountdownSec = 0)
            executePhotoCapture()
        }
    }

    private fun executePhotoCapture() {
        if (_uiState.value.isCapturing) return
        if (!hasSufficientStorageForCapture()) return

        val mode = _uiState.value.activeMode
        val currentSettings = settings.value
        val telemetry = _uiState.value.zoomTelemetry
        val softCrop = telemetry?.softwareCropScale ?: 1f

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isCapturing = true, errorMessage = null)
            try {
                // Pre-capture focus convergence check unless AE/AF is locked or manual focus is active
                val isManualFocus = mode == CameraMode.PRO && _uiState.value.proState.isManualFocus
                val afResult = cameraController.convergeFocusAndCheckSuccess(
                    lastPreviewView,
                    isLocked = _uiState.value.proState.aeAfLocked || isManualFocus
                )
                val hwSnapshot = cameraController.lastHardwareTelemetry

                // Warn cleanly if camera shake is high during low-light or slow shutter
                val shakingLowLight = orientationState.value.isCameraShaking &&
                    (_uiState.value.liveTelemetry?.lowLightRecommended == true || hwSnapshot.isSlowShutterRisk)
                val jpegQuality = currentSettings.photoQualityProfile.jpegQuality
                val afWarnSuffix = if (!afResult.converged && afResult.retakeSuggestion != null) {
                    " (${afResult.retakeSuggestion})"
                } else ""

                triggerShutterFeedback()

                val isFront = _uiState.value.isFrontCamera
                val isRaw = !isFront && (
                    (mode == CameraMode.PRO && _uiState.value.proState.rawDngEnabled) ||
                        currentSettings.imageFormat == ImageFormatOption.RAW_DNG
                    )
                val shouldRunMultiFrameHdr = !isFront &&
                    softCrop <= 1.03f &&
                    !isRaw &&
                    mode == CameraMode.PHOTO &&
                    currentSettings.hdrEnabled &&
                    currentSettings.photoQualityProfile.multiFrameHdrCount >= 3 &&
                    (_uiState.value.liveTelemetry?.highDynamicRangeRecommended == true ||
                        !currentSettings.naturalProcessingEnabled)

                val hasPixelOverlay = currentSettings.gpsStamp.enabled ||
                    (currentSettings.customWatermarkEnabled && currentSettings.customWatermarkText.isNotBlank()) ||
                    currentSettings.documentScanEnabled

                val directFullResEligible = !isFront &&
                    !hasPixelOverlay &&
                    softCrop <= 1.03f &&
                    mode != CameraMode.NIGHT &&
                    mode != CameraMode.PORTRAIT &&
                    !shouldRunMultiFrameHdr &&
                    (isRaw ||
                        (currentSettings.photographicStyle == PhotographicStyle.NATURAL &&
                            !currentSettings.aiAutoEnhanceEnabled))

                if (directFullResEligible) {
                    val uri = runCatching {
                        cameraController.captureDirectToMediaStore(
                            isRawDng = isRaw,
                            prefix = if (mode == CameraMode.MACRO) "DS_MACRO" else "DS_PRO",
                            mimeType = "image/jpeg"
                        )
                    }.getOrElse { directErr ->
                        Log.w(TAG, "Direct MediaStore capture fell back to EXIF bitmap pipeline", directErr)
                        val fallback = cameraController.captureBitmapFrameWithExif()
                        val savedUri = mediaRepository.saveBitmapToGallery(
                            bitmap = fallback.bitmap,
                            prefix = if (mode == CameraMode.MACRO) "DS_MACRO" else "DS_PRO",
                            quality = jpegQuality,
                            exifAttributes = fallback.exifAttributes
                        ) ?: throw IllegalStateException("Failed to save photo to Gallery")
                        fallback.bitmap.recycle()
                        savedUri
                    }
                    val directReport = PhotoPipelineReport(
                        pipelineModeLabel = if (isRaw) "Native RAW + JPEG" else "Native Hardware ISP (${currentSettings.photoQualityProfile.label})",
                        resolutionLabel = "${currentSettings.photoResolution.label}",
                        frameCount = 1,
                        afStateLabel = afResult.afStateLabel,
                        oisActive = hwSnapshot.oisActive,
                        iso = hwSnapshot.iso,
                        shutterLabel = hwSnapshot.shutterLabel,
                        jpegQuality = jpegQuality
                    )
                    _uiState.value = _uiState.value.copy(
                        lastCapturedUri = uri,
                        lastPhotoPipelineReport = directReport,
                        statusMessage = when {
                            !afResult.converged && afResult.retakeSuggestion != null -> afResult.retakeSuggestion
                            isRaw -> "Full-Res RAW + JPEG saved"
                            shakingLowLight -> "Saved (hold steady — slow shutter ${hwSnapshot.shutterLabel})"
                            else -> "Max-Clarity Photo saved (${hwSnapshot.afStateLabel})$afWarnSuffix"
                        }
                    )
                } else if (shouldRunMultiFrameHdr) {
                    _uiState.value = _uiState.value.copy(statusMessage = "Capturing 3-frame HDR bracket…")
                    val bracketFrames = cameraController.captureExposureBracketFrames(_uiState.value.proState.evIndex)
                    val (fusedBmp, engineReport) = ComputationalPhotoEngine.processMultiFrameHdr(
                        frames = bracketFrames.map { it.bitmap },
                        naturalProcessing = currentSettings.naturalProcessingEnabled,
                        applyDenoise = currentSettings.noiseReductionEnabled,
                        preserveDetail = currentSettings.detailPreservationEnabled,
                        style = currentSettings.photographicStyle
                    )
                    val exifMap = bracketFrames.firstOrNull()?.exifAttributes.orEmpty()
                    bracketFrames.forEach { it.bitmap.recycle() }
                    val finalHdr = applyPostCaptureOverlays(fusedBmp, currentSettings)
                    val uri = mediaRepository.saveBitmapToGallery(
                        bitmap = finalHdr,
                        prefix = "DS_HDR",
                        quality = jpegQuality,
                        exifAttributes = exifMap
                    ) ?: throw IllegalStateException("Failed to save HDR photo to Gallery")
                    finalHdr.recycle()
                    val fullReport = engineReport.copy(
                        afStateLabel = afResult.afStateLabel,
                        oisActive = hwSnapshot.oisActive,
                        iso = hwSnapshot.iso,
                        shutterLabel = hwSnapshot.shutterLabel,
                        jpegQuality = jpegQuality
                    )
                    _uiState.value = _uiState.value.copy(
                        lastCapturedUri = uri,
                        lastPhotoPipelineReport = fullReport,
                        statusMessage = "Multi-Frame HDR ${fullReport.resolutionLabel} saved$afWarnSuffix"
                    )
                } else if (mode == CameraMode.NIGHT) {
                    _uiState.value = _uiState.value.copy(statusMessage = "Capturing multi-frame Night stack…")
                    val frameCount = when (_uiState.value.nightDurationLabel) {
                        "5s" -> 4
                        "3s" -> 3
                        else -> 3
                    }
                    val capturedFrames = mutableListOf<com.example.camera.CapturedFrameResult>()
                    repeat(frameCount) {
                        capturedFrames.add(cameraController.captureBitmapFrameWithExif())
                    }
                    val stacked = ComputationalPhotoEngine.processMultiFrameNight(
                        frames = capturedFrames.map { it.bitmap },
                        intensity = 0.78f,
                        applyDenoise = currentSettings.noiseReductionEnabled,
                        preserveDetail = currentSettings.detailPreservationEnabled
                    )
                    val zoomed = if (softCrop > 1.03f) {
                        ComputationalPhotoEngine.applyZoomCropAndSuperRes(stacked, softCrop).also { stacked.recycle() }
                    } else stacked
                    val exifMap = capturedFrames.firstOrNull()?.exifAttributes.orEmpty()
                    capturedFrames.forEach { it.bitmap.recycle() }
                    val finalNight = applyPostCaptureOverlays(zoomed, currentSettings)
                    val uri = mediaRepository.saveBitmapToGallery(
                        bitmap = finalNight,
                        prefix = if (isFront) "DS_SELFIE_NIGHT" else "DS_NIGHT",
                        quality = jpegQuality,
                        exifAttributes = exifMap
                    ) ?: throw IllegalStateException("Failed to save Night photo to Gallery")
                    finalNight.recycle()
                    val fullReport = ComputationalPhotoEngine.lastPipelineReport.copy(
                        afStateLabel = afResult.afStateLabel,
                        oisActive = hwSnapshot.oisActive,
                        iso = hwSnapshot.iso,
                        shutterLabel = hwSnapshot.shutterLabel,
                        jpegQuality = jpegQuality
                    )
                    _uiState.value = _uiState.value.copy(
                        lastCapturedUri = uri,
                        lastPhotoPipelineReport = fullReport,
                        statusMessage = "Night ${frameCount}× stack (${fullReport.alignmentShiftPx}px aligned) saved$afWarnSuffix"
                    )
                } else if (mode == CameraMode.PORTRAIT) {
                    val captured = cameraController.captureBitmapFrameWithExif()
                    val raw = captured.bitmap
                    val zoomed = if (softCrop > 1.03f) {
                        ComputationalPhotoEngine.applyZoomCropAndSuperRes(raw, softCrop).also { raw.recycle() }
                    } else raw
                    val portrait = ComputationalPhotoEngine.applyPortraitBokehAndLighting(
                        zoomed,
                        fStop = _uiState.value.portraitFStop,
                        lightingMode = currentSettings.portraitLighting,
                        hardwareFaces = hwSnapshot.detectedFaces,
                        preserveNaturalSkin = true
                    )
                    val resLabel = "${portrait.width}×${portrait.height}"
                    if (zoomed !== portrait) zoomed.recycle()
                    val finalPortrait = applyPostCaptureOverlays(portrait, currentSettings)
                    val uri = mediaRepository.saveBitmapToGallery(
                        bitmap = finalPortrait,
                        prefix = if (isFront) "DS_SELFIE_PORTRAIT" else "DS_PORTRAIT",
                        quality = jpegQuality,
                        exifAttributes = captured.exifAttributes
                    ) ?: throw IllegalStateException("Failed to save Portrait photo to Gallery")
                    finalPortrait.recycle()
                    val portraitReport = PhotoPipelineReport(
                        pipelineModeLabel = "Portrait Face-Matte f/${String.format(Locale.US, "%.1f", _uiState.value.portraitFStop)}",
                        resolutionLabel = resLabel,
                        frameCount = 1,
                        afStateLabel = afResult.afStateLabel,
                        oisActive = hwSnapshot.oisActive,
                        iso = captured.iso ?: hwSnapshot.iso,
                        shutterLabel = hwSnapshot.shutterLabel,
                        jpegQuality = jpegQuality
                    )
                    _uiState.value = _uiState.value.copy(
                        lastCapturedUri = uri,
                        lastPhotoPipelineReport = portraitReport,
                        statusMessage = "Portrait f/${String.format(Locale.US, "%.1f", _uiState.value.portraitFStop)} saved$afWarnSuffix"
                    )
                } else {
                    val captured = cameraController.captureBitmapFrameWithExif()
                    val raw = captured.bitmap
                    var processed = if (softCrop > 1.03f) {
                        ComputationalPhotoEngine.applyZoomCropAndSuperRes(raw, softCrop).also { raw.recycle() }
                    } else raw

                    if (currentSettings.aiAutoEnhanceEnabled) {
                        val aiMode = when {
                            isFront -> AiEnhancementMode.FACE_ENHANCE
                            currentSettings.hdrEnabled && _uiState.value.liveTelemetry?.lowLightRecommended != true ->
                                AiEnhancementMode.DETAIL_RECOVERY
                            _uiState.value.liveTelemetry?.lowLightRecommended == true ->
                                AiEnhancementMode.NIGHT_PHOTO_ENHANCE
                            else -> AiEnhancementMode.AUTO_ENHANCE
                        }
                        val enhanced = ComputationalPhotoEngine.enhanceBitmap(
                            processed,
                            AiEnhancementConfig(
                                mode = aiMode,
                                intensity = if (currentSettings.naturalProcessingEnabled) 0.44f else 0.62f,
                                photographicStyle = currentSettings.photographicStyle,
                                preserveNaturalSkin = true
                            )
                        )
                        if (enhanced !== processed) processed.recycle()
                        processed = enhanced
                    } else if (isFront && currentSettings.detailPreservationEnabled) {
                        // Gentle skin-safe natural selfie clarity enhancement without heavy smoothing
                        val selfiePolished = ComputationalPhotoEngine.enhanceBitmap(
                            processed,
                            AiEnhancementConfig(
                                mode = AiEnhancementMode.FACE_ENHANCE,
                                intensity = 0.36f,
                                photographicStyle = currentSettings.photographicStyle,
                                preserveNaturalSkin = true
                            )
                        )
                        if (selfiePolished !== processed) processed.recycle()
                        processed = selfiePolished
                    } else if (currentSettings.photographicStyle != PhotographicStyle.NATURAL) {
                        val styled = ComputationalPhotoEngine.applyPhotographicStyle(
                            processed,
                            currentSettings.photographicStyle,
                            preserveNaturalSkin = true
                        )
                        if (styled !== processed) processed.recycle()
                        processed = styled
                    }

                    processed = applyPostCaptureOverlays(processed, currentSettings)
                    val outRes = "${processed.width}×${processed.height}"
                    val prefix = when {
                        currentSettings.documentScanEnabled -> "DS_SCAN"
                        isFront -> "DS_SELFIE"
                        mode == CameraMode.MACRO -> "DS_MACRO"
                        currentSettings.gpsStamp.enabled -> "DS_GPS"
                        else -> "DS_PRO"
                    }
                    val uri = mediaRepository.saveBitmapToGallery(
                        processed,
                        prefix = prefix,
                        quality = jpegQuality,
                        exifAttributes = captured.exifAttributes
                    ) ?: throw IllegalStateException("Failed to save photo to Gallery")
                    processed.recycle()
                    val report = ComputationalPhotoEngine.lastPipelineReport.copy(
                        pipelineModeLabel = when {
                            softCrop > 1.03f -> "AI Super-Res ${telemetry?.requestedZoom?.toInt()}×"
                            isFront -> "Selfie Natural Clarity (${if (currentSettings.frontMirroringEnabled) "Mirrored" else "True View"})"
                            currentSettings.aiAutoEnhanceEnabled -> "AI Enhanced (${currentSettings.photographicStyle.label})"
                            else -> "Style: ${currentSettings.photographicStyle.label}"
                        },
                        resolutionLabel = outRes,
                        afStateLabel = afResult.afStateLabel,
                        oisActive = hwSnapshot.oisActive,
                        iso = captured.iso ?: hwSnapshot.iso,
                        shutterLabel = hwSnapshot.shutterLabel,
                        jpegQuality = jpegQuality
                    )
                    _uiState.value = _uiState.value.copy(
                        lastCapturedUri = uri,
                        lastPhotoPipelineReport = report,
                        statusMessage = when {
                            !afResult.converged && afResult.retakeSuggestion != null -> afResult.retakeSuggestion
                            softCrop > 1.03f -> "AI Super-Res ${telemetry?.requestedZoom?.toInt()}× saved"
                            isFront -> "Selfie saved (${outRes})"
                            shakingLowLight -> "Photo saved (motion blur risk detected)"
                            else -> "Crystal-Clear Photo saved"
                        }
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Capture failed", e)
                _uiState.value = _uiState.value.copy(
                    errorMessage = e.localizedMessage ?: "Capture failed."
                )
            } finally {
                _uiState.value = _uiState.value.copy(isCapturing = false)
            }
        }
    }

    fun captureBurstSequence(count: Int = 5) {
        if (_uiState.value.isCapturing || !hasSufficientStorageForCapture()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isCapturing = true, burstCount = 0)
            try {
                for (i in 1..count) {
                    triggerShutterFeedback()
                    val bmp = cameraController.captureBitmapFrame()
                    val uri = mediaRepository.saveBitmapToGallery(bmp, prefix = "DS_BURST_$i", quality = 95)
                    bmp.recycle()
                    _uiState.value = _uiState.value.copy(
                        burstCount = i,
                        lastCapturedUri = uri,
                        statusMessage = "Burst $i / $count"
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(errorMessage = "Burst interrupted: ${e.localizedMessage}")
            } finally {
                _uiState.value = _uiState.value.copy(isCapturing = false, burstCount = 0)
            }
        }
    }

    private fun startOrAddPanoFrame() {
        if (_uiState.value.isCapturing || !hasSufficientStorageForCapture()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isCapturing = true, isPanoRunning = true)
            try {
                triggerShutterFeedback()
                val frame = cameraController.captureBitmapFrame()
                panoFrames.add(frame)
                _uiState.value = _uiState.value.copy(
                    panoFrameCount = panoFrames.size,
                    statusMessage = "Panorama frame ${panoFrames.size} captured — pan right & tap again, or tap Stitch"
                )
                if (panoFrames.size >= 6) {
                    finishPanorama()
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(errorMessage = e.localizedMessage ?: "Panorama capture failed")
            } finally {
                _uiState.value = _uiState.value.copy(isCapturing = false)
            }
        }
    }

    fun finishPanorama() {
        if (panoFrames.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isCapturing = true, statusMessage = "Stitching Panorama…")
            try {
                val stitched = ComputationalPhotoEngine.stitchPanoramaFrames(panoFrames)
                panoFrames.forEach { it.recycle() }
                panoFrames.clear()
                val uri = mediaRepository.saveBitmapToGallery(stitched, prefix = "DS_PANO", quality = 98)
                stitched.recycle()
                _uiState.value = _uiState.value.copy(
                    isPanoRunning = false,
                    panoFrameCount = 0,
                    lastCapturedUri = uri,
                    statusMessage = "Panorama stitched & saved"
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isPanoRunning = false,
                    panoFrameCount = 0,
                    errorMessage = "Panorama stitch error: ${e.localizedMessage}"
                )
            } finally {
                _uiState.value = _uiState.value.copy(isCapturing = false)
            }
        }
    }

    private fun startVideoRecording() {
        if (!hasSufficientStorageForCapture()) return
        if (settings.value.shutterSoundEnabled) {
            runCatching { shutterSound.play(MediaActionSound.START_VIDEO_RECORDING) }
        }
        val activeMode = _uiState.value.activeMode
        val preset = settings.value.slowMotionPreset
        cameraController.startVideoRecording(
            mode = activeMode,
            preset = preset,
            enableAudio = true,
            onStarted = {
                _uiState.value = _uiState.value.copy(
                    isRecording = true,
                    isRecordingPaused = false,
                    recordingDurationMs = 0L,
                    statusMessage = if (activeMode == CameraMode.SLOW_MOTION) {
                        "Recording ${_uiState.value.activeSlowMoFps} FPS Slow Motion"
                    } else "Recording"
                )
                if (cameraController.isUsingDirectCamera2SlowMo) {
                    directSlowMoTimerJob?.cancel()
                    directSlowMoTimerJob = viewModelScope.launch {
                        while (_uiState.value.isRecording && cameraController.highSpeedRecorder.isActivelyRecording()) {
                            _uiState.value = _uiState.value.copy(
                                recordingDurationMs = cameraController.highSpeedRecorder.getElapsedMs()
                            )
                            delay(200L)
                        }
                    }
                }
            },
            onAudioAmplitude = { amp ->
                _uiState.value = _uiState.value.copy(audioAmplitude = amp)
            },
            onDurationNanos = { nanos ->
                _uiState.value = _uiState.value.copy(recordingDurationMs = nanos / 1_000_000L)
            },
            onFinalized = { uri ->
                if (settings.value.shutterSoundEnabled) {
                    runCatching { shutterSound.play(MediaActionSound.STOP_VIDEO_RECORDING) }
                }
                _uiState.value = _uiState.value.copy(
                    isRecording = false,
                    isRecordingPaused = false,
                    audioAmplitude = 0.0,
                    lastCapturedUri = uri ?: _uiState.value.lastCapturedUri,
                    statusMessage = if (uri != null) "Video saved to Gallery" else null
                )
            },
            onError = { err ->
                directSlowMoTimerJob?.cancel()
                _uiState.value = _uiState.value.copy(
                    isRecording = false,
                    errorMessage = err
                )
                rebindIfAttached(force = true)
            }
        )
    }

    fun togglePauseVideo() {
        if (!_uiState.value.isRecording || cameraController.isUsingDirectCamera2SlowMo) return
        val nextPause = !_uiState.value.isRecordingPaused
        cameraController.pauseOrResumeVideo(nextPause)
        _uiState.value = _uiState.value.copy(isRecordingPaused = nextPause)
    }

    private fun stopVideoRecording() {
        directSlowMoTimerJob?.cancel()
        viewModelScope.launch {
            val savedDirectUri = cameraController.stopVideoRecording()
            if (savedDirectUri != null) {
                if (settings.value.shutterSoundEnabled) {
                    runCatching { shutterSound.play(MediaActionSound.STOP_VIDEO_RECORDING) }
                }
                _uiState.value = _uiState.value.copy(
                    isRecording = false,
                    isRecordingPaused = false,
                    lastCapturedUri = savedDirectUri,
                    statusMessage = "High-FPS Slow Motion saved to Gallery"
                )
                rebindIfAttached(force = true)
            }
        }
    }

    private fun startTimeLapse() {
        if (!hasSufficientStorageForCapture()) return
        timeLapseFrames.forEach { it.recycle() }
        timeLapseFrames.clear()
        _uiState.value = _uiState.value.copy(
            isTimeLapseRunning = true,
            timeLapseFrameCount = 0,
            statusMessage = "Time-Lapse recording…"
        )
        timeLapseJob?.cancel()
        timeLapseJob = viewModelScope.launch {
            while (_uiState.value.isTimeLapseRunning) {
                try {
                    val frame = cameraController.captureBitmapFrame()
                    timeLapseFrames.add(frame)
                    _uiState.value = _uiState.value.copy(timeLapseFrameCount = timeLapseFrames.size)
                } catch (_: Exception) {
                }
                delay(_uiState.value.timeLapseIntervalMs)
            }
        }
    }

    private fun stopTimeLapse() {
        timeLapseJob?.cancel()
        _uiState.value = _uiState.value.copy(
            isTimeLapseRunning = false,
            isCapturing = true,
            statusMessage = "Encoding Time-Lapse MP4…"
        )
        viewModelScope.launch {
            try {
                if (timeLapseFrames.isNotEmpty()) {
                    val file = VideoEditorEngine.encodeTimeLapseMp4(
                        getApplication(),
                        timeLapseFrames.toList(),
                        fps = 30
                    )
                    val uri = mediaRepository.saveVideoFileToGallery(file, prefix = "DS_TIMELAPSE")
                    file.delete()
                    _uiState.value = _uiState.value.copy(
                        lastCapturedUri = uri,
                        statusMessage = "Time-Lapse (${timeLapseFrames.size} frames) saved"
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(errorMessage = "Time-lapse encode failed: ${e.localizedMessage}")
            } finally {
                timeLapseFrames.forEach { it.recycle() }
                timeLapseFrames.clear()
                _uiState.value = _uiState.value.copy(isCapturing = false, timeLapseFrameCount = 0)
            }
        }
    }

    fun toggleFavorite(uri: Uri) {
        viewModelScope.launch {
            settingsRepository.toggleFavorite(uri.toString())
        }
    }

    fun clearTransientBanner() {
        _uiState.value = _uiState.value.copy(statusMessage = null, errorMessage = null)
    }

    private fun triggerShutterFeedback() {
        if (settings.value.shutterSoundEnabled) {
            runCatching { shutterSound.play(MediaActionSound.SHUTTER_CLICK) }
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(shutterFlashVisible = true)
            delay(85L)
            _uiState.value = _uiState.value.copy(shutterFlashVisible = false)
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        timeLapseJob?.cancel()
        zoomAnimJob?.cancel()
        directSlowMoTimerJob?.cancel()
        timeLapseFrames.forEach { it.recycle() }
        panoFrames.forEach { it.recycle() }
        gpsTelemetryProvider.dispose()
        cameraController.release()
        runCatching { shutterSound.release() }
    }
}
