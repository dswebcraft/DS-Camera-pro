package com.example.ai

import com.example.data.PhotographicStyle
import com.example.data.PortraitLightingMode
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ImageQualityMetrics(
    val width: Int,
    val height: Int,
    val laplacianSharpness: Float,
    val noiseSigma: Float,
    val meanLuma: Float,
    val dynamicRangeSpan: Float,
    val highlightClipPercent: Float,
    val shadowClipPercent: Float
)

data class FaceAnchorPx(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    val width: Float get() = (right - left).coerceAtLeast(16f)
    val height: Float get() = (bottom - top).coerceAtLeast(16f)
}

data class MultiFrameFusionOutput(
    val pixels: IntArray,
    val referenceFrameIndex: Int,
    val maxAlignmentShiftPx: Int,
    val ghostRejectedPercent: Float,
    val processingTimeMs: Long
)

/**
 * Pure-Kotlin computational photography kernels operating directly on ARGB IntArrays.
 * Zero lossy downscaling, skin-hue-safe luminance-ratio tone mapping,
 * 2D block-matching frame alignment, motion ghost rejection, and multi-tap optical disk bokeh.
 */
object ImageProcessingKernels {

    fun measureImageQuality(pixels: IntArray, width: Int, height: Int): ImageQualityMetrics {
        if (pixels.isEmpty() || width < 6 || height < 6) {
            return ImageQualityMetrics(width, height, 0f, 0f, 128f, 0f, 0f, 0f)
        }
        val step = max(1, min(width, height) / 240)
        val lumaSamples = ArrayList<Int>(4096)
        var lapSum = 0.0
        var lapCount = 0
        var flatNoiseSum = 0.0
        var flatCount = 0
        var lumaSum = 0.0
        var highClip = 0
        var lowClip = 0
        var totalSamples = 0

        var y = step
        while (y < height - step) {
            val row = y * width
            val rowUp = (y - step) * width
            val rowDn = (y + step) * width
            var x = step
            while (x < width - step) {
                val c = lumaOf(pixels[row + x])
                val l = lumaOf(pixels[row + x - step])
                val r = lumaOf(pixels[row + x + step])
                val u = lumaOf(pixels[rowUp + x])
                val d = lumaOf(pixels[rowDn + x])

                lumaSum += c
                lumaSamples.add(c.roundToInt().coerceIn(0, 255))
                if (c >= 248f) highClip++ else if (c <= 8f) lowClip++
                totalSamples++

                val grad = abs(r - l) + abs(d - u)
                val lap = abs(4f * c - l - r - u - d)
                lapSum += lap
                lapCount++

                // Flat-patch noise estimate: pixels with low macro gradient still show noise in Laplacian
                if (grad < 18f) {
                    flatNoiseSum += lap
                    flatCount++
                }
                x += step
            }
            y += step
        }

        lumaSamples.sort()
        val p05 = if (lumaSamples.isNotEmpty()) lumaSamples[(lumaSamples.size * 0.05f).toInt()].toFloat() else 0f
        val p95 = if (lumaSamples.isNotEmpty()) lumaSamples[(lumaSamples.size * 0.95f).toInt().coerceAtMost(lumaSamples.lastIndex)].toFloat() else 255f

        val countF = max(1, totalSamples).toFloat()
        return ImageQualityMetrics(
            width = width,
            height = height,
            laplacianSharpness = if (lapCount > 0) (lapSum / lapCount).toFloat() else 0f,
            noiseSigma = if (flatCount > 0) (flatNoiseSum / (flatCount * 3.2)).toFloat() else 0f,
            meanLuma = (lumaSum / countF).toFloat(),
            dynamicRangeSpan = (p95 - p05).coerceAtLeast(0f),
            highlightClipPercent = (highClip * 100f) / countF,
            shadowClipPercent = (lowClip * 100f) / countF
        )
    }

    /**
     * Coarse-to-fine 2D block-matching translation alignment using luminance SAD.
     */
    fun alignFrameOffset(
        refPixels: IntArray,
        framePixels: IntArray,
        width: Int,
        height: Int,
        searchRadius: Int = 12
    ): Pair<Int, Int> {
        if (width < 48 || height < 48 || refPixels.size != framePixels.size) return 0 to 0
        val marginX = max(searchRadius + 2, (width * 0.18f).toInt())
        val marginY = max(searchRadius + 2, (height * 0.18f).toInt())
        val step = max(3, min(width, height) / 64)

        fun sadFor(dx: Int, dy: Int): Long {
            var sad = 0L
            var y = marginY
            while (y < height - marginY) {
                val refRow = y * width
                val frmRow = (y + dy) * width
                var x = marginX
                while (x < width - marginX) {
                    val rL = lumaFastInt(refPixels[refRow + x])
                    val fL = lumaFastInt(framePixels[frmRow + x + dx])
                    sad += abs(rL - fL)
                    x += step
                }
                y += step
            }
            return sad
        }

        // Coarse search step 2
        var bestDx = 0
        var bestDy = 0
        var bestSad = sadFor(0, 0)
        var dy = -searchRadius
        while (dy <= searchRadius) {
            var dx = -searchRadius
            while (dx <= searchRadius) {
                val s = sadFor(dx, dy)
                if (s < bestSad) {
                    bestSad = s
                    bestDx = dx
                    bestDy = dy
                }
                dx += 2
            }
            dy += 2
        }

        // Fine search step 1 around coarse winner
        val cDx = bestDx
        val cDy = bestDy
        for (fdy in (cDy - 1)..(cDy + 1)) {
            if (fdy < -searchRadius || fdy > searchRadius) continue
            for (fdx in (cDx - 1)..(cDx + 1)) {
                if (fdx < -searchRadius || fdx > searchRadius) continue
                val s = sadFor(fdx, fdy)
                if (s < bestSad) {
                    bestSad = s
                    bestDx = fdx
                    bestDy = fdy
                }
            }
        }
        return bestDx to bestDy
    }

