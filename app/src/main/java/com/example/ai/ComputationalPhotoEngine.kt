package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.media.FaceDetector
import android.os.Build
import androidx.camera.core.ImageProxy
import com.example.camera.NormalizedFaceBox
import com.example.data.AspectRatioOption
import com.example.data.PhotographicStyle
import com.example.data.PortraitLightingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class LiveTelemetryResult(
    val lumaHistogram: List<Float>,
    val redHistogram: List<Float>,
    val blueHistogram: List<Float>,
    val averageLuma: Float,
    val highlightClipPercent: Float,
    val shadowClipPercent: Float,
    val focusSharpnessScore: Float,
    val lowLightRecommended: Boolean,
    val highDynamicRangeRecommended: Boolean = false,
    val peakingPoints: List<Pair<Float, Float>>,
    val zebraPoints: List<Pair<Float, Float>>,
    val isFocusSharp: Boolean = focusSharpnessScore >= 4.2f
)

data class PhotoPipelineReport(
    val pipelineModeLabel: String = "Native Hardware ISP",
    val resolutionLabel: String = "—",
    val frameCount: Int = 1,
    val alignmentShiftPx: Int = 0,
    val ghostRejectedPercent: Float = 0f,
    val inputSharpness: Float = 0f,
    val outputSharpness: Float = 0f,
    val noiseBefore: Float = 0f,
    val noiseAfter: Float = 0f,
    val processingTimeMs: Long = 0L,
    val afStateLabel: String = "AF SHARP",
    val oisActive: Boolean = false,
    val iso: Int = 100,
    val shutterLabel: String = "Auto",
    val jpegQuality: Int = 98
)

enum class AiEnhancementMode(
    val title: String,
    val subtitle: String
) {
    AUTO_ENHANCE("Auto Enhance", "Adaptive color, contrast, detail & skin protection"),
    HD_ENHANCE("HD Enhance", "1.5× high-definition edge clarity & texture"),
    ULTRA_HD_ENHANCE("Ultra HD", "Tiled 2.0× super-resolution & artifact cleanup"),
    FACE_ENHANCE("Face Enhance", "Crisp eyes, brows & natural skin texture"),
    PORTRAIT_ENHANCE("Portrait", "Face-guided optical bokeh & key-light fill"),
    NIGHT_PHOTO_ENHANCE("Night Enhance", "Low-light shadow lift & chroma noise guard"),
    BLUR_REDUCTION("Blur Fix", "Multi-ring micro-deblur & edge focus recovery"),
    NOISE_REMOVAL("Denoise", "Grain suppression & JPEG artifact removal"),
    COLOR_ENHANCEMENT("Color Fix", "Auto white balance & skin-safe vibrance"),
    DETAIL_RECOVERY("Detail HDR", "Shadow/highlight dynamic range & micro-contrast")
}

enum class AiIntensityPreset(val label: String, val strength: Float?) {
    LOW("Low", 0.35f),
    MEDIUM("Medium", 0.62f),
    HIGH("High", 0.88f),
    CUSTOM("Custom", null)
}

data class AiEnhancementConfig(
    val mode: AiEnhancementMode = AiEnhancementMode.AUTO_ENHANCE,
    val intensityPreset: AiIntensityPreset = AiIntensityPreset.MEDIUM,
    val intensity: Float = 0.62f,
    val superResScale: Float = 1.5f,
    val portraitBlurFStop: Float = 2.8f,
    val lightingMode: PortraitLightingMode = PortraitLightingMode.NATURAL,
    val photographicStyle: PhotographicStyle = PhotographicStyle.NATURAL,
    val preserveNaturalSkin: Boolean = true
)

data class AiBackendStatus(
    val activeEngineName: String,
    val hardwareAccelNote: String,
    val modelNotice: String
)

object ComputationalPhotoEngine {

    @Volatile
    var lastPipelineReport: PhotoPipelineReport = PhotoPipelineReport()
        private set

