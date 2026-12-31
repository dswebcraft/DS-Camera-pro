package com.example.data

import com.example.ui.theme.AppThemeMode

enum class CameraMode(val displayName: String, val shortLabel: String) {
    TIME_LAPSE("Time-Lapse", "TIME-LAPSE"),
    SLOW_MOTION("Slow Motion", "SLO-MO"),
    VIDEO("Video", "VIDEO"),
    PHOTO("Photo", "PHOTO"),
    PORTRAIT("Portrait", "PORTRAIT"),
    NIGHT("Night", "NIGHT"),
    PANORAMA("Panorama", "PANO"),
    PRO("Pro Manual", "PRO"),
    MACRO("Macro", "MACRO")
}

enum class PhotoQualityProfile(
    val label: String,
    val description: String,
    val jpegQuality: Int,
    val maximizeHardwarePipeline: Boolean,
    val multiFrameHdrCount: Int
) {
    STANDARD("Standard Quality", "Fast shutter, balanced 90% JPEG compression", 90, false, 1),
    HIGH("High Quality", "Hardware OIS & high-quality demosaic (95% JPEG)", 95, true, 1),
    ULTRA("Ultra Quality", "Multi-frame HDR, OIS, detail preservation (98% JPEG)", 98, true, 3),
    MAXIMUM("Maximum Resolution", "Native sensor max resolution, 100% JPEG, full fusion", 100, true, 3)
}

enum class PhotoResolutionTier(val label: String, val targetMp: Float) {
    MP_12("12 MP", 12f),
    MP_24("24 MP", 24f),
    MP_48("48 MP", 48f),
    MAX("Max Sensor", 200f)
}

enum class VideoResolution(val label: String, val heightPx: Int) {
    HD_720P("720p HD", 720),
    FHD_1080P("1080p FHD", 1080),
    UHD_4K("4K UHD", 2160)
}

enum class VideoFps(val label: String, val fps: Int) {
    FPS_24("24 FPS", 24),
    FPS_30("30 FPS", 30),
    FPS_60("60 FPS", 60),
    FPS_120("120 FPS", 120),
    FPS_240("240 FPS", 240)
}

enum class SlowMotionPreset(
    val label: String,
    val shortLabel: String,
    val width: Int,
    val height: Int,
    val targetFps: Int
) {
    SLO_720P_120("720p • 120 FPS", "720p 120", 1280, 720, 120),
    SLO_1080P_120("1080p • 120 FPS", "1080p 120", 1920, 1080, 120),
    SLO_1080P_240("1080p • 240 FPS", "1080p 240", 1920, 1080, 240),
    SLO_4K_120("4K • 120 FPS", "4K 120", 3840, 2160, 120)
}

enum class AspectRatioOption(val label: String, val ratioWidth: Int, val ratioHeight: Int) {
    RATIO_4_3("4:3", 4, 3),
    RATIO_16_9("16:9", 16, 9),
    RATIO_1_1("1:1", 1, 1),
    RATIO_FULL("Full", 20, 9);

    /**
     * Returns width / height visual ratio for the given screen orientation.
     * For RATIO_FULL, uses the measured device screen ratio when provided.
     */
    fun targetRatioFloat(isPortrait: Boolean, fullScreenRatio: Float? = null): Float {
        if (this == RATIO_FULL) {
            val base = (fullScreenRatio ?: (9f / 20f)).coerceIn(0.35f, 2.85f)
            return if (isPortrait) {
                if (base <= 1f) base else (1f / base)
            } else {
                if (base >= 1f) base else (1f / base)
            }
        }
        val landscapeRatio = ratioWidth.toFloat() / ratioHeight.toFloat().coerceAtLeast(1f)
        return if (isPortrait) 1f / landscapeRatio else landscapeRatio
    }
}

enum class ImageFormatOption(val label: String, val extension: String) {
    JPEG("JPEG", "jpg"),
    HEIF("HEIF", "heic"),
    RAW_DNG("RAW + JPEG", "dng")
}

enum class VideoFormatOption(val label: String) {
    H264_MP4("H.264 MP4"),
    HEVC_MP4("HEVC (H.265) MP4")
}

enum class VideoStabilizationMode(val label: String) {
    OFF("Off"),
    STANDARD("Standard OIS/EIS"),
    ACTION("Action Ultra-Steady")
}

enum class GridMode(val label: String) {
    OFF("Off"),
    THIRDS("3×3 Rule of Thirds"),
    GOLDEN("Golden Ratio"),
    CROSSHAIR("Center Crosshair")
}