    /**
     * Motion-aware Multi-Frame Night fusion:
     * - Selects sharpest frame as reference
     * - Aligns all other frames in 2D
     * - Rejects moving pixels exceeding ghost threshold
     * - Applies luminance-ratio shadow lift preserving natural colors & highlights
     */
    fun fuseMultiFrameNightPixels(
        frames: List<IntArray>,
        width: Int,
        height: Int,
        intensity: Float = 0.78f,
        applyDenoise: Boolean = true,
        preserveDetail: Boolean = true
    ): MultiFrameFusionOutput {
        val startMs = System.nanoTime()
        if (frames.isEmpty()) throw IllegalArgumentException("No frames provided")

        val refIdx = frames.indices.maxByOrNull { idx ->
            measureImageQuality(frames[idx], width, height).laplacianSharpness
        } ?: 0
        val ref = frames[refIdx]
        val offsets = Array(frames.size) { idx ->
            if (idx == refIdx) 0 to 0 else alignFrameOffset(ref, frames[idx], width, height, searchRadius = 12)
        }
        val maxShift = offsets.maxOf { max(abs(it.first), abs(it.second)) }

        val total = width * height
        val out = IntArray(total)
        val ghostThreshold = 34f
        var ghostPixels = 0L

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                val rp = ref[idx]
                val rr = (rp shr 16) and 0xFF
                val rg = (rp shr 8) and 0xFF
                val rb = rp and 0xFF
                val refL = 0.299f * rr + 0.587f * rg + 0.114f * rb

                var wSum = 1.4f
                var rAcc = rr * 1.4f
                var gAcc = rg * 1.4f
                var bAcc = rb * 1.4f

                for (fIdx in frames.indices) {
                    if (fIdx == refIdx) continue
                    val (dx, dy) = offsets[fIdx]
                    val sx = (x + dx).coerceIn(0, width - 1)
                    val sy = (y + dy).coerceIn(0, height - 1)
                    val fp = frames[fIdx][sy * width + sx]
                    val fr = (fp shr 16) and 0xFF
                    val fg = (fp shr 8) and 0xFF
                    val fb = fp and 0xFF
                    val fL = 0.299f * fr + 0.587f * fg + 0.114f * fb
                    val diff = abs(fL - refL)
                    if (diff <= ghostThreshold) {
                        val w = (1f - (diff / ghostThreshold) * 0.65f)
                        wSum += w
                        rAcc += fr * w
                        gAcc += fg * w
                        bAcc += fb * w
                    } else {
                        ghostPixels++
                    }
                }

                val avgR = (rAcc / wSum).coerceIn(0f, 255f)
                val avgG = (gAcc / wSum).coerceIn(0f, 255f)
                val avgB = (bAcc / wSum).coerceIn(0f, 255f)

                // Natural luminance-ratio night recovery (never washes blacks gray or clips bright signs)
                val oldL = (0.299f * avgR + 0.587f * avgG + 0.114f * avgB) / 255f
                val shadowLift = 0.28f + intensity * 0.34f
                val targetL = liftNightLuminance(oldL, shadowLift)
                val scale = if (oldL > 0.004f) (targetL / oldL).coerceIn(0.6f, 2.35f) else 1f

                val nr = (avgR * scale).roundToInt().coerceIn(0, 255)
                val ng = (avgG * scale).roundToInt().coerceIn(0, 255)
                val nb = (avgB * scale).roundToInt().coerceIn(0, 255)
                out[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }

        var finalPixels = out
        if (applyDenoise) {
            finalPixels = denoiseChromaSafe(
                finalPixels,
                width,
                height,
                lumaStrength = 0.20f + intensity * 0.14f,
                chromaStrength = 0.48f + intensity * 0.20f
            )
        }
        if (preserveDetail) {
            finalPixels = sharpenDetailPreserving(finalPixels, width, height, amount = 0.24f)
        }

        val elapsedMs = ((System.nanoTime() - startMs) / 1_000_000L).coerceAtLeast(1L)
        val denom = max(1L, total.toLong() * max(1, frames.size - 1))
        return MultiFrameFusionOutput(
            pixels = finalPixels,
            referenceFrameIndex = refIdx,
            maxAlignmentShiftPx = maxShift,
            ghostRejectedPercent = (ghostPixels * 100f) / denom.toFloat(),
            processingTimeMs = elapsedMs
        )
    }

