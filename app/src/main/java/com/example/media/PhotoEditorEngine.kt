package com.example.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import com.example.ai.AiEnhancementConfig
import com.example.ai.AiEnhancementMode
import com.example.ai.ComputationalPhotoEngine
import com.example.data.PortraitLightingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CropAspect(val label: String, val ratio: Float?) {
    FREE("Free", null),
    SQUARE("1:1", 1f),
    FOUR_THREE("4:3", 4f / 3f),
    THREE_FOUR("3:4", 3f / 4f),
    SIXTEEN_NINE("16:9", 16f / 9f),
    NINE_SIXTEEN("9:16", 9f / 16f)
}

enum class EditorFilter(
    val label: String,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val warmth: Float = 0f,
    val tint: Float = 0f
) {
    ORIGINAL("Original"),
    VIVID("Vivid", contrast = 1.1f, saturation = 1.28f, warmth = 0.04f),
    DRAMATIC("Dramatic", contrast = 1.28f, saturation = 0.88f, warmth = -0.04f),
    WARM_FILM("Golden Film", contrast = 1.06f, saturation = 1.08f, warmth = 0.2f),
    TEAL_AMBER("Cinematic", contrast = 1.14f, saturation = 1.05f, warmth = 0.08f, tint = -0.06f),
    COOL_NORDIC("Nordic Cool", contrast = 1.06f, saturation = 0.92f, warmth = -0.18f),
    MONO_PRO("Mono Pro", contrast = 1.24f, saturation = 0f),
    NOIR("Noir", contrast = 1.42f, saturation = 0f)
}

data class PhotoEditParams(
    val rotation90Count: Int = 0,
    val straightenDegrees: Float = 0f,
    val perspectiveH: Float = 0f, // -0.25 .. 0.25
    val perspectiveV: Float = 0f, // -0.25 .. 0.25
    val cropAspect: CropAspect = CropAspect.FREE,
    val cropRect: RectF = RectF(0f, 0f, 1f, 1f),
    val exposure: Float = 0f,     // -1.0 .. 1.0
    val brightness: Float = 0f,   // -1.0 .. 1.0
    val contrast: Float = 0f,     // -1.0 .. 1.0
    val saturation: Float = 0f,   // -1.0 .. 1.0
    val highlights: Float = 0f,   // -1.0 .. 1.0
    val shadows: Float = 0f,      // -1.0 .. 1.0
    val sharpness: Float = 0f,    // 0.0 .. 1.0
    val temperature: Float = 0f,  // -1.0 .. 1.0
    val tint: Float = 0f,         // -1.0 .. 1.0
    val portraitBlur: Float = 0f, // 0.0 .. 1.0
    val filter: EditorFilter = EditorFilter.ORIGINAL,
    val aiEnhanced: Boolean = false
)

object PhotoEditorEngine {

    suspend fun renderPreview(
        source: Bitmap,
        params: PhotoEditParams,
        maxPreviewDim: Int = 1280
    ): Bitmap = withContext(Dispatchers.Default) {
        val working = downsampleIfNeeded(source, maxPreviewDim)
        val result = applyAllEdits(working, params)
        if (working !== source && working !== result) working.recycle()
        result
    }

    suspend fun renderFullExport(
        source: Bitmap,
        params: PhotoEditParams
    ): Bitmap = withContext(Dispatchers.Default) {
        applyAllEdits(source, params)
    }

    private suspend fun applyAllEdits(source: Bitmap, params: PhotoEditParams): Bitmap {
        var current = source

        // 1. Rotate & Straighten & Perspective
        val totalAngle = (params.rotation90Count * 90f) + params.straightenDegrees
        if (totalAngle != 0f || params.perspectiveH != 0f || params.perspectiveV != 0f) {
            val w = current.width.toFloat()
            val h = current.height.toFloat()
            val matrix = Matrix()
            if (totalAngle != 0f) {
                matrix.postRotate(totalAngle, w / 2f, h / 2f)
            }
            if (params.perspectiveH != 0f || params.perspectiveV != 0f) {
                val pMatrix = Matrix()
                val dx = w * params.perspectiveH * 0.18f
                val dy = h * params.perspectiveV * 0.18f
                val srcPts = floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h)
                val dstPts = floatArrayOf(
                    max(0f, dx), max(0f, dy),
                    min(w, w - dx), max(0f, -dy),
                    min(w, w + dx), min(h, h + dy),
                    max(0f, -dx), min(h, h - dy)
                )
                pMatrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
                matrix.postConcat(pMatrix)
            }
            val transformed = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
            if (current !== source) current.recycle()
            current = transformed
        }

        // 2. Crop
        val cr = params.cropRect
        if (cr.left > 0.005f || cr.top > 0.005f || cr.right < 0.995f || cr.bottom < 0.995f) {
            val l = (cr.left.coerceIn(0f, 0.9f) * current.width).roundToInt()
            val t = (cr.top.coerceIn(0f, 0.9f) * current.height).roundToInt()
            val r = (cr.right.coerceIn(cr.left + 0.08f, 1f) * current.width).roundToInt()
            val b = (cr.bottom.coerceIn(cr.top + 0.08f, 1f) * current.height).roundToInt()
            val cw = max(32, r - l)
            val ch = max(32, b - t)
            val cropped = Bitmap.createBitmap(current, l, t, min(cw, current.width - l), min(ch, current.height - t))
            if (current !== source) current.recycle()
            current = cropped
        }