enum class TimerOption(val label: String, val seconds: Int) {
    OFF("Off", 0),
    S3("3s", 3),
    S5("5s", 5),
    S10("10s", 10)
}

enum class FlashPreference(val label: String) {
    OFF("Off"),
    AUTO("Auto"),
    ON("On"),
    TORCH("Torch")
}

enum class VolumeShutterAction(val label: String) {
    SHUTTER("Capture Photo / Record"),
    ZOOM("Adjust Zoom"),
    SYSTEM_VOLUME("System Volume")
}

enum class PhotographicStyle(
    val label: String,
    val contrast: Float,
    val saturation: Float,
    val warmth: Float
) {
    NATURAL("Natural", 1.0f, 1.0f, 0f),
    VIVID("Vivid", 1.05f, 1.18f, 0.02f),
    RICH_CONTRAST("Rich Contrast", 1.14f, 1.04f, -0.01f),
    WARM("Warm", 1.02f, 1.05f, 0.12f),
    COOL("Cool", 1.03f, 0.97f, -0.12f),
    PROFESSIONAL("Professional", 1.07f, 0.96f, 0f),
    MONOCHROME("Monochrome", 1.18f, 0.0f, 0f),
    CINEMATIC("Cinematic", 1.10f, 1.04f, 0.04f)
}

enum class PortraitLightingMode(val label: String) {
    NATURAL("Natural Light"),
    STUDIO("Studio Light"),
    CONTOUR("Contour Light"),
    STAGE("Stage Light"),
    HIGH_KEY("High-Key Mono")
}

enum class DocumentScanFilter(val label: String) {
    MAGIC_COLOR("Magic Color"),
    BW_CLEAN("B&W Scan"),
    GRAYSCALE("Grayscale")
}

data class GpsStampSettings(
    val enabled: Boolean = false,
    val showMap: Boolean = true,
    val showAddress: Boolean = true,
    val showLatLong: Boolean = true,
    val showDateTime: Boolean = true,
    val showWeatherSensors: Boolean = true,
    val showCustomNote: Boolean = false,
    val customNoteText: String = "",
    val timestampOnlyMode: Boolean = false
)

data class CameraSettings(
    val onboardingCompleted: Boolean = false,
    val defaultMode: CameraMode = CameraMode.PHOTO,
    val photoQualityProfile: PhotoQualityProfile = PhotoQualityProfile.ULTRA,
    val photoResolution: PhotoResolutionTier = PhotoResolutionTier.MAX,
    val maximumQualityCapture: Boolean = true,
    val naturalProcessingEnabled: Boolean = true,
    val noiseReductionEnabled: Boolean = true,
    val detailPreservationEnabled: Boolean = true,
    val videoResolution: VideoResolution = VideoResolution.FHD_1080P,
    val videoFps: VideoFps = VideoFps.FPS_30,
    val slowMotionPreset: SlowMotionPreset = SlowMotionPreset.SLO_1080P_120,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val imageFormat: ImageFormatOption = ImageFormatOption.JPEG,
    val videoFormat: VideoFormatOption = VideoFormatOption.H264_MP4,
    val videoStabilization: VideoStabilizationMode = VideoStabilizationMode.STANDARD,
    val hdrEnabled: Boolean = true,
    val hdrVideoEnabled: Boolean = false,
    val livePhotoEnabled: Boolean = false,
    val aiAutoEnhanceEnabled: Boolean = false,
    val gridMode: GridMode = GridMode.THIRDS,
    val levelIndicatorEnabled: Boolean = true,
    val histogramOverlayEnabled: Boolean = false,
    val timerOption: TimerOption = TimerOption.OFF,
    val flashPreference: FlashPreference = FlashPreference.AUTO,
    val volumeShutterAction: VolumeShutterAction = VolumeShutterAction.SHUTTER,
    val shutterSoundEnabled: Boolean = true,
    val frontMirroringEnabled: Boolean = true,
    val saveLocationLabel: String = "Internal Storage / DCIM / DS Camera Pro",
    val geotaggingEnabled: Boolean = false,
    val photographicStyle: PhotographicStyle = PhotographicStyle.NATURAL,
    val portraitLighting: PortraitLightingMode = PortraitLightingMode.NATURAL,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val gpsStamp: GpsStampSettings = GpsStampSettings(),
    val customWatermarkEnabled: Boolean = false,
    val customWatermarkText: String = "",
    val qrScannerEnabled: Boolean = false,
    val documentScanEnabled: Boolean = false,
    val documentScanFilter: DocumentScanFilter = DocumentScanFilter.MAGIC_COLOR
)

