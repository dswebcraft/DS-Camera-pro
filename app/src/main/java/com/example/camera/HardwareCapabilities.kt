package com.example.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.CamcorderProfile
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import android.util.Size
import com.example.data.SlowMotionPreset
import kotlin.math.abs
import kotlin.math.roundToInt

enum class LensRole(val label: String, val badge: String) {
    ULTRA_WIDE("Ultra-Wide", "0.5×"),
    WIDE("Main Wide", "1×"),
    TELEPHOTO("Telephoto", "3×+"),
    MACRO("Macro", "MACRO"),
    FRONT("Front TrueDepth-Style", "SELFIE")
}

data class CameraSensorInfo(
    val cameraId: String,
    val isPhysicalSubCamera: Boolean,
    val parentLogicalId: String?,
    val lensFacing: Int,
    val role: LensRole,
    val focalLengthMm: Float,
    val equivalent35mm: Int,
    val aperture: Float,
    val sensorSizeMm: String,
    val maxResolution: Size,
    val maxMegapixels: Float,
    val supportedPhotoSizes: List<Size>,
    val supportedVideoSizes: List<Size>,
    val supportsRaw: Boolean,
    val supportsHeif: Boolean,
    val supportsManualSensor: Boolean,
    val supportsOis: Boolean,
    val supportsVideoStabilization: Boolean,
    val supportsFlash: Boolean,
    val supportsAutofocus: Boolean,
    val isoRange: Range<Int>?,
    val exposureTimeRangeNs: Range<Long>?,
    val evRange: Range<Int>?,
    val evStep: Float,
    val minFocusDistanceDiopters: Float,
    val maxHardwareZoom: Float,
    val zoomRatioRange: Range<Float>?,
    val supportedFpsRanges: List<Range<Int>>,
    val highSpeedModes: List<String> = emptyList(),
    val supportedSlowMoPresets: Set<SlowMotionPreset> = emptySet(),
    val hardwareLevelLabel: String
)

data class DeviceCameraReport(
    val sensors: List<CameraSensorInfo>,
    val rearPrimary: CameraSensorInfo?,
    val frontPrimary: CameraSensorInfo?,
    val rearPhysicalLenses: List<CameraSensorInfo>,
    val hasUltraWide: Boolean,
    val hasTelephoto: Boolean,
    val hasMacroCapability: Boolean,
    val supportsLogicalMultiCamera: Boolean,
    val supportsRawDng: Boolean,
    val supportsHeif: Boolean,
    val supports48MpOrHigher: Boolean,
    val supports24MpOrHigher: Boolean,
    val supports4kVideo: Boolean,
    val supports60FpsVideo: Boolean,
    val supportsSlowMotion: Boolean,
    val supportedSlowMotionPresets: Set<SlowMotionPreset> = emptySet(),
    val maxSlowMotionFps: Int = 30,
    val supportsHdr10Video: Boolean,
    val supportsNightExtension: Boolean,
    val supportsBokehExtension: Boolean,
    val supportsHdrExtension: Boolean,
    val supportsOis: Boolean,
    val maxOpticalZoomFactor: Float,
    val maxHardwareDigitalZoomFactor: Float
) {
    fun nearestSlowMotionPreset(requested: SlowMotionPreset): SlowMotionPreset? {
        if (supportedSlowMotionPresets.isEmpty()) return null
        if (supportedSlowMotionPresets.contains(requested)) return requested
        return supportedSlowMotionPresets.minByOrNull { candidate ->
            abs(candidate.targetFps - requested.targetFps) * 10 + abs(candidate.height - requested.height) / 100
        }
    }
}

object HardwareCapabilityDetector {

