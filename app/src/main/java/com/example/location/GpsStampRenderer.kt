package com.example.location

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.example.data.GpsStampSettings
import kotlin.math.max
import kotlin.math.min

/**
 * Burns the exact GPS Map Camera glass card stamp, timestamp-only badge,
 * or custom shop/studio/inspection watermark directly into captured Bitmap pixels.
 */
object GpsStampRenderer {

    fun applyOverlaysToBitmap(
        source: Bitmap,
        gpsSettings: GpsStampSettings,
        telemetry: GpsTelemetrySnapshot,
        mapTile: Bitmap?,
        customWatermarkEnabled: Boolean,
        customWatermarkText: String,
        showFreeAppWatermark: Boolean
    ): Bitmap {
        val needsGps = gpsSettings.enabled
        val needsCustomWm = customWatermarkEnabled && customWatermarkText.isNotBlank()
        if (!needsGps && !needsCustomWm) return source

        val result = if (source.isMutable) source else source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        val w = result.width.toFloat()
        val h = result.height.toFloat()
        val minDim = min(w, h)

        if (needsCustomWm) {
            drawCustomWatermark(canvas, w, h, minDim, customWatermarkText.trim())
        }

        if (needsGps) {
            if (gpsSettings.timestampOnlyMode) {
                drawTimestampOnlyBadge(
                    canvas = canvas,
                    w = w,
                    h = h,
                    minDim = minDim,
                    telemetry = telemetry,
                    showFreeBadge = showFreeAppWatermark
                )
            } else {
                drawGpsMapGlassCard(
                    canvas = canvas,
                    w = w,
                    h = h,
                    minDim = minDim,
                    settings = gpsSettings,
                    telemetry = telemetry,
                    mapTile = mapTile,
                    showFreeBadge = showFreeAppWatermark
                )
            }
        }

        return result
    }

    private fun drawCustomWatermark(
        canvas: Canvas,
        w: Float,
        h: Float,
        minDim: Float,
        text: String
    ) {
        val margin = minDim * 0.032f
        val textSize = (minDim * 0.032f).coerceIn(22f, 84f)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(textSize * 0.2f, 0f, 2f, Color.argb(190, 0, 0, 0))
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(135, 10, 12, 18)
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFB300")
        }

        val maxW = w * 0.72f
        val clipped = TextUtils.ellipsize(text, paint, maxW, TextUtils.TruncateAt.END).toString()
        val textW = paint.measureText(clipped)
        val padH = textSize * 0.6f
        val padV = textSize * 0.42f
        val barW = textSize * 0.16f
        val cardW = textW + padH * 2f + barW + textSize * 0.35f
        val cardH = textSize + padV * 2f

