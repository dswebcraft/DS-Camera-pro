package com.example

import com.example.ai.FaceAnchorPx
import com.example.ai.ImageProcessingKernels
import com.example.camera.DeviceCameraReport
import com.example.camera.ZoomEngine
import com.example.camera.ZoomKind
import com.example.data.AspectRatioOption
import com.example.data.CameraSettings
import com.example.data.PhotoQualityProfile
import com.example.data.PhotoResolutionTier
import com.example.data.PhotographicStyle
import com.example.data.PortraitLightingMode
import com.example.data.SlowMotionPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

class ExampleUnitTest {

    private fun sampleReport(
        hasUltraWide: Boolean = true,
        hasTele: Boolean = true,
        slowMoPresets: Set<SlowMotionPreset> = setOf(SlowMotionPreset.SLO_720P_120, SlowMotionPreset.SLO_1080P_120)
    ) = DeviceCameraReport(
        sensors = emptyList(),
        rearPrimary = null,
        frontPrimary = null,
        rearPhysicalLenses = emptyList(),
        hasUltraWide = hasUltraWide,
        hasTelephoto = hasTele,
        hasMacroCapability = true,
        supportsLogicalMultiCamera = true,
        supportsRawDng = true,
        supportsHeif = true,
        supports48MpOrHigher = true,
        supports24MpOrHigher = true,
        supports4kVideo = true,
        supports60FpsVideo = true,
        supportsSlowMotion = slowMoPresets.isNotEmpty(),
        supportedSlowMotionPresets = slowMoPresets,
        maxSlowMotionFps = slowMoPresets.maxOfOrNull { it.targetFps } ?: 30,
        supportsHdr10Video = false,
        supportsNightExtension = false,
        supportsBokehExtension = false,
        supportsHdrExtension = false,
        supportsOis = true,
        maxOpticalZoomFactor = if (hasTele) 5.0f else 1.0f,
        maxHardwareDigitalZoomFactor = 10.0f
    )

    private fun argb(r: Int, g: Int, b: Int): Int {
        return (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }

    private fun shiftFrame(src: IntArray, w: Int, h: Int, dx: Int, dy: Int, rng: Random? = null, noiseAmp: Int = 0): IntArray {
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val sy = (y - dy).coerceIn(0, h - 1)
            for (x in 0 until w) {
                val sx = (x - dx).coerceIn(0, w - 1)
                val p = src[sy * w + sx]
                if (rng == null || noiseAmp <= 0) {
                    out[y * w + x] = p
                } else {
                    val r = ((p shr 16) and 0xFF) + rng.nextInt(-noiseAmp, noiseAmp + 1)
                    val g = ((p shr 8) and 0xFF) + rng.nextInt(-noiseAmp, noiseAmp + 1)
                    val b = (p and 0xFF) + rng.nextInt(-noiseAmp, noiseAmp + 1)
                    out[y * w + x] = argb(r, g, b)
                }
            }
        }
        return out
    }

    @Test
    fun `zoom presets cover 0_5x through 100x`() {
        val presets = ZoomEngine.buildPresets(
            minHardwareZoom = 0.5f,
            maxHardwareZoom = 10.0f,
            report = sampleReport(),
            isFrontCamera = false
        )
        assertEquals(12, presets.size)
        assertEquals("0.5×", presets.first().label)
        assertEquals("100×", presets.last().label)
    }

    @Test
    fun `zoom telemetry separates hardware ratio and software super-res crop`() {
        val report = sampleReport()
        val optical = ZoomEngine.resolveTelemetry(
            requestedZoom = 1.0f,
            minHardwareZoom = 0.5f,
            maxHardwareZoom = 10.0f,
            report = report,
            isFrontCamera = false
        )
        assertEquals(ZoomKind.OPTICAL, optical.kind)
        assertEquals(1.0f, optical.softwareCropScale, 0.001f)

        val extreme = ZoomEngine.resolveTelemetry(
            requestedZoom = 100.0f,
            minHardwareZoom = 0.5f,
            maxHardwareZoom = 10.0f,
            report = report,
            isFrontCamera = false
        )
        assertEquals(ZoomKind.DIGITAL_AI, extreme.kind)
        assertEquals(10.0f, extreme.hardwareZoomRatio, 0.001f)
        assertEquals(10.0f, extreme.softwareCropScale, 0.001f)
        assertTrue(extreme.equivalentMm >= 2400)
    }

