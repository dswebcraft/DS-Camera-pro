package com.example.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.RggbChannelVector
import android.media.CamcorderProfile
import android.media.EncoderProfiles
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Rational
import android.util.Size
import android.view.OrientationEventListener
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.ExperimentalSessionConfig
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionFilter
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.ExperimentalHighSpeedVideo
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.HighSpeedVideoSessionConfig
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.LifecycleOwner
import com.example.ai.ComputationalPhotoEngine
import com.example.ai.ImageProcessingKernels
import com.example.ai.LiveTelemetryResult
import com.example.data.AspectRatioOption
import com.example.data.CameraMode
import com.example.data.CameraSettings
import com.example.data.FlashPreference
import com.example.data.ImageFormatOption
import com.example.data.PhotoQualityProfile
import com.example.data.PhotoResolutionTier
import com.example.data.SlowMotionPreset
import com.example.data.VideoFps
import com.example.data.VideoResolution
import com.example.data.VideoStabilizationMode
import com.example.media.MediaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

enum class WhiteBalanceMode(val label: String, val camera2Mode: Int?) {
    AUTO("AWB", CaptureRequest.CONTROL_AWB_MODE_AUTO),
    DAYLIGHT("Daylight", CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT),
    CLOUDY("Cloudy", CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT),
    TUNGSTEN("Tungsten", CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT),
    FLUORESCENT("Fluorescent", CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT),
    KELVIN("Kelvin", CaptureRequest.CONTROL_AWB_MODE_OFF)
}

data class ProManualState(
    val isManualExposure: Boolean = false,
    val iso: Int = 200,
    val shutterSpeedNs: Long = 16_666_666L, // 1/60s
    val evIndex: Int = 0,
    val isManualFocus: Boolean = false,
    val focusDistanceNormalized: Float = 0.0f, // 0 = infinity, 1 = macro close
    val whiteBalanceMode: WhiteBalanceMode = WhiteBalanceMode.AUTO,
    val kelvinTemp: Int = 5500,
    val focusPeakingEnabled: Boolean = false,
    val zebraStripesEnabled: Boolean = false,
    val histogramVisible: Boolean = true,
    val rawDngEnabled: Boolean = false,
    val aeAfLocked: Boolean = false
)

data class StartupDiagnostics(
    val providerInitMs: Long = 0L,
    val previewBindMs: Long = 0L,
    val firstFrameMs: Long = 0L,
    val capabilityScanMs: Long = 0L,
    val activeSlowMoBackend: String = "Standby"
)

data class NormalizedFaceBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

data class HardwareCaptureTelemetry(
    val afState: Int = CaptureResult.CONTROL_AF_STATE_INACTIVE,
    val afStateLabel: String = "AF READY",
    val isAfConverged: Boolean = true,
    val isAfFailed: Boolean = false,
    val aeState: Int = CaptureResult.CONTROL_AE_STATE_CONVERGED,
    val iso: Int = 100,
    val exposureTimeNs: Long = 8_333_333L,
    val aperture: Float = 1.8f,
    val focalLengthMm: Float = 4.5f,
    val oisActive: Boolean = false,
    val detectedFaces: List<NormalizedFaceBox> = emptyList(),
    val isSlowShutterRisk: Boolean = false,
    val needsFlash: Boolean = false
) {
    val shutterLabel: String
        get() {
            if (exposureTimeNs <= 0L) return "Auto"
            val sec = exposureTimeNs / 1_000_000_000.0
            return if (sec < 0.8) "1/${(1.0 / sec).roundToInt().coerceAtLeast(1)}s"
            else String.format(Locale.US, "%.1fs", sec)
        }
}

data class AfConvergenceResult(
    val converged: Boolean,
    val afStateLabel: String,
    val retakeSuggestion: String?
)

data class CapturedFrameResult(
    val bitmap: Bitmap,
    val exifAttributes: Map<String, String> = emptyMap(),
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val focalLengthMm: Float? = null,
    val aperture: Float? = null
)

private data class BindSignature(
    val mode: CameraMode,
    val isFrontCamera: Boolean,
    val aspectRatio: AspectRatioOption,
    val videoResolution: VideoResolution,
    val videoFps: VideoFps,
    val slowMotionPreset: SlowMotionPreset,
    val hdrVideoEnabled: Boolean,
    val hdrEnabled: Boolean,
    val photoQualityProfile: PhotoQualityProfile,
    val photoResolution: PhotoResolutionTier,
    val maximumQualityCapture: Boolean,
    val noiseReductionEnabled: Boolean,
    val detailPreservationEnabled: Boolean,
    val imageFormat: ImageFormatOption,
    val rawDng: Boolean,
    val videoStabilization: VideoStabilizationMode,
    val frontMirroring: Boolean,
    val extensionsReady: Boolean
)

