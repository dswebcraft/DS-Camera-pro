package com.example.ai

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class SceneAiAnalysis(
    val sceneSummary: String,
    val recommendedMode: AiEnhancementMode,
    val recommendedIntensity: Float,
    val exposureNote: String,
    val isCloudBacked: Boolean,
    val notice: String? = null
)

interface CloudAiAdvisorRepository {
    suspend fun analyzePhoto(bitmap: Bitmap): SceneAiAnalysis
}

/**
 * Local optical & histogram heuristic analyzer used when cloud Firebase AI Logic
 * is not enabled. Never uploads user photos.
 */
class LocalFallbackCloudAiAdvisor : CloudAiAdvisorRepository {
    override suspend fun analyzePhoto(bitmap: Bitmap): SceneAiAnalysis = withContext(Dispatchers.Default) {
        val sample = Bitmap.createScaledBitmap(bitmap, 64, 64, true)
        val pixels = IntArray(64 * 64)
        sample.getPixels(pixels, 0, 64, 0, 0, 64, 64)
        sample.recycle()

        var lumaSum = 0.0
        var darkCount = 0
        var brightCount = 0
        var satSum = 0.0

        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val lum = 0.299 * r + 0.587 * g + 0.114 * b
            lumaSum += lum
            if (lum < 45) darkCount++
            if (lum > 235) brightCount++
            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            satSum += if (maxC > 0) (maxC - minC).toDouble() / maxC else 0.0
        }

        val avgLuma = (lumaSum / pixels.size).roundToInt()
        val darkPct = (darkCount * 100f) / pixels.size
        val brightPct = (brightCount * 100f) / pixels.size
        val avgSat = satSum / pixels.size

        val recommendedMode = when {
            avgLuma < 70 || darkPct > 45f -> AiEnhancementMode.NIGHT_PHOTO_ENHANCE
            darkPct > 18f && brightPct > 8f -> AiEnhancementMode.DETAIL_RECOVERY
            avgSat < 0.22 -> AiEnhancementMode.COLOR_ENHANCEMENT
            else -> AiEnhancementMode.HD_ENHANCE
        }

        val summary = when (recommendedMode) {
            AiEnhancementMode.NIGHT_PHOTO_ENHANCE ->
                "Low-light frame detected (mean luminance $avgLuma/255, ${darkPct.roundToInt()}% deep shadows). Shadow recovery & chroma denoising recommended."
            AiEnhancementMode.DETAIL_RECOVERY ->
                "High-contrast scene (${darkPct.roundToInt()}% shadows, ${brightPct.roundToInt()}% highlights). Dynamic range & micro-detail recovery recommended."
            AiEnhancementMode.COLOR_ENHANCEMENT ->
                "Muted color balance detected (luminance $avgLuma/255). Auto white-balance & natural vibrance recommended."
            else ->
                "Well-exposed frame (luminance $avgLuma/255). Edge-aware HD clarity & fine-texture recovery recommended."
        }

        SceneAiAnalysis(
            sceneSummary = summary,
            recommendedMode = recommendedMode,
            recommendedIntensity = if (avgLuma < 70) 0.85f else 0.68f,
            exposureNote = "Mean Luma: $avgLuma/255 • Highlights: ${brightPct.roundToInt()}% • Shadows: ${darkPct.roundToInt()}%",
            isCloudBacked = false,
            notice = "On-device tile DSP + FaceDetector active (zero photo upload). External neural .tflite weights / Cloud Gemini Vision not configured."
        )
    }

    fun getBackendStatus(): AiBackendStatus = AiBackendStatus(
        activeEngineName = "On-Device Tiled DSP + FaceDetector",
        hardwareAccelNote = "Memory-safe overlap tile processing for 12MP–48MP photos",
        modelNotice = "100% local privacy • No cloud upload or unconfigured external weights required"
    )
}