    @Test
    fun `nearest slow motion preset chooses exact or closest supported hardware option`() {
        val report = sampleReport(
            slowMoPresets = setOf(SlowMotionPreset.SLO_720P_120, SlowMotionPreset.SLO_1080P_120)
        )
        assertEquals(
            SlowMotionPreset.SLO_1080P_120,
            report.nearestSlowMotionPreset(SlowMotionPreset.SLO_1080P_240)
        )
        assertEquals(
            SlowMotionPreset.SLO_1080P_120,
            report.nearestSlowMotionPreset(SlowMotionPreset.SLO_1080P_120)
        )

        val noSlowMoReport = sampleReport(slowMoPresets = emptySet())
        assertNull(noSlowMoReport.nearestSlowMotionPreset(SlowMotionPreset.SLO_1080P_120))
    }

    @Test
    fun `default camera settings prioritize maximum clarity capture natural color and sensor resolution`() {
        val defaults = CameraSettings()
        assertTrue(defaults.maximumQualityCapture)
        assertTrue(defaults.naturalProcessingEnabled)
        assertTrue(defaults.noiseReductionEnabled)
        assertTrue(defaults.detailPreservationEnabled)
        assertEquals(PhotoQualityProfile.ULTRA, defaults.photoQualityProfile)
        assertEquals(PhotoResolutionTier.MAX, defaults.photoResolution)
        assertEquals(PhotographicStyle.NATURAL, defaults.photographicStyle)
        assertEquals(SlowMotionPreset.SLO_1080P_120, defaults.slowMotionPreset)
    }

