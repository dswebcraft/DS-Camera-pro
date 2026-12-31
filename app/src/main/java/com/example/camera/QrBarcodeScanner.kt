package com.example.camera

import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

data class QrScanResult(
    val text: String,
    val formatLabel: String,
    val detectedAtMs: Long = System.currentTimeMillis()
)

object QrBarcodeScanner {
    private val reader = MultiFormatReader().apply {
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.QR_CODE,
                BarcodeFormat.EAN_13,
                BarcodeFormat.EAN_8,
                BarcodeFormat.UPC_A,
                BarcodeFormat.UPC_E,
                BarcodeFormat.CODE_128,
                BarcodeFormat.CODE_39,
                BarcodeFormat.DATA_MATRIX,
                BarcodeFormat.PDF_417
            ),
            DecodeHintType.TRY_HARDER to false
        )
        setHints(hints)
    }

    @Volatile
    private var lastScanMs: Long = 0L

    fun scanFrameIfDue(image: ImageProxy, minIntervalMs: Long = 300L): QrScanResult? {
        val now = System.currentTimeMillis()
        if (now - lastScanMs < minIntervalMs) return null
        lastScanMs = now

        val plane = image.planes.firstOrNull() ?: return null
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val buffer = plane.buffer.duplicate()
        val data = ByteArray(buffer.remaining())
        buffer.get(data)

        // Focus crop in center 75% for faster, cleaner recognition
        val cropW = (width * 0.75f).toInt().coerceAtLeast(16)
        val cropH = (height * 0.75f).toInt().coerceAtLeast(16)
        val left = ((width - cropW) / 2).coerceAtLeast(0)
        val top = ((height - cropH) / 2).coerceAtLeast(0)

        return try {
            val source = PlanarYUVLuminanceSource(
                data,
                rowStride,
                height,
                left,
                top,
                cropW,
                cropH,
                false
            )
            val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
            val raw = reader.decodeWithState(binaryBitmap)
            val text = raw.text?.trim().orEmpty()
            if (text.isNotEmpty()) {
                QrScanResult(
                    text = text,
                    formatLabel = raw.barcodeFormat.name.replace('_', ' '),
                    detectedAtMs = now
                )
            } else null
        } catch (_: Exception) {
            null
        } finally {
            reader.reset()
        }
    }
}
