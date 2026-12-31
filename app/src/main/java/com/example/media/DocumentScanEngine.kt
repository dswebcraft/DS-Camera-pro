package com.example.media

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.DocumentScanFilter
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight on-device document scanning processor:
 * detects high-contrast bright document sheet boundaries, crops neatly,
 * and applies Magic Color, B&W Scan, or Grayscale enhancement.
 */
object DocumentScanEngine {

    fun processDocumentScan(source: Bitmap, filter: DocumentScanFilter): Bitmap {
        val cropped = autoCropDocumentSheet(source)
        val filtered = applyDocumentFilter(cropped, filter)
        if (cropped !== source && cropped !== filtered) {
            cropped.recycle()
        }
        return filtered
    }

    private fun autoCropDocumentSheet(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w < 64 || h < 64) return source

        // Sample down to ~180px for fast edge bounding-box estimation
        val sampleStep = max(1, min(w, h) / 140)
        val sw = w / sampleStep
        val sh = h / sampleStep
        if (sw < 16 || sh < 16) return source

        val rowBrightness = FloatArray(sh)
        val colBrightness = FloatArray(sw)
        var totalLuma = 0.0
        var count = 0

        for (sy in 0 until sh) {
            val y = sy * sampleStep
            for (sx in 0 until sw) {
                val p = source.getPixel(sx * sampleStep, y)
                val luma = 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
                rowBrightness[sy] += luma
                colBrightness[sx] += luma
                totalLuma += luma
                count++
            }
        }
        val avgLuma = (totalLuma / count.coerceAtLeast(1)).toFloat()
        val threshold = max(125f, avgLuma * 1.06f)

        var minY = 0
        while (minY < sh / 3 && (rowBrightness[minY] / sw) < threshold) minY++
        var maxY = sh - 1
        while (maxY > (sh * 2) / 3 && (rowBrightness[maxY] / sw) < threshold) maxY--
        var minX = 0
        while (minX < sw / 3 && (colBrightness[minX] / sh) < threshold) minX++
        var maxX = sw - 1
        while (maxX > (sw * 2) / 3 && (colBrightness[maxX] / sh) < threshold) maxX--

        val padX = (w * 0.015f).toInt()
        val padY = (h * 0.015f).toInt()
        val left = (minX * sampleStep - padX).coerceIn(0, w - 1)
        val top = (minY * sampleStep - padY).coerceIn(0, h - 1)
        val right = (maxX * sampleStep + padX).coerceIn(left + 32, w)
        val bottom = (maxY * sampleStep + padY).coerceIn(top + 32, h)

        val cropW = right - left
        val cropH = bottom - top

        // Only crop when a real document margin was detected (avoid trimming edge-to-edge docs)
        return if (cropW >= w * 0.45f && cropH >= h * 0.45f && (cropW < w * 0.96f || cropH < h * 0.96f)) {
            Bitmap.createBitmap(source, left, top, cropW, cropH)
        } else {
            source
        }
    }

    private fun applyDocumentFilter(source: Bitmap, filter: DocumentScanFilter): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        when (filter) {
            DocumentScanFilter.GRAYSCALE -> {
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val r = Color.red(p)
                    val g = Color.green(p)
                    val b = Color.blue(p)
                    val y = (0.299f * r + 0.587f * g + 0.114f * b)
                    val boosted = ((y - 128f) * 1.28f + 138f).toInt().coerceIn(0, 255)
                    pixels[i] = Color.rgb(boosted, boosted, boosted)
                }
            }
            DocumentScanFilter.BW_CLEAN -> {
                // Estimate global threshold from sampled pixels for crisp text & clean white paper
                var sum = 0L
                val step = max(1, pixels.size / 20_000)
                var cnt = 0
                var idx = 0
                while (idx < pixels.size) {
                    val p = pixels[idx]
                    sum += ((Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100)
                    cnt++
                    idx += step
                }
                val mean = (sum / cnt.coerceAtLeast(1)).toFloat()
                val cutoff = (mean * 0.88f).coerceIn(95f, 185f)
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val luma = 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
                    val v = when {
                        luma >= cutoff + 18f -> 255
                        luma <= cutoff - 18f -> 18
                        else -> (((luma - (cutoff - 18f)) / 36f) * 237f + 18f).toInt().coerceIn(18, 255)
                    }
                    pixels[i] = Color.rgb(v, v, v)
                }
            }
            DocumentScanFilter.MAGIC_COLOR -> {
                // Brighten paper whites while keeping ink colors crisp and legible
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val r = ((Color.red(p) - 18f) * 1.22f + 16f).toInt().coerceIn(0, 255)
                    val g = ((Color.green(p) - 18f) * 1.22f + 16f).toInt().coerceIn(0, 255)
                    val b = ((Color.blue(p) - 18f) * 1.22f + 16f).toInt().coerceIn(0, 255)
                    val luma = 0.299f * r + 0.587f * g + 0.114f * b
                    val rr = if (luma > 205f) min(255, r + 24) else r
                    val gg = if (luma > 205f) min(255, g + 24) else g
                    val bb = if (luma > 205f) min(255, b + 24) else b
                    pixels[i] = Color.rgb(rr, gg, bb)
                }
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }
}