    @Test
    fun `condition 1 bright daylight preserves detail sharpness without clipping`() {
        val w = 96
        val h = 96
        val px = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (y < 40) argb(135, 185, 232) // blue sky
            else if ((x / 6 + y / 6) % 2 == 0) argb(72, 128, 64) else argb(96, 152, 82)
        }
        val before = ImageProcessingKernels.measureImageQuality(px, w, h)
        val crisp = ImageProcessingKernels.sharpenDetailPreserving(px, w, h, amount = 0.28f)
        val after = ImageProcessingKernels.measureImageQuality(crisp, w, h)
        assertTrue("Expected higher texture sharpness", after.laplacianSharpness >= before.laplacianSharpness)
        assertTrue("Sky highlights should not clip", after.highlightClipPercent < 1.0f)
    }

    @Test
    fun `condition 2 indoor lighting suppresses chroma noise cleanly`() {
        val w = 96
        val h = 96
        val rng = Random(42)
        val px = IntArray(w * h) { idx ->
            val x = idx % w
            val base = if (x < 48) 115 else 155
            argb(
                base + rng.nextInt(-18, 19),
                base - 4 + rng.nextInt(-18, 19),
                base - 10 + rng.nextInt(-22, 23)
            )
        }
        val before = ImageProcessingKernels.measureImageQuality(px, w, h)
        val clean = ImageProcessingKernels.denoiseChromaSafe(px, w, h, lumaStrength = 0.22f, chromaStrength = 0.55f)
        val after = ImageProcessingKernels.measureImageQuality(clean, w, h)
        assertTrue("Indoor denoise must lower flat-patch noise sigma", after.noiseSigma < before.noiseSigma)
    }

    @Test
    fun `condition 3 low light recovers shadows while reducing noise`() {
        val w = 96
        val h = 96
        val rng = Random(7)
        val cleanBase = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (x in 24..72 && y in 24..72) argb(38, 34, 30) else argb(18, 22, 28)
        }
        val f1 = shiftFrame(cleanBase, w, h, 0, 0, rng, noiseAmp = 10)
        val f2 = shiftFrame(cleanBase, w, h, 0, 0, rng, noiseAmp = 10)
        val f3 = shiftFrame(cleanBase, w, h, 0, 0, rng, noiseAmp = 10)

        val inMetrics = ImageProcessingKernels.measureImageQuality(f1, w, h)
        val fused = ImageProcessingKernels.fuseMultiFrameNightPixels(listOf(f1, f2, f3), w, h, intensity = 0.78f)
        val outMetrics = ImageProcessingKernels.measureImageQuality(fused.pixels, w, h)

        assertTrue("Low-light fusion should lift shadow brightness", outMetrics.meanLuma > inMetrics.meanLuma * 1.25f)
        assertTrue("Multi-frame night should lower noise floor", outMetrics.noiseSigma < inMetrics.noiseSigma)
    }

    @Test
    fun `condition 4 night photography aligns shifted burst frames in 2D`() {
        val w = 112
        val h = 112
        val base = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            when {
                x in 38..62 && y in 28..72 -> argb(52, 64, 88)
                x in 44..50 && y in 36..44 -> argb(230, 195, 110) // bright window sign
                else -> argb(16, 18, 24)
            }
        }
        val rng = Random(99)
        val ref = shiftFrame(base, w, h, 0, 0, rng, noiseAmp = 5)
        val shifted = shiftFrame(base, w, h, dx = 4, dy = -3, rng = rng, noiseAmp = 5)
        val (detectedDx, detectedDy) = ImageProcessingKernels.alignFrameOffset(ref, shifted, w, h, searchRadius = 10)
        assertTrue("Aligned dx should match 4px shift closely", abs(detectedDx - (-4)) <= 1 || abs(detectedDx - 4) <= 1)
        assertTrue("Aligned dy should match -3px shift closely", abs(detectedDy - 3) <= 1 || abs(detectedDy - (-3)) <= 1)

        val night = ImageProcessingKernels.fuseMultiFrameNightPixels(listOf(ref, shifted), w, h)
        assertTrue("Fusion should record alignment shift", night.maxAlignmentShiftPx > 0)
    }

    @Test
    fun `condition 5 portrait keeps face crisp while blurring busy background`() {
        val w = 120
        val h = 120
        val px = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (x in 42..78 && y in 26..66) {
                // Detailed skin + crisp eye pattern on face
                if ((x == 52 || x == 68) && y in 40..44) argb(30, 24, 20) else argb(208, 162, 134)
            } else {
                // High-frequency foliage background
                if ((x + y) % 2 == 0) argb(35, 110, 42) else argb(180, 215, 165)
            }
        }
        val portrait = ImageProcessingKernels.applyPortraitWithFaceAnchors(
            pixels = px,
            width = w,
            height = h,
            faces = listOf(FaceAnchorPx(42f, 26f, 78f, 66f)),
            fStop = 2.0f,
            lightingMode = PortraitLightingMode.NATURAL,
            preserveNaturalSkin = true
        )
        // Face eye center contrast must stay crisp
        val origEye = px[42 * w + 52] and 0xFF
        val outEye = portrait[42 * w + 52] and 0xFF
        assertTrue("Face eye detail must stay crisp", abs(origEye - outEye) < 28)

        // Far corner background texture contrast must be smoothed by optical bokeh
        val bgOrigDiff = abs((px[6 * w + 6] and 0xFF) - (px[6 * w + 7] and 0xFF))
        val bgOutDiff = abs((portrait[6 * w + 6] and 0xFF) - (portrait[6 * w + 7] and 0xFF))
        assertTrue("Background high-frequency texture must blur ($bgOrigDiff -> $bgOutDiff)", bgOutDiff < bgOrigDiff * 0.55f)
    }

    @Test
    fun `condition 6 macro photography enhances micro textures cleanly`() {
        val w = 96
        val h = 96
        val px = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val vein = if (abs(x - y) < 3 || (x % 8 == 0 && y % 4 < 2)) 36 else 0
            argb(195 - vein, 125 - vein, 148 - vein / 2)
        }
        val before = ImageProcessingKernels.measureImageQuality(px, w, h)
        val macro = ImageProcessingKernels.sharpenDetailPreserving(px, w, h, amount = 0.34f)
        val after = ImageProcessingKernels.measureImageQuality(macro, w, h)
        assertTrue("Macro micro-detail sharpness must increase", after.laplacianSharpness > before.laplacianSharpness)
    }

    @Test
    fun `condition 7 moving subject rejects ghosting artifacts across burst`() {
        val w = 96
        val h = 96
        val staticBg = IntArray(w * h) { idx ->
            val y = idx / w
            if (y < 48) argb(110, 125, 145) else argb(70, 82, 74)
        }
        val frame1 = staticBg.copyOf()
        val frame2 = staticBg.copyOf()
        // Subject moves completely from left (x=16..34) in frame1 to right (x=58..76) in frame2
        for (y in 44..72) {
            for (x in 16..34) frame1[y * w + x] = argb(205, 195, 185)
            for (x in 58..76) frame2[y * w + x] = argb(205, 195, 185)
        }
        val fused = ImageProcessingKernels.fuseMultiFrameNightPixels(listOf(frame1, frame2), w, h, applyDenoise = false)
        assertTrue("Motion rejection must reject ghost pixels", fused.ghostRejectedPercent > 1.0f)
    }

    @Test
    fun `condition 8 telephoto zoom crop preserves edge sharpness`() {
        val w = 100
        val h = 100
        val centerCrop = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < 50) argb(40, 48, 56) else argb(200, 206, 212)
        }
        val denoised = ImageProcessingKernels.denoiseChromaSafe(centerCrop, w, h, 0.14f, 0.34f)
        val sharpened = ImageProcessingKernels.sharpenDetailPreserving(denoised, w, h, 0.30f)
        val m = ImageProcessingKernels.measureImageQuality(sharpened, w, h)
        assertTrue("Zoomed target edge remains sharp", m.laplacianSharpness > 1.0f)
    }

    @Test
    fun `condition 9 front camera selfie preserves natural skin hues under styles`() {
        val skinPatch = IntArray(64 * 64) { argb(214, 162, 134) }
        val vividSkin = ImageProcessingKernels.applyColorScienceStyle(skinPatch, PhotographicStyle.VIVID, preserveNaturalSkin = true)
        val p = vividSkin[32 * 64 + 32]
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        assertTrue("Natural skin hue order R > G > B must remain intact", r > g && g > b)
        assertTrue("Skin saturation must be skin-protected, not blown out to neon orange", (r - b) < 110)
    }

    @Test
    fun `condition 10 high contrast sky and architecture recovers dynamic range in multi-frame HDR`() {
        val w = 96
        val h = 96
        // Normal frame clips sky (254) and crushes shadow facade (5)
        val midFrame = IntArray(w * h) { idx ->
            val y = idx / w
            if (y < 48) argb(254, 254, 254) else argb(5, 6, 7)
        }
        // -EV bracket recovers blue sky texture (175, 205, 238)
        val lowFrame = IntArray(w * h) { idx ->
            val y = idx / w
            if (y < 48) argb(175, 205, 238) else argb(2, 2, 3)
        }
        // +EV bracket recovers architectural brick detail (78, 86, 94)
        val highFrame = IntArray(w * h) { idx ->
            val y = idx / w
            if (y < 48) argb(255, 255, 255) else argb(78, 86, 94)
        }

        val midMetrics = ImageProcessingKernels.measureImageQuality(midFrame, w, h)
        val hdr = ImageProcessingKernels.fuseMultiFrameHdrPixels(listOf(midFrame, lowFrame, highFrame), w, h, naturalProcessing = true)
        val hdrMetrics = ImageProcessingKernels.measureImageQuality(hdr.pixels, w, h)

        assertTrue(
            "Multi-frame HDR must recover blown sky highlights (${midMetrics.highlightClipPercent}% -> ${hdrMetrics.highlightClipPercent}%)",
            hdrMetrics.highlightClipPercent < midMetrics.highlightClipPercent
        )
        assertTrue(
            "Multi-frame HDR must lift crushed shadows (${midMetrics.shadowClipPercent}% -> ${hdrMetrics.shadowClipPercent}%)",
            hdrMetrics.shadowClipPercent < midMetrics.shadowClipPercent
        )
    }

    @Test
    fun `aspect ratio crop bounds match 4_3, 16_9, 1_1, and Full in portrait and landscape`() {
        val sensorW = 4000
        val sensorH = 3000

        // Portrait 1:1 -> 3000x3000 centered
        val b11 = ImageProcessingKernels.computeCenterCropBounds(
            sensorW, sensorH,
            AspectRatioOption.RATIO_1_1.targetRatioFloat(isPortrait = true)
        )
        assertEquals(3000, b11.width)
        assertEquals(3000, b11.height)

        // Landscape 16:9 -> 4000x2250
        val b169 = ImageProcessingKernels.computeCenterCropBounds(
            sensorW, sensorH,
            AspectRatioOption.RATIO_16_9.targetRatioFloat(isPortrait = false)
        )
        assertEquals(16f / 9f, b169.width.toFloat() / b169.height.toFloat(), 0.01f)

        // Portrait 4:3 -> 3:4
        val b43Portrait = ImageProcessingKernels.computeCenterCropBounds(
            3000, 4000,
            AspectRatioOption.RATIO_4_3.targetRatioFloat(isPortrait = true)
        )
        assertEquals(3f / 4f, b43Portrait.width.toFloat() / b43Portrait.height.toFloat(), 0.01f)

        // Portrait Full Screen 9:20
        val bFull = ImageProcessingKernels.computeCenterCropBounds(
            3000, 4000,
            AspectRatioOption.RATIO_FULL.targetRatioFloat(isPortrait = true, fullScreenRatio = 9f / 20f)
        )
        assertEquals(9f / 20f, bFull.width.toFloat() / bFull.height.toFloat(), 0.01f)
    }

    @Test
    fun `selfie mirroring applies only to front camera when enabled and never to rear camera`() {
        assertTrue(ImageProcessingKernels.shouldMirrorCapturedPhoto(isFrontCamera = true, mirrorSelfiesEnabled = true))
        assertFalse(ImageProcessingKernels.shouldMirrorCapturedPhoto(isFrontCamera = true, mirrorSelfiesEnabled = false))
        assertFalse(ImageProcessingKernels.shouldMirrorCapturedPhoto(isFrontCamera = false, mirrorSelfiesEnabled = true))
        assertFalse(ImageProcessingKernels.shouldMirrorCapturedPhoto(isFrontCamera = false, mirrorSelfiesEnabled = false))

        val w = 4
        val h = 2
        val px = intArrayOf(
            argb(10, 0, 0), argb(20, 0, 0), argb(30, 0, 0), argb(40, 0, 0),
            argb(50, 0, 0), argb(60, 0, 0), argb(70, 0, 0), argb(80, 0, 0)
        )
        val flipped = ImageProcessingKernels.mirrorHorizontalPixels(px, w, h)
        assertEquals(argb(40, 0, 0), flipped[0])
        assertEquals(argb(10, 0, 0), flipped[3])
        assertEquals(argb(80, 0, 0), flipped[4])
        assertEquals(argb(50, 0, 0), flipped[7])
    }

    @Test
    fun `ai enhancement kernels deblur, denoise, balance color, and protect skin`() {
        val w = 80
        val h = 80
        val rng = Random(123)
        val noisy = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val baseR = if (x < 40) 90 else 175
            val baseG = if (y < 40) 85 else 155
            val baseB = 120
            argb(baseR + rng.nextInt(-16, 17), baseG + rng.nextInt(-16, 17), baseB + rng.nextInt(-18, 19))
        }
        val mIn = ImageProcessingKernels.measureImageQuality(noisy, w, h)
        val denoised = ImageProcessingKernels.removeNoiseAndJpegArtifacts(noisy, w, h, strength = 0.85f)
        val mClean = ImageProcessingKernels.measureImageQuality(denoised, w, h)
        assertTrue("Denoise kernel must lower noise floor", mClean.noiseSigma < mIn.noiseSigma)

        val deblurred = ImageProcessingKernels.deblurDetailRecovery(denoised, w, h, strength = 0.75f)
        val mSharp = ImageProcessingKernels.measureImageQuality(deblurred, w, h)
        assertTrue("Deblur kernel must raise edge acutance", mSharp.laplacianSharpness > mClean.laplacianSharpness)

        val colorFixed = ImageProcessingKernels.enhanceColorAndWhiteBalance(deblurred, w, h, strength = 0.7f, preserveSkin = true)
        assertEquals(w * h, colorFixed.size)

        val hdrDetail = ImageProcessingKernels.enhanceDetailRecoveryHdr(colorFixed, w, h, strength = 0.7f, preserveSkin = true)
        assertEquals(w * h, hdrDetail.size)

        val skinPatch = IntArray(w * h) { argb(212, 160, 132) }
        val faceEnhanced = ImageProcessingKernels.enhanceFacesNaturally(
            pixels = skinPatch,
            width = w,
            height = h,
            faces = listOf(FaceAnchorPx(20f, 16f, 60f, 64f)),
            strength = 0.8f,
            preserveSkin = true
        )
        val centerPx = faceEnhanced[(h / 2) * w + (w / 2)]
        val r = (centerPx shr 16) and 0xFF
        val g = (centerPx shr 8) and 0xFF
        val b = centerPx and 0xFF
        assertTrue("Natural skin hue order R > G > B must remain intact", r > g && g > b)
    }

    @Test
    fun `gps telemetry math formats plus code, compass, pressure, and gmt timestamp`() {
        val code = com.example.location.GpsTelemetryMath.encodePlusCode(26.903, 83.982)
        assertTrue("Plus code should contain '+' separator: $code", code.contains('+'))
        assertEquals(11, code.length)

        val shortCode = com.example.location.GpsTelemetryMath.toShortPlusCode("7MRQVX74+9X")
        assertEquals("VX74+9X", shortCode)

        assertEquals("265° W", com.example.location.GpsTelemetryMath.formatCompass(265f))
        assertEquals("0° N", com.example.location.GpsTelemetryMath.formatCompass(0f))
        assertEquals("135° SE", com.example.location.GpsTelemetryMath.formatCompass(135f))

        val inHg = com.example.location.GpsTelemetryMath.hpaToInHg(1013.25)
        assertEquals(29.92, inHg, 0.02)

        val tz = java.util.TimeZone.getTimeZone("GMT+05:30")
        val ts = com.example.location.GpsTelemetryMath.formatGmtTimestamp(1_735_689_600_000L, tz)
        assertTrue("Timestamp must include GMT+0530 offset: $ts", ts.contains("   GMT+0530"))
        assertTrue("Timestamp should format AM/PM without extra space: $ts", ts.contains("AM   ") || ts.contains("PM   "))

        assertTrue("GPS stamp should be enabled by default", com.example.data.GpsStampSettings().enabled)
        val snap = com.example.location.GpsTelemetrySnapshot(
            hasLocationFix = true,
            latitude = 26.903,
            longitude = 83.982,
            plusCode = "7MRQVX74+9X",
            accuracyMeters = 23f,
            magneticFieldUt = 54.4f
        )
        assertEquals("Lat: 26.903°   Long: 83.982°", snap.latLongLine)
        assertEquals("23 m", snap.accuracyFormatted)
        assertEquals("54 µT", snap.magneticFormatted)
        assertEquals("VX74+9X", snap.shortPlusCodeDisplay)
    }

    @Test
    fun `license models enforce trial, yearly, lifetime, expiry, admin block, and ad visibility`() {
        val now = 1_700_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L

        val free = com.example.licensing.LicenseAccountState()
        assertFalse(free.isProActive(now))
        assertFalse(free.shouldHideAds(now))
        assertTrue(free.shouldShowGpsWatermarkBadge(now))

        val activeTrial = com.example.licensing.LicenseAccountState(
            rawPlan = com.example.licensing.LicensePlan.TRIAL_7_DAY,
            rawPaymentStatus = com.example.licensing.PaymentStatus.TRIAL,
            expiresAtEpochMs = now + 5 * dayMs
        )
        assertTrue(activeTrial.isProActive(now))
        assertTrue(activeTrial.shouldHideAds(now))
        assertFalse(activeTrial.shouldShowGpsWatermarkBadge(now))
        assertEquals(5, activeTrial.daysRemaining(now))

        val expiredTrial = activeTrial.copy(expiresAtEpochMs = now - dayMs)
        assertTrue(expiredTrial.isExpired(now))
        assertFalse(expiredTrial.isProActive(now))
        assertFalse(expiredTrial.shouldHideAds(now))
        assertEquals(com.example.licensing.LicensePlan.FREE, expiredTrial.effectivePlan(now))
        assertEquals(com.example.licensing.PaymentStatus.EXPIRED, expiredTrial.effectivePaymentStatus(now))

        val lifetime = com.example.licensing.LicenseAccountState(
            rawPlan = com.example.licensing.LicensePlan.PRO_LIFETIME,
            rawPaymentStatus = com.example.licensing.PaymentStatus.PAID,
            expiresAtEpochMs = null
        )
        assertTrue(lifetime.isProActive(now))
        assertTrue(lifetime.shouldHideAds(now))
        assertNull(lifetime.daysRemaining(now))

        val blocked = lifetime.copy(isBlockedByAdmin = true)
        assertTrue(blocked.isBlocked(now))
        assertFalse(blocked.isProActive(now))
        assertFalse(blocked.shouldHideAds(now))
        assertEquals(com.example.licensing.PaymentStatus.BLOCKED, blocked.effectivePaymentStatus(now))

        val rewardedFree = free.copy(tempRewardUnlockUntilMs = now + 60_000L)
        assertTrue(rewardedFree.isRewardUnlockActive(now))
        assertFalse(rewardedFree.shouldShowGpsWatermarkBadge(now))
    }

    @Test
    fun `whatsapp and upi payment urls encode details with active upi id`() {
        assertEquals("enggdks@oksbi", com.example.licensing.LicenseConfig.UPI_ID)
        val upi = com.example.licensing.LicenseConfig.buildUpiPaymentUrl("Pro Lifetime", 299)
        assertTrue("UPI URL should target enggdks@oksbi: $upi", upi != null && upi.startsWith("upi://pay?pa=enggdks%40oksbi"))
        assertTrue("UPI URL should contain amount 299", upi!!.contains("am=299&cu=INR"))

        val wa = com.example.licensing.LicenseConfig.buildWhatsAppVerificationUrl(
            email = "test@dswebcraft.com",
            planLabel = "Pro Lifetime",
            amountInr = 299
        )
        assertTrue(wa.startsWith("https://wa.me/917007043072?text="))
        assertTrue(wa.contains("test%40dswebcraft.com"))
        assertTrue(wa.contains("enggdks%40oksbi"))
        assertTrue(wa.contains("DS+Camera+Pro"))
        assertTrue(wa.contains("299"))
    }

    @Test
    fun `single device lock enforces bind, allow, deny, unpaid, and blocked rules`() {
        val policy = com.example.licensing.SingleDeviceLockPolicy
        val decision = com.example.licensing.DeviceLockDecision::class

        assertEquals(
            "Account blocked. Contact DS WebCraft on WhatsApp (+91 7007043072).",
            com.example.licensing.LicenseConfig.MESSAGE_ACCOUNT_BLOCKED
        )
        assertEquals(
            "This Pro license is already active on another device. To switch phones, please contact DS WebCraft (+91 7007043072) to reset your device.",
            com.example.licensing.LicenseConfig.MESSAGE_DEVICE_LOCKED
        )

        // Null or blank active_device_id on paid Pro -> bind current device
        assertEquals(
            com.example.licensing.DeviceLockDecision.BIND_CURRENT_DEVICE,
            policy.evaluate(
                com.example.licensing.LicensePlan.PRO_YEARLY,
                com.example.licensing.PaymentStatus.PAID,
                isBlocked = false,
                activeDeviceId = null,
                currentDeviceId = "dev-A"
            )
        )
        assertEquals(
            com.example.licensing.DeviceLockDecision.BIND_CURRENT_DEVICE,
            policy.evaluate(
                com.example.licensing.LicensePlan.PRO_LIFETIME,
                com.example.licensing.PaymentStatus.PAID,
                isBlocked = false,
                activeDeviceId = "   ",
                currentDeviceId = "dev-A"
            )
        )

        // Matching device -> allow
        assertEquals(
            com.example.licensing.DeviceLockDecision.ALLOW_CURRENT_DEVICE,
            policy.evaluate(
                com.example.licensing.LicensePlan.PRO_LIFETIME,
                com.example.licensing.PaymentStatus.PAID,
                isBlocked = false,
                activeDeviceId = "dev-A",
                currentDeviceId = "dev-A"
            )
        )

        // Mismatched device -> deny
        assertEquals(
            com.example.licensing.DeviceLockDecision.DENY_OTHER_DEVICE,
            policy.evaluate(
                com.example.licensing.LicensePlan.PRO_YEARLY,
                com.example.licensing.PaymentStatus.PAID,
                isBlocked = false,
                activeDeviceId = "dev-A",
                currentDeviceId = "dev-B"
            )
        )

        // Blocked or unpaid -> NOT_APPLICABLE
        assertEquals(
            com.example.licensing.DeviceLockDecision.NOT_APPLICABLE,
            policy.evaluate(
                com.example.licensing.LicensePlan.PRO_LIFETIME,
                com.example.licensing.PaymentStatus.PAID,
                isBlocked = true,
                activeDeviceId = "dev-B",
                currentDeviceId = "dev-A"
            )
        )
        assertEquals(
            com.example.licensing.DeviceLockDecision.NOT_APPLICABLE,
            policy.evaluate(
                com.example.licensing.LicensePlan.PRO_LIFETIME,
                com.example.licensing.PaymentStatus.PENDING_VERIFICATION,
                isBlocked = false,
                activeDeviceId = null,
                currentDeviceId = "dev-A"
            )
        )

        // LicenseAccountState blocks Pro unlock when device mismatches or payment not paid
        val mismatched = com.example.licensing.LicenseAccountState(
            rawPlan = com.example.licensing.LicensePlan.PRO_LIFETIME,
            rawPaymentStatus = com.example.licensing.PaymentStatus.PAID,
            currentDeviceId = "dev-B",
            activeDeviceId = "dev-A",
            isDeviceLockedMismatch = true
        )
        assertTrue(mismatched.isDeviceLocked())
        assertFalse(mismatched.isProActive())
        assertEquals(com.example.licensing.LicensePlan.FREE, mismatched.effectivePlan())

        val matched = mismatched.copy(currentDeviceId = "dev-A", isDeviceLockedMismatch = false)
        assertFalse(matched.isDeviceLocked())
        assertTrue(matched.isProActive())
        assertEquals(com.example.licensing.LicensePlan.PRO_LIFETIME, matched.effectivePlan())

        val unpaidPro = com.example.licensing.LicenseAccountState(
            rawPlan = com.example.licensing.LicensePlan.PRO_YEARLY,
            rawPaymentStatus = com.example.licensing.PaymentStatus.PENDING_VERIFICATION,
            currentDeviceId = "dev-A"
        )
        assertFalse(unpaidPro.isProActive())
        assertEquals(com.example.licensing.LicensePlan.FREE, unpaidPro.effectivePlan())
        assertTrue(decision.simpleName!!.isNotEmpty())
    }

    @Test
    fun `theme switcher supports Light, Dark, Midnight, and AMOLED`() {
        val modes = com.example.ui.theme.AppThemeMode.entries.map { it.label }
        assertEquals(listOf("Light", "Dark", "Midnight", "AMOLED"), modes)
    }
}