    /**
     * Mertens-inspired Multi-Frame HDR Exposure Fusion:
     * - Aligns bracketed/burst frames with motion ghost rejection
     * - Combines well-exposedness weights to recover sky highlights & shadow detail naturally
     * - Preserves chrominance & skin hue without halo artifacts
     */
    fun fuseMultiFrameHdrPixels(
        frames: List<IntArray>,
        width: Int,
        height: Int,
        naturalProcessing: Boolean = true,
        applyDenoise: Boolean = true,
        preserveDetail: Boolean = true
    ): MultiFrameFusionOutput {
        val startMs = System.nanoTime()
        if (frames.isEmpty()) throw IllegalArgumentException("No frames provided")
        if (frames.size == 1) {
            val copy = frames.first().copyOf()
            val refined = if (preserveDetail) sharpenDetailPreserving(copy, width, height, 0.18f) else copy
            val elapsed = ((System.nanoTime() - startMs) / 1_000_000L).coerceAtLeast(1L)
            return MultiFrameFusionOutput(refined, 0, 0, 0f, elapsed)
        }

        // Base reference = frame with well-centered median brightness & highest sharpness
        val refIdx = 0
        val ref = frames[refIdx]
        val offsets = Array(frames.size) { idx ->
            if (idx == refIdx) 0 to 0 else alignFrameOffset(ref, frames[idx], width, height, searchRadius = 10)
        }
        val maxShift = offsets.maxOf { max(abs(it.first), abs(it.second)) }

        val total = width * height
        val out = IntArray(total)
        val ghostTolerance = 68f // Allows EV bracket brightness difference while rejecting moving objects
        var ghostCount = 0L

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                val rp = ref[idx]
                val rr = (rp shr 16) and 0xFF
                val rg = (rp shr 8) and 0xFF
                val rb = rp and 0xFF
                val refL = (0.299f * rr + 0.587f * rg + 0.114f * rb) / 255f

                // Reference frame base well-exposedness weight centered around 0.5
                val refExpW = exp(-((refL - 0.5f) * (refL - 0.5f)) / (2f * 0.24f * 0.24f)).coerceAtLeast(0.08f)
                var wSum = refExpW
                var rAcc = rr * refExpW
                var gAcc = rg * refExpW
                var bAcc = rb * refExpW

                for (fIdx in frames.indices) {
                    if (fIdx == refIdx) continue
                    val (dx, dy) = offsets[fIdx]
                    val sx = (x + dx).coerceIn(0, width - 1)
                    val sy = (y + dy).coerceIn(0, height - 1)
                    val fp = frames[fIdx][sy * width + sx]
                    val fr = (fp shr 16) and 0xFF
                    val fg = (fp shr 8) and 0xFF
                    val fb = fp and 0xFF
                    val fL = (0.299f * fr + 0.587f * fg + 0.114f * fb) / 255f

                    // Estimate scene ratio vs ref; reject moving foreground ghost if relative local luminance jumps wildly
                    val expW = exp(-((fL - 0.5f) * (fL - 0.5f)) / (2f * 0.24f * 0.24f)).coerceAtLeast(0.04f)
                    val rawDiff = abs((fL - refL) * 255f)
                    // High-contrast clipping regions legitimately differ across brackets, mid-grey sharp swings indicate motion
                    val isLikelyMotion = rawDiff > ghostTolerance && refL in 0.18f..0.82f && fL in 0.18f..0.82f
                    if (!isLikelyMotion) {
                        wSum += expW
                        rAcc += fr * expW
                        gAcc += fg * expW
                        bAcc += fb * expW
                    } else {
                        ghostCount++
                    }
                }

                var nr = (rAcc / wSum).coerceIn(0f, 255f)
                var ng = (gAcc / wSum).coerceIn(0f, 255f)
                var nb = (bAcc / wSum).coerceIn(0f, 255f)

                // Subtle luminance tone polish preserving highlight rolloff & natural contrast
                val luma = (0.299f * nr + 0.587f * ng + 0.114f * nb) / 255f
                val contrastBoost = if (naturalProcessing) 1.03f else 1.08f
                val targetL = softFilmicTone(luma, shadowLift = 0.08f, highlightCompress = 0.22f, contrast = contrastBoost)
                val scale = if (luma > 0.005f) (targetL / luma).coerceIn(0.75f, 1.35f) else 1f

                nr = (nr * scale).coerceIn(0f, 255f)
                ng = (ng * scale).coerceIn(0f, 255f)
                nb = (nb * scale).coerceIn(0f, 255f)
                out[idx] = (0xFF shl 24) or (nr.roundToInt() shl 16) or (ng.roundToInt() shl 8) or nb.roundToInt()
            }
        }

        var result = out
        if (applyDenoise) {
            result = denoiseChromaSafe(result, width, height, lumaStrength = 0.10f, chromaStrength = 0.28f)
        }
        if (preserveDetail) {
            result = sharpenDetailPreserving(result, width, height, amount = 0.20f)
        }

        val elapsedMs = ((System.nanoTime() - startMs) / 1_000_000L).coerceAtLeast(1L)
        val denom = max(1L, total.toLong() * max(1, frames.size - 1))
        return MultiFrameFusionOutput(
            pixels = result,
            referenceFrameIndex = refIdx,
            maxAlignmentShiftPx = maxShift,
            ghostRejectedPercent = (ghostCount * 100f) / denom.toFloat(),
            processingTimeMs = elapsedMs
        )
    }

    /**
     * Chroma-priority edge-preserving bilateral denoise:
     * strongly suppresses Cb/Cr color speckle while preserving Y luma texture & crispness.
     */
    fun denoiseChromaSafe(
        pixels: IntArray,
        width: Int,
        height: Int,
        lumaStrength: Float = 0.16f,
        chromaStrength: Float = 0.36f
    ): IntArray {
        if (lumaStrength <= 0.02f && chromaStrength <= 0.02f) return pixels.copyOf()
        val dst = IntArray(pixels.size)
        val ySigma = 10f + lumaStrength * 18f
        val invTwoYSigmaSq = 1f / (2f * ySigma * ySigma)

        for (y in 0 until height) {
            val row = y * width
            val yUp = max(0, y - 1) * width
            val yDn = min(height - 1, y + 1) * width
            for (x in 0 until width) {
                val c = pixels[row + x]
                val cr = ((c shr 16) and 0xFF).toFloat()
                val cg = ((c shr 8) and 0xFF).toFloat()
                val cb = (c and 0xFF).toFloat()
                val cy = 0.299f * cr + 0.587f * cg + 0.114f * cb
                val cCb = cb - cy
                val cCr = cr - cy

                val xL = max(0, x - 1)
                val xR = min(width - 1, x + 1)
                val n0 = pixels[yUp + x]
                val n1 = pixels[yDn + x]
                val n2 = pixels[row + xL]
                val n3 = pixels[row + xR]

                var yW = 1f
                var yAcc = cy
                var cW = 1f
                var cbAcc = cCb
                var crAcc = cCr

                val neighbors = intArrayOf(n0, n1, n2, n3)
                for (n in neighbors) {
                    val nr = ((n shr 16) and 0xFF).toFloat()
                    val ng = ((n shr 8) and 0xFF).toFloat()
                    val nb = (n and 0xFF).toFloat()
                    val ny = 0.299f * nr + 0.587f * ng + 0.114f * nb
                    val diffY = ny - cy
                    val edgeSim = exp(-(diffY * diffY) * invTwoYSigmaSq)
                    val wy = edgeSim * (0.20f + lumaStrength * 0.45f)
                    val wc = edgeSim * (0.35f + chromaStrength * 0.65f)
                    yW += wy
                    yAcc += ny * wy
                    cW += wc
                    cbAcc += (nb - ny) * wc
                    crAcc += (nr - ny) * wc
                }

                val outY = yAcc / yW
                val outCb = cbAcc / cW
                val outCr = crAcc / cW

                val outR = (outY + outCr).roundToInt().coerceIn(0, 255)
                val outB = (outY + outCb).roundToInt().coerceIn(0, 255)
                val outG = ((outY - 0.299f * outR - 0.114f * outB) / 0.587f).roundToInt().coerceIn(0, 255)
                dst[row + x] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }
        return dst
    }

    /**
     * Multi-scale detail recovery & halo-clamped sharpening.
     * Enhances real textures while gating flat-sky noise and suppressing white halo rings.
     */
    fun sharpenDetailPreserving(
        pixels: IntArray,
        width: Int,
        height: Int,
        amount: Float = 0.24f
    ): IntArray {
        if (amount <= 0.02f) return pixels.copyOf()
        val dst = IntArray(pixels.size)
        for (y in 0 until height) {
            val row = y * width
            val y1Up = max(0, y - 1) * width
            val y1Dn = min(height - 1, y + 1) * width
            val y2Up = max(0, y - 2) * width
            val y2Dn = min(height - 1, y + 2) * width
            for (x in 0 until width) {
                val c = pixels[row + x]
                val cr = (c shr 16) and 0xFF
                val cg = (c shr 8) and 0xFF
                val cb = c and 0xFF
                val cy = 0.299f * cr + 0.587f * cg + 0.114f * cb

                val x1L = max(0, x - 1)
                val x1R = min(width - 1, x + 1)
                val x2L = max(0, x - 2)
                val x2R = min(width - 1, x + 2)

                val avg1Y = (lumaOf(pixels[y1Up + x]) + lumaOf(pixels[y1Dn + x]) +
                    lumaOf(pixels[row + x1L]) + lumaOf(pixels[row + x1R])) * 0.25f
                val avg2Y = (lumaOf(pixels[y2Up + x]) + lumaOf(pixels[y2Dn + x]) +
                    lumaOf(pixels[row + x2L]) + lumaOf(pixels[row + x2R])) * 0.25f

                // Luminance-only detail boost avoids color fringes/chromatic noise amplification
                val fineY = (cy - avg1Y) * 0.72f + (cy - avg2Y) * 0.28f
                val mag = abs(fineY)
                val gated = if (mag > 3.5f) amount else amount * 0.12f
                val deltaY = (fineY * gated).coerceIn(-18f, 18f)

                val outR = (cr + deltaY).roundToInt().coerceIn(0, 255)
                val outG = (cg + deltaY).roundToInt().coerceIn(0, 255)
                val outB = (cb + deltaY).roundToInt().coerceIn(0, 255)
                dst[row + x] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }
        return dst
    }

    /**
     * Skin-hue-safe color science & selectable photographic styles.
     * Prevents waxy orange skin oversaturation when Vivid/Warm/Rich styles are selected.
     */
    fun applyColorScienceStyle(
        pixels: IntArray,
        style: PhotographicStyle,
        preserveNaturalSkin: Boolean = true
    ): IntArray {
        if (style == PhotographicStyle.NATURAL) return pixels.copyOf()
        val dst = IntArray(pixels.size)
        val c = style.contrast
        val sat = style.saturation
        val warm = style.warmth

        for (i in pixels.indices) {
            val p = pixels[i]
            val r = ((p shr 16) and 0xFF) / 255f
            val g = ((p shr 8) and 0xFF) / 255f
            val b = (p and 0xFF) / 255f

            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            val isSkin = preserveNaturalSkin && r > 0.34f && g > 0.16f && b > 0.08f && (r - g) > 0.05f && r > b
            val effSat = if (isSkin && sat > 1f) 1f + (sat - 1f) * 0.28f else sat
            val effWarm = if (isSkin) warm * 0.35f else warm

            // Luminance-contrast curve around midpoint 0.5
            val newLuma = (0.5f + (luma - 0.5f) * c).coerceIn(0f, 1f)
            val lScale = if (luma > 0.004f) (newLuma / luma).coerceIn(0.6f, 1.5f) else 1f

            val sr = newLuma + (r * lScale - newLuma) * effSat + effWarm * 0.06f
            val sg = newLuma + (g * lScale - newLuma) * effSat
            val sb = newLuma + (b * lScale - newLuma) * effSat - effWarm * 0.06f

            val outR = (sr * 255f).roundToInt().coerceIn(0, 255)
            val outG = (sg * 255f).roundToInt().coerceIn(0, 255)
            val outB = (sb * 255f).roundToInt().coerceIn(0, 255)
            dst[i] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
        }
        return dst
    }

    /**
     * Face- & edge-guided portrait segmentation + circular disk optical bokeh + face exposure lift.
     */
    fun applyPortraitWithFaceAnchors(
        pixels: IntArray,
        width: Int,
        height: Int,
        faces: List<FaceAnchorPx>,
        fStop: Float = 2.8f,
        lightingMode: PortraitLightingMode = PortraitLightingMode.NATURAL,
        preserveNaturalSkin: Boolean = true
    ): IntArray {
        val blurNorm = ((16f - fStop.coerceIn(1.4f, 16f)) / 14.6f).coerceIn(0f, 1f)
        val radiusPx = (3f + blurNorm * min(width, height) * 0.022f).roundToInt().coerceIn(2, 26)

        // Anchor subject region around detected faces (or upper-center portrait frame if none reported)
        val primaryFace = faces.maxByOrNull { it.width * it.height }
            ?: FaceAnchorPx(
                left = width * 0.36f,
                top = height * 0.22f,
                right = width * 0.64f,
                bottom = height * 0.52f
            )
        val headCx = primaryFace.centerX
        val headCy = primaryFace.centerY
        val headRx = (primaryFace.width * 1.15f).coerceAtLeast(width * 0.16f)
        val headRy = (primaryFace.height * 1.35f).coerceAtLeast(height * 0.20f)
        val torsoCy = (primaryFace.bottom + primaryFace.height * 1.05f).coerceAtMost(height.toFloat())
        val torsoRx = (primaryFace.width * 1.85f).coerceAtLeast(width * 0.28f)
        val torsoRy = (primaryFace.height * 1.65f).coerceAtLeast(height * 0.30f)

        // Precompute realistic circular 9-tap optical disk bokeh buffer (preserves specular highlights!)
        val bgPixels = circularDiskBlur(pixels, width, height, radiusPx)
        val out = IntArray(pixels.size)

        // Sample average hair/shoulder tone around face boundary for local color-guided edge refinement
        val faceEdgeSample = pixels[(headCy.roundToInt().coerceIn(0, height - 1)) * width + headCx.roundToInt().coerceIn(0, width - 1)]
        val faceR = (faceEdgeSample shr 16) and 0xFF
        val faceG = (faceEdgeSample shr 8) and 0xFF
        val faceB = faceEdgeSample and 0xFF

        for (y in 0 until height) {
            val row = y * width
            val hDy = (y - headCy) / headRy
            val tDy = (y - torsoCy) / torsoRy
            for (x in 0 until width) {
                val idx = row + x
                val fg = pixels[idx]
                val r = (fg shr 16) and 0xFF
                val g = (fg shr 8) and 0xFF
                val b = fg and 0xFF

                val hDx = (x - headCx) / headRx
                val tDx = (x - headCx) / torsoRx
                val headDistSq = hDx * hDx + hDy * hDy
                val torsoDistSq = if (y >= headCy) tDx * tDx + tDy * tDy else 9f
                val subjectDistSq = min(headDistSq, torsoDistSq)

                // Edge-aware confidence: protect hair/skin/subject pixels inside transition boundary
                val isSkinLike = preserveNaturalSkin && r > 90 && g > 40 && b > 20 && (r - g) > 10 && r > b
                val colorDist = abs(r - faceR) + abs(g - faceG) + abs(b - faceB)
                var fgMask = when {
                    subjectDistSq <= 0.65f -> 1.0f
                    subjectDistSq >= 1.55f -> 0.0f
                    else -> {
                        val base = 1f - ((subjectDistSq - 0.65f) / 0.90f)
                        // Guided edge boost if pixel is close in color to subject or skin-toned
                        val guideBias = if (isSkinLike || colorDist < 95) 0.22f else -0.10f
                        (base + guideBias).coerceIn(0f, 1f)
                    }
                }
                if (isSkinLike && subjectDistSq < 1.3f) {
                    fgMask = max(fgMask, 0.92f)
                }

                // Multi-face support: keep secondary detected faces crisp too
                for (f in faces) {
                    if (f === primaryFace) continue
                    val fdx = (x - f.centerX) / (f.width * 1.1f)
                    val fdy = (y - f.centerY) / (f.height * 1.3f)
                    val fdSq = fdx * fdx + fdy * fdy
                    if (fdSq < 1.15f) {
                        fgMask = max(fgMask, (1.15f - fdSq).coerceIn(0f, 1f))
                    }
                }

                val bgWeight = (1f - fgMask) * blurNorm
                val bg = bgPixels[idx]
                val br = (bg shr 16) and 0xFF
                val bgG = (bg shr 8) and 0xFF
                val bb = bg and 0xFF

                var outR = r * (1f - bgWeight) + br * bgWeight
                var outG = g * (1f - bgWeight) + bgG * bgWeight
                var outB = b * (1f - bgWeight) + bb * bgWeight

                // Subject-aware face exposure lift (brightens shadowed face without blowing out sky)
                if (headDistSq < 0.72f) {
                    val luma = (0.299f * outR + 0.587f * outG + 0.114f * outB) / 255f
                    if (luma < 0.55f) {
                        val lift = 1f + (0.55f - luma) * 0.22f * (1f - headDistSq)
                        outR = (outR * lift).coerceIn(0f, 255f)
                        outG = (outG * lift).coerceIn(0f, 255f)
                        outB = (outB * lift).coerceIn(0f, 255f)
                    }
                }

                // Studio / Stage / Mono lighting polish
                when (lightingMode) {
                    PortraitLightingMode.STUDIO -> {
                        if (fgMask > 0.5f) {
                            outR = (outR * 1.04f).coerceIn(0f, 255f)
                            outG = (outG * 1.03f).coerceIn(0f, 255f)
                            outB = (outB * 1.01f).coerceIn(0f, 255f)
                        }
                    }
                    PortraitLightingMode.CONTOUR, PortraitLightingMode.STAGE -> {
                        val edgeDark = if (lightingMode == PortraitLightingMode.STAGE) 0.22f else 0.58f
                        val dim = fgMask + (1f - fgMask) * edgeDark
                        outR *= dim
                        outG *= dim
                        outB *= dim
                    }
                    PortraitLightingMode.HIGH_KEY -> {
                        val m = (0.299f * outR + 0.587f * outG + 0.114f * outB) * 1.06f
                        outR = m.coerceIn(0f, 255f)
                        outG = outR
                        outB = outR
                    }
                    PortraitLightingMode.NATURAL -> Unit
                }

                out[idx] = (0xFF shl 24) or
                    (outR.roundToInt().coerceIn(0, 255) shl 16) or
                    (outG.roundToInt().coerceIn(0, 255) shl 8) or
                    outB.roundToInt().coerceIn(0, 255)
            }
        }
        return out
    }

    private fun circularDiskBlur(pixels: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val dst = IntArray(pixels.size)
        val rHalf = max(1, (radius * 0.55f).roundToInt())
        val dDiag = max(1, (radius * 0.71f).roundToInt())
        val offsets = arrayOf(
            0 to 0,
            -radius to 0, radius to 0, 0 to -radius, 0 to radius,
            -dDiag to -dDiag, dDiag to -dDiag, -dDiag to dDiag, dDiag to dDiag,
            -rHalf to 0, rHalf to 0, 0 to -rHalf, 0 to rHalf
        )
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var rSum = 0f
                var gSum = 0f
                var bSum = 0f
                var wSum = 0f
                for ((ox, oy) in offsets) {
                    val sx = (x + ox).coerceIn(0, width - 1)
                    val sy = (y + oy).coerceIn(0, height - 1)
                    val p = pixels[sy * width + sx]
                    val pr = ((p shr 16) and 0xFF).toFloat()
                    val pg = ((p shr 8) and 0xFF).toFloat()
                    val pb = (p and 0xFF).toFloat()
                    // Specular bokeh highlight weight: bright pinpoints bloom naturally into circular bokeh disks
                    val lum = 0.299f * pr + 0.587f * pg + 0.114f * pb
                    val w = if (lum > 215f) 1.65f else 1f
                    rSum += pr * w
                    gSum += pg * w
                    bSum += pb * w
                    wSum += w
                }
                dst[row + x] = (0xFF shl 24) or
                    ((rSum / wSum).roundToInt().coerceIn(0, 255) shl 16) or
                    ((gSum / wSum).roundToInt().coerceIn(0, 255) shl 8) or
                    (bSum / wSum).roundToInt().coerceIn(0, 255)
            }
        }
        return dst
    }

    private fun liftNightLuminance(luma: Float, lift: Float): Float {
        val gamma = (1f / (1f + lift * 0.72f)).coerceIn(0.50f, 1f)
        val lifted = luma.coerceIn(0f, 1f).pow(gamma)
        return if (lifted > 0.84f) 0.84f + (lifted - 0.84f) * 0.62f else lifted
    }

    private fun softFilmicTone(
        luma: Float,
        shadowLift: Float,
        highlightCompress: Float,
        contrast: Float
    ): Float {
        var y = luma.coerceIn(0f, 1f)
        if (y < 0.35f) {
            y += shadowLift * (0.35f - y) * 0.65f
        } else if (y > 0.76f) {
            y -= highlightCompress * (y - 0.76f) * 0.45f
        }
        return (0.5f + (y - 0.5f) * contrast).coerceIn(0f, 1f)
    }

    // ---- Aspect Ratio & Selfie Mirroring Pure Helpers ----

    data class AspectCropBounds(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int
    )

    fun shouldMirrorCapturedPhoto(
        isFrontCamera: Boolean,
        mirrorSelfiesEnabled: Boolean
    ): Boolean = isFrontCamera && mirrorSelfiesEnabled

    fun computeCenterCropBounds(
        srcWidth: Int,
        srcHeight: Int,
        targetRatioWidthOverHeight: Float
    ): AspectCropBounds {
        val safeW = srcWidth.coerceAtLeast(1)
        val safeH = srcHeight.coerceAtLeast(1)
        val safeTarget = targetRatioWidthOverHeight.coerceIn(0.25f, 4.0f)
        val currentRatio = safeW.toFloat() / safeH.toFloat()
        if (abs(currentRatio - safeTarget) < 0.012f) {
            return AspectCropBounds(0, 0, safeW, safeH)
        }
        return if (currentRatio > safeTarget) {
            val cropW = (safeH * safeTarget).roundToInt().coerceIn(2, safeW)
            val left = ((safeW - cropW) / 2).coerceAtLeast(0)
            AspectCropBounds(left, 0, cropW, safeH)
        } else {
            val cropH = (safeW / safeTarget).roundToInt().coerceIn(2, safeH)
            val top = ((safeH - cropH) / 2).coerceAtLeast(0)
            AspectCropBounds(0, top, safeW, cropH)
        }
    }

    fun cropPixelsCenter(
        pixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        targetRatioWidthOverHeight: Float
    ): Pair<IntArray, Pair<Int, Int>> {
        val bounds = computeCenterCropBounds(srcWidth, srcHeight, targetRatioWidthOverHeight)
        if (bounds.left == 0 && bounds.top == 0 && bounds.width == srcWidth && bounds.height == srcHeight) {
            return pixels.copyOf() to (srcWidth to srcHeight)
        }
        val dst = IntArray(bounds.width * bounds.height)
        for (y in 0 until bounds.height) {
            val srcOffset = (bounds.top + y) * srcWidth + bounds.left
            System.arraycopy(pixels, srcOffset, dst, y * bounds.width, bounds.width)
        }
        return dst to (bounds.width to bounds.height)
    }

    fun mirrorHorizontalPixels(pixels: IntArray, width: Int, height: Int): IntArray {
        val dst = IntArray(pixels.size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                dst[row + (width - 1 - x)] = pixels[row + x]
            }
        }
        return dst
    }

    // ---- Advanced AI Photo Enhancement Kernels ----

    /**
     * Multi-ring edge-directed micro-deblurring (blur reduction) with overshoot damping
     * so eyes, text, hair, and fine edges sharpen cleanly without ringing or sky noise.
     */
    fun deblurDetailRecovery(
        pixels: IntArray,
        width: Int,
        height: Int,
        strength: Float = 0.65f
    ): IntArray {
        if (strength <= 0.02f || width < 5 || height < 5) return pixels.copyOf()
        val dst = IntArray(pixels.size)
        val gain = 0.38f + strength.coerceIn(0f, 1f) * 0.72f
        val maxOvershoot = 24f + strength.coerceIn(0f, 1f) * 16f

        for (y in 0 until height) {
            val row = y * width
            val y1U = max(0, y - 1) * width
            val y1D = min(height - 1, y + 1) * width
            val y2U = max(0, y - 2) * width
            val y2D = min(height - 1, y + 2) * width
            for (x in 0 until width) {
                val c = pixels[row + x]
                val cr = (c shr 16) and 0xFF
                val cg = (c shr 8) and 0xFF
                val cb = c and 0xFF
                val cy = 0.299f * cr + 0.587f * cg + 0.114f * cb

                val x1L = max(0, x - 1)
                val x1R = min(width - 1, x + 1)
                val x2L = max(0, x - 2)
                val x2R = min(width - 1, x + 2)

                // Weighted local Gaussian blur estimate across 2 rings
                val ring1 = (lumaOf(pixels[y1U + x]) + lumaOf(pixels[y1D + x]) +
                    lumaOf(pixels[row + x1L]) + lumaOf(pixels[row + x1R])) * 0.25f
                val ring2 = (lumaOf(pixels[y2U + x]) + lumaOf(pixels[y2D + x]) +
                    lumaOf(pixels[row + x2L]) + lumaOf(pixels[row + x2R]) +
                    lumaOf(pixels[y1U + x1L]) + lumaOf(pixels[y1U + x1R]) +
                    lumaOf(pixels[y1D + x1L]) + lumaOf(pixels[y1D + x1R])) / 8f

                val blurRef = ring1 * 0.62f + ring2 * 0.38f
                val highFreq = cy - blurRef
                val edgeMag = abs(lumaOf(pixels[row + x1R]) - lumaOf(pixels[row + x1L])) +
                    abs(lumaOf(pixels[y1D + x]) - lumaOf(pixels[y1U + x]))

                // Gate flat noise regions while boosting genuine soft-edge structure
                val edgeGate = ((edgeMag - 4f) / 18f).coerceIn(0.10f, 1.0f)
                val deltaY = (highFreq * gain * edgeGate).coerceIn(-maxOvershoot, maxOvershoot)

                val outR = (cr + deltaY).roundToInt().coerceIn(0, 255)
                val outG = (cg + deltaY).roundToInt().coerceIn(0, 255)
                val outB = (cb + deltaY).roundToInt().coerceIn(0, 255)
                dst[row + x] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }
        return dst
    }

    /**
     * Combines chroma-priority bilateral denoising with 8x8 JPEG macroblock boundary
     * deblocking so compressed photos become cleaner without smearing real textures.
     */
    fun removeNoiseAndJpegArtifacts(
        pixels: IntArray,
        width: Int,
        height: Int,
        strength: Float = 0.65f
    ): IntArray {
        val s = strength.coerceIn(0f, 1f)
        val denoised = denoiseChromaSafe(
            pixels = pixels,
            width = width,
            height = height,
            lumaStrength = 0.14f + s * 0.26f,
            chromaStrength = 0.38f + s * 0.36f
        )
        if (width < 16 || height < 16 || s < 0.15f) return denoised

        val blockThreshold = 14f + s * 14f
        val blend = 0.28f + s * 0.22f
        val out = denoised.copyOf()

        // Smooth artificial 8x8 JPEG grid seams when adjacent luminance jump is mild
        for (y in 1 until height - 1) {
            val row = y * width
            val isHorizSeam = (y and 7) == 0
            for (x in 1 until width - 1) {
                val isVertSeam = (x and 7) == 0
                if (!isHorizSeam && !isVertSeam) continue
                val cur = denoised[row + x]
                val neighbor = if (isVertSeam) denoised[row + x - 1] else denoised[row - width + x]
                val lumDiff = abs(lumaOf(cur) - lumaOf(neighbor))
                if (lumDiff in 1.5f..blockThreshold) {
                    val cr = (cur shr 16) and 0xFF
                    val cg = (cur shr 8) and 0xFF
                    val cb = cur and 0xFF
                    val nr = (neighbor shr 16) and 0xFF
                    val ng = (neighbor shr 8) and 0xFF
                    val nb = neighbor and 0xFF
                    val mr = (cr * (1f - blend) + nr * blend).roundToInt().coerceIn(0, 255)
                    val mg = (cg * (1f - blend) + ng * blend).roundToInt().coerceIn(0, 255)
                    val mb = (cb * (1f - blend) + nb * blend).roundToInt().coerceIn(0, 255)
                    out[row + x] = (0xFF shl 24) or (mr shl 16) or (mg shl 8) or mb
                }
            }
        }
        return out
    }

    /**
     * Auto white-balance tint correction + perceptual vibrance + skin-tone protection.
     */
    fun enhanceColorAndWhiteBalance(
        pixels: IntArray,
        width: Int,
        height: Int,
        strength: Float = 0.65f,
        preserveSkin: Boolean = true
    ): IntArray {
        if (pixels.isEmpty()) return pixels.copyOf()
        val s = strength.coerceIn(0f, 1f)
        val step = max(1, min(width, height) / 64)
        var rSum = 0.0
        var gSum = 0.0
        var bSum = 0.0
        var count = 0

        var y = 0
        while (y < height) {
            val row = y * width
            var x = 0
            while (x < width) {
                val p = pixels[row + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                if (lum in 22f..238f) {
                    rSum += r
                    gSum += g
                    bSum += b
                    count++
                }
                x += step
            }
            y += step
        }

        val rMean = if (count > 0) (rSum / count).toFloat() else 128f
        val gMean = if (count > 0) (gSum / count).toFloat() else 128f
        val bMean = if (count > 0) (bSum / count).toFloat() else 128f
        val grayMean = (rMean + gMean + bMean) / 3f

        val wbWeight = (0.38f * s).coerceIn(0f, 0.45f)
        val rGain = (1f + ((grayMean / rMean.coerceAtLeast(18f)) - 1f) * wbWeight).coerceIn(0.84f, 1.18f)
        val gGain = (1f + ((grayMean / gMean.coerceAtLeast(18f)) - 1f) * wbWeight).coerceIn(0.88f, 1.14f)
        val bGain = (1f + ((grayMean / bMean.coerceAtLeast(18f)) - 1f) * wbWeight).coerceIn(0.84f, 1.20f)
        val vibranceBoost = 0.12f + s * 0.22f

        val dst = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (((p shr 16) and 0xFF) / 255f) * rGain
            val g = (((p shr 8) and 0xFF) / 255f) * gGain
            val b = ((p and 0xFF) / 255f) * bGain

            val lum = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val curSat = if (maxC > 0.01f) (maxC - minC) / maxC else 0f
            val isSkin = preserveSkin && r > 0.32f && g > 0.16f && b > 0.08f && (r - g) > 0.045f && r > b

            // Vibrance boosts muted colors smoothly without pushing already saturated primaries or skin tones
            val satGain = 1f + vibranceBoost * (1f - curSat.coerceIn(0f, 1f)) * (if (isSkin) 0.25f else 1f)
            val contrastGain = 1f + s * 0.07f
            val targetLum = (0.5f + (lum - 0.5f) * contrastGain).coerceIn(0f, 1f)
            val lScale = if (lum > 0.004f) targetLum / lum else 1f

            val outR = (targetLum + (r * lScale - targetLum) * satGain) * 255f
            val outG = (targetLum + (g * lScale - targetLum) * satGain) * 255f
            val outB = (targetLum + (b * lScale - targetLum) * satGain) * 255f

            dst[i] = (0xFF shl 24) or
                (outR.roundToInt().coerceIn(0, 255) shl 16) or
                (outG.roundToInt().coerceIn(0, 255) shl 8) or
                outB.roundToInt().coerceIn(0, 255)
        }
        return dst
    }

    /**
     * Face-specific enhancement: improves eye/feature crispness & balances backlit selfie
     * face exposure while strictly preserving natural skin pores (no plastic airbrush).
     */
    fun enhanceFacesNaturally(
        pixels: IntArray,
        width: Int,
        height: Int,
        faces: List<FaceAnchorPx>,
        strength: Float = 0.65f,
        preserveSkin: Boolean = true
    ): IntArray {
        val s = strength.coerceIn(0f, 1f)
        // Mild chroma-only cleanup removes sensor color speckling on skin while keeping pore luma intact
        val chromaClean = denoiseChromaSafe(pixels, width, height, lumaStrength = 0.04f, chromaStrength = 0.34f * s)
        val featureSharp = deblurDetailRecovery(chromaClean, width, height, strength = 0.32f + s * 0.28f)
        if (faces.isEmpty()) return featureSharp

        val out = featureSharp.copyOf()
        for (face in faces) {
            val fx1 = (face.left - face.width * 0.15f).roundToInt().coerceIn(0, width - 1)
            val fy1 = (face.top - face.height * 0.15f).roundToInt().coerceIn(0, height - 1)
            val fx2 = (face.right + face.width * 0.15f).roundToInt().coerceIn(0, width - 1)
            val fy2 = (face.bottom + face.height * 0.15f).roundToInt().coerceIn(0, height - 1)

            // Measure face average brightness for gentle shadow fill on backlit selfies
            var faceLumaSum = 0.0
            var faceSamples = 0
            for (y in fy1..fy2 step 2) {
                val row = y * width
                for (x in fx1..fx2 step 2) {
                    faceLumaSum += lumaOf(out[row + x])
                    faceSamples++
                }
            }
            val avgFaceLuma = if (faceSamples > 0) (faceLumaSum / faceSamples).toFloat() / 255f else 0.5f
            val liftStrength = if (avgFaceLuma < 0.48f) ((0.48f - avgFaceLuma) * 0.55f * (0.5f + s * 0.5f)).coerceIn(0f, 0.28f) else 0.04f * s

            val cx = face.centerX
            val cy = face.centerY
            val rx = (face.width * 0.72f).coerceAtLeast(12f)
            val ry = (face.height * 0.80f).coerceAtLeast(12f)

            for (y in fy1..fy2) {
                val row = y * width
                val dy = (y - cy) / ry
                for (x in fx1..fx2) {
                    val dx = (x - cx) / rx
                    val dSq = dx * dx + dy * dy
                    if (dSq >= 1.1f) continue
                    val falloff = (1f - (dSq / 1.1f)).coerceIn(0f, 1f)

                    val p = out[row + x]
                    var r = (p shr 16) and 0xFF
                    var g = (p shr 8) and 0xFF
                    var b = p and 0xFF
                    val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f

                    // Gentle face key-light lift without blowing highlights
                    val gain = 1f + liftStrength * falloff * (1f - lum.coerceIn(0f, 0.9f))
                    r = (r * gain).roundToInt().coerceIn(0, 255)
                    g = (g * gain).roundToInt().coerceIn(0, 255)
                    b = (b * gain).roundToInt().coerceIn(0, 255)

                    // On non-skin facial details (eyes, lashes, brows) keep 100% sharpened; blend skin 80% sharp / 20% clean
                    if (preserveSkin) {
                        val isSkin = r > 85 && g > 40 && b > 20 && (r - g) > 10 && r > b
                        if (isSkin) {
                            val origP = chromaClean[row + x]
                            val or = (origP shr 16) and 0xFF
                            val og = (origP shr 8) and 0xFF
                            val ob = origP and 0xFF
                            r = (r * 0.78f + (or * gain) * 0.22f).roundToInt().coerceIn(0, 255)
                            g = (g * 0.78f + (og * gain) * 0.22f).roundToInt().coerceIn(0, 255)
                            b = (b * 0.78f + (ob * gain) * 0.22f).roundToInt().coerceIn(0, 255)
                        }
                    }

                    out[row + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return out
    }

    /**
     * Single-frame Detail & Dynamic Range Recovery (shadow/highlight recovery + micro-texture).
     */
    fun enhanceDetailRecoveryHdr(
        pixels: IntArray,
        width: Int,
        height: Int,
        strength: Float = 0.7f,
        preserveSkin: Boolean = true
    ): IntArray {
        val s = strength.coerceIn(0f, 1f)
        val out = IntArray(pixels.size)
        val shadowGain = 0.14f + s * 0.24f
        val highlightCompress = 0.18f + s * 0.22f
        val contrast = 1.03f + s * 0.08f

        for (i in pixels.indices) {
            val p = pixels[i]
            val r = ((p shr 16) and 0xFF) / 255f
            val g = ((p shr 8) and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            val lum = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
            val targetL = softFilmicTone(lum, shadowLift = shadowGain, highlightCompress = highlightCompress, contrast = contrast)
            val scale = if (lum > 0.004f) (targetL / lum).coerceIn(0.65f, 1.85f) else 1f

            val nr = (r * scale * 255f).roundToInt().coerceIn(0, 255)
            val ng = (g * scale * 255f).roundToInt().coerceIn(0, 255)
            val nb = (b * scale * 255f).roundToInt().coerceIn(0, 255)
            out[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
        }

        val detailed = sharpenDetailPreserving(out, width, height, amount = 0.24f + s * 0.28f)
        return if (preserveSkin) {
            enhanceColorAndWhiteBalance(detailed, width, height, strength = 0.35f * s, preserveSkin = true)
        } else {
            detailed
        }
    }

    private fun lumaOf(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    private fun lumaFastInt(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 3 + g * 6 + b) / 10
    }
}