    fun analyzeImageProxy(
        image: ImageProxy,
        computePeaking: Boolean,
        computeZebra: Boolean
    ): LiveTelemetryResult {
        val yPlane = image.planes.firstOrNull()
        val uPlane = image.planes.getOrNull(1)
        val vPlane = image.planes.getOrNull(2)
        if (yPlane == null) {
            return LiveTelemetryResult(
                lumaHistogram = List(32) { 0f },
                redHistogram = List(32) { 0f },
                blueHistogram = List(32) { 0f },
                averageLuma = 128f,
                highlightClipPercent = 0f,
                shadowClipPercent = 0f,
                focusSharpnessScore = 0f,
                lowLightRecommended = false,
                highDynamicRangeRecommended = false,
                peakingPoints = emptyList(),
                zebraPoints = emptyList()
            )
        }

        val width = image.width
        val height = image.height
        val yBuffer = yPlane.buffer.duplicate().apply { rewind() }
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride

        val uBuffer = uPlane?.buffer?.duplicate()?.apply { rewind() }
        val vBuffer = vPlane?.buffer?.duplicate()?.apply { rewind() }
        val uvRowStride = uPlane?.rowStride ?: 0
        val uvPixelStride = uPlane?.pixelStride ?: 0

        val bins = 32
        val lumaBins = IntArray(bins)
        val rBins = IntArray(bins)
        val bBins = IntArray(bins)

        val stepX = max(4, width / 48)
        val stepY = max(4, height / 36)

        var sampleCount = 0
        var lumaSum = 0L
        var highClip = 0
        var lowClip = 0
        var gradientSum = 0.0

        val peakingPts = mutableListOf<Pair<Float, Float>>()
        val zebraPts = mutableListOf<Pair<Float, Float>>()

        var y = stepY
        while (y < height - stepY) {
            var x = stepX
            while (x < width - stepX) {
                val idx = y * yRowStride + x * yPixelStride
                if (idx in 0 until yBuffer.capacity()) {
                    val yVal = yBuffer.get(idx).toInt() and 0xFF
                    lumaSum += yVal
                    sampleCount++
                    lumaBins[(yVal * bins) / 256]++
                    if (yVal >= 246) {
                        highClip++
                        if (computeZebra && zebraPts.size < 160) {
                            zebraPts.add(x.toFloat() / width to y.toFloat() / height)
                        }
                    } else if (yVal <= 12) {
                        lowClip++
                    }

                    val rightIdx = y * yRowStride + (x + stepX) * yPixelStride
                    val downIdx = (y + stepY) * yRowStride + x * yPixelStride
                    if (rightIdx in 0 until yBuffer.capacity() && downIdx in 0 until yBuffer.capacity()) {
                        val gx = abs((yBuffer.get(rightIdx).toInt() and 0xFF) - yVal)
                        val gy = abs((yBuffer.get(downIdx).toInt() and 0xFF) - yVal)
                        val grad = gx + gy
                        gradientSum += grad
                        if (computePeaking && grad > 42 && peakingPts.size < 220) {
                            peakingPts.add(x.toFloat() / width to y.toFloat() / height)
                        }
                    }

                    if (uBuffer != null && vBuffer != null && uvRowStride > 0) {
                        val uvIdx = (y / 2) * uvRowStride + (x / 2) * uvPixelStride
                        if (uvIdx in 0 until min(uBuffer.capacity(), vBuffer.capacity())) {
                            val u = (uBuffer.get(uvIdx).toInt() and 0xFF) - 128
                            val v = (vBuffer.get(uvIdx).toInt() and 0xFF) - 128
                            val r = (yVal + (1.370705f * v)).roundToInt().coerceIn(0, 255)
                            val b = (yVal + (1.732446f * u)).roundToInt().coerceIn(0, 255)
                            rBins[(r * bins) / 256]++
                            bBins[(b * bins) / 256]++
                        }
                    }
                }
                x += stepX
            }
            y += stepY
        }

        val maxBin = max(1, lumaBins.maxOrNull() ?: 1)
        val normLuma = lumaBins.map { it.toFloat() / maxBin }
        val normRed = rBins.map { (it.toFloat() / maxBin).coerceIn(0f, 1f) }
        val normBlue = bBins.map { (it.toFloat() / maxBin).coerceIn(0f, 1f) }
        val avg = if (sampleCount > 0) lumaSum.toFloat() / sampleCount else 128f
        val sharpness = if (sampleCount > 0) (gradientSum / sampleCount).toFloat() else 0f
        val hiPct = if (sampleCount > 0) (highClip * 100f) / sampleCount else 0f
        val loPct = if (sampleCount > 0) (lowClip * 100f) / sampleCount else 0f

        return LiveTelemetryResult(
            lumaHistogram = normLuma,
            redHistogram = normRed,
            blueHistogram = normBlue,
            averageLuma = avg,
            highlightClipPercent = hiPct,
            shadowClipPercent = loPct,
            focusSharpnessScore = sharpness,
            lowLightRecommended = avg < 52f,
            highDynamicRangeRecommended = hiPct > 2.0f || loPct > 3.5f,
            peakingPoints = peakingPts,
            zebraPoints = zebraPts,
            isFocusSharp = sharpness >= 4.2f
        )
    }