    fun detect(
        context: Context,
        supportsNightExt: Boolean = false,
        supportsBokehExt: Boolean = false,
        supportsHdrExt: Boolean = false,
        supportsSlowMoFromRecorder: Boolean = false,
        supportsHdr10FromRecorder: Boolean = false
    ): DeviceCameraReport {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return emptyReport()

        val allSensors = mutableListOf<CameraSensorInfo>()
        val cameraIds = runCatching { manager.cameraIdList.toList() }.getOrElse { emptyList() }
        var logicalMultiCam = false

        for (id in cameraIds) {
            val chars = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
            if (caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)) {
                logicalMultiCam = true
            }
            val parsed = parseSensor(id, chars, isPhysical = false, parentLogicalId = null)
            allSensors.add(parsed)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val physicalIds = runCatching { chars.physicalCameraIds }.getOrElse { emptySet() }
                for (pid in physicalIds) {
                    if (allSensors.none { it.cameraId == pid }) {
                        val pChars = runCatching { manager.getCameraCharacteristics(pid) }.getOrNull() ?: continue
                        allSensors.add(parseSensor(pid, pChars, isPhysical = true, parentLogicalId = id))
                    }
                }
            }
        }

        val rearSensors = allSensors.filter { it.lensFacing == CameraCharacteristics.LENS_FACING_BACK }
        val frontSensors = allSensors.filter { it.lensFacing == CameraCharacteristics.LENS_FACING_FRONT }

        val rearPrimary = rearSensors.firstOrNull { !it.isPhysicalSubCamera } ?: rearSensors.firstOrNull()
        val frontPrimary = frontSensors.firstOrNull { !it.isPhysicalSubCamera } ?: frontSensors.firstOrNull()

        val rearLenses = rearSensors
            .distinctBy { "${it.equivalent35mm}_${it.role}" }
            .sortedBy { it.equivalent35mm }

        val mainEq = rearPrimary?.equivalent35mm?.coerceAtLeast(18) ?: 24
        val hasUltraWide = rearLenses.any { it.equivalent35mm < (mainEq * 0.78f) || it.role == LensRole.ULTRA_WIDE }
        val hasTelephoto = rearLenses.any { it.equivalent35mm > (mainEq * 1.45f) || it.role == LensRole.TELEPHOTO }
        val hasMacro = rearSensors.any { it.minFocusDistanceDiopters >= 6.0f || it.role == LensRole.MACRO } || hasUltraWide

        val maxOptZoom = rearLenses
            .filter { it.equivalent35mm > mainEq }
            .maxOfOrNull { (it.equivalent35mm.toFloat() / mainEq.toFloat()) }
            ?.coerceAtLeast(1f) ?: 1f

        val maxMp = allSensors.maxOfOrNull { it.maxMegapixels } ?: 12f
        val supports4k = allSensors.any { s ->
            s.supportedVideoSizes.any { it.width >= 3840 && it.height >= 2160 }
        }
        val supports60Fps = allSensors.any { s ->
            s.supportedFpsRanges.any { it.upper >= 60 }
        }
        val slowMoPresets = rearPrimary?.supportedSlowMoPresets
            ?: allSensors.flatMap { it.supportedSlowMoPresets }.toSet()
        val maxFps = maxOf(
            slowMoPresets.maxOfOrNull { it.targetFps } ?: 0,
            allSensors.flatMap { it.supportedFpsRanges }.maxOfOrNull { it.upper } ?: 30
        )

        return DeviceCameraReport(
            sensors = allSensors,
            rearPrimary = rearPrimary,
            frontPrimary = frontPrimary,
            rearPhysicalLenses = rearLenses,
            hasUltraWide = hasUltraWide,
            hasTelephoto = hasTelephoto,
            hasMacroCapability = hasMacro,
            supportsLogicalMultiCamera = logicalMultiCam,
            supportsRawDng = allSensors.any { it.supportsRaw },
            supportsHeif = allSensors.any { it.supportsHeif },
            supports48MpOrHigher = maxMp >= 40f,
            supports24MpOrHigher = maxMp >= 22f,
            supports4kVideo = supports4k,
            supports60FpsVideo = supports60Fps,
            supportsSlowMotion = supportsSlowMoFromRecorder || slowMoPresets.isNotEmpty(),
            supportedSlowMotionPresets = slowMoPresets,
            maxSlowMotionFps = maxFps,
            supportsHdr10Video = supportsHdr10FromRecorder,
            supportsNightExtension = supportsNightExt,
            supportsBokehExtension = supportsBokehExt,
            supportsHdrExtension = supportsHdrExt,
            supportsOis = allSensors.any { it.supportsOis },
            maxOpticalZoomFactor = (maxOptZoom * 10f).roundToInt() / 10f,
            maxHardwareDigitalZoomFactor = allSensors.maxOfOrNull { it.maxHardwareZoom } ?: 8f
        )
    }

    private fun parseSensor(
        id: String,
        chars: CameraCharacteristics,
        isPhysical: Boolean,
        parentLogicalId: String?
    ): CameraSensorInfo {
        val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
        val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val focal = focalLengths?.firstOrNull() ?: 4.5f
        val apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
        val aperture = apertures?.firstOrNull() ?: 1.8f
        val sensorPhysSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val sensorWidth = sensorPhysSize?.width ?: 6.4f
        val sensorHeight = sensorPhysSize?.height ?: 4.8f
        val eq35 = ((focal * 36.0f) / sensorWidth.coerceAtLeast(1.0f)).roundToInt().coerceIn(10, 400)

        val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val supportsRaw = caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val supportsManual = caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val supportsConstrainedHs = caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO)

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
            .sortedByDescending { it.width * it.height }
        val videoSizes = map?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
            .sortedByDescending { it.width * it.height }

        val supportedSlowMo = mutableSetOf<SlowMotionPreset>()
        val highSpeedDescriptions = mutableListOf<String>()
        if (supportsConstrainedHs && map != null) {
            val hsSizes = runCatching { map.highSpeedVideoSizes?.toList().orEmpty() }.getOrElse { emptyList() }
            val idInt = id.toIntOrNull()
            for (preset in SlowMotionPreset.entries) {
                val matchingSize = hsSizes.any { s ->
                    s.width >= preset.width && s.height >= preset.height &&
                        runCatching { map.getHighSpeedVideoFpsRangesFor(s) }.getOrNull()
                            ?.any { r -> r.upper >= preset.targetFps } == true
                }
                val camcorderQuality = when (preset) {
                    SlowMotionPreset.SLO_720P_120 -> CamcorderProfile.QUALITY_HIGH_SPEED_720P
                    SlowMotionPreset.SLO_1080P_120, SlowMotionPreset.SLO_1080P_240 -> CamcorderProfile.QUALITY_HIGH_SPEED_1080P
                    SlowMotionPreset.SLO_4K_120 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        CamcorderProfile.QUALITY_HIGH_SPEED_2160P
                    } else {
                        CamcorderProfile.QUALITY_HIGH_SPEED_HIGH
                    }
                }
                val profileOk = if (idInt != null) {
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            CamcorderProfile.hasProfile(idInt, camcorderQuality) &&
                                (CamcorderProfile.getAll(id, camcorderQuality)?.videoProfiles
                                    ?.any { vp -> vp.frameRate >= preset.targetFps } == true)
                        } else {
                            @Suppress("DEPRECATION")
                            CamcorderProfile.hasProfile(idInt, camcorderQuality)
                        }
                    }.getOrDefault(false)
                } else false

                if (matchingSize || profileOk) {
                    supportedSlowMo.add(preset)
                    highSpeedDescriptions.add(preset.label)
                }
            }
        }

        val supportsHeif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            map?.outputFormats?.contains(ImageFormat.HEIC) == true
        } else {
            false
        }

        val pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val maxSize = jpegSizes.firstOrNull() ?: pixelArray ?: Size(4000, 3000)
        val maxMp = ((maxSize.width.toLong() * maxSize.height.toLong()) / 1_000_000f)
        val pixelArrayMp = if (pixelArray != null) {
            (pixelArray.width.toLong() * pixelArray.height.toLong()) / 1_000_000f
        } else {
            maxMp
        }
        val effectiveMp = maxOf(maxMp, pixelArrayMp)

        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
        val supportsOis = oisModes?.any { it == CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON } == true

        val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
        val supportsEis = eisModes?.any { it != CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF } == true

        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        val supportsAf = afModes?.any { it != CameraMetadata.CONTROL_AF_MODE_OFF } == true

        val supportsFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val exposureRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val evRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val evStepRational = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
        val evStep = evStepRational?.toFloat() ?: 0.1667f
        val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f

        val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else {
            null
        }
        val maxDigital = zoomRange?.upper
            ?: chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
            ?: 8f

        val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList().orEmpty()

        val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3 (Full Pro + RAW)"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL (Manual Sensor)"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "LEGACY"
        }

        val role = when {
            facing == CameraCharacteristics.LENS_FACING_FRONT -> LensRole.FRONT
            eq35 <= 18 -> LensRole.ULTRA_WIDE
            eq35 >= 48 -> LensRole.TELEPHOTO
            minFocusDist >= 10f && isPhysical -> LensRole.MACRO
            else -> LensRole.WIDE
        }

        return CameraSensorInfo(
            cameraId = id,
            isPhysicalSubCamera = isPhysical,
            parentLogicalId = parentLogicalId,
            lensFacing = facing,
            role = role,
            focalLengthMm = focal,
            equivalent35mm = eq35,
            aperture = aperture,
            sensorSizeMm = String.format("%.1f×%.1f mm", sensorWidth, sensorHeight),
            maxResolution = maxSize,
            maxMegapixels = (effectiveMp * 10f).roundToInt() / 10f,
            supportedPhotoSizes = jpegSizes,
            supportedVideoSizes = videoSizes,
            supportsRaw = supportsRaw,
            supportsHeif = supportsHeif,
            supportsManualSensor = supportsManual,
            supportsOis = supportsOis,
            supportsVideoStabilization = supportsEis,
            supportsFlash = supportsFlash,
            supportsAutofocus = supportsAf,
            isoRange = isoRange,
            exposureTimeRangeNs = exposureRange,
            evRange = evRange,
            evStep = evStep,
            minFocusDistanceDiopters = minFocusDist,
            maxHardwareZoom = maxDigital,
            zoomRatioRange = zoomRange,
            supportedFpsRanges = fpsRanges,
            highSpeedModes = highSpeedDescriptions,
            supportedSlowMoPresets = supportedSlowMo,
            hardwareLevelLabel = hwLevel
        )
    }

    private fun emptyReport() = DeviceCameraReport(
        sensors = emptyList(),
        rearPrimary = null,
        frontPrimary = null,
        rearPhysicalLenses = emptyList(),
        hasUltraWide = false,
        hasTelephoto = false,
        hasMacroCapability = false,
        supportsLogicalMultiCamera = false,
        supportsRawDng = false,
        supportsHeif = false,
        supports48MpOrHigher = false,
        supports24MpOrHigher = false,
        supports4kVideo = false,
        supports60FpsVideo = false,
        supportsSlowMotion = false,
        supportedSlowMotionPresets = emptySet(),
        maxSlowMotionFps = 30,
        supportsHdr10Video = false,
        supportsNightExtension = false,
        supportsBokehExtension = false,
        supportsHdrExtension = false,
        supportsOis = false,
        maxOpticalZoomFactor = 1f,
        maxHardwareDigitalZoomFactor = 1f
    )
}