        val rect = RectF(margin, margin, margin + cardW, margin + cardH)
        canvas.drawRoundRect(rect, cardH * 0.28f, cardH * 0.28f, bgPaint)
        val barRect = RectF(rect.left + padH * 0.55f, rect.top + padV * 0.65f, rect.left + padH * 0.55f + barW, rect.bottom - padV * 0.65f)
        canvas.drawRoundRect(barRect, barW / 2f, barW / 2f, accentPaint)
        canvas.drawText(
            clipped,
            barRect.right + textSize * 0.35f,
            rect.centerY() + (textSize * 0.35f),
            paint
        )
    }

    private fun drawTimestampOnlyBadge(
        canvas: Canvas,
        w: Float,
        h: Float,
        minDim: Float,
        telemetry: GpsTelemetrySnapshot,
        showFreeBadge: Boolean
    ) {
        val margin = minDim * 0.032f
        val textSize = (minDim * 0.030f).coerceIn(22f, 78f)
        val ts = GpsTelemetryMath.formatGmtTimestamp(telemetry.updatedAtMs)
        val text = if (showFreeBadge) "$ts  •  DS Camera Pro" else ts

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setShadowLayer(4f, 0f, 2f, Color.argb(180, 0, 0, 0))
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(165, 9, 11, 16)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(75, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = (minDim * 0.002f).coerceAtLeast(1.5f)
        }
        val tw = paint.measureText(text)
        val padH = textSize * 0.65f
        val padV = textSize * 0.42f
        val cardW = tw + padH * 2f
        val cardH = textSize + padV * 2f
        val rect = RectF(w - margin - cardW, h - margin - cardH, w - margin, h - margin)
        canvas.drawRoundRect(rect, cardH * 0.3f, cardH * 0.3f, bgPaint)
        canvas.drawRoundRect(rect, cardH * 0.3f, cardH * 0.3f, borderPaint)
        canvas.drawText(text, rect.left + padH, rect.centerY() + textSize * 0.34f, paint)
    }

    private fun drawGpsMapGlassCard(
        canvas: Canvas,
        w: Float,
        h: Float,
        minDim: Float,
        settings: GpsStampSettings,
        telemetry: GpsTelemetrySnapshot,
        mapTile: Bitmap?,
        showFreeBadge: Boolean
    ) {
        val margin = minDim * 0.028f
        val cardW = w - margin * 2f
        val scale = (minDim / 1080f).coerceIn(0.65f, 3.6f)

        val pad = 20f * scale
        val corner = 24f * scale
        val mapSize = if (settings.showMap) 156f * scale else 0f
        val gap = if (settings.showMap) 18f * scale else 0f

        val titleSize = 27f * scale
        val bodySize = 20f * scale
        val smallSize = 18.5f * scale

        val rightLines = mutableListOf<Pair<String, TextPaint>>()
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = titleSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(232, 226, 232, 240)
            textSize = bodySize
        }
        val coordPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFB300")
            textSize = bodySize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val tsPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 203, 213, 225)
            textSize = smallSize
        }
        val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            textSize = smallSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        if (settings.showAddress) {
            rightLines.add(telemetry.cityStateCountry to titlePaint)
            val addrLine = if (telemetry.plusCode.isNotBlank()) {
                "${telemetry.plusCode}, ${telemetry.streetAddress}"
            } else {
                telemetry.streetAddress
            }
            rightLines.add(addrLine to bodyPaint)
        }
        if (settings.showLatLong) {
            rightLines.add(telemetry.latLongLine to coordPaint)
        }
        if (settings.showDateTime) {
            rightLines.add(GpsTelemetryMath.formatGmtTimestamp(telemetry.updatedAtMs) to tsPaint)
        }
        if (settings.showCustomNote && settings.customNoteText.isNotBlank()) {
            rightLines.add(settings.customNoteText.trim() to notePaint)
        }

        val textAreaH = rightLines.sumOf { (it.second.textSize * 1.32f).toDouble() }.toFloat()
        val topSectionH = max(mapSize, textAreaH).coerceAtLeast(if (settings.showMap) mapSize else 64f * scale)
        val sensorStripH = if (settings.showWeatherSensors) 84f * scale else 0f
        val dividerGap = if (settings.showWeatherSensors) 14f * scale else 0f
        val freeBadgeH = if (showFreeBadge) 24f * scale else 0f

        val cardH = pad * 2f + topSectionH + dividerGap + sensorStripH + freeBadgeH
        val cardRect = RectF(margin, h - margin - cardH, margin + cardW, h - margin)

        // Semi-transparent dark rounded glass background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(196, 11, 14, 22)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(72, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * scale
        }
        canvas.drawRoundRect(cardRect, corner, corner, bgPaint)
        canvas.drawRoundRect(cardRect, corner, corner, borderPaint)

        // Left: Square Satellite/Map thumbnail with red location pin
        if (settings.showMap) {
            val mapRect = RectF(
                cardRect.left + pad,
                cardRect.top + pad,
                cardRect.left + pad + mapSize,
                cardRect.top + pad + mapSize
            )
            drawMapThumbnail(canvas, mapRect, mapTile, scale)
        }

        // Right: Address / Plus Code / Lat-Long / Timestamp
        val textLeft = cardRect.left + pad + mapSize + gap
        val textMaxW = (cardRect.right - pad - textLeft).coerceAtLeast(80f)
        var cursorY = cardRect.top + pad + (topSectionH - textAreaH) / 2f
        rightLines.forEach { (rawText, paint) ->
            val clipped = TextUtils.ellipsize(rawText, paint, textMaxW, TextUtils.TruncateAt.END).toString()
            cursorY += paint.textSize * 1.05f
            canvas.drawText(clipped, textLeft, cursorY, paint)
            cursorY += paint.textSize * 0.27f
        }

        // Optional free-tier subtle badge (top-right corner of card)
        if (showFreeBadge) {
            val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(175, 255, 179, 0)
                textSize = 15.5f * scale
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val label = "DS Camera Pro"
            val bw = badgePaint.measureText(label)
            canvas.drawText(label, cardRect.right - pad - bw, cardRect.top + pad + 12f * scale, badgePaint)
        }

        // Bottom 2-row telemetry strip
        if (settings.showWeatherSensors) {
            val lineY = cardRect.top + pad + topSectionH + dividerGap * 0.45f
            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(55, 255, 255, 255)
                strokeWidth = 1.2f * scale
            }
            canvas.drawLine(cardRect.left + pad, lineY, cardRect.right - pad, lineY, divPaint)

            val metricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 19.5f * scale
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val colW = (cardW - pad * 2f) / 4f
            val row1Y = lineY + 34f * scale
            val row2Y = lineY + 72f * scale

            val row1 = listOf(
                Triple("🌡", telemetry.tempFormatted, "#FF9F43"),
                Triple("🧭", telemetry.compassFormatted, "#38BDF8"),
                Triple("💨", telemetry.windFormatted, "#A5F3FC"),
                Triple("🧲", telemetry.magneticFormatted, "#C084FC")
            )
            val row2 = listOf(
                Triple("💧", telemetry.humidityFormatted, "#60A5FA"),
                Triple("◔", telemetry.pressureFormatted, "#34D399"),
                Triple("▲", telemetry.altitudeFormatted, "#FFB300"),
                Triple("◎", telemetry.accuracyFormatted, "#F87171")
            )

            row1.forEachIndexed { idx, (icon, value, dotHex) ->
                drawTelemetryCell(canvas, cardRect.left + pad + idx * colW, row1Y, colW, icon, value, dotHex, metricPaint, scale)
            }
            row2.forEachIndexed { idx, (icon, value, dotHex) ->
                drawTelemetryCell(canvas, cardRect.left + pad + idx * colW, row2Y, colW, icon, value, dotHex, metricPaint, scale)
            }
        }
    }

    private fun drawTelemetryCell(
        canvas: Canvas,
        x: Float,
        baselineY: Float,
        colW: Float,
        glyph: String,
        value: String,
        accentHex: String,
        paint: TextPaint,
        scale: Float
    ) {
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(accentHex)
        }
        canvas.drawCircle(x + 6f * scale, baselineY - 6f * scale, 5f * scale, dotPaint)
        val clipped = TextUtils.ellipsize(value, paint, (colW - 22f * scale).coerceAtLeast(30f), TextUtils.TruncateAt.END).toString()
        canvas.drawText(clipped, x + 16f * scale, baselineY, paint)
    }

    private fun drawMapThumbnail(canvas: Canvas, rect: RectF, mapTile: Bitmap?, scale: Float) {
        val clipPath = Path().apply {
            addRoundRect(rect, 16f * scale, 16f * scale, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        if (mapTile != null && !mapTile.isRecycled) {
            val src = Rect(0, 0, mapTile.width, mapTile.height)
            canvas.drawBitmap(mapTile, src, rect, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            // Crisp dark satellite terrain fallback with subtle road grid
            val base = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B2A32") }
            canvas.drawRect(rect, base)
            val block = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#243A3A") }
            canvas.drawRect(rect.left + rect.width() * 0.08f, rect.top + rect.height() * 0.12f, rect.left + rect.width() * 0.44f, rect.top + rect.height() * 0.46f, block)
            canvas.drawRect(rect.left + rect.width() * 0.54f, rect.top + rect.height() * 0.52f, rect.right - rect.width() * 0.08f, rect.bottom - rect.height() * 0.12f, block)
            val road = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#475569")
                strokeWidth = 3f * scale
            }
            canvas.drawLine(rect.left, rect.centerY() - 10f * scale, rect.right, rect.centerY() + 18f * scale, road)
            canvas.drawLine(rect.centerX() - 16f * scale, rect.top, rect.centerX() + 12f * scale, rect.bottom, road)
            val mainRoad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#CBD5E1")
                strokeWidth = 4.2f * scale
            }
            canvas.drawLine(rect.left, rect.bottom * 0.92f, rect.right, rect.top + rect.height() * 0.25f, mainRoad)
        }

        // Red location pin marker centered on the thumbnail
        val cx = rect.centerX()
        val cy = rect.centerY()
        val pinR = 13f * scale
        val pinPath = Path().apply {
            moveTo(cx, cy + pinR * 1.15f)
            quadTo(cx - pinR * 1.25f, cy - pinR * 0.1f, cx - pinR, cy - pinR * 0.75f)
            arcTo(RectF(cx - pinR, cy - pinR * 1.75f, cx + pinR, cy + pinR * 0.25f), 180f, 180f, false)
            quadTo(cx + pinR * 1.25f, cy - pinR * 0.1f, cx, cy + pinR * 1.15f)
            close()
        }
        val pinShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(120, 0, 0, 0) }
        canvas.drawOval(RectF(cx - 10f * scale, cy + pinR * 0.95f, cx + 10f * scale, cy + pinR * 1.35f), pinShadow)
        val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF4444") }
        canvas.drawPath(pinPath, pinPaint)
        val whiteDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawCircle(cx, cy - pinR * 0.75f, pinR * 0.42f, whiteDot)

        canvas.restore()

        // Border stroke around thumbnail
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2f * scale
        }
        canvas.drawRoundRect(rect, 16f * scale, 16f * scale, border)
    }
}