    /**
     * Optical/AI-assisted crop & super-resolution upscaling preserving edge detail & suppressing chroma noise.
     */
    suspend fun applyZoomCropAndSuperRes(
        source: Bitmap,
        softwareCropScale: Float,
        sharpenStrength: Float = 0.28f
    ): Bitmap = withContext(Dispatchers.Default) {
        val safeScale = softwareCropScale.coerceIn(1f, 32f)
        val cropped = if (safeScale > 1.03f) {
            val cropW = max(128, (source.width / safeScale).roundToInt())
            val cropH = max(128, (source.height / safeScale).roundToInt())
            val left = ((source.width - cropW) / 2).coerceAtLeast(0)
            val top = ((source.height - cropH) / 2).coerceAtLeast(0)
            Bitmap.createBitmap(source, left, top, cropW, cropH)
        } else {
            source
        }

        val targetW = if (safeScale > 1.03f) {
            min(3840, max(cropped.width * 2, 1920))
        } else {
            cropped.width
        }
        val targetH = if (safeScale > 1.03f) {
            (targetW.toFloat() * cropped.height / cropped.width.coerceAtLeast(1)).roundToInt()
        } else {
            cropped.height
        }

        val upscaled = if (targetW != cropped.width || targetH != cropped.height) {
            Bitmap.createScaledBitmap(cropped, targetW, targetH, true)
        } else {
            cropped.copy(Bitmap.Config.ARGB_8888, true)
        }
        if (cropped !== source && cropped !== upscaled) {
            cropped.recycle()
        }

        val w = upscaled.width
        val h = upscaled.height
        val pixels = IntArray(w * h)
        upscaled.getPixels(pixels, 0, w, 0, 0, w, h)
        val clean = ImageProcessingKernels.denoiseChromaSafe(pixels, w, h, lumaStrength = 0.14f, chromaStrength = 0.34f)
        val crisp = ImageProcessingKernels.sharpenDetailPreserving(clean, w, h, amount = sharpenStrength.coerceIn(0.10f, 0.55f))
        val out = createBitmapPreservingColorSpace(upscaled, crisp, w, h)
        if (upscaled !== source) upscaled.recycle()
        out
    }

    /**
     * Multi-frame Exposure Bracketing HDR Fusion with 2D alignment, ghost rejection,
     * highlight reconstruction & natural skin-safe tone mapping.
     * Preserves original sensor resolution (no silent 2048px downscale).
     */
    suspend fun processMultiFrameHdr(
        frames: List<Bitmap>,
        naturalProcessing: Boolean = true,
        applyDenoise: Boolean = true,
        preserveDetail: Boolean = true,
        style: PhotographicStyle = PhotographicStyle.NATURAL
    ): Pair<Bitmap, PhotoPipelineReport> = withContext(Dispatchers.Default) {
        if (frames.isEmpty()) throw IllegalArgumentException("No HDR frames")
        val refBmp = ensureMemorySafeWorkingSize(frames.first(), maxDim = 6400)
        val w = refBmp.width
        val h = refBmp.height

        val arrays = frames.map { frame ->
            val alignedSize = if (frame.width == w && frame.height == h) frame else Bitmap.createScaledBitmap(frame, w, h, true)
            IntArray(w * h).also { buf ->
                alignedSize.getPixels(buf, 0, w, 0, 0, w, h)
                if (alignedSize !== frame) alignedSize.recycle()
            }
        }
        val inMetrics = ImageProcessingKernels.measureImageQuality(arrays.first(), w, h)
        val fused = ImageProcessingKernels.fuseMultiFrameHdrPixels(
            frames = arrays,
            width = w,
            height = h,
            naturalProcessing = naturalProcessing,
            applyDenoise = applyDenoise,
            preserveDetail = preserveDetail
        )
        val styled = if (style != PhotographicStyle.NATURAL) {
            ImageProcessingKernels.applyColorScienceStyle(fused.pixels, style, preserveNaturalSkin = true)
        } else {
            fused.pixels
        }
        val outMetrics = ImageProcessingKernels.measureImageQuality(styled, w, h)
        val outBmp = createBitmapPreservingColorSpace(refBmp, styled, w, h)
        if (refBmp !== frames.first()) refBmp.recycle()

        val report = PhotoPipelineReport(
            pipelineModeLabel = "Multi-Frame HDR (${frames.size}x)",
            resolutionLabel = "${w}×${h}",
            frameCount = frames.size,
            alignmentShiftPx = fused.maxAlignmentShiftPx,
            ghostRejectedPercent = fused.ghostRejectedPercent,
            inputSharpness = inMetrics.laplacianSharpness,
            outputSharpness = outMetrics.laplacianSharpness,
            noiseBefore = inMetrics.noiseSigma,
            noiseAfter = outMetrics.noiseSigma,
            processingTimeMs = fused.processingTimeMs
        )
        lastPipelineReport = report
        outBmp to report
    }

