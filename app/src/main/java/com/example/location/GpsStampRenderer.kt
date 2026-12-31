package com.example.location

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.example.data.GpsStampSettings
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Burns the GPS Map Camera frosted glass card stamp matching the user's exact reference layout:
 * - Soft translucent dark rounded glass card (no harsh border or divider)
 * - Left: Square satellite map thumbnail with bold red pin marker
 * - Right: Bold white City/State/Country + pin badge, 2-line wrapped short Plus Code & address,
 *          clean white Lat/Long, clean white dd/MM/yyyy hh:mma GMT+XXXX
 * - Bottom: Open 2-row 8-metric telemetry strip with crisp painted color vector icons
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
            color = Color.argb(128, 18, 20, 22)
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
        val barRect = RectF(
            rect.left + padH * 0.55f,
            rect.top + padV * 0.65f,
            rect.left + padH * 0.55f + barW,
            rect.bottom - padV * 0.65f
        )
        canvas.drawRoundRect(barRect, barW / 2f, barW / 2f, accentPaint)
        canvas.drawText(clipped, barRect.right + textSize * 0.35f, rect.centerY() + (textSize * 0.35f), paint)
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
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(4f, 0f, 1.5f, Color.argb(180, 0, 0, 0))
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(118, 22, 24, 22)
        }
        val tw = paint.measureText(text)
        val padH = textSize * 0.65f
        val padV = textSize * 0.42f
        val cardW = tw + padH * 2f
        val cardH = textSize + padV * 2f
        val rect = RectF(w - margin - cardW, h - margin - cardH, w - margin, h - margin)
        canvas.drawRoundRect(rect, cardH * 0.3f, cardH * 0.3f, bgPaint)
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
        // Scale proportionally to image width so card spans ~95% width crisply at any resolution
        val scale = (w / 1080f).coerceIn(0.45f, 4.5f)
        val marginX = 24f * scale
        val marginBottom = 26f * scale
        val cardW = w - marginX * 2f
        val padX = 26f * scale
        val padTop = 26f * scale
        val padBottom = 28f * scale
        val corner = 30f * scale

        val mapSize = if (settings.showMap) 252f * scale else 0f
        val gapMapText = if (settings.showMap) 26f * scale else 0f
        val textLeft = marginX + padX + mapSize + gapMapText
        val textMaxW = (marginX + cardW - padX - textLeft).coerceAtLeast(120f).toInt()

        val shadowColor = Color.argb(165, 0, 0, 0)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 27f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(3.5f * scale, 0f, 1.5f * scale, shadowColor)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(248, 255, 255, 255)
            textSize = 24.5f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            setShadowLayer(3f * scale, 0f, 1.2f * scale, shadowColor)
        }
        val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E0F2FE")
            textSize = 21f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(3f * scale, 0f, 1.2f * scale, shadowColor)
        }

        // Build wrapped address layout (up to 2 crisp lines matching the reference image)
        val addressText = if (settings.showAddress) {
            val shortCode = telemetry.shortPlusCodeDisplay
            if (shortCode.isNotBlank() && !telemetry.streetAddress.contains(shortCode)) {
                "$shortCode, ${telemetry.streetAddress}"
            } else {
                telemetry.streetAddress
            }
        } else ""

        val addrLayout = if (settings.showAddress && addressText.isNotBlank()) {
            StaticLayout.Builder
                .obtain(addressText, 0, addressText.length, bodyPaint, textMaxW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f * scale, 1.08f)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        } else null

        // Calculate exact top text stack height
        var textStackH = 0f
        if (settings.showAddress) textStackH += 36f * scale + 10f * scale
        if (addrLayout != null) textStackH += addrLayout.height.toFloat() + 14f * scale
        if (settings.showLatLong) textStackH += 32f * scale + 12f * scale
        if (settings.showDateTime) textStackH += 30f * scale
        if (settings.showCustomNote && settings.customNoteText.isNotBlank()) textStackH += 32f * scale

        val topSectionH = max(mapSize, textStackH)
        val gapToSensors = if (settings.showWeatherSensors) 34f * scale else 0f
        val sensorRowsH = if (settings.showWeatherSensors) 118f * scale else 0f
        val cardH = padTop + topSectionH + gapToSensors + sensorRowsH + padBottom

        val cardRect = RectF(marginX, h - marginBottom - cardH, marginX + cardW, h - marginBottom)

        // Soft translucent dark glass card (no harsh outline or divider!)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(114, 24, 26, 23)
        }
        canvas.drawRoundRect(cardRect, corner, corner, bgPaint)

        // Left: Square Satellite/Map thumbnail with bold red pin marker
        if (settings.showMap) {
            val mapTop = cardRect.top + padTop + (topSectionH - mapSize) / 2f
            val mapRect = RectF(
                cardRect.left + padX,
                mapTop,
                cardRect.left + padX + mapSize,
                mapTop + mapSize
            )
            drawMapThumbnail(canvas, mapRect, mapTile, scale)
        }

        // Right: Crisp white text details
        var cursorY = cardRect.top + padTop + (topSectionH - textStackH).coerceAtLeast(0f) / 2f
        if (settings.showAddress) {
            val badgeSpace = 44f * scale
            val cityMaxW = (textMaxW - badgeSpace).coerceAtLeast(80f)
            val cityClipped = TextUtils.ellipsize(
                telemetry.cityStateCountry,
                titlePaint,
                cityMaxW,
                TextUtils.TruncateAt.END
            ).toString()
            val baseline = cursorY + 26f * scale
            canvas.drawText(cityClipped, textLeft, baseline, titlePaint)
            val cityW = titlePaint.measureText(cityClipped)
            drawMiniMapsBadge(canvas, textLeft + cityW + 22f * scale, baseline - 10f * scale, 15f * scale)
            cursorY += 36f * scale + 10f * scale
        }
        if (addrLayout != null) {
            canvas.save()
            canvas.translate(textLeft, cursorY)
            addrLayout.draw(canvas)
            canvas.restore()
            cursorY += addrLayout.height.toFloat() + 14f * scale
        }
        if (settings.showLatLong) {
            val baseline = cursorY + 24f * scale
            canvas.drawText(telemetry.latLongLine, textLeft, baseline, bodyPaint)
            cursorY += 32f * scale + 12f * scale
        }
        if (settings.showDateTime) {
            val baseline = cursorY + 23f * scale
            canvas.drawText(GpsTelemetryMath.formatGmtTimestamp(telemetry.updatedAtMs), textLeft, baseline, bodyPaint)
            cursorY += 30f * scale
        }
        if (settings.showCustomNote && settings.customNoteText.isNotBlank()) {
            val baseline = cursorY + 24f * scale
            val clippedNote = TextUtils.ellipsize(
                settings.customNoteText.trim(),
                notePaint,
                textMaxW.toFloat(),
                TextUtils.TruncateAt.END
            ).toString()
            canvas.drawText(clippedNote, textLeft, baseline, notePaint)
        }

        // Bottom 2-row telemetry strip with 8 crisp color vector icons
        if (settings.showWeatherSensors) {
            val row1CenterY = cardRect.top + padTop + topSectionH + gapToSensors + 16f * scale
            val row2CenterY = row1CenterY + 68f * scale
            val usableW = cardW - padX * 2f
            val colW = usableW / 4f
            val iconR = 16f * scale

            val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 23f * scale
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                setShadowLayer(3f * scale, 0f, 1.2f * scale, shadowColor)
            }

            val row1Values = listOf(
                telemetry.tempFormatted,
                telemetry.compassFormatted,
                telemetry.windFormatted,
                telemetry.magneticFormatted
            )
            val row2Values = listOf(
                telemetry.humidityFormatted,
                telemetry.pressureFormatted,
                telemetry.altitudeFormatted,
                telemetry.accuracyFormatted
            )

            row1Values.forEachIndexed { col, text ->
                val cx = cardRect.left + padX + col * colW + iconR + 4f * scale
                when (col) {
                    0 -> drawSunIcon(canvas, cx, row1CenterY, iconR)
                    1 -> drawCompassIcon(canvas, cx, row1CenterY, iconR)
                    2 -> drawWindIcon(canvas, cx, row1CenterY, iconR)
                    3 -> drawMagnetIcon(canvas, cx, row1CenterY, iconR)
                }
                val textX = cx + iconR + 14f * scale
                val clipped = TextUtils.ellipsize(text, valuePaint, (colW - iconR * 2f - 22f * scale).coerceAtLeast(32f), TextUtils.TruncateAt.END).toString()
                canvas.drawText(clipped, textX, row1CenterY + 8f * scale, valuePaint)
            }

            row2Values.forEachIndexed { col, text ->
                val cx = cardRect.left + padX + col * colW + iconR + 4f * scale
                when (col) {
                    0 -> drawDropletIcon(canvas, cx, row2CenterY, iconR)
                    1 -> drawPressureHeartIcon(canvas, cx, row2CenterY, iconR)
                    2 -> drawSatelliteIcon(canvas, cx, row2CenterY, iconR)
                    3 -> drawTargetIcon(canvas, cx, row2CenterY, iconR)
                }
                val textX = cx + iconR + 14f * scale
                val clipped = TextUtils.ellipsize(text, valuePaint, (colW - iconR * 2f - 22f * scale).coerceAtLeast(32f), TextUtils.TruncateAt.END).toString()
                canvas.drawText(clipped, textX, row2CenterY + 8f * scale, valuePaint)
            }
        }

        // Subtle watermark label only for Free users (hidden for Trial / Pro / Reward unlock)
        if (showFreeBadge) {
            val wmPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(170, 255, 255, 255)
                textSize = 15f * scale
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val label = "DS Camera Pro"
            val lw = wmPaint.measureText(label)
            canvas.drawText(label, cardRect.right - padX - lw, cardRect.bottom - 9f * scale, wmPaint)
        }
    }

    private fun drawMapThumbnail(canvas: Canvas, rect: RectF, mapTile: Bitmap?, scale: Float) {
        val clipPath = Path().apply {
            addRoundRect(rect, 8f * scale, 8f * scale, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        if (mapTile != null && !mapTile.isRecycled) {
            val src = Rect(0, 0, mapTile.width, mapTile.height)
            canvas.drawBitmap(mapTile, src, rect, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            // Crisp dark satellite terrain fallback (trees, rooftops, roads)
            canvas.drawRect(rect, Paint().apply { color = Color.parseColor("#334139") })
            val pTree = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#243129") }
            canvas.drawCircle(rect.left + rect.width() * 0.2f, rect.top + rect.height() * 0.2f, rect.width() * 0.22f, pTree)
            canvas.drawCircle(rect.right - rect.width() * 0.16f, rect.bottom - rect.height() * 0.22f, rect.width() * 0.25f, pTree)
            canvas.drawCircle(rect.left + rect.width() * 0.25f, rect.bottom - rect.height() * 0.18f, rect.width() * 0.18f, pTree)

            val pBlock = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#6B7268") }
            canvas.drawRect(rect.left + rect.width() * 0.48f, rect.top + rect.height() * 0.28f, rect.left + rect.width() * 0.72f, rect.top + rect.height() * 0.48f, pBlock)
            canvas.drawRect(rect.left + rect.width() * 0.18f, rect.top + rect.height() * 0.48f, rect.left + rect.width() * 0.36f, rect.top + rect.height() * 0.72f, pBlock)

            val pRoad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#9CA397")
                strokeWidth = 9f * scale
            }
            canvas.drawLine(rect.left + rect.width() * 0.08f, rect.bottom, rect.right - rect.width() * 0.12f, rect.top, pRoad)
            val pCross = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#878F83")
                strokeWidth = 6f * scale
            }
            canvas.drawLine(rect.left, rect.top + rect.height() * 0.56f, rect.right, rect.top + rect.height() * 0.78f, pCross)
        }

        // Bold Red Map Pin centered on thumbnail
        val cx = rect.centerX()
        val cy = rect.centerY() - 8f * scale
        val pinR = 29f * scale
        val tipY = cy + pinR * 1.95f
        val pinPath = Path().apply {
            moveTo(cx, tipY)
            cubicTo(cx - pinR * 0.28f, cy + pinR * 1.1f, cx - pinR * 1.1f, cy + pinR * 0.45f, cx - pinR, cy)
            arcTo(RectF(cx - pinR, cy - pinR, cx + pinR, cy + pinR), 180f, 180f, false)
            cubicTo(cx + pinR * 1.1f, cy + pinR * 0.45f, cx + pinR * 0.28f, cy + pinR * 1.1f, cx, tipY)
            close()
        }
        canvas.drawOval(RectF(cx - 14f * scale, tipY - 5f * scale, cx + 14f * scale, tipY + 6f * scale), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(120, 0, 0, 0) })
        canvas.drawPath(pinPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E53935") })
        canvas.drawCircle(cx, cy, pinR * 0.36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8E1C1A") })

        canvas.restore()
    }

    private fun drawMiniMapsBadge(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val pin = Path().apply {
            moveTo(cx, cy + r * 1.0f)
            cubicTo(cx - r * 0.35f, cy + r * 0.35f, cx - r * 0.9f, cy, cx - r * 0.78f, cy - r * 0.3f)
            arcTo(RectF(cx - r * 0.78f, cy - r * 1.08f, cx + r * 0.78f, cy + r * 0.48f), 180f, 180f, false)
            cubicTo(cx + r * 0.9f, cy, cx + r * 0.35f, cy + r * 0.35f, cx, cy + r * 1.0f)
            close()
        }
        canvas.drawPath(pin, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#34A853") })
        val topHalf = RectF(cx - r * 0.85f, cy - r * 1.1f, cx + r * 0.85f, cy - r * 0.1f)
        canvas.save()
        canvas.clipPath(pin)
        canvas.drawRect(topHalf, Paint().apply { color = Color.parseColor("#EA4335") })
        canvas.drawRect(RectF(cx - r, cy - r * 0.1f, cx + r * 0.1f, cy + r * 0.5f), Paint().apply { color = Color.parseColor("#FBBC04") })
        canvas.drawRect(RectF(cx, cy - r * 0.6f, cx + r, cy + r * 0.15f), Paint().apply { color = Color.parseColor("#4285F4") })
        canvas.restore()
        canvas.drawCircle(cx, cy - r * 0.3f, r * 0.30f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
    }

    private fun drawSunIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFC107") }
        canvas.drawCircle(cx, cy, r * 0.48f, paint)
        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFB300")
            strokeWidth = r * 0.16f
            strokeCap = Paint.Cap.ROUND
        }
        for (i in 0 until 8) {
            val a = i * Math.PI / 4.0
            canvas.drawLine(
                cx + (cos(a) * r * 0.66f).toFloat(),
                cy + (sin(a) * r * 0.66f).toFloat(),
                cx + (cos(a) * r * 0.96f).toFloat(),
                cy + (sin(a) * r * 0.96f).toFloat(),
                rayPaint
            )
        }
    }

    private fun drawCompassIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        canvas.drawCircle(cx, cy, r * 0.92f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E67E22") })
        canvas.drawCircle(cx, cy, r * 0.72f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDEBD0") })
        val redNeedle = Path().apply {
            moveTo(cx + r * 0.38f, cy - r * 0.38f)
            lineTo(cx - r * 0.12f, cy - r * 0.12f)
            lineTo(cx + r * 0.12f, cy + r * 0.12f)
            close()
        }
        val grayNeedle = Path().apply {
            moveTo(cx - r * 0.38f, cy + r * 0.38f)
            lineTo(cx - r * 0.12f, cy - r * 0.12f)
            lineTo(cx + r * 0.12f, cy + r * 0.12f)
            close()
        }
        canvas.drawPath(redNeedle, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E53935") })
        canvas.drawPath(grayNeedle, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#64748B") })
    }

    private fun drawWindIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val cloud = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E0E7FF") }
        canvas.drawCircle(cx - r * 0.25f, cy - r * 0.12f, r * 0.42f, cloud)
        canvas.drawCircle(cx + r * 0.2f, cy - r * 0.22f, r * 0.35f, cloud)
        canvas.drawRoundRect(RectF(cx - r * 0.6f, cy - r * 0.1f, cx + r * 0.55f, cy + r * 0.34f), r * 0.2f, r * 0.2f, cloud)
        val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#93C5FD")
            strokeWidth = r * 0.16f
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        canvas.drawLine(cx - r * 0.6f, cy + r * 0.56f, cx + r * 0.58f, cy + r * 0.56f, lineP)
        canvas.drawLine(cx - r * 0.45f, cy + r * 0.8f, cx + r * 0.3f, cy + r * 0.8f, lineP)
    }

    private fun drawMagnetIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val red = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EC407A")
            style = Paint.Style.STROKE
            strokeWidth = r * 0.42f
        }
        canvas.drawArc(RectF(cx - r * 0.6f, cy - r * 0.62f, cx + r * 0.6f, cy + r * 0.62f), 180f, 180f, false, red)
        val leftBar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EC407A") }
        canvas.drawRect(cx - r * 0.81f, cy - r * 0.02f, cx - r * 0.39f, cy + r * 0.5f, leftBar)
        canvas.drawRect(cx + r * 0.39f, cy - r * 0.02f, cx + r * 0.81f, cy + r * 0.5f, leftBar)
        val tip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E2E8F0") }
        canvas.drawRect(cx - r * 0.81f, cy + r * 0.46f, cx - r * 0.39f, cy + r * 0.78f, tip)
        canvas.drawRect(cx + r * 0.39f, cy + r * 0.46f, cx + r * 0.81f, cy + r * 0.78f, tip)
    }

    private fun drawDropletIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val path = Path().apply {
            moveTo(cx, cy - r * 0.92f)
            cubicTo(cx + r * 0.9f, cy - r * 0.05f, cx + r * 0.82f, cy + r * 0.88f, cx, cy + r * 0.92f)
            cubicTo(cx - r * 0.82f, cy + r * 0.88f, cx - r * 0.9f, cy - r * 0.05f, cx, cy - r * 0.92f)
            close()
        }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#38BDF8") })
        canvas.drawCircle(cx - r * 0.22f, cy + r * 0.25f, r * 0.16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(130, 255, 255, 255) })
    }

    private fun drawPressureHeartIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val heart = Path().apply {
            moveTo(cx, cy + r * 0.88f)
            cubicTo(cx - r * 1.15f, cy + r * 0.15f, cx - r * 1.0f, cy - r * 0.88f, cx, cy - r * 0.32f)
            cubicTo(cx + r * 1.0f, cy - r * 0.88f, cx + r * 1.15f, cy + r * 0.15f, cx, cy + r * 0.88f)
            close()
        }
        canvas.drawPath(heart, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F43F5E") })
    }

    private fun drawSatelliteIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val dish = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E2E8F0") }
        canvas.drawArc(RectF(cx - r * 0.72f, cy - r * 0.72f, cx + r * 0.52f, cy + r * 0.52f), 45f, 180f, true, dish)
        val arm = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = r * 0.18f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(cx - r * 0.1f, cy - r * 0.1f, cx + r * 0.5f, cy - r * 0.5f, arm)
        canvas.drawLine(cx - r * 0.22f, cy + r * 0.35f, cx - r * 0.5f, cy + r * 0.85f, arm)
        canvas.drawLine(cx + r * 0.02f, cy + r * 0.35f, cx + r * 0.25f, cy + r * 0.85f, arm)
    }

    private fun drawTargetIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        canvas.drawCircle(cx, cy, r * 0.90f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF4444") })
        canvas.drawCircle(cx, cy, r * 0.60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        canvas.drawCircle(cx, cy, r * 0.30f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF4444") })
        val dart = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            strokeWidth = r * 0.18f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(cx, cy, cx + r * 0.85f, cy - r * 0.85f, dart)
    }
}
