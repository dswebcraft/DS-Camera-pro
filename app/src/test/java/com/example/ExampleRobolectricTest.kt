package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiEnhancementConfig
import com.example.ai.AiEnhancementMode
import com.example.ai.ComputationalPhotoEngine
import com.example.camera.HardwareCapabilityDetector
import com.example.camera.ZoomEngine
import com.example.camera.ZoomKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("DS Camera Pro", appName)
    }

    @Test
    fun `hardware detector runs safely without crashing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val report = HardwareCapabilityDetector.detect(context)
        assertNotNull(report)
        assertTrue(report.maxOpticalZoomFactor >= 1f)
    }

    @Test
    fun `zoom engine distinguishes optical and ai super res honestly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val report = HardwareCapabilityDetector.detect(context)

        val t1x = ZoomEngine.resolveTelemetry(
            requestedZoom = 1.0f,
            minHardwareZoom = 1.0f,
            maxHardwareZoom = 8.0f,
            report = report,
            isFrontCamera = false
        )
        assertEquals(ZoomKind.OPTICAL, t1x.kind)
        assertEquals(1.0f, t1x.softwareCropScale, 0.01f)

        val t100x = ZoomEngine.resolveTelemetry(
            requestedZoom = 100.0f,
            minHardwareZoom = 1.0f,
            maxHardwareZoom = 8.0f,
            report = report,
            isFrontCamera = false
        )
        assertEquals(ZoomKind.DIGITAL_AI, t100x.kind)
        assertEquals(8.0f, t100x.hardwareZoomRatio, 0.01f)
        assertEquals(12.5f, t100x.softwareCropScale, 0.05f)
    }

    @Test
    fun `computational photo engine runs night stacking and super res`() = runTest {
        val frame1 = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(24, 30, 42))
        }
        val frame2 = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(28, 34, 46))
        }

        val night = ComputationalPhotoEngine.processMultiFrameNight(listOf(frame1, frame2), intensity = 0.8f)
        assertEquals(120, night.width)
        assertEquals(90, night.height)

        val superRes = ComputationalPhotoEngine.enhanceBitmap(
            night,
            AiEnhancementConfig(mode = AiEnhancementMode.ULTRA_HD_ENHANCE, superResScale = 1.6f)
        )
        assertTrue(superRes.width > night.width)
    }

    @Test
    fun `aspect ratio crop and selfie horizontal mirror produce exact dimensions`() {
        val src = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(90, 120, 150))
        }
        val sq = ComputationalPhotoEngine.cropBitmapToAspectRatio(src, com.example.data.AspectRatioOption.RATIO_1_1, isPortrait = false)
        assertEquals(300, sq.width)
        assertEquals(300, sq.height)

        val portrait169 = ComputationalPhotoEngine.cropBitmapToAspectRatio(src, com.example.data.AspectRatioOption.RATIO_16_9, isPortrait = true)
        assertEquals(9f / 16f, portrait169.width.toFloat() / portrait169.height.toFloat(), 0.02f)

        val mirrored = ComputationalPhotoEngine.mirrorBitmapHorizontal(sq)
        assertEquals(sq.width, mirrored.width)
        assertEquals(sq.height, mirrored.height)
    }

    @Test
    fun `all 10 ai enhancement modes complete cleanly`() = runTest {
        val sample = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(110, 95, 85))
        }
        for (mode in AiEnhancementMode.entries) {
            val out = ComputationalPhotoEngine.enhanceBitmap(
                source = sample,
                config = AiEnhancementConfig(mode = mode)
            )
            assertTrue("Mode ${mode.name} produced empty bitmap", out.width >= 64 && out.height >= 64)
        }
    }
}