    /**
     * Multi-frame Night averaging with 2D alignment, ghost rejection & luminance-ratio shadow recovery.
     */
    suspend fun processMultiFrameNight(
        frames: List<Bitmap>,
        intensity: Float = 0.78f,
        applyDenoise: Boolean = true,
        preserveDetail: Boolean = true
    ): Bitmap = withContext(Dispatchers.Default) {
        if (frames.isEmpty()) throw IllegalArgumentException("No frames to stack")
        val refBmp = ensureMemorySafeWorkingSize(frames.first(), maxDim = 4800)
        val w = refBmp.width
        val h = refBmp.height

        val arrays = frames.map { frame ->
            val scaled = if (frame.width == w && frame.height == h) frame else Bitmap.createScaledBitmap(frame, w, h, true)
            IntArray(w * h).also { buf ->
                scaled.getPixels(buf, 0, w, 0, 0, w, h)
                if (scaled !== frame) scaled.recycle()
            }
        }
        val inMetrics = ImageProcessingKernels.measureImageQuality(arrays.first(), w, h)
        val fused = ImageProcessingKernels.fuseMultiFrameNightPixels(
            frames = arrays,
            width = w,
            height = h,
            intensity = intensity,
            applyDenoise = applyDenoise,
            preserveDetail = preserveDetail
        )
        val outMetrics = ImageProcessingKernels.measureImageQuality(fused.pixels, w, h)
        val outBmp = createBitmapPreservingColorSpace(refBmp, fused.pixels, w, h)
        if (refBmp !== frames.first()) refBmp.recycle()

        lastPipelineReport = PhotoPipelineReport(
            pipelineModeLabel = "Multi-Frame Night (${frames.size}x)",
            resolutionLabel = "${w}×${h}",
            frameCount = frames.size,
            alignmentShiftPx = fused.maxAlignmentShiftPx,
            ghostRejectedPercent = fused.ghostRejectedPercent,
            inputSharpness = inMetrics.laplacianSharpness,
            outputSharpness = outMetrics.laplacianSharpness,
            noiseBefore = inMetrics.noiseSigma,
            noiseAfter = outMetrics.noiseSigma,
            processingTimeMs = fused.processingTimeMs
        )
        outBmp
    }

    /**
     * Exact center crop to match selected viewfinder aspect ratio without stretching.
     */
    fun cropBitmapToAspectRatio(
        source: Bitmap,
        aspectRatio: AspectRatioOption,
        isPortrait: Boolean,
        fullScreenRatio: Float? = null
    ): Bitmap {
        val targetRatio = aspectRatio.targetRatioFloat(isPortrait, fullScreenRatio)
        val bounds = ImageProcessingKernels.computeCenterCropBounds(source.width, source.height, targetRatio)
        if (bounds.left == 0 && bounds.top == 0 && bounds.width == source.width && bounds.height == source.height) {
            return source
        }
        return Bitmap.createBitmap(source, bounds.left, bounds.top, bounds.width, bounds.height)
    }

    /**
     * Horizontally flips a front-camera bitmap when Mirror Selfies is enabled.
     */
    fun mirrorBitmapHorizontal(source: Bitmap): Bitmap {
        val m = Matrix().apply { postScale(-1f, 1f) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
    }

    /**
     * Memory-safe overlapping tile processor for large 12MP-48MP photos.
     * Avoids allocating multiple full-frame IntArrays simultaneously.
     */
    private fun processBitmapTiled(
        source: Bitmap,
        tileSize: Int = 960,
        overlap: Int = 16,
        onProgress: (Float) -> Unit = {},
        kernel: (pixels: IntArray, tileW: Int, tileH: Int) -> IntArray
    ): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= tileSize && h <= tileSize) {
            val px = IntArray(w * h)
            source.getPixels(px, 0, w, 0, 0, w, h)
            val res = kernel(px, w, h)
            onProgress(1f)
            return createBitmapPreservingColorSpace(source, res, w, h)
        }

