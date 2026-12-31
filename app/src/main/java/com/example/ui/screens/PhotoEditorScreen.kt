package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Filter
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.media.CropAspect
import com.example.media.EditorFilter
import com.example.media.PhotoEditParams
import com.example.media.PhotoEditorEngine
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.ProAmber
import com.example.ui.theme.TitaniumBorder
import com.example.ui.theme.TitaniumSurface
import com.example.ui.theme.TitaniumTextSecondary
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun PhotoEditorScreen(
    photoUri: Uri,
    viewModel: CameraViewModel,
    onBack: () -> Unit,
    onSavedCopy: (Uri) -> Unit,
    onOpenAiEnhance: (Uri) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var originalBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var sourceExif by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var params by remember { mutableStateOf(PhotoEditParams()) }
    var activeTab by remember { mutableIntStateOf(0) } // 0: Adjust, 1: Crop/Rotate/Perspective, 2: Filters, 3: AI/Portrait
    var selectedAdjustKey by remember { mutableStateOf("Exposure") }
    var showCompareSlider by remember { mutableStateOf(false) }
    var compareSplit by remember { mutableFloatStateOf(0.5f) }
    var isSaving by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(photoUri) {
        originalBitmap = viewModel.mediaRepository.loadBitmap(photoUri, maxDim = 4096)
        sourceExif = viewModel.mediaRepository.readExifTagMap(photoUri)
        previewBitmap = originalBitmap
    }

    LaunchedEffect(originalBitmap, params) {
        val orig = originalBitmap ?: return@LaunchedEffect
        delay(60L)
        previewBitmap = PhotoEditorEngine.renderPreview(orig, params, maxPreviewDim = 1080)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("photo_editor_back")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text("Photo Editor", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { onOpenAiEnhance(photoUri) },
                    modifier = Modifier.testTag("photo_editor_open_ai_enhance")
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = "AI Photo Enhance",
                        tint = OpticalCyan
                    )
                }
                IconButton(onClick = { showCompareSlider = !showCompareSlider }) {
                    Icon(
                        Icons.Rounded.Compare,
                        contentDescription = "Compare before and after",
                        tint = if (showCompareSlider) ProAmber else Color.White
                    )
                }
                IconButton(onClick = { params = PhotoEditParams() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reset edits", tint = TitaniumTextSecondary)
                }
                Button(
                    onClick = {
                        val orig = originalBitmap ?: return@Button
                        if (isSaving) return@Button
                        scope.launch {
                            isSaving = true
                            val full = PhotoEditorEngine.renderFullExport(orig, params)
                            val savedUri = viewModel.mediaRepository.saveBitmapToGallery(
                                bitmap = full,
                                prefix = "DS_EDIT",
                                quality = 98,
                                exifAttributes = sourceExif
                            )
                            if (full !== orig) full.recycle()
                            isSaving = false
                            if (savedUri != null) {
                                statusText = "Edited copy saved (original preserved)"
                                onSavedCopy(savedUri)
                            } else {
                                statusText = "Failed to save edited copy"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = ObsidianBlack),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("photo_editor_save_button")
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ObsidianBlack)
                    } else {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Save Copy", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }
            }
        }

        if (statusText != null) {
            Text(
                text = statusText!!,
                style = MaterialTheme.typography.labelMedium,
                color = OpticalCyan,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 4.dp)
            )
        }

        // Canvas Preview + Before/After Split
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            val edited = previewBitmap
            val orig = originalBitmap
            if (edited == null || orig == null) {
                CircularProgressIndicator(color = ProAmber)
            } else if (!showCompareSlider) {
                Image(
                    bitmap = edited.asImageBitmap(),
                    contentDescription = "Edited photo preview",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                compareSplit = (change.position.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                            }
                        }
                ) {
                    Image(
                        bitmap = edited.asImageBitmap(),
                        contentDescription = "After",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                    ) {
                        // Left portion shows Original
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .weight(compareSplit)
                                    .fillMaxSize()
                                    .clipToBounds()
                            ) {
                                Image(
                                    bitmap = orig.asImageBitmap(),
                                    contentDescription = "Before",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                            }
                            Spacer(modifier = Modifier.weight((1f - compareSplit).coerceAtLeast(0.01f)))
                        }
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val x = size.width * compareSplit
                            drawLine(ProAmber, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.5.dp.toPx())
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(color = ObsidianBlack.copy(alpha = 0.7f), shape = RoundedCornerShape(6.dp)) {
                            Text("BEFORE", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(6.dp))
                        }
                        Surface(color = ObsidianBlack.copy(alpha = 0.7f), shape = RoundedCornerShape(6.dp)) {
                            Text("AFTER", style = MaterialTheme.typography.labelSmall, color = ProAmber, modifier = Modifier.padding(6.dp))
                        }
                    }
                }
            }
        }

        // Control Panel
        Surface(
            color = TitaniumSurface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                when (activeTab) {
                    0 -> {
                        val adjustMetrics = listOf(
                            "Exposure" to params.exposure,
                            "Brightness" to params.brightness,
                            "Contrast" to params.contrast,
                            "Saturation" to params.saturation,
                            "Highlights" to params.highlights,
                            "Shadows" to params.shadows,
                            "Sharpness" to params.sharpness,
                            "Temp" to params.temperature,
                            "Tint" to params.tint
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            adjustMetrics.forEach { (name, _) ->
                                val active = selectedAdjustKey == name
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) ProAmber else ObsidianBlack,
                                    modifier = Modifier.clickable { selectedAdjustKey = name }
                                ) {
                                    Text(
                                        text = name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (active) ObsidianBlack else Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        val currentVal = adjustMetrics.firstOrNull { it.first == selectedAdjustKey }?.second ?: 0f
                        val range = if (selectedAdjustKey == "Sharpness") 0f..1f else -1f..1f
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${(currentVal * 100).roundToInt()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = ProAmber,
                                modifier = Modifier.width(42.dp)
                            )
                            Slider(
                                value = currentVal,
                                onValueChange = { v ->
                                    params = when (selectedAdjustKey) {
                                        "Exposure" -> params.copy(exposure = v)
                                        "Brightness" -> params.copy(brightness = v)
                                        "Contrast" -> params.copy(contrast = v)
                                        "Saturation" -> params.copy(saturation = v)
                                        "Highlights" -> params.copy(highlights = v)
                                        "Shadows" -> params.copy(shadows = v)
                                        "Sharpness" -> params.copy(sharpness = v)
                                        "Temp" -> params.copy(temperature = v)
                                        else -> params.copy(tint = v)
                                    }
                                },
                                valueRange = range,
                                colors = SliderDefaults.colors(thumbColor = ProAmber, activeTrackColor = ProAmber),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    1 -> {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianBlack,
                                border = BorderStroke(1.dp, TitaniumBorder),
                                modifier = Modifier.clickable {
                                    params = params.copy(rotation90Count = (params.rotation90Count + 1) % 4)
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, tint = ProAmber, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Rotate 90°", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                            }
                            CropAspect.entries.forEach { aspect ->
                                val active = params.cropAspect == aspect
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) ProAmber else ObsidianBlack,
                                    modifier = Modifier.clickable {
                                        val rect = when (aspect) {
                                            CropAspect.FREE -> RectF(0f, 0f, 1f, 1f)
                                            CropAspect.SQUARE -> RectF(0.12f, 0.12f, 0.88f, 0.88f)
                                            CropAspect.FOUR_THREE -> RectF(0.05f, 0.1f, 0.95f, 0.9f)
                                            CropAspect.THREE_FOUR -> RectF(0.15f, 0.05f, 0.85f, 0.95f)
                                            CropAspect.SIXTEEN_NINE -> RectF(0f, 0.22f, 1f, 0.78f)
                                            CropAspect.NINE_SIXTEEN -> RectF(0.22f, 0f, 0.78f, 1f)
                                        }
                                        params = params.copy(cropAspect = aspect, cropRect = rect)
                                    }
                                ) {
                                    Text(
                                        text = aspect.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) ObsidianBlack else Color.White,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Straighten (${params.straightenDegrees.roundToInt()}°) & Perspective", style = MaterialTheme.typography.labelSmall, color = TitaniumTextSecondary)
                        Slider(
                            value = params.straightenDegrees,
                            onValueChange = { params = params.copy(straightenDegrees = it) },
                            valueRange = -30f..30f,
                            colors = SliderDefaults.colors(thumbColor = ProAmber, activeTrackColor = ProAmber)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Keystone H", style = MaterialTheme.typography.labelSmall, color = TitaniumTextSecondary)
                                Slider(
                                    value = params.perspectiveH,
                                    onValueChange = { params = params.copy(perspectiveH = it) },
                                    valueRange = -0.25f..0.25f,
                                    colors = SliderDefaults.colors(thumbColor = OpticalCyan, activeTrackColor = OpticalCyan)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Keystone V", style = MaterialTheme.typography.labelSmall, color = TitaniumTextSecondary)
                                Slider(
                                    value = params.perspectiveV,
                                    onValueChange = { params = params.copy(perspectiveV = it) },
                                    valueRange = -0.25f..0.25f,
                                    colors = SliderDefaults.colors(thumbColor = OpticalCyan, activeTrackColor = OpticalCyan)
                                )
                            }
                        }
                    }

                    2 -> {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            EditorFilter.entries.forEach { f ->
                                val active = params.filter == f
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (active) ProAmber else ObsidianBlack,
                                    border = BorderStroke(1.dp, if (active) ProAmber else TitaniumBorder),
                                    modifier = Modifier.clickable { params = params.copy(filter = f) }
                                ) {
                                    Text(
                                        text = f.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (active) ObsidianBlack else Color.White,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }

                    3 -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (params.aiEnhanced) ProAmber else ObsidianBlack,
                                border = BorderStroke(1.dp, ProAmber),
                                modifier = Modifier.clickable { params = params.copy(aiEnhanced = !params.aiEnhanced) }
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = if (params.aiEnhanced) ObsidianBlack else ProAmber, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (params.aiEnhanced) "AI Master Active" else "Enable AI Master",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (params.aiEnhanced) ObsidianBlack else ProAmber
                                    )
                                }
                            }
                            Text(
                                text = "Portrait Blur ${(params.portraitBlur * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpticalCyan
                            )
                        }
                        Slider(
                            value = params.portraitBlur,
                            onValueChange = { params = params.copy(portraitBlur = it) },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(thumbColor = OpticalCyan, activeTrackColor = OpticalCyan)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Bottom Tool Tabs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    val toolTabs = listOf(
                        Triple(0, "Adjust", Icons.Rounded.Tune),
                        Triple(1, "Crop & Geo", Icons.Rounded.Crop),
                        Triple(2, "Filters", Icons.Rounded.Filter),
                        Triple(3, "AI & Bokeh", Icons.Rounded.AutoAwesome)
                    )
                    toolTabs.forEach { (idx, label, icon) ->
                        val active = activeTab == idx
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clickable { activeTab = idx }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(icon, contentDescription = label, tint = if (active) ProAmber else TitaniumTextSecondary)
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) ProAmber else TitaniumTextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}