class DsCameraController(
    private val context: Context,
    private val mediaRepository: MediaRepository
) {
    companion object {
        private const val TAG = "DsCameraController"
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var boundCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var imageCaptureUseCase: ImageCapture? = null
    private var imageAnalysisUseCase: ImageAnalysis? = null

    /** Optional lightweight live QR/Barcode frame analyzer hook */
    @Volatile
    var onQrFrameAnalyzer: ((androidx.camera.core.ImageProxy) -> Unit)? = null
    private var videoCaptureUseCase: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var lastBindSignature: BindSignature? = null

    val highSpeedRecorder = Camera2HighSpeedRecorder(context, mediaRepository)
    private var activeSlowMoUsesCamera2Direct = false
    private var activeCameraId: String = "0"
    private var activeSlowMoFpsBound: Int = 30
    private var activeSensorArrayRect: Rect? = null
    private var activeSensorOrientationDeg: Int = 90
    private var activeIsFrontCamera: Boolean = false
    private var activeAspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3
    private var activeFrontMirroringEnabled: Boolean = true
    private var activeFullScreenRatio: Float = 9f / 20f
    private var activeSupportsAutoFocus: Boolean = true
    private var activeSupportsEvComp: Boolean = true
    private var currentDisplayRotation: Int = Surface.ROTATION_0
    private var orientationListener: OrientationEventListener? = null

    @Volatile
    var lastHardwareTelemetry: HardwareCaptureTelemetry = HardwareCaptureTelemetry()
        private set

    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    var currentMinHardwareZoom: Float = 1f
        private set
    var currentMaxHardwareZoom: Float = 8f
        private set

    private val initStartElapsedMs = SystemClock.elapsedRealtime()
    var lastDiagnostics = StartupDiagnostics()
        private set

    suspend fun initializeProviderFast(): ProcessCameraProvider = withContext(Dispatchers.Main) {
        val existing = cameraProvider
        if (existing != null) return@withContext existing
        val provider = getCameraProvider()
        cameraProvider = provider
        lastDiagnostics = lastDiagnostics.copy(
            providerInitMs = (SystemClock.elapsedRealtime() - initStartElapsedMs).coerceAtLeast(1L)
        )
        provider
    }

    @OptIn(ExperimentalCamera2Interop::class)
    suspend fun detectCapabilitiesAsync(): DeviceCameraReport {
        val scanStart = SystemClock.elapsedRealtime()
        val provider = cameraProvider ?: initializeProviderFast()

        val backSelector = CameraSelector.DEFAULT_BACK_CAMERA
        val backCameraInfo = runCatching { provider.getCameraInfo(backSelector) }.getOrNull()
        val highSpeedSupported = backCameraInfo != null && hasConstrainedHighSpeedSupport(backCameraInfo)
        val hdr10Supported = backCameraInfo != null && hasHdr10EncoderProfile(backCameraInfo)

        val baseReport = withContext(Dispatchers.Default) {
            HardwareCapabilityDetector.detect(
                context = context,
                supportsNightExt = false,
                supportsBokehExt = false,
                supportsHdrExt = false,
                supportsSlowMoFromRecorder = highSpeedSupported,
                supportsHdr10FromRecorder = hdr10Supported
            )
        }

        val extMgr = runCatching {
            withTimeoutOrNull(1800L) { getExtensionsManager(provider) }
        }.getOrNull()
        extensionsManager = extMgr

        val nightExt = extMgr?.isExtensionAvailable(backSelector, ExtensionMode.NIGHT) == true
        val bokehExt = extMgr?.isExtensionAvailable(backSelector, ExtensionMode.BOKEH) == true
        val hdrExt = extMgr?.isExtensionAvailable(backSelector, ExtensionMode.HDR) == true

        val elapsed = (SystemClock.elapsedRealtime() - scanStart).coerceAtLeast(1L)
        lastDiagnostics = lastDiagnostics.copy(capabilityScanMs = elapsed)

        return baseReport.copy(
            supportsNightExtension = nightExt,
            supportsBokehExtension = bokehExt,
            supportsHdrExtension = hdrExt
        )
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun hasStandardVideoProfile(cameraInfo: CameraInfo): Boolean {
        val camIdStr = runCatching { Camera2CameraInfo.from(cameraInfo).cameraId }.getOrNull() ?: return false
        val idInt = camIdStr.toIntOrNull() ?: return false
        return runCatching {
            val qualities = intArrayOf(
                CamcorderProfile.QUALITY_HIGH,
                CamcorderProfile.QUALITY_1080P,
                CamcorderProfile.QUALITY_720P,
                CamcorderProfile.QUALITY_480P,
                CamcorderProfile.QUALITY_LOW
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                qualities.any { q ->
                    CamcorderProfile.hasProfile(idInt, q) &&
                        (CamcorderProfile.getAll(camIdStr, q)?.videoProfiles?.isNotEmpty() == true)
                }
            } else {
                @Suppress("DEPRECATION")
                qualities.any { q -> CamcorderProfile.hasProfile(idInt, q) }
            }
        }.getOrDefault(false)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun hasConstrainedHighSpeedSupport(cameraInfo: CameraInfo): Boolean {
        val c2Info = runCatching { Camera2CameraInfo.from(cameraInfo) }.getOrNull() ?: return false
        val caps = c2Info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: return false
        if (!caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO)) {
            return false
        }
        val streamMap = c2Info.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        if (streamMap?.highSpeedVideoFpsRanges.isNullOrEmpty()) {
            return false
        }
        val camIdStr = c2Info.cameraId
        val idInt = camIdStr.toIntOrNull() ?: return false
        val hsQualities = intArrayOf(
            CamcorderProfile.QUALITY_HIGH_SPEED_HIGH,
            CamcorderProfile.QUALITY_HIGH_SPEED_1080P,
            CamcorderProfile.QUALITY_HIGH_SPEED_720P,
            CamcorderProfile.QUALITY_HIGH_SPEED_480P,
            CamcorderProfile.QUALITY_HIGH_SPEED_LOW
        )
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                hsQualities.any { q ->
                    CamcorderProfile.hasProfile(idInt, q) &&
                        (CamcorderProfile.getAll(camIdStr, q)?.videoProfiles?.isNotEmpty() == true)
                }
            } else {
                @Suppress("DEPRECATION")
                hsQualities.any { q -> CamcorderProfile.hasProfile(idInt, q) }
            }
        }.getOrDefault(false)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun hasHdr10EncoderProfile(cameraInfo: CameraInfo): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val c2Info = runCatching { Camera2CameraInfo.from(cameraInfo) }.getOrNull() ?: return false
        val caps = c2Info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: return false
        if (!caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT)) {
            return false
        }
        val camIdStr = c2Info.cameraId
        val idInt = camIdStr.toIntOrNull() ?: return false
        val qualities = intArrayOf(
            CamcorderProfile.QUALITY_2160P,
            CamcorderProfile.QUALITY_1080P,
            CamcorderProfile.QUALITY_720P,
            CamcorderProfile.QUALITY_480P,
            CamcorderProfile.QUALITY_HIGH
        )
        return runCatching {
            qualities.any { q ->
                if (!CamcorderProfile.hasProfile(idInt, q)) return@any false
                val profiles = CamcorderProfile.getAll(camIdStr, q)?.videoProfiles ?: return@any false
                profiles.any { vp -> vp.hdrFormat != EncoderProfiles.VideoProfile.HDR_NONE }
            }
        }.getOrDefault(false)
    }

    fun invalidateBindCache() {
        lastBindSignature = null
    }

    fun markFirstFrameRendered() {
        if (lastDiagnostics.firstFrameMs == 0L) {
            lastDiagnostics = lastDiagnostics.copy(
                firstFrameMs = (SystemClock.elapsedRealtime() - initStartElapsedMs).coerceAtLeast(1L)
            )
        }
    }

    private fun ensureOrientationListener() {
        if (orientationListener != null) return
        val listener = object : OrientationEventListener(context.applicationContext) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val nextRotation = when {
                    orientation >= 315 || orientation < 45 -> Surface.ROTATION_0
                    orientation in 45 until 135 -> Surface.ROTATION_270
                    orientation in 135 until 225 -> Surface.ROTATION_180
                    else -> Surface.ROTATION_90
                }
                if (nextRotation != currentDisplayRotation) {
                    currentDisplayRotation = nextRotation
                    previewUseCase?.targetRotation = nextRotation
                    imageCaptureUseCase?.targetRotation = nextRotation
                    imageAnalysisUseCase?.targetRotation = nextRotation
                    videoCaptureUseCase?.targetRotation = nextRotation
                }
            }
        }
        if (listener.canDetectOrientation()) {
            listener.enable()
        }
        orientationListener = listener
    }

    private fun isPortraitDisplayRotation(rotation: Int): Boolean {
        return rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_180
    }

    private fun buildTargetRational(
        aspectRatio: AspectRatioOption,
        displayRotation: Int,
        fullScreenRatio: Float
    ): Rational {
        val isPortrait = isPortraitDisplayRotation(displayRotation)
        return when (aspectRatio) {
            AspectRatioOption.RATIO_4_3 -> if (isPortrait) Rational(3, 4) else Rational(4, 3)
            AspectRatioOption.RATIO_16_9 -> if (isPortrait) Rational(9, 16) else Rational(16, 9)
            AspectRatioOption.RATIO_1_1 -> Rational(1, 1)
            AspectRatioOption.RATIO_FULL -> {
                val target = aspectRatio.targetRatioFloat(isPortrait, fullScreenRatio)
                val num = (target * 1000f).roundToInt().coerceAtLeast(100)
                Rational(num, 1000)
            }
        }
    }

    fun isHeifSupportedOnActiveCamera(): Boolean {
        val cam = boundCamera ?: return false
        return runCatching {
            val caps = ImageCapture.getImageCaptureCapabilities(cam.cameraInfo)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                caps.supportedOutputFormats.contains(ImageCapture.OUTPUT_FORMAT_JPEG)
        }.getOrDefault(false)
    }

    @OptIn(ExperimentalCamera2Interop::class, ExperimentalHighSpeedVideo::class, ExperimentalSessionConfig::class)
    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        mode: CameraMode,
        isFrontCamera: Boolean,
        settings: CameraSettings,
        proState: ProManualState,
        zoomRatio: Float,
        fullScreenRatio: Float = 9f / 20f,
        forceRebind: Boolean = false,
        onTelemetry: (LiveTelemetryResult) -> Unit,
        onHardwareTelemetry: (HardwareCaptureTelemetry) -> Unit = {},
        onZoomBoundsChanged: (minZoom: Float, maxZoom: Float) -> Unit,
        onSlowMoBackendResolved: (backendLabel: String, activeFps: Int) -> Unit = { _, _ -> },
        onError: (String) -> Unit
    ) {
        val provider = cameraProvider ?: return
        ensureOrientationListener()
        previewView.display?.rotation?.let { currentDisplayRotation = it }

        val signature = BindSignature(
            mode = mode,
            isFrontCamera = isFrontCamera,
            aspectRatio = settings.aspectRatio,
            videoResolution = settings.videoResolution,
            videoFps = settings.videoFps,
            slowMotionPreset = settings.slowMotionPreset,
            hdrVideoEnabled = settings.hdrVideoEnabled,
            hdrEnabled = settings.hdrEnabled,
            photoQualityProfile = settings.photoQualityProfile,
            photoResolution = settings.photoResolution,
            maximumQualityCapture = settings.maximumQualityCapture,
            noiseReductionEnabled = settings.noiseReductionEnabled,
            detailPreservationEnabled = settings.detailPreservationEnabled,
            imageFormat = settings.imageFormat,
            rawDng = !isFrontCamera && (proState.rawDngEnabled || settings.imageFormat == ImageFormatOption.RAW_DNG),
            videoStabilization = settings.videoStabilization,
            frontMirroring = settings.frontMirroringEnabled,
            extensionsReady = extensionsManager != null
        )

        if (!forceRebind && lastBindSignature == signature && boundCamera != null) {
            return
        }

        val bindStartMs = SystemClock.elapsedRealtime()
        try {
            provider.unbindAll()
            activeSlowMoUsesCamera2Direct = false
            activeIsFrontCamera = isFrontCamera
            activeAspectRatio = settings.aspectRatio
            activeFrontMirroringEnabled = settings.frontMirroringEnabled
            activeFullScreenRatio = fullScreenRatio

            val baseSelector = if (isFrontCamera) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            val preferredSelector = resolveExtensionSelector(baseSelector, mode, settings)
            var finalSelector = preferredSelector
            var selectedCamInfo = runCatching { provider.getCameraInfo(finalSelector) }.getOrNull()
            if (selectedCamInfo == null && finalSelector != baseSelector) {
                finalSelector = baseSelector
                selectedCamInfo = runCatching { provider.getCameraInfo(baseSelector) }.getOrNull()
            }

            val c2Info = selectedCamInfo?.let { runCatching { Camera2CameraInfo.from(it) }.getOrNull() }
            if (c2Info != null) {
                activeCameraId = c2Info.cameraId
                activeSensorArrayRect = c2Info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                activeSensorOrientationDeg = c2Info.getCameraCharacteristic(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                val minFocusDist = c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                val afModes = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                activeSupportsAutoFocus = minFocusDist > 0f && (
                    afModes?.any {
                        it == CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE ||
                            it == CameraMetadata.CONTROL_AF_MODE_AUTO
                    } == true
                )
            } else {
                activeSupportsAutoFocus = !isFrontCamera
            }
            activeSupportsEvComp = selectedCamInfo?.exposureState?.let {
                it.isExposureCompensationSupported && it.exposureCompensationRange.upper > it.exposureCompensationRange.lower
            } ?: false

            val aspectStrategy = when (settings.aspectRatio) {
                AspectRatioOption.RATIO_16_9, AspectRatioOption.RATIO_FULL -> AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                else -> AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
            }

            val targetRational = buildTargetRational(settings.aspectRatio, currentDisplayRotation, fullScreenRatio)
            val viewPort = ViewPort.Builder(targetRational, currentDisplayRotation)
                .setScaleType(ViewPort.FILL_CENTER)
                .build()

            val previewBuilder = Preview.Builder()
                .setTargetRotation(currentDisplayRotation)
                .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(aspectStrategy).build())

            configurePreviewCamera2Pipeline(
                previewBuilder = previewBuilder,
                c2Info = c2Info,
                mode = mode,
                settings = settings,
                onHardwareTelemetry = onHardwareTelemetry
            )

            if (mode == CameraMode.VIDEO && selectedCamInfo != null) {
                applySafeVideoPreviewOptions(previewBuilder, selectedCamInfo, settings)
            }

            val preview = previewBuilder.build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            previewUseCase = preview

            val isVideoFamily = mode == CameraMode.VIDEO || mode == CameraMode.SLOW_MOTION
            val resolvedVideoSetup = if (isVideoFamily && selectedCamInfo != null) {
                runCatching {
                    val videoCaps = Recorder.getVideoCapabilities(selectedCamInfo)
                    val wantHdr = settings.hdrVideoEnabled && hasHdr10EncoderProfile(selectedCamInfo)
                    val hdrQualities = if (wantHdr) {
                        videoCaps.getSupportedQualities(DynamicRange.HLG_10_BIT)
                    } else emptyList()
                    val sdrQualities = videoCaps.getSupportedQualities(DynamicRange.SDR)
                    when {
                        hdrQualities.isNotEmpty() -> DynamicRange.HLG_10_BIT to hdrQualities
                        sdrQualities.isNotEmpty() -> DynamicRange.SDR to sdrQualities
                        else -> null
                    }
                }.getOrNull()
            } else null

            val canBindVideoRecorder = isVideoFamily && selectedCamInfo != null && resolvedVideoSetup != null

            if (isVideoFamily && selectedCamInfo != null && resolvedVideoSetup == null) {
                Log.w(TAG, "No CameraX Recorder EncoderProfiles available on camera $activeCameraId; keeping photo preview active.")
                onSlowMoBackendResolved("Preview Only (No EncoderProfiles)", 30)
            }

            if (canBindVideoRecorder && selectedCamInfo != null && resolvedVideoSetup != null) {
                val (targetDynamicRange, supportedQualities) = resolvedVideoSetup
                val requestedQuality = when (settings.videoResolution) {
                    VideoResolution.UHD_4K -> Quality.UHD
                    VideoResolution.FHD_1080P -> Quality.FHD
                    VideoResolution.HD_720P -> Quality.HD
                }
                val chosenQuality = if (supportedQualities.contains(requestedQuality)) {
                    requestedQuality
                } else {
                    supportedQualities.first()
                }
                val qualitySelector = QualitySelector.from(chosenQuality)

                val recorder = Recorder.Builder()
                    .setQualitySelector(qualitySelector)
                    .build()
                val videoBuilder = VideoCapture.Builder(recorder)
                    .setTargetRotation(currentDisplayRotation)
                    .setDynamicRange(targetDynamicRange)
                    .setMirrorMode(
                        if (isFrontCamera && settings.frontMirroringEnabled) {
                            MirrorMode.MIRROR_MODE_ON_FRONT_ONLY
                        } else {
                            MirrorMode.MIRROR_MODE_OFF
                        }
                    )

                val videoCapture = videoBuilder.build()
                videoCaptureUseCase = videoCapture
                imageCaptureUseCase = buildImageCapture(
                    settings = settings,
                    aspectStrategy = aspectStrategy,
                    targetRational = targetRational,
                    isFrontCamera = isFrontCamera,
                    proState = proState,
                    provider = provider,
                    selector = finalSelector,
                    cameraInfo = selectedCamInfo,
                    forceStandardJpeg = true
                )
                val imageAnalysis = buildAnalysis(mode, proState, onTelemetry)
                imageAnalysisUseCase = imageAnalysis

                var bound: Camera? = null
                if (mode == CameraMode.SLOW_MOTION) {
                    val requestedPreset = settings.slowMotionPreset
                    val desiredQuality = when {
                        requestedPreset.height >= 2160 -> Quality.UHD
                        requestedPreset.height >= 1080 -> Quality.FHD
                        else -> Quality.HD
                    }
                    if (hasConstrainedHighSpeedSupport(selectedCamInfo)) {
                        val hsCaps = runCatching { Recorder.getHighSpeedVideoCapabilities(selectedCamInfo) }.getOrNull()
                        val hsQualities = hsCaps?.getSupportedQualities(DynamicRange.SDR).orEmpty()
                        if (hsQualities.isNotEmpty()) {
                            val chosenQuality = if (hsQualities.contains(desiredQuality)) desiredQuality else hsQualities.first()
                            runCatching {
                                val hsRecorder = Recorder.Builder()
                                    .setQualitySelector(QualitySelector.from(chosenQuality))
                                    .build()
                                val hsVideoCapture = VideoCapture.withOutput(hsRecorder)
                                val hsBuilder = HighSpeedVideoSessionConfig.Builder(hsVideoCapture)
                                    .setPreview(preview)
                                    .setSlowMotionEnabled(false)
                                val fpsRanges = selectedCamInfo.getSupportedFrameRateRanges(hsBuilder.build())
                                if (fpsRanges.isNotEmpty()) {
                                    val targetFps = requestedPreset.targetFps
                                    val bestRange = fpsRanges.firstOrNull { it.lower == targetFps && it.upper == targetFps }
                                        ?: fpsRanges.filter { it.upper >= targetFps }.minByOrNull { it.upper }
                                        ?: fpsRanges.maxByOrNull { it.upper }
                                        ?: fpsRanges.first()
                                    hsBuilder.setFrameRateRange(bestRange)
                                    videoCaptureUseCase = hsVideoCapture
                                    bound = provider.bindToLifecycle(lifecycleOwner, finalSelector, hsBuilder.build())
                                    activeSlowMoFpsBound = bestRange.upper
                                    onSlowMoBackendResolved("CameraX HighSpeed ${bestRange.upper}fps", bestRange.upper)
                                }
                            }
                        }

                        if (bound == null) {
                            val c2Match = highSpeedRecorder.findBestSupportedFpsRange(activeCameraId, requestedPreset)
                            if (c2Match != null) {
                                activeSlowMoUsesCamera2Direct = true
                                activeSlowMoFpsBound = c2Match.second.upper
                                onSlowMoBackendResolved("Camera2 HighSpeed ${c2Match.second.upper}fps", c2Match.second.upper)
                            }
                        }
                    }

                    if (bound == null && !activeSlowMoUsesCamera2Direct) {
                        val maxStandardFps = findHighestSupportedStandardFps(selectedCamInfo)
                        activeSlowMoFpsBound = maxStandardFps
                        onSlowMoBackendResolved("Hardware Max ${maxStandardFps}fps", maxStandardFps)
                    }
                } else {
                    onSlowMoBackendResolved("Standard Video", settings.videoFps.fps)
                }

                if (bound == null) {
                    val ucg = UseCaseGroup.Builder()
                        .setViewPort(viewPort)
                        .addUseCase(preview)
                        .addUseCase(videoCapture)
                        .addUseCase(imageAnalysis)
                        .build()
                    bound = runCatching {
                        provider.bindToLifecycle(lifecycleOwner, finalSelector, ucg)
                    }.getOrElse {
                        val minUcg = UseCaseGroup.Builder()
                            .setViewPort(viewPort)
                            .addUseCase(preview)
                            .addUseCase(videoCapture)
                            .build()
                        provider.bindToLifecycle(lifecycleOwner, finalSelector, minUcg)
                    }
                }
                boundCamera = bound
            } else {
                val imageCapture = buildImageCapture(
                    settings = settings,
                    aspectStrategy = aspectStrategy,
                    targetRational = targetRational,
                    isFrontCamera = isFrontCamera,
                    proState = proState,
                    provider = provider,
                    selector = finalSelector,
                    cameraInfo = selectedCamInfo
                )
                val imageAnalysis = buildAnalysis(mode, proState, onTelemetry)
                imageCaptureUseCase = imageCapture
                imageAnalysisUseCase = imageAnalysis
                videoCaptureUseCase = null

                val ucg = UseCaseGroup.Builder()
                    .setViewPort(viewPort)
                    .addUseCase(preview)
                    .addUseCase(imageCapture)
                    .addUseCase(imageAnalysis)
                    .build()

                boundCamera = runCatching {
                    provider.bindToLifecycle(lifecycleOwner, finalSelector, ucg)
                }.recoverCatching { ex ->
                    Log.w(TAG, "Primary photo bind failed (retrying standard JPEG without UltraHDR)", ex)
                    val stdCapture = buildImageCapture(
                        settings = settings,
                        aspectStrategy = aspectStrategy,
                        targetRational = targetRational,
                        isFrontCamera = isFrontCamera,
                        proState = proState,
                        provider = provider,
                        selector = finalSelector,
                        cameraInfo = selectedCamInfo,
                        forceStandardJpeg = true
                    )
                    imageCaptureUseCase = stdCapture
                    val stdGroup = UseCaseGroup.Builder()
                        .setViewPort(viewPort)
                        .addUseCase(preview)
                        .addUseCase(stdCapture)
                        .addUseCase(imageAnalysis)
                        .build()
                    provider.bindToLifecycle(lifecycleOwner, finalSelector, stdGroup)
                }.recoverCatching { ex ->
                    Log.w(TAG, "Retrying with base camera selector + standard JPEG", ex)
                    val fallbackCapture = buildImageCapture(
                        settings = settings,
                        aspectStrategy = aspectStrategy,
                        targetRational = targetRational,
                        isFrontCamera = isFrontCamera,
                        proState = proState,
                        provider = provider,
                        selector = baseSelector,
                        cameraInfo = runCatching { provider.getCameraInfo(baseSelector) }.getOrNull(),
                        forceStandardJpeg = true
                    )
                    imageCaptureUseCase = fallbackCapture
                    val fallbackGroup = UseCaseGroup.Builder()
                        .setViewPort(viewPort)
                        .addUseCase(preview)
                        .addUseCase(fallbackCapture)
                        .addUseCase(imageAnalysis)
                        .build()
                    provider.bindToLifecycle(lifecycleOwner, baseSelector, fallbackGroup)
                }.recoverCatching { ex ->
                    Log.w(TAG, "Retrying minimal Preview + ImageCapture combination (no ImageAnalysis)", ex)
                    val minimalCapture = buildImageCapture(
                        settings = settings,
                        aspectStrategy = aspectStrategy,
                        targetRational = targetRational,
                        isFrontCamera = isFrontCamera,
                        proState = proState,
                        provider = provider,
                        selector = baseSelector,
                        cameraInfo = runCatching { provider.getCameraInfo(baseSelector) }.getOrNull(),
                        forceStandardJpeg = true
                    )
                    imageCaptureUseCase = minimalCapture
                    imageAnalysisUseCase = null
                    val minimalGroup = UseCaseGroup.Builder()
                        .setViewPort(viewPort)
                        .addUseCase(preview)
                        .addUseCase(minimalCapture)
                        .build()
                    provider.bindToLifecycle(lifecycleOwner, baseSelector, minimalGroup)
                }.getOrThrow()
            }

            lastBindSignature = signature
            val bindElapsed = (SystemClock.elapsedRealtime() - bindStartMs).coerceAtLeast(1L)
            lastDiagnostics = lastDiagnostics.copy(
                previewBindMs = bindElapsed,
                activeSlowMoBackend = if (activeSlowMoUsesCamera2Direct) {
                    "Camera2 Constrained ${activeSlowMoFpsBound}fps"
                } else if (mode == CameraMode.SLOW_MOTION) {
                    "CameraX ${activeSlowMoFpsBound}fps"
                } else {
                    mode.displayName
                }
            )

            boundCamera?.let { cam ->
                val zState = cam.cameraInfo.zoomState.value
                currentMinHardwareZoom = zState?.minZoomRatio ?: 1f
                currentMaxHardwareZoom = zState?.maxZoomRatio ?: 8f
                onZoomBoundsChanged(currentMinHardwareZoom, currentMaxHardwareZoom)

                val clampedHwZoom = zoomRatio.coerceIn(currentMinHardwareZoom, currentMaxHardwareZoom)
                cam.cameraControl.setZoomRatio(clampedHwZoom)
                applyFlashAndTorch(settings.flashPreference)
                if (mode == CameraMode.PRO) {
                    applyProManualControls(proState, maxFocusDiopters = 10f)
                }
                if (proState.aeAfLocked) {
                    setAeAfLock(true)
                }
                // Enable hardware Low Light Boost AE on supported Android 15+ sensors in Night mode
                if (mode == CameraMode.NIGHT && cam.cameraInfo.isLowLightBoostSupported) {
                    runCatching { cam.cameraControl.enableLowLightBoostAsync(true) }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Camera bind failed", e)
            lastBindSignature = null
            onError(e.localizedMessage ?: "Unable to bind camera hardware.")
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun configurePreviewCamera2Pipeline(
        previewBuilder: Preview.Builder,
        c2Info: Camera2CameraInfo?,
        mode: CameraMode,
        settings: CameraSettings,
        onHardwareTelemetry: (HardwareCaptureTelemetry) -> Unit
    ) {
        if (c2Info == null) return
        val oisModes = c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
        val supportsOis = oisModes?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
        val faceModes = c2Info.getCameraCharacteristic(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)
        val bestFaceMode = when {
            faceModes?.contains(CameraMetadata.STATISTICS_FACE_DETECT_MODE_FULL) == true ->
                CameraMetadata.STATISTICS_FACE_DETECT_MODE_FULL
            faceModes?.contains(CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE) == true ->
                CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE
            else -> CameraMetadata.STATISTICS_FACE_DETECT_MODE_OFF
        }
        val antibandingModes = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES)
        val afModes = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)

        Camera2Interop.Extender(previewBuilder).apply {
            // Keep OIS active continuously during viewfinder framing so lens element doesn't jump at shutter
            if (supportsOis) {
                setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
            }
            if (bestFaceMode != CameraMetadata.STATISTICS_FACE_DETECT_MODE_OFF) {
                setCaptureRequestOption(CaptureRequest.STATISTICS_FACE_DETECT_MODE, bestFaceMode)
            }
            if (antibandingModes?.contains(CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO) == true) {
                setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_ANTIBANDING_MODE,
                    CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_AUTO
                )
            }
            if (mode != CameraMode.VIDEO && mode != CameraMode.SLOW_MOTION) {
                if (afModes?.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE) == true) {
                    setCaptureRequestOption(
                        CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                    )
                }
            }

            var lastEmitMs = 0L
            setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult
                ) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastEmitMs < 140L) return
                    lastEmitMs = now

                    val afState = result.get(CaptureResult.CONTROL_AF_STATE)
                        ?: CaptureResult.CONTROL_AF_STATE_INACTIVE
                    val aeState = result.get(CaptureResult.CONTROL_AE_STATE)
                        ?: CaptureResult.CONTROL_AE_STATE_CONVERGED
                    val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 100
                    val expNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 8_333_333L
                    val aperture = result.get(CaptureResult.LENS_APERTURE) ?: 1.8f
                    val focalMm = result.get(CaptureResult.LENS_FOCAL_LENGTH) ?: 4.5f
                    val oisModeResult = result.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE)
                    val oisOn = oisModeResult == CaptureResult.LENS_OPTICAL_STABILIZATION_MODE_ON

                    val faces = result.get(CaptureResult.STATISTICS_FACES).orEmpty()
                    val activeRect = activeSensorArrayRect
                    val normalizedFaces = if (activeRect != null && activeRect.width() > 0 && activeRect.height() > 0) {
                        faces.mapNotNull { face ->
                                mapSensorRectToViewNormalized(
                                    bounds = face.bounds,
                                    sensorRect = activeRect,
                                    sensorOrientation = activeSensorOrientationDeg,
                                    isFront = activeIsFrontCamera,
                                    mirrorFront = activeFrontMirroringEnabled
                                )
                            }
                    } else emptyList()

                    val afLabel = when {
                        !activeSupportsAutoFocus -> "FIXED FOCUS"
                        afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED -> "AF LOCKED"
                        afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED -> "AF SHARP"
                        afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN -> "FOCUSING…"
                        afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN -> "TRACKING"
                        afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED -> "AF FAILED"
                        afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED -> "SOFT FOCUS"
                        else -> "AF READY"
                    }

                    val afConverged = !activeSupportsAutoFocus ||
                        afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                        afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED ||
                        afState == CaptureResult.CONTROL_AF_STATE_INACTIVE
                    val afFailed = activeSupportsAutoFocus && (
                        afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED ||
                            afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED
                        )

                    val telemetry = HardwareCaptureTelemetry(
                        afState = afState,
                        afStateLabel = afLabel,
                        isAfConverged = afConverged,
                        isAfFailed = afFailed,
                        aeState = aeState,
                        iso = iso,
                        exposureTimeNs = expNs,
                        aperture = aperture,
                        focalLengthMm = focalMm,
                        oisActive = oisOn || supportsOis,
                        detectedFaces = normalizedFaces,
                        isSlowShutterRisk = expNs >= 33_333_333L, // slower than 1/30s
                        needsFlash = aeState == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
                    )
                    lastHardwareTelemetry = telemetry
                    onHardwareTelemetry(telemetry)
                }
            })
        }
    }

    private fun mapSensorRectToViewNormalized(
        bounds: Rect,
        sensorRect: Rect,
        sensorOrientation: Int,
        isFront: Boolean,
        mirrorFront: Boolean = true
    ): NormalizedFaceBox? {
        val sx1 = ((bounds.left - sensorRect.left).toFloat() / sensorRect.width()).coerceIn(0f, 1f)
        val sy1 = ((bounds.top - sensorRect.top).toFloat() / sensorRect.height()).coerceIn(0f, 1f)
        val sx2 = ((bounds.right - sensorRect.left).toFloat() / sensorRect.width()).coerceIn(0f, 1f)
        val sy2 = ((bounds.bottom - sensorRect.top).toFloat() / sensorRect.height()).coerceIn(0f, 1f)
        val (nx1, ny1, nx2, ny2) = when (sensorOrientation) {
            90 -> listOf(1f - sy2, sx1, 1f - sy1, sx2)
            270 -> listOf(sy1, 1f - sx2, sy2, 1f - sx1)
            180 -> listOf(1f - sx2, 1f - sy2, 1f - sx1, 1f - sy1)
            else -> listOf(sx1, sy1, sx2, sy2)
        }
        val shouldMirror = ImageProcessingKernels.shouldMirrorCapturedPhoto(isFront, mirrorFront)
        val finalL = if (shouldMirror) 1f - nx2 else nx1
        val finalR = if (shouldMirror) 1f - nx1 else nx2
        if (finalR - finalL < 0.02f || ny2 - ny1 < 0.02f) return null
        return NormalizedFaceBox(
            left = finalL.coerceIn(0f, 1f),
            top = ny1.coerceIn(0f, 1f),
            right = finalR.coerceIn(0f, 1f),
            bottom = ny2.coerceIn(0f, 1f)
        )
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun applySafeVideoPreviewOptions(
        previewBuilder: Preview.Builder,
        cameraInfo: CameraInfo,
        settings: CameraSettings
    ) {
        val c2Info = runCatching { Camera2CameraInfo.from(cameraInfo) }.getOrNull() ?: return
        val availableRanges = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.toList().orEmpty()
        val desiredFps = settings.videoFps.fps.coerceAtMost(60)
        val matchedRange = availableRanges.firstOrNull { it.lower == desiredFps && it.upper == desiredFps }
            ?: availableRanges.firstOrNull { it.upper == desiredFps }

        Camera2Interop.Extender(previewBuilder).apply {
            if (matchedRange != null) {
                setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, matchedRange)
            }
            val stabModes = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
            if (settings.videoStabilization != VideoStabilizationMode.OFF &&
                stabModes?.any { it != CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF } == true
            ) {
                setCaptureRequestOption(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                )
            }
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun findHighestSupportedStandardFps(cameraInfo: CameraInfo): Int {
        val c2Info = runCatching { Camera2CameraInfo.from(cameraInfo) }.getOrNull() ?: return 30
        val ranges = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.toList().orEmpty()
        return ranges.maxOfOrNull { it.upper }?.coerceAtLeast(30) ?: 30
    }

    private fun resolveExtensionSelector(
        baseSelector: CameraSelector,
        mode: CameraMode,
        settings: CameraSettings
    ): CameraSelector {
        val mgr = extensionsManager ?: return baseSelector
        return when {
            mode == CameraMode.NIGHT && mgr.isExtensionAvailable(baseSelector, ExtensionMode.NIGHT) ->
                mgr.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.NIGHT)
            mode == CameraMode.PORTRAIT && mgr.isExtensionAvailable(baseSelector, ExtensionMode.BOKEH) ->
                mgr.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.BOKEH)
            mode == CameraMode.PHOTO && settings.hdrEnabled && mgr.isExtensionAvailable(baseSelector, ExtensionMode.HDR) ->
                mgr.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.HDR)
            else -> baseSelector
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildImageCapture(
        settings: CameraSettings,
        aspectStrategy: AspectRatioStrategy,
        targetRational: Rational,
        isFrontCamera: Boolean,
        proState: ProManualState,
        provider: ProcessCameraProvider,
        selector: CameraSelector,
        cameraInfo: CameraInfo?,
        forceStandardJpeg: Boolean = false
    ): ImageCapture {
        val resStrategy = when (settings.photoResolution) {
            PhotoResolutionTier.MP_12 -> ResolutionStrategy(
                Size(4000, 3000),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
            )
            PhotoResolutionTier.MP_24 -> ResolutionStrategy(
                Size(5656, 4242),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
            )
            PhotoResolutionTier.MP_48, PhotoResolutionTier.MAX -> ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY
        }

        val profileMaxHw = settings.photoQualityProfile.maximizeHardwarePipeline ||
            settings.maximumQualityCapture ||
            settings.photoResolution == PhotoResolutionTier.MP_48 ||
            settings.photoResolution == PhotoResolutionTier.MAX

        val jpegQuality = maxOf(
            settings.photoQualityProfile.jpegQuality,
            if (settings.maximumQualityCapture) 98 else 90
        ).coerceIn(90, 100)

        val resSelectorBuilder = ResolutionSelector.Builder()
            .setAspectRatioStrategy(aspectStrategy)
            .setResolutionStrategy(resStrategy)

        // Ensure native maximum sensor resolution is prioritized on MAX / MP_48 tiers
        if (settings.photoResolution == PhotoResolutionTier.MAX ||
            settings.photoResolution == PhotoResolutionTier.MP_48 ||
            settings.photoQualityProfile == PhotoQualityProfile.MAXIMUM
        ) {
            resSelectorBuilder.setResolutionFilter(
                ResolutionFilter { supportedSizes, _ ->
                    supportedSizes.sortedByDescending { it.width.toLong() * it.height.toLong() }
                }
            )
        }

        val builder = ImageCapture.Builder()
            .setCaptureMode(
                if (profileMaxHw) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            )
            .setJpegQuality(jpegQuality)
            .setTargetRotation(currentDisplayRotation)
            .setResolutionSelector(resSelectorBuilder.build())

        // Configure full flagship Camera2 ISP quality flags
        val c2Info = cameraInfo?.let { runCatching { Camera2CameraInfo.from(it) }.getOrNull() }
        if (c2Info != null) {
            Camera2Interop.Extender(builder).apply {
                setCaptureRequestOption(CaptureRequest.JPEG_QUALITY, jpegQuality.toByte())

                val awbModes = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)
                if (awbModes?.contains(CameraMetadata.CONTROL_AWB_MODE_AUTO) == true) {
                    setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
                }

                val oisModes = c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                if (oisModes?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true) {
                    setCaptureRequestOption(
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                    )
                }

                val faceModes = c2Info.getCameraCharacteristic(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)
                if (faceModes?.contains(CameraMetadata.STATISTICS_FACE_DETECT_MODE_FULL) == true) {
                    setCaptureRequestOption(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_FULL)
                } else if (faceModes?.contains(CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE) == true) {
                    setCaptureRequestOption(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE)
                }

                val abModes = c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES)
                if (abModes?.contains(CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO) == true) {
                    setCaptureRequestOption(CaptureRequest.CONTROL_AE_ANTIBANDING_MODE, CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO)
                }

                if (profileMaxHw) {
                    val edgeModes = c2Info.getCameraCharacteristic(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
                    val targetEdge = if (settings.detailPreservationEnabled &&
                        edgeModes?.contains(CameraMetadata.EDGE_MODE_HIGH_QUALITY) == true
                    ) CameraMetadata.EDGE_MODE_HIGH_QUALITY else CameraMetadata.EDGE_MODE_FAST
                    if (edgeModes?.contains(targetEdge) == true) {
                        setCaptureRequestOption(CaptureRequest.EDGE_MODE, targetEdge)
                    }

                    val nrModes = c2Info.getCameraCharacteristic(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
                    val targetNr = when {
                        settings.noiseReductionEnabled && nrModes?.contains(CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY) == true ->
                            CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY
                        !settings.noiseReductionEnabled && nrModes?.contains(CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL) == true ->
                            CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL
                        nrModes?.contains(CameraMetadata.NOISE_REDUCTION_MODE_FAST) == true ->
                            CameraMetadata.NOISE_REDUCTION_MODE_FAST
                        else -> null
                    }
                    if (targetNr != null) {
                        setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, targetNr)
                    }

                    val aberrationModes = c2Info.getCameraCharacteristic(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES)
                    if (aberrationModes?.contains(CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY) == true) {
                        setCaptureRequestOption(
                            CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                            CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
                        )
                    }

                    val shadingModes = c2Info.getCameraCharacteristic(CameraCharacteristics.SHADING_AVAILABLE_MODES)
                    if (shadingModes?.contains(CameraMetadata.SHADING_MODE_HIGH_QUALITY) == true) {
                        setCaptureRequestOption(CaptureRequest.SHADING_MODE, CameraMetadata.SHADING_MODE_HIGH_QUALITY)
                    }

                    val tonemapModes = c2Info.getCameraCharacteristic(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)
                    if (tonemapModes?.contains(CameraMetadata.TONEMAP_MODE_HIGH_QUALITY) == true) {
                        setCaptureRequestOption(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_HIGH_QUALITY)
                    }

                    val hotPixelModes = c2Info.getCameraCharacteristic(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES)
                    if (hotPixelModes?.contains(CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY) == true) {
                        setCaptureRequestOption(CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)
                    }
                }
            }
        }

        // Configure output format: RAW+JPEG (rear only), Ultra HDR Gainmap JPEG (Android 14+), or standard JPEG
        if (!forceStandardJpeg) {
            runCatching {
                val info = cameraInfo ?: provider.getCameraInfo(selector)
                val caps = ImageCapture.getImageCaptureCapabilities(info)
                when {
                    !isFrontCamera &&
                        (proState.rawDngEnabled || settings.imageFormat == ImageFormatOption.RAW_DNG) &&
                        caps.supportedOutputFormats.contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG) -> {
                        builder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
                    }
                    !isFrontCamera &&
                        settings.hdrEnabled &&
                        settings.imageFormat == ImageFormatOption.JPEG &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        caps.supportedOutputFormats.contains(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR) -> {
                        builder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
                    }
                }
            }
        } else {
            builder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG)
        }

        builder.setFlashMode(
            when (settings.flashPreference) {
                FlashPreference.ON -> ImageCapture.FLASH_MODE_ON
                FlashPreference.AUTO -> ImageCapture.FLASH_MODE_AUTO
                else -> ImageCapture.FLASH_MODE_OFF
            }
        )

        return builder.build().also {
            it.setCropAspectRatio(targetRational)
        }
    }

    private fun buildAnalysis(
        mode: CameraMode,
        proState: ProManualState,
        onTelemetry: (LiveTelemetryResult) -> Unit
    ): ImageAnalysis {
        var lastAnalysisMs = 0L
        return ImageAnalysis.Builder()
            .setTargetRotation(currentDisplayRotation)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .apply {
                setAnalyzer(analysisExecutor) { proxy ->
                    val now = System.currentTimeMillis()
                    if (now - lastAnalysisMs >= 140L) {
                        lastAnalysisMs = now
                        val result = ComputationalPhotoEngine.analyzeImageProxy(
                            image = proxy,
                            computePeaking = mode == CameraMode.PRO && proState.focusPeakingEnabled,
                            computeZebra = mode == CameraMode.PRO && proState.zebraStripesEnabled
                        )
                        onTelemetry(result)
                    }
                    onQrFrameAnalyzer?.invoke(proxy)
                    proxy.close()
                }
            }
    }

    fun setZoom(requestedZoom: Float) {
        val cam = boundCamera ?: return
        val hwZoom = requestedZoom.coerceIn(currentMinHardwareZoom, currentMaxHardwareZoom)
        cam.cameraControl.setZoomRatio(hwZoom)
    }

    fun tapToFocus(previewView: PreviewView, x: Float, y: Float, lockAfAe: Boolean = false) {
        val cam = boundCamera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val builder = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
        )
        if (lockAfAe) {
            builder.disableAutoCancel()
        } else {
            builder.setAutoCancelDuration(4, TimeUnit.SECONDS)
        }
        cam.cameraControl.startFocusAndMetering(builder.build())
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun setAeAfLock(locked: Boolean) {
        val cam = boundCamera ?: return
        val cam2Control = Camera2CameraControl.from(cam.cameraControl)
        val builder = CaptureRequestOptions.Builder()
            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, locked)
        if (!locked) {
            builder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            )
            cam.cameraControl.cancelFocusAndMetering()
        }
        cam2Control.setCaptureRequestOptions(builder.build())
    }

    /**
     * Intelligent autofocus convergence before shutter release:
     * targets detected primary face when present, waits up to 800ms for AF lock/convergence,
     * and detects AF failure so the UI can warn and suggest refocusing.
     */
    suspend fun convergeFocusAndCheckSuccess(
        previewView: PreviewView?,
        isLocked: Boolean
    ): AfConvergenceResult {
        val cam = boundCamera ?: return AfConvergenceResult(true, "READY", null)
        if (!activeSupportsAutoFocus) return AfConvergenceResult(true, "FIXED FOCUS", null)
        if (isLocked) return AfConvergenceResult(true, "AE/AF LOCKED", null)
        val hw = lastHardwareTelemetry
        // If continuous AF is already sharp and no active scan is running, allow zero-delay crisp capture
        if (hw.isAfConverged && !hw.isAfFailed && hw.afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED) {
            return AfConvergenceResult(true, hw.afStateLabel, null)
        }
        if (previewView == null || previewView.width <= 0 || previewView.height <= 0) {
            return AfConvergenceResult(!hw.isAfFailed, hw.afStateLabel, if (hw.isAfFailed) "Focus failed — tap to refocus" else null)
        }

        val targetFace = hw.detectedFaces.firstOrNull()
        val fx = (targetFace?.centerX ?: 0.5f) * previewView.width
        val fy = (targetFace?.centerY ?: 0.5f) * previewView.height
        val point = previewView.meteringPointFactory.createPoint(fx, fy)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()

        val focusSucceeded = withTimeoutOrNull(800L) {
            suspendCancellableCoroutine<Boolean> { cont ->
                val future = cam.cameraControl.startFocusAndMetering(action)
                future.addListener({
                    val ok = runCatching { future.get().isFocusSuccessful }.getOrDefault(false)
                    if (cont.isActive) cont.resume(ok)
                }, ContextCompat.getMainExecutor(context))
            }
        }

        val latest = lastHardwareTelemetry
        return when {
            focusSucceeded == true || latest.afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                latest.afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED ->
                AfConvergenceResult(true, latest.afStateLabel, null)
            focusSucceeded == false || latest.isAfFailed ->
                AfConvergenceResult(
                    converged = false,
                    afStateLabel = latest.afStateLabel,
                    retakeSuggestion = "Autofocus did not lock — tap subject to refocus & retake"
                )
            else ->
                AfConvergenceResult(true, latest.afStateLabel, null)
        }
    }

    suspend fun convergeFocusIfNeeded(previewView: PreviewView?, isLocked: Boolean) {
        convergeFocusAndCheckSuccess(previewView, isLocked)
    }

    fun setExposureCompensation(evIndex: Int) {
        val cam = boundCamera ?: return
        val range = cam.cameraInfo.exposureState.exposureCompensationRange
        val clamped = evIndex.coerceIn(range.lower, range.upper)
        cam.cameraControl.setExposureCompensationIndex(clamped)
    }

    fun applyFlashAndTorch(flashPreference: FlashPreference) {
        val cam = boundCamera ?: return
        cam.cameraControl.enableTorch(flashPreference == FlashPreference.TORCH)
        imageCaptureUseCase?.flashMode = when (flashPreference) {
            FlashPreference.ON -> ImageCapture.FLASH_MODE_ON
            FlashPreference.AUTO -> ImageCapture.FLASH_MODE_AUTO
            else -> ImageCapture.FLASH_MODE_OFF
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun applyProManualControls(state: ProManualState, maxFocusDiopters: Float) {
        val cam = boundCamera ?: return
        val cam2Control = Camera2CameraControl.from(cam.cameraControl)
        val optionsBuilder = CaptureRequestOptions.Builder()

        if (state.isManualExposure) {
            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_MODE,
                CaptureRequest.CONTROL_AE_MODE_OFF
            )
            optionsBuilder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, state.iso)
            optionsBuilder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, state.shutterSpeedNs)
        } else {
            optionsBuilder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            optionsBuilder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, state.aeAfLocked)
            setExposureCompensation(state.evIndex)
        }

        if (state.isManualFocus) {
            optionsBuilder.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            val diopters = (state.focusDistanceNormalized.coerceIn(0f, 1f) * maxFocusDiopters.coerceAtLeast(5f))
            optionsBuilder.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, diopters)
        } else {
            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            )
        }

        if (state.whiteBalanceMode == WhiteBalanceMode.KELVIN) {
            optionsBuilder.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_MODE,
                CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
            )
            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_GAINS,
                kelvinToRggbGains(state.kelvinTemp)
            )
        } else {
            state.whiteBalanceMode.camera2Mode?.let { wbMode ->
                optionsBuilder.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, wbMode)
            }
        }

        cam2Control.setCaptureRequestOptions(optionsBuilder.build())
    }

    /**
     * Captures a full-resolution oriented Bitmap frame along with its native hardware EXIF metadata.
     */
    suspend fun captureBitmapFrameWithExif(): CapturedFrameResult = suspendCancellableCoroutine { cont ->
        val capture = imageCaptureUseCase
        if (capture == null) {
            cont.resumeWithException(IllegalStateException("Camera ImageCapture not ready"))
            return@suspendCancellableCoroutine
        }
        capture.takePicture(
            cameraExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val rotation = image.imageInfo.rotationDegrees
                        val cropRect = Rect(image.cropRect)
                        val proxyW = image.width
                        val proxyH = image.height
                        var exifMap = emptyMap<String, String>()
                        var iso: Int? = null
                        var expNs: Long? = null
                        var focal: Float? = null
                        var aperture: Float? = null

                        val decodeOpts = BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
                            }
                        }

                        val raw = if (image.format == android.graphics.ImageFormat.JPEG && image.planes.isNotEmpty()) {
                            val buf = image.planes[0].buffer
                            val bytes = ByteArray(buf.remaining())
                            buf.get(bytes)

                            runCatching {
                                val exif = ExifInterface(ByteArrayInputStream(bytes))
                                val tags = mutableMapOf<String, String>()
                                listOf(
                                    ExifInterface.TAG_MAKE,
                                    ExifInterface.TAG_MODEL,
                                    ExifInterface.TAG_ISO_SPEED_RATINGS,
                                    ExifInterface.TAG_EXPOSURE_TIME,
                                    ExifInterface.TAG_F_NUMBER,
                                    ExifInterface.TAG_FOCAL_LENGTH,
                                    ExifInterface.TAG_WHITE_BALANCE,
                                    ExifInterface.TAG_DATETIME_ORIGINAL
                                ).forEach { tag ->
                                    exif.getAttribute(tag)?.let { tags[tag] = it }
                                }
                                exifMap = tags
                                iso = tags[ExifInterface.TAG_ISO_SPEED_RATINGS]?.toIntOrNull()
                                expNs = tags[ExifInterface.TAG_EXPOSURE_TIME]?.toDoubleOrNull()?.let { (it * 1_000_000_000.0).toLong() }
                                aperture = tags[ExifInterface.TAG_F_NUMBER]?.toFloatOrNull()
                                focal = tags[ExifInterface.TAG_FOCAL_LENGTH]?.let { rawF ->
                                    if (rawF.contains("/")) {
                                        val parts = rawF.split("/")
                                        val num = parts.getOrNull(0)?.toFloatOrNull() ?: 0f
                                        val den = parts.getOrNull(1)?.toFloatOrNull() ?: 1f
                                        if (den != 0f) num / den else null
                                    } else rawF.toFloatOrNull()
                                }
                            }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: image.toBitmap()
                        } else {
                            image.toBitmap()
                        }
                        image.close()

                        // Respect CameraX ImageProxy cropRect if sensor output wasn't pre-cropped
                        val sensorCropped = if (
                            raw.width == proxyW && raw.height == proxyH &&
                            cropRect.width() > 0 && cropRect.height() > 0 &&
                            (cropRect.width() < raw.width || cropRect.height() < raw.height)
                        ) {
                            val safeL = cropRect.left.coerceIn(0, raw.width - 1)
                            val safeT = cropRect.top.coerceIn(0, raw.height - 1)
                            val safeW = cropRect.width().coerceIn(1, raw.width - safeL)
                            val safeH = cropRect.height().coerceIn(1, raw.height - safeT)
                            Bitmap.createBitmap(raw, safeL, safeT, safeW, safeH).also {
                                if (it !== raw) raw.recycle()
                            }
                        } else {
                            raw
                        }

                        val oriented = if (rotation != 0) {
                            val m = Matrix().apply { postRotate(rotation.toFloat()) }
                            val rot = Bitmap.createBitmap(sensorCropped, 0, 0, sensorCropped.width, sensorCropped.height, m, true)
                            if (rot !== sensorCropped) sensorCropped.recycle()
                            rot
                        } else {
                            sensorCropped
                        }

                        val mirrored = if (ImageProcessingKernels.shouldMirrorCapturedPhoto(activeIsFrontCamera, activeFrontMirroringEnabled)) {
                            ComputationalPhotoEngine.mirrorBitmapHorizontal(oriented).also {
                                if (it !== oriented) oriented.recycle()
                            }
                        } else {
                            oriented
                        }

                        val isPortraitOrientation = isPortraitDisplayRotation(currentDisplayRotation)
                        val aspectMatched = ComputationalPhotoEngine.cropBitmapToAspectRatio(
                            source = mirrored,
                            aspectRatio = activeAspectRatio,
                            isPortrait = isPortraitOrientation,
                            fullScreenRatio = activeFullScreenRatio
                        ).also {
                            if (it !== mirrored) mirrored.recycle()
                        }

                        if (cont.isActive) {
                            cont.resume(
                                CapturedFrameResult(
                                    bitmap = aspectMatched,
                                    exifAttributes = exifMap,
                                    iso = iso ?: lastHardwareTelemetry.iso,
                                    exposureTimeNs = expNs ?: lastHardwareTelemetry.exposureTimeNs,
                                    focalLengthMm = focal ?: lastHardwareTelemetry.focalLengthMm,
                                    aperture = aperture ?: lastHardwareTelemetry.aperture
                                )
                            )
                        }
                    } catch (e: Exception) {
                        runCatching { image.close() }
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    if (cont.isActive) cont.resumeWithException(exception)
                }
            }
        )
    }

    suspend fun captureBitmapFrame(): Bitmap = captureBitmapFrameWithExif().bitmap

    /**
     * Real Multi-Frame Exposure Bracketing capture (underexposed, normal, overexposed)
     * preserving original EV setting afterward.
     */
    suspend fun captureExposureBracketFrames(
        baseEvIndex: Int = 0
    ): List<CapturedFrameResult> {
        val cam = boundCamera ?: return listOf(captureBitmapFrameWithExif())
        val expState = cam.cameraInfo.exposureState
        val range = expState.exposureCompensationRange
        if (!expState.isExposureCompensationSupported || range.upper <= range.lower) {
            return listOf(captureBitmapFrameWithExif())
        }
        val stepRational = expState.exposureCompensationStep.toFloat().coerceAtLeast(0.1f)
        val deltaSteps = (1.3f / stepRational).roundToInt().coerceAtLeast(1)
        val lowEv = (baseEvIndex - deltaSteps).coerceIn(range.lower, range.upper)
        val midEv = baseEvIndex.coerceIn(range.lower, range.upper)
        val highEv = (baseEvIndex + deltaSteps).coerceIn(range.lower, range.upper)

        val frames = mutableListOf<CapturedFrameResult>()
        try {
            // Capture 0 EV first (sharpest base reference), then -EV (highlights), then +EV (shadows)
            cam.cameraControl.setExposureCompensationIndex(midEv)
            frames.add(captureBitmapFrameWithExif())

            if (lowEv != midEv) {
                cam.cameraControl.setExposureCompensationIndex(lowEv)
                delay(45L)
            }
            frames.add(captureBitmapFrameWithExif())

            if (highEv != midEv) {
                cam.cameraControl.setExposureCompensationIndex(highEv)
                delay(45L)
            }
            frames.add(captureBitmapFrameWithExif())
        } finally {
            cam.cameraControl.setExposureCompensationIndex(midEv)
        }
        return frames
    }

    suspend fun captureDirectToMediaStore(
        isRawDng: Boolean,
        prefix: String = "DS_PRO",
        mimeType: String = "image/jpeg"
    ): Uri = suspendCancellableCoroutine { cont ->
        val capture = imageCaptureUseCase
        if (capture == null) {
            cont.resumeWithException(IllegalStateException("Camera ImageCapture not ready"))
            return@suspendCancellableCoroutine
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val ext = if (mimeType.contains("heic")) "heic" else "jpg"
        val jpgValues = mediaRepository.createPhotoContentValues("${prefix}_$stamp.$ext", mimeType, markPending = false)
        val captureMeta = ImageCapture.Metadata().apply {
            isReversedHorizontal = ImageProcessingKernels.shouldMirrorCapturedPhoto(
                isFrontCamera = activeIsFrontCamera,
                mirrorSelfiesEnabled = activeFrontMirroringEnabled
            )
        }
        val jpgOptions = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            jpgValues
        )
            .setMetadata(captureMeta)
            .build()

        if (!activeIsFrontCamera && isRawDng && capture.outputFormat == ImageCapture.OUTPUT_FORMAT_RAW_JPEG) {
            val rawValues = mediaRepository.createPhotoContentValues("DS_RAW_$stamp.dng", "image/x-adobe-dng", markPending = false)
            val rawOptions = ImageCapture.OutputFileOptions.Builder(
                context.contentResolver,
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                rawValues
            )
                .setMetadata(captureMeta)
                .build()
            capture.takePicture(
                rawOptions,
                jpgOptions,
                cameraExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        val uri = outputFileResults.savedUri
                        if (uri != null) {
                            mediaRepository.notifyMediaSaved(uri)
                        }
                        if (cont.isActive) {
                            if (uri != null) cont.resume(uri)
                            else cont.resumeWithException(IllegalStateException("Saved URI missing"))
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resumeWithException(exception)
                    }
                }
            )
        } else {
            capture.takePicture(
                jpgOptions,
                cameraExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        val uri = outputFileResults.savedUri
                        if (uri != null) {
                            mediaRepository.notifyMediaSaved(uri)
                        }
                        if (cont.isActive) {
                            if (uri != null) cont.resume(uri)
                            else cont.resumeWithException(IllegalStateException("Saved URI missing"))
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resumeWithException(exception)
                    }
                }
            )
        }
    }

    val isHardwareVideoRecorderBound: Boolean
        get() = videoCaptureUseCase != null || activeSlowMoUsesCamera2Direct

    val isUsingDirectCamera2SlowMo: Boolean
        get() = activeSlowMoUsesCamera2Direct

    @SuppressLint("MissingPermission")
    fun startVideoRecording(
        mode: CameraMode,
        preset: SlowMotionPreset,
        enableAudio: Boolean,
        onStarted: () -> Unit,
        onAudioAmplitude: (Double) -> Unit,
        onDurationNanos: (Long) -> Unit,
        onFinalized: (Uri?) -> Unit,
        onError: (String) -> Unit
    ) {
        if (mode == CameraMode.SLOW_MOTION && activeSlowMoUsesCamera2Direct) {
            runCatching { cameraProvider?.unbindAll() }
            lastBindSignature = null
            highSpeedRecorder.startRecording(
                cameraId = activeCameraId,
                previewSurface = null,
                preset = preset,
                orientationDegrees = 90,
                enableAudio = enableAudio,
                onStarted = { _, _ -> onStarted() },
                onError = { msg -> onError(msg) }
            )
            return
        }

        val videoCapture = videoCaptureUseCase
        if (videoCapture == null) {
            onError("Hardware video EncoderProfiles unavailable on this sensor.")
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val prefix = if (mode == CameraMode.SLOW_MOTION) "DS_SLOMO" else "DS_VID"
        val contentValues = mediaRepository.createVideoContentValues("${prefix}_$stamp.mp4")
        val mediaStoreOutput = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
            .setContentValues(contentValues)
            .build()

        val hasAudioPermission = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        var pending = videoCapture.output.prepareRecording(context, mediaStoreOutput)
        if (enableAudio && hasAudioPermission) {
            pending = pending.withAudioEnabled()
        }

        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> onStarted()
                is VideoRecordEvent.Status -> {
                    onDurationNanos(event.recordingStats.recordedDurationNanos)
                    val audio = event.recordingStats.audioStats
                    if (audio.hasAudio()) {
                        onAudioAmplitude(audio.audioAmplitude)
                    }
                }
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    if (event.hasError()) {
                        onError("Video recording interrupted (${event.error})")
                        onFinalized(event.outputResults.outputUri.takeIf { it != Uri.EMPTY })
                    } else {
                        onFinalized(event.outputResults.outputUri)
                    }
                }
            }
        }
    }

    fun pauseOrResumeVideo(pause: Boolean) {
        if (pause) activeRecording?.pause() else activeRecording?.resume()
    }

    suspend fun stopVideoRecording(): Uri? {
        if (highSpeedRecorder.isActivelyRecording()) {
            return highSpeedRecorder.stopAndSave()
        }
        activeRecording?.stop()
        return null
    }

    fun release() {
        runCatching { orientationListener?.disable() }
        orientationListener = null
        runCatching { activeRecording?.stop() }
        runCatching { highSpeedRecorder.release() }
        runCatching { cameraProvider?.unbindAll() }
        lastBindSignature = null
        cameraExecutor.shutdown()
        analysisExecutor.shutdown()
    }

    private fun kelvinToRggbGains(kelvin: Int): RggbChannelVector {
        val temp = (kelvin.coerceIn(2000, 10000)) / 100f
        val r = if (temp <= 66f) 255f else 329.698727446f * (temp - 60f).pow(-0.1332047592f)
        val g = if (temp <= 66f) {
            99.4708025861f * ln(temp) - 161.1195681661f
        } else {
            288.1221695283f * (temp - 60f).pow(-0.0755148492f)
        }
        val b = when {
            temp >= 66f -> 255f
            temp <= 19f -> 0f
            else -> 138.5177312231f * ln(temp - 10f) - 305.0447927307f
        }
        val rNorm = (255f / r.coerceIn(40f, 255f)).coerceIn(0.8f, 3.5f)
        val gNorm = (255f / g.coerceIn(40f, 255f)).coerceIn(0.8f, 2.0f)
        val bNorm = (255f / b.coerceIn(40f, 255f)).coerceIn(0.8f, 3.5f)
        return RggbChannelVector(rNorm, gNorm, gNorm, bNorm)
    }

    private suspend fun getCameraProvider(): ProcessCameraProvider =
        suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    cont.resume(future.get())
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                }
            }, ContextCompat.getMainExecutor(context))
        }

    private suspend fun getExtensionsManager(provider: ProcessCameraProvider): ExtensionsManager =
        suspendCancellableCoroutine { cont ->
            val future = ExtensionsManager.getInstanceAsync(context, provider)
            future.addListener({
                try {
                    cont.resume(future.get())
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                }
            }, ContextCompat.getMainExecutor(context))
        }
}