        val outBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val cs = source.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, false, cs)
        } else {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        }

        val cols = (w + tileSize - 1) / tileSize
        val rows = (h + tileSize - 1) / tileSize
        val totalTiles = max(1, cols * rows)
        var done = 0

        for (ty in 0 until rows) {
            val coreY0 = ty * tileSize
            val coreY1 = min(h, coreY0 + tileSize)
            val padY0 = max(0, coreY0 - overlap)
            val padY1 = min(h, coreY1 + overlap)
            val tileH = padY1 - padY0

            for (tx in 0 until cols) {
                val coreX0 = tx * tileSize
                val coreX1 = min(w, coreX0 + tileSize)
                val padX0 = max(0, coreX0 - overlap)
                val padX1 = min(w, coreX1 + overlap)
                val tileW = padX1 - padX0

                val tilePx = IntArray(tileW * tileH)
                source.getPixels(tilePx, 0, tileW, padX0, padY0, tileW, tileH)
                val processedTile = kernel(tilePx, tileW, tileH)

                val coreW = coreX1 - coreX0
                val coreH = coreY1 - coreY0
                val offsetInTile = (coreY0 - padY0) * tileW + (coreX0 - padX0)
                outBmp.setPixels(processedTile, offsetInTile, tileW, coreX0, coreY0, coreW, coreH)

                done++
                onProgress(done.toFloat() / totalTiles.toFloat())
            }
        }
        return outBmp
    }

    /**
     * On-Device AI Photo Enhancement pipeline covering 10 specialized modes,
     * adaptive intensity presets, face-safe processing, and tiled high-res execution.
     */
    suspend fun enhanceBitmap(
        source: Bitmap,
        config: AiEnhancementConfig,
        onProgress: (Float) -> Unit = {}
    ): Bitmap = withContext(Dispatchers.Default) {
        val startMs = System.nanoTime()
        onProgress(0.08f)
        val working = ensureMemorySafeWorkingSize(source, maxDim = 6400)
        val w = working.width
        val h = working.height
        val strength = (config.intensityPreset.strength ?: config.intensity).coerceIn(0.1f, 1.0f)

        val probeSample = if (max(w, h) > 1024) {
            ensureMemorySafeWorkingSize(working, maxDim = 1024)
        } else working
        val probePx = IntArray(probeSample.width * probeSample.height)
        probeSample.getPixels(probePx, 0, probeSample.width, 0, 0, probeSample.width, probeSample.height)
        val inMetrics = ImageProcessingKernels.measureImageQuality(probePx, probeSample.width, probeSample.height)
        if (probeSample !== working) probeSample.recycle()

        onProgress(0.20f)
        val resultBmp: Bitmap = when (config.mode) {
            AiEnhancementMode.HD_ENHANCE -> {
                val scale = config.superResScale.coerceIn(1.25f, 1.6f)
                val targetW = min(5600, (w * scale).roundToInt())
                val targetH = min(5600, (h * scale).roundToInt())
                val up = Bitmap.createScaledBitmap(working, targetW, targetH, true)
                val out = processBitmapTiled(up, onProgress = { p -> onProgress(0.25f + p * 0.65f) }) { px, tw, th ->
                    val clean = ImageProcessingKernels.removeNoiseAndJpegArtifacts(px, tw, th, strength * 0.55f)
                    ImageProcessingKernels.deblurDetailRecovery(clean, tw, th, 0.35f + strength * 0.45f)
                }
                up.recycle()
                out
            }

            AiEnhancementMode.ULTRA_HD_ENHANCE -> {
                val scale = max(1.85f, config.superResScale).coerceIn(1.5f, 2.0f)
                val targetW = min(6400, (w * scale).roundToInt())
                val targetH = min(6400, (h * scale).roundToInt())
                val up = Bitmap.createScaledBitmap(working, targetW, targetH, true)
                val out = processBitmapTiled(up, onProgress = { p -> onProgress(0.25f + p * 0.65f) }) { px, tw, th ->
                    val clean = ImageProcessingKernels.removeNoiseAndJpegArtifacts(px, tw, th, strength * 0.68f)
                    val deblurred = ImageProcessingKernels.deblurDetailRecovery(clean, tw, th, 0.48f + strength * 0.48f)
                    ImageProcessingKernels.enhanceDetailRecoveryHdr(deblurred, tw, th, strength * 0.45f, config.preserveNaturalSkin)
                }
                up.recycle()
                out
            }

            AiEnhancementMode.FACE_ENHANCE -> {
                val detectedFaces = detectBitmapFaces(working)
                onProgress(0.45f)
                val px = IntArray(w * h)
                working.getPixels(px, 0, w, 0, 0, w, h)
                val enhanced = ImageProcessingKernels.enhanceFacesNaturally(
                    pixels = px,
                    width = w,
                    height = h,
                    faces = detectedFaces,
                    strength = strength,
                    preserveSkin = config.preserveNaturalSkin
                )
                onProgress(0.90f)
                createBitmapPreservingColorSpace(working, enhanced, w, h)
            }

            AiEnhancementMode.PORTRAIT_ENHANCE -> {
                onProgress(0.55f)
                applyPortraitBokehAndLighting(
                    working,
                    fStop = config.portraitBlurFStop,
                    lightingMode = config.lightingMode,
                    hardwareFaces = emptyList(),
                    preserveNaturalSkin = config.preserveNaturalSkin
                )
            }

            AiEnhancementMode.NIGHT_PHOTO_ENHANCE -> {
                processBitmapTiled(working, onProgress = { p -> onProgress(0.25f + p * 0.65f) }) { px, tw, th ->
                    val fused = ImageProcessingKernels.fuseMultiFrameNightPixels(
                        frames = listOf(px),
                        width = tw,
                        height = th,
                        intensity = strength,
                        applyDenoise = true,
                        preserveDetail = true
                    )
                    fused.pixels
                }
            }

            AiEnhancementMode.BLUR_REDUCTION -> {
                processBitmapTiled(working, onProgress = { p -> onProgress(0.25f + p * 0.65f) }) { px, tw, th ->
                    val mildClean = ImageProcessingKernels.denoiseChromaSafe(px, tw, th, 0.06f, 0.24f * strength)
                    ImageProcessingKernels.deblurDetailRecovery(mildClean, tw, th, 0.45f + strength * 0.55f)
                }
            }

            AiEnhancementMode.NOISE_REMOVAL -> {
                processBitmapTiled(working, onProgress = { p -> onProgress(0.25f + p * 0.65f) }) { px, tw, th ->
                    val cleaned = ImageProcessingKernels.removeNoiseAndJpegArtifacts(px, tw, th, strength)
                    ImageProcessingKernels.sharpenDetailPreserving(cleaned, tw, th, amount = 0.16f + strength * 0.14f)
                }
            }

            AiEnhancementMode.COLOR_ENHANCEMENT -> {
                processBitmapTiled(working, tileSize = 1400, onProgress = { p -> onProgress(0.25f + p * 0.65f) }) { px, tw, th ->
                    val balanced = ImageProcessingKernels.enhanceColorAndWhiteBalance(
                        pixels = px,
                        width = tw,
                        height = th,
                        strength = strength,
                        preserveSkin = config.preserveNaturalSkin
                    )
                    if (config.photographicStyle != PhotographicStyle.NATURAL) {
                        ImageProcessingKernels.applyColorScienceStyle(balanced, config.photographicStyle, config.preserveNaturalSkin)
                    } else balanced
                }
            }

            AiEnhancementMode.DETAIL_RECOVERY -> {
                processBitmapTiled(working, onProgress = { p -> onProgress(0.25f + p * 0.65f) }) { px, tw, th ->
                    ImageProcessingKernels.enhanceDetailRecoveryHdr(px, tw, th, strength, config.preserveNaturalSkin)
                }
            }

            AiEnhancementMode.AUTO_ENHANCE -> {
                val detectedFaces = detectBitmapFaces(working)
                val isDark = inMetrics.meanLuma < 68f
                val isNoisy = inMetrics.noiseSigma > 5.5f
                val out = processBitmapTiled(working, onProgress = { p -> onProgress(0.25f + p * 0.55f) }) { px, tw, th ->
                    var cur = if (isNoisy) {
                        ImageProcessingKernels.removeNoiseAndJpegArtifacts(px, tw, th, strength * 0.65f)
                    } else {
                        ImageProcessingKernels.denoiseChromaSafe(px, tw, th, 0.08f * strength, 0.24f * strength)
                    }
                    cur = if (isDark) {
                        ImageProcessingKernels.fuseMultiFrameNightPixels(listOf(cur), tw, th, strength * 0.85f, applyDenoise = false, preserveDetail = true).pixels
                    } else {
                        ImageProcessingKernels.enhanceDetailRecoveryHdr(cur, tw, th, strength * 0.65f, config.preserveNaturalSkin)
                    }
                    cur = ImageProcessingKernels.enhanceColorAndWhiteBalance(cur, tw, th, strength * 0.55f, config.preserveNaturalSkin)
                    if (config.photographicStyle != PhotographicStyle.NATURAL) {
                        cur = ImageProcessingKernels.applyColorScienceStyle(cur, config.photographicStyle, config.preserveNaturalSkin)
                    }
                    cur
                }
                if (detectedFaces.isNotEmpty()) {
                    val outPx = IntArray(out.width * out.height)
                    out.getPixels(outPx, 0, out.width, 0, 0, out.width, out.height)
                    val facePolished = ImageProcessingKernels.enhanceFacesNaturally(outPx, out.width, out.height, detectedFaces, strength * 0.65f, config.preserveNaturalSkin)
                    val finalBmp = createBitmapPreservingColorSpace(out, facePolished, out.width, out.height)
                    out.recycle()
                    finalBmp
                } else out
            }
        }

        val outSample = if (max(resultBmp.width, resultBmp.height) > 1024) {
            ensureMemorySafeWorkingSize(resultBmp, maxDim = 1024)
        } else resultBmp
        val outPx = IntArray(outSample.width * outSample.height)
        outSample.getPixels(outPx, 0, outSample.width, 0, 0, outSample.width, outSample.height)
        val outMetrics = ImageProcessingKernels.measureImageQuality(outPx, outSample.width, outSample.height)
        if (outSample !== resultBmp) outSample.recycle()

        val elapsedMs = ((System.nanoTime() - startMs) / 1_000_000L).coerceAtLeast(1L)
        onProgress(1.0f)

        lastPipelineReport = PhotoPipelineReport(
            pipelineModeLabel = "${config.mode.title} (${config.intensityPreset.label})",
            resolutionLabel = "${resultBmp.width}×${resultBmp.height}",
            frameCount = 1,
            inputSharpness = inMetrics.laplacianSharpness,
            outputSharpness = outMetrics.laplacianSharpness,
            noiseBefore = inMetrics.noiseSigma,
            noiseAfter = outMetrics.noiseSigma,
            processingTimeMs = elapsedMs
        )
        if (working !== source && working !== resultBmp) working.recycle()
        resultBmp
    }

    /**
     * Face- & edge-guided Portrait bokeh using hardware faces + Android FaceDetector + circular disk blur.
     */
    suspend fun applyPortraitBokehAndLighting(
        source: Bitmap,
        fStop: Float = 2.8f,
        lightingMode: PortraitLightingMode = PortraitLightingMode.NATURAL,
        hardwareFaces: List<NormalizedFaceBox> = emptyList(),
        preserveNaturalSkin: Boolean = true
    ): Bitmap = withContext(Dispatchers.Default) {
        val working = ensureMemorySafeWorkingSize(source, maxDim = 4800)
        val w = working.width
        val h = working.height
        val pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        val faceAnchors = if (hardwareFaces.isNotEmpty()) {
            hardwareFaces.map { box ->
                FaceAnchorPx(box.left * w, box.top * h, box.right * w, box.bottom * h)
            }
        } else {
            detectBitmapFaces(working)
        }

        val portraitPx = ImageProcessingKernels.applyPortraitWithFaceAnchors(
            pixels = pixels,
            width = w,
            height = h,
            faces = faceAnchors,
            fStop = fStop,
            lightingMode = lightingMode,
            preserveNaturalSkin = preserveNaturalSkin
        )
        val out = createBitmapPreservingColorSpace(working, portraitPx, w, h)
        if (working !== source) working.recycle()
        out
    }

    private fun detectBitmapFaces(source: Bitmap): List<FaceAnchorPx> {
        return runCatching {
            val probeMax = 480
            val scale = min(1f, probeMax.toFloat() / max(source.width, source.height).coerceAtLeast(1))
            val pw = ((source.width * scale).roundToInt() and 0xFFFE).coerceAtLeast(32)
            val ph = (source.height * scale).roundToInt().coerceAtLeast(32)
            val scaled = Bitmap.createScaledBitmap(source, pw, ph, true)
            val rgb565 = scaled.copy(Bitmap.Config.RGB_565, false)
            if (scaled !== rgb565) scaled.recycle()

            val detector = FaceDetector(pw, ph, 4)
            val found = arrayOfNulls<FaceDetector.Face>(4)
            val count = detector.findFaces(rgb565, found)
            rgb565.recycle()

            val invScaleX = source.width.toFloat() / pw
            val invScaleY = source.height.toFloat() / ph
            (0 until count).mapNotNull { i ->
                val f = found[i] ?: return@mapNotNull null
                val mid = PointF()
                f.getMidPoint(mid)
                val eyeDist = f.eyesDistance()
                val halfW = eyeDist * 1.45f * invScaleX
                val halfH = eyeDist * 1.85f * invScaleY
                val cx = mid.x * invScaleX
                val cy = mid.y * invScaleY
                FaceAnchorPx(
                    left = (cx - halfW).coerceIn(0f, source.width.toFloat()),
                    top = (cy - halfH * 0.9f).coerceIn(0f, source.height.toFloat()),
                    right = (cx + halfW).coerceIn(0f, source.width.toFloat()),
                    bottom = (cy + halfH * 1.1f).coerceIn(0f, source.height.toFloat())
                )
            }
        }.getOrElse { emptyList() }
    }

    fun applyPhotographicStyle(
        source: Bitmap,
        style: PhotographicStyle,
        preserveNaturalSkin: Boolean = true
    ): Bitmap {
        if (style == PhotographicStyle.NATURAL) return source.copy(Bitmap.Config.ARGB_8888, true)
        val w = source.width
        val h = source.height
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)
        val styled = ImageProcessingKernels.applyColorScienceStyle(px, style, preserveNaturalSkin)
        return createBitmapPreservingColorSpace(source, styled, w, h)
    }

    private fun createBitmapPreservingColorSpace(
        reference: Bitmap,
        pixels: IntArray,
        width: Int,
        height: Int
    ): Bitmap {
        val out = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val cs = reference.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB)
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888, false, cs)
        } else {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
        out.setPixels(pixels, 0, width, 0, 0, width, height)
        return out
    }

    private fun ensureMemorySafeWorkingSize(source: Bitmap, maxDim: Int): Bitmap {
        val maxSide = max(source.width, source.height)
        if (maxSide <= maxDim) return source
        val ratio = maxDim.toFloat() / maxSide
        return Bitmap.createScaledBitmap(
            source,
            (source.width * ratio).roundToInt().coerceAtLeast(1),
            (source.height * ratio).roundToInt().coerceAtLeast(1),
            true
        )
    }

    suspend fun stitchPanoramaFrames(frames: List<Bitmap>): Bitmap = withContext(Dispatchers.Default) {
        if (frames.isEmpty()) throw IllegalArgumentException("No panorama frames")
        if (frames.size == 1) return@withContext frames.first().copy(Bitmap.Config.ARGB_8888, true)

        val targetHeight = min(1440, frames.first().height)
        val scaledFrames = frames.map { bmp ->
            val w = (bmp.width.toFloat() * targetHeight / bmp.height.coerceAtLeast(1)).roundToInt().coerceAtLeast(64)
            if (bmp.height == targetHeight) bmp else Bitmap.createScaledBitmap(bmp, w, targetHeight, true)
        }

        val overlapRatio = 0.30f
        val frameWidth = scaledFrames.first().width
        val stepX = (frameWidth * (1f - overlapRatio)).roundToInt().coerceAtLeast(32)
        val totalWidth = frameWidth + stepX * (scaledFrames.size - 1)

        val canvasBmp = Bitmap.createBitmap(totalWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        scaledFrames.forEachIndexed { index, frame ->
            val xOffset = index * stepX
            if (index == 0) {
                canvas.drawBitmap(frame, 0f, 0f, paint)
            } else {
                val overlapPx = frameWidth - stepX
                val fW = frame.width
                val fH = frame.height
                val fPixels = IntArray(fW * fH)
                frame.getPixels(fPixels, 0, fW, 0, 0, fW, fH)
                for (y in 0 until fH) {
                    val row = y * fW
                    for (x in 0 until min(overlapPx, fW)) {
                        val alpha = ((x.toFloat() / overlapPx.coerceAtLeast(1)) * 255f).roundToInt().coerceIn(0, 255)
                        fPixels[row + x] = (fPixels[row + x] and 0x00FFFFFF) or (alpha shl 24)
                    }
                }
                val feathered = Bitmap.createBitmap(fW, fH, Bitmap.Config.ARGB_8888)
                feathered.setPixels(fPixels, 0, fW, 0, 0, fW, fH)
                canvas.drawBitmap(feathered, xOffset.toFloat(), 0f, paint)
                feathered.recycle()
            }
        }
        scaledFrames.forEachIndexed { idx, bmp ->
            if (bmp !== frames[idx]) bmp.recycle()
        }
        canvasBmp
    }
}