        // 3. Optional AI Auto Enhance
        if (params.aiEnhanced) {
            val aiOut = ComputationalPhotoEngine.enhanceBitmap(
                current,
                AiEnhancementConfig(mode = AiEnhancementMode.AUTO_ENHANCE, intensity = 0.70f)
            )
            if (current !== source) current.recycle()
            current = aiOut
        }

        // 4. Portrait Blur
        if (params.portraitBlur > 0.03f) {
            val fStop = (16f - params.portraitBlur * 14.4f).coerceIn(1.4f, 16f)
            val blurred = ComputationalPhotoEngine.applyPortraitBokehAndLighting(
                current,
                fStop = fStop,
                lightingMode = PortraitLightingMode.NATURAL,
                preserveNaturalSkin = true
            )
            if (current !== source) current.recycle()
            current = blurred
        }

        // 5. ColorMatrix tonal & filter pass
        val hasColorEdit = params.exposure != 0f || params.brightness != 0f || params.contrast != 0f ||
            params.saturation != 0f || params.temperature != 0f || params.tint != 0f ||
            params.filter != EditorFilter.ORIGINAL || params.highlights != 0f || params.shadows != 0f

        if (hasColorEdit) {
            val graded = applyColorAndTone(current, params)
            if (current !== source) current.recycle()
            current = graded
        }

        // 6. Sharpness pass
        if (params.sharpness > 0.02f) {
            val crisp = ComputationalPhotoEngine.enhanceBitmap(
                current,
                AiEnhancementConfig(
                    mode = AiEnhancementMode.BLUR_REDUCTION,
                    intensity = params.sharpness
                )
            )
            if (current !== source) current.recycle()
            current = crisp
        }

        if (current === source) {
            current = source.copy(Bitmap.Config.ARGB_8888, true)
        }
        return current
    }

    private fun applyColorAndTone(src: Bitmap, params: PhotoEditParams): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cm = ColorMatrix()

        val sat = ((1f + params.saturation) * params.filter.saturation).coerceIn(0f, 2.2f)
        cm.setSaturation(sat)

        val contrastScale = ((1f + params.contrast * 0.6f) * params.filter.contrast).coerceIn(0.4f, 1.9f)
        val expGain = (1f + params.exposure * 0.65f).coerceIn(0.35f, 2.2f)
        val combinedScale = contrastScale * expGain
        val brightOffset = (params.brightness * 90f) + ((1f - contrastScale) * 128f)

        val temp = (params.temperature + params.filter.warmth).coerceIn(-1f, 1f)
        val tintVal = (params.tint + params.filter.tint).coerceIn(-1f, 1f)

        val rGain = (1f + temp * 0.22f + tintVal * 0.06f).coerceIn(0.6f, 1.5f)
        val gGain = (1f - tintVal * 0.18f).coerceIn(0.6f, 1.5f)
        val bGain = (1f - temp * 0.22f + tintVal * 0.06f).coerceIn(0.6f, 1.5f)

        val toneMatrix = ColorMatrix(
            floatArrayOf(
                combinedScale * rGain, 0f, 0f, 0f, brightOffset,
                0f, combinedScale * gGain, 0f, 0f, brightOffset,
                0f, 0f, combinedScale * bGain, 0f, brightOffset,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(toneMatrix)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)

        // Highlights / Shadows per-pixel curve when non-zero
        if (params.highlights != 0f || params.shadows != 0f) {
            val w = out.width
            val h = out.height
            val px = IntArray(w * h)
            out.getPixels(px, 0, w, 0, 0, w, h)
            val sAdj = params.shadows * 0.35f
            val hAdj = params.highlights * 0.35f
            for (i in px.indices) {
                val p = px[i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                val factor = when {
                    lum < 0.4f -> 1f + sAdj * (0.4f - lum) * 2.2f
                    lum > 0.65f -> 1f + hAdj * (lum - 0.65f) * 1.8f
                    else -> 1f
                }
                val nr = (r * factor).roundToInt().coerceIn(0, 255)
                val ng = (g * factor).roundToInt().coerceIn(0, 255)
                val nb = (b * factor).roundToInt().coerceIn(0, 255)
                px[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
            out.setPixels(px, 0, w, 0, 0, w, h)
        }
        return out
    }

    private fun downsampleIfNeeded(src: Bitmap, maxDim: Int): Bitmap {
        val m = max(src.width, src.height)
        if (m <= maxDim) return src
        val scale = maxDim.toFloat() / m
        return Bitmap.createScaledBitmap(
            src,
            (src.width * scale).roundToInt().coerceAtLeast(1),
            (src.height * scale).roundToInt().coerceAtLeast(1),
            true
        )
    }
}
