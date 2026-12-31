package com.example.data

import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "ds_camera_pro_prefs")

data class StorageStats(
    val totalBytes: Long,
    val availableBytes: Long,
    val usedByAppEstimateBytes: Long
) {
    val usedPercent: Float
        get() = if (totalBytes > 0) ((totalBytes - availableBytes).toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

class SettingsRepository(private val context: Context) {

    private val fastBootPrefs = context.getSharedPreferences("ds_fast_boot", Context.MODE_PRIVATE)

    fun isOnboardingCompletedFast(): Boolean = fastBootPrefs.getBoolean("onboarding_completed", false)

    fun getDefaultModeFast(): CameraMode =
        enumOrDefault(fastBootPrefs.getString("default_mode", null), CameraMode.PHOTO)

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val DEFAULT_MODE = stringPreferencesKey("default_mode")
        val PHOTO_QUALITY_PROFILE = stringPreferencesKey("photo_quality_profile")
        val PHOTO_RES = stringPreferencesKey("photo_res")
        val MAX_QUALITY_CAPTURE = booleanPreferencesKey("max_quality_capture")
        val NATURAL_PROCESSING = booleanPreferencesKey("natural_processing")
        val NOISE_REDUCTION = booleanPreferencesKey("noise_reduction")
        val DETAIL_PRESERVATION = booleanPreferencesKey("detail_preservation")
        val VIDEO_RES = stringPreferencesKey("video_res")
        val VIDEO_FPS = stringPreferencesKey("video_fps")
        val SLOW_MO_PRESET = stringPreferencesKey("slow_mo_preset")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
        val IMAGE_FORMAT = stringPreferencesKey("image_format")
        val VIDEO_FORMAT = stringPreferencesKey("video_format")
        val VIDEO_STAB = stringPreferencesKey("video_stab")
        val HDR_ENABLED = booleanPreferencesKey("hdr_enabled")
        val HDR_VIDEO_ENABLED = booleanPreferencesKey("hdr_video_enabled")
        val LIVE_PHOTO_ENABLED = booleanPreferencesKey("live_photo_enabled")
        val AI_AUTO_ENHANCE = booleanPreferencesKey("ai_auto_enhance")
        val GRID_MODE = stringPreferencesKey("grid_mode")
        val LEVEL_ENABLED = booleanPreferencesKey("level_enabled")
        val TIMER_OPTION = stringPreferencesKey("timer_option")
        val FLASH_PREF = stringPreferencesKey("flash_pref")
        val VOLUME_SHUTTER = stringPreferencesKey("volume_shutter")
        val SHUTTER_SOUND = booleanPreferencesKey("shutter_sound")
        val FRONT_MIRROR = booleanPreferencesKey("front_mirror")
        val GEOTAGGING = booleanPreferencesKey("geotagging")
        val PHOTO_STYLE = stringPreferencesKey("photo_style")
        val PORTRAIT_LIGHTING = stringPreferencesKey("portrait_lighting")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val HISTOGRAM_ENABLED = booleanPreferencesKey("histogram_enabled")
        val GPS_STAMP_ENABLED = booleanPreferencesKey("gps_stamp_enabled")
        val GPS_STAMP_MAP = booleanPreferencesKey("gps_stamp_map")
        val GPS_STAMP_ADDRESS = booleanPreferencesKey("gps_stamp_address")
        val GPS_STAMP_LATLNG = booleanPreferencesKey("gps_stamp_latlng")
        val GPS_STAMP_DATETIME = booleanPreferencesKey("gps_stamp_datetime")
        val GPS_STAMP_WEATHER = booleanPreferencesKey("gps_stamp_weather")
        val GPS_STAMP_NOTE_ENABLED = booleanPreferencesKey("gps_stamp_note_enabled")
        val GPS_STAMP_NOTE_TEXT = stringPreferencesKey("gps_stamp_note_text")
        val GPS_STAMP_TIMESTAMP_ONLY = booleanPreferencesKey("gps_stamp_timestamp_only")
        val CUSTOM_WATERMARK_ENABLED = booleanPreferencesKey("custom_watermark_enabled")
        val CUSTOM_WATERMARK_TEXT = stringPreferencesKey("custom_watermark_text")
        val QR_SCANNER_ENABLED = booleanPreferencesKey("qr_scanner_enabled")
        val DOC_SCAN_ENABLED = booleanPreferencesKey("doc_scan_enabled")
        val DOC_SCAN_FILTER = stringPreferencesKey("doc_scan_filter")
        val FAVORITE_URIS = stringSetPreferencesKey("favorite_uris")
    }

    val settingsFlow: Flow<CameraSettings> = context.dataStore.data.map { prefs ->
        val onboarded = prefs[Keys.ONBOARDING_COMPLETED] ?: isOnboardingCompletedFast()
        val defMode = enumOrDefault(prefs[Keys.DEFAULT_MODE], CameraMode.PHOTO)
        fastBootPrefs.edit()
            .putBoolean("onboarding_completed", onboarded)
            .putString("default_mode", defMode.name)
            .apply()
        mapPrefsToSettings(prefs, onboarded, defMode)
    }

    private fun mapPrefsToSettings(
        prefs: Preferences,
        onboarded: Boolean = prefs[Keys.ONBOARDING_COMPLETED] ?: isOnboardingCompletedFast(),
        defMode: CameraMode = enumOrDefault(prefs[Keys.DEFAULT_MODE], CameraMode.PHOTO)
    ): CameraSettings {
        val rawStyle = prefs[Keys.PHOTO_STYLE]
        val parsedStyle = when (rawStyle) {
            "STANDARD" -> PhotographicStyle.NATURAL
            "VIBRANT" -> PhotographicStyle.VIVID
            else -> enumOrDefault(rawStyle, PhotographicStyle.NATURAL)
        }
        return CameraSettings(
            onboardingCompleted = onboarded,
            defaultMode = defMode,
            photoQualityProfile = enumOrDefault(prefs[Keys.PHOTO_QUALITY_PROFILE], PhotoQualityProfile.ULTRA),
            photoResolution = enumOrDefault(prefs[Keys.PHOTO_RES], PhotoResolutionTier.MAX),
            maximumQualityCapture = prefs[Keys.MAX_QUALITY_CAPTURE] ?: true,
            naturalProcessingEnabled = prefs[Keys.NATURAL_PROCESSING] ?: true,
            noiseReductionEnabled = prefs[Keys.NOISE_REDUCTION] ?: true,
            detailPreservationEnabled = prefs[Keys.DETAIL_PRESERVATION] ?: true,
            videoResolution = enumOrDefault(prefs[Keys.VIDEO_RES], VideoResolution.FHD_1080P),
            videoFps = enumOrDefault(prefs[Keys.VIDEO_FPS], VideoFps.FPS_30),
            slowMotionPreset = enumOrDefault(prefs[Keys.SLOW_MO_PRESET], SlowMotionPreset.SLO_1080P_120),
            aspectRatio = enumOrDefault(prefs[Keys.ASPECT_RATIO], AspectRatioOption.RATIO_4_3),
            imageFormat = enumOrDefault(prefs[Keys.IMAGE_FORMAT], ImageFormatOption.JPEG),
            videoFormat = enumOrDefault(prefs[Keys.VIDEO_FORMAT], VideoFormatOption.H264_MP4),
            videoStabilization = enumOrDefault(prefs[Keys.VIDEO_STAB], VideoStabilizationMode.STANDARD),
            hdrEnabled = prefs[Keys.HDR_ENABLED] ?: true,
            hdrVideoEnabled = prefs[Keys.HDR_VIDEO_ENABLED] ?: false,
            livePhotoEnabled = prefs[Keys.LIVE_PHOTO_ENABLED] ?: false,
            aiAutoEnhanceEnabled = prefs[Keys.AI_AUTO_ENHANCE] ?: false,
            gridMode = enumOrDefault(prefs[Keys.GRID_MODE], GridMode.THIRDS),
            levelIndicatorEnabled = prefs[Keys.LEVEL_ENABLED] ?: true,
            histogramOverlayEnabled = prefs[Keys.HISTOGRAM_ENABLED] ?: false,
            timerOption = enumOrDefault(prefs[Keys.TIMER_OPTION], TimerOption.OFF),
            flashPreference = enumOrDefault(prefs[Keys.FLASH_PREF], FlashPreference.AUTO),
            volumeShutterAction = enumOrDefault(prefs[Keys.VOLUME_SHUTTER], VolumeShutterAction.SHUTTER),
            shutterSoundEnabled = prefs[Keys.SHUTTER_SOUND] ?: true,
            frontMirroringEnabled = prefs[Keys.FRONT_MIRROR] ?: true,
            geotaggingEnabled = prefs[Keys.GEOTAGGING] ?: false,
            photographicStyle = parsedStyle,
            portraitLighting = enumOrDefault(prefs[Keys.PORTRAIT_LIGHTING], PortraitLightingMode.NATURAL),
            themeMode = when (val rawTheme = prefs[Keys.THEME_MODE]) {
                "OLED_DARK" -> AppThemeMode.AMOLED
                "TITANIUM_LIGHT" -> AppThemeMode.LIGHT
                "SYSTEM" -> AppThemeMode.DARK
                else -> enumOrDefault(rawTheme, AppThemeMode.DARK)
            },
            gpsStamp = GpsStampSettings(
                enabled = prefs[Keys.GPS_STAMP_ENABLED] ?: false,
                showMap = prefs[Keys.GPS_STAMP_MAP] ?: true,
                showAddress = prefs[Keys.GPS_STAMP_ADDRESS] ?: true,
                showLatLong = prefs[Keys.GPS_STAMP_LATLNG] ?: true,
                showDateTime = prefs[Keys.GPS_STAMP_DATETIME] ?: true,
                showWeatherSensors = prefs[Keys.GPS_STAMP_WEATHER] ?: true,
                showCustomNote = prefs[Keys.GPS_STAMP_NOTE_ENABLED] ?: false,
                customNoteText = prefs[Keys.GPS_STAMP_NOTE_TEXT] ?: "",
                timestampOnlyMode = prefs[Keys.GPS_STAMP_TIMESTAMP_ONLY] ?: false
            ),
            customWatermarkEnabled = prefs[Keys.CUSTOM_WATERMARK_ENABLED] ?: false,
            customWatermarkText = prefs[Keys.CUSTOM_WATERMARK_TEXT] ?: "",
            qrScannerEnabled = prefs[Keys.QR_SCANNER_ENABLED] ?: false,
            documentScanEnabled = prefs[Keys.DOC_SCAN_ENABLED] ?: false,
            documentScanFilter = enumOrDefault(prefs[Keys.DOC_SCAN_FILTER], DocumentScanFilter.MAGIC_COLOR)
        )
    }

    val favoriteUrisFlow: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[Keys.FAVORITE_URIS] ?: emptySet()
    }

    suspend fun toggleFavorite(uriString: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_URIS]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(uriString)) {
                current.remove(uriString)
            }
            prefs[Keys.FAVORITE_URIS] = current
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        fastBootPrefs.edit().putBoolean("onboarding_completed", completed).apply()
        context.dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun updateSettings(transform: (CameraSettings) -> CameraSettings) {
        context.dataStore.edit { prefs ->
            val current = mapPrefsToSettings(prefs)
            val updated = transform(current)
            fastBootPrefs.edit()
                .putBoolean("onboarding_completed", updated.onboardingCompleted)
                .putString("default_mode", updated.defaultMode.name)
                .apply()
            prefs[Keys.ONBOARDING_COMPLETED] = updated.onboardingCompleted
            prefs[Keys.DEFAULT_MODE] = updated.defaultMode.name
            prefs[Keys.PHOTO_QUALITY_PROFILE] = updated.photoQualityProfile.name
            prefs[Keys.PHOTO_RES] = updated.photoResolution.name
            prefs[Keys.MAX_QUALITY_CAPTURE] = updated.maximumQualityCapture
            prefs[Keys.NATURAL_PROCESSING] = updated.naturalProcessingEnabled
            prefs[Keys.NOISE_REDUCTION] = updated.noiseReductionEnabled
            prefs[Keys.DETAIL_PRESERVATION] = updated.detailPreservationEnabled
            prefs[Keys.VIDEO_RES] = updated.videoResolution.name
            prefs[Keys.VIDEO_FPS] = updated.videoFps.name
            prefs[Keys.SLOW_MO_PRESET] = updated.slowMotionPreset.name
            prefs[Keys.ASPECT_RATIO] = updated.aspectRatio.name
            prefs[Keys.IMAGE_FORMAT] = updated.imageFormat.name
            prefs[Keys.VIDEO_FORMAT] = updated.videoFormat.name
            prefs[Keys.VIDEO_STAB] = updated.videoStabilization.name
            prefs[Keys.HDR_ENABLED] = updated.hdrEnabled
            prefs[Keys.HDR_VIDEO_ENABLED] = updated.hdrVideoEnabled
            prefs[Keys.LIVE_PHOTO_ENABLED] = updated.livePhotoEnabled
            prefs[Keys.AI_AUTO_ENHANCE] = updated.aiAutoEnhanceEnabled
            prefs[Keys.GRID_MODE] = updated.gridMode.name
            prefs[Keys.LEVEL_ENABLED] = updated.levelIndicatorEnabled
            prefs[Keys.HISTOGRAM_ENABLED] = updated.histogramOverlayEnabled
            prefs[Keys.TIMER_OPTION] = updated.timerOption.name
            prefs[Keys.FLASH_PREF] = updated.flashPreference.name
            prefs[Keys.VOLUME_SHUTTER] = updated.volumeShutterAction.name
            prefs[Keys.SHUTTER_SOUND] = updated.shutterSoundEnabled
            prefs[Keys.FRONT_MIRROR] = updated.frontMirroringEnabled
            prefs[Keys.GEOTAGGING] = updated.geotaggingEnabled
            prefs[Keys.PHOTO_STYLE] = updated.photographicStyle.name
            prefs[Keys.PORTRAIT_LIGHTING] = updated.portraitLighting.name
            prefs[Keys.THEME_MODE] = updated.themeMode.name
            prefs[Keys.GPS_STAMP_ENABLED] = updated.gpsStamp.enabled
            prefs[Keys.GPS_STAMP_MAP] = updated.gpsStamp.showMap
            prefs[Keys.GPS_STAMP_ADDRESS] = updated.gpsStamp.showAddress
            prefs[Keys.GPS_STAMP_LATLNG] = updated.gpsStamp.showLatLong
            prefs[Keys.GPS_STAMP_DATETIME] = updated.gpsStamp.showDateTime
            prefs[Keys.GPS_STAMP_WEATHER] = updated.gpsStamp.showWeatherSensors
            prefs[Keys.GPS_STAMP_NOTE_ENABLED] = updated.gpsStamp.showCustomNote
            prefs[Keys.GPS_STAMP_NOTE_TEXT] = updated.gpsStamp.customNoteText
            prefs[Keys.GPS_STAMP_TIMESTAMP_ONLY] = updated.gpsStamp.timestampOnlyMode
            prefs[Keys.CUSTOM_WATERMARK_ENABLED] = updated.customWatermarkEnabled
            prefs[Keys.CUSTOM_WATERMARK_TEXT] = updated.customWatermarkText
            prefs[Keys.QR_SCANNER_ENABLED] = updated.qrScannerEnabled
            prefs[Keys.DOC_SCAN_ENABLED] = updated.documentScanEnabled
            prefs[Keys.DOC_SCAN_FILTER] = updated.documentScanFilter.name
        }
    }

    fun getStorageStats(mediaTotalBytes: Long = 0L): StorageStats {
        return try {
            val path = Environment.getExternalStorageDirectory()
            val stat = StatFs(path.path)
            val blockSize = stat.blockSizeLong
            val total = stat.blockCountLong * blockSize
            val avail = stat.availableBlocksLong * blockSize
            StorageStats(
                totalBytes = total,
                availableBytes = avail,
                usedByAppEstimateBytes = mediaTotalBytes
            )
        } catch (_: Exception) {
            StorageStats(0L, 0L, mediaTotalBytes)
        }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(value: String?, default: T): T {
        if (value.isNullOrBlank()) return default
        return runCatching { enumValueOf<T>(value) }.getOrDefault(default)
    }
}
