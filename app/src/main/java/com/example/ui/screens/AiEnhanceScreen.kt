package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.ai.AiEnhancementConfig
import com.example.ai.AiEnhancementMode
import com.example.ai.AiIntensityPreset
import com.example.ai.ComputationalPhotoEngine
import com.example.ai.LocalFallbackCloudAiAdvisor
import com.example.ai.SceneAiAnalysis
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.ProAmber
import com.example.ui.theme.RecordCrimson
import com.example.ui.theme.TitaniumBorder
import com.example.ui.theme.TitaniumSurface
import com.example.ui.theme.TitaniumTextSecondary
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun AiEnhanceScreen(
    initialPhotoUri: Uri?,
    viewModel: CameraViewModel,
    onBack: () -> Unit,
    onSavedEnhanced: (Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val advisor = remember { LocalFallbackCloudAiAdvisor() }
    val backendStatus = remember { advisor.getBackendStatus() }

    var selectedUri by remember { mutableStateOf(initialPhotoUri) }
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var enhancedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var savedCopyUri by remember { mutableStateOf<Uri?>(null) }
    var sourceExif by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var config by remember { mutableStateOf(AiEnhancementConfig()) }
    var splitCompareEnabled by remember { mutableStateOf(true) }
    var compareSplit by remember { mutableFloatStateOf(0.5f) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var isProcessing by remember { mutableStateOf(false) }
    var processingProgress by remember { mutableFloatStateOf(0f) }
    var processingTimeMs by remember { mutableStateOf<Long?>(null) }
    var analysis by remember { mutableStateOf<SceneAiAnalysis?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedUri = uri
            enhancedBitmap = null
            savedCopyUri = null
            analysis = null
            processingTimeMs = null
            zoomScale = 1f
            panOffset = Offset.Zero
            statusText = null
        }
    }

    LaunchedEffect(selectedUri) {
        val uri = selectedUri ?: return@LaunchedEffect
        isProcessing = true
        processingProgress = 0.25f
        sourceBitmap = viewModel.mediaRepository.loadBitmap(uri, maxDim = 4096)
        sourceExif = viewModel.mediaRepository.readExifTagMap(uri)
        enhancedBitmap = null
        savedCopyUri = null
        processingTimeMs = null
        zoomScale = 1f
        panOffset = Offset.Zero
        isProcessing = false
        processingProgress = 0f
    }

    fun runEnhancement() {
        val src = sourceBitmap ?: return
        if (isProcessing) return
        scope.launch {
            isProcessing = true
            processingProgress = 0.05f
            savedCopyUri = null
            val out = ComputationalPhotoEngine.enhanceBitmap(
                source = src,
                config = config,
                onProgress = { p -> processingProgress = p }
            )
            enhancedBitmap = out
            processingTimeMs = ComputationalPhotoEngine.lastPipelineReport.processingTimeMs
            splitCompareEnabled = true
            isProcessing = false
            processingProgress = 1f
            statusText = "${config.mode.title} (${config.intensityPreset.label}) applied in ${processingTimeMs}ms"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("ai_studio_back")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("AI Photo Enhancement", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = EmeraldActive, modifier = Modifier.size(12.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = backendStatus.activeEngineName,
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldActive
                    )
                }
            }
            IconButton(
                onClick = {
                    pickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.testTag("ai_studio_pick_photo")
            ) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Pick photo", tint = ProAmber)
            }
        }

        // Resolution & Before/After Metadata Strip
        val src = sourceBitmap
        val enh = enhancedBitmap
        if (src != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val srcMp = String.format(Locale.US, "%.1fMP", (src.width.toLong() * src.height.toLong()) / 1_000_000f)
                Text(
                    text = "Original: ${src.width}×${src.height} ($srcMp)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TitaniumTextSecondary
                )
                if (enh != null) {
                    val enhMp = String.format(Locale.US, "%.1fMP", (enh.width.toLong() * enh.height.toLong()) / 1_000_000f)
                    Text(
                        text = "Enhanced: ${enh.width}×${enh.height} ($enhMp)",
                        style = MaterialTheme.typography.labelSmall,
                        color = ProAmber
                    )
                }
            }
        }

        // Photo Viewport with Synchronized Pinch-Zoom & Draggable Before/After Split Slider
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(TitaniumSurface)
                .onSizeChanged { viewportSize = it }
                .pointerInput(src != null) {
                    if (src != null) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (zoomScale * zoom).coerceIn(1f, 5f)
                            zoomScale = nextScale
                            panOffset = if (nextScale > 1.02f) panOffset + pan else Offset.Zero
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (src == null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = ProAmber, modifier = Modifier.size(54.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Select a Photo for AI Enhancement", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = backendStatus.modelNotice,
                        style = MaterialTheme.typography.labelSmall,
                        color = TitaniumTextSecondary
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = {
                            pickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = ObsidianBlack)
                    ) {
                        Text("Choose Photo")
                    }
                }
            } else if (enh == null || !splitCompareEnabled) {
                val activeBmp = enh ?: src
                Image(
                    bitmap = activeBmp.asImageBitmap(),
                    contentDescription = if (enh != null) "Enhanced photo preview" else "Original photo preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = zoomScale,
                            scaleY = zoomScale,
                            translationX = panOffset.x,
                            translationY = panOffset.y
                        )
                )
            } else {
                // Synchronized Split Comparison: AFTER full base + BEFORE clipped cleanly to [0 .. compareSplit]
                Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
                    Image(
                        bitmap = enh.asImageBitmap(),
                        contentDescription = "After AI enhancement",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = zoomScale,
                                scaleY = zoomScale,
                                translationX = panOffset.x,
                                translationY = panOffset.y
                            )
                    )

                    val beforeClipShape = remember(compareSplit) {
                        GenericShape { size, _ ->
                            moveTo(0f, 0f)
                            lineTo(size.width * compareSplit, 0f)
                            lineTo(size.width * compareSplit, size.height)
                            lineTo(0f, size.height)
                            close()
                        }
                    }

                    Image(
                        bitmap = src.asImageBitmap(),
                        contentDescription = "Before AI enhancement",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(beforeClipShape)
                            .graphicsLayer(
                                scaleX = zoomScale,
                                scaleY = zoomScale,
                                translationX = panOffset.x,
                                translationY = panOffset.y
                            )
                    )

                    // Vertical Divider Line
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val x = size.width * compareSplit
                        drawLine(
                            color = ProAmber,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 2.5.dp.toPx()
                        )
                        drawCircle(
                            color = ProAmber,
                            radius = 14.dp.toPx(),
                            center = Offset(x, size.height * 0.5f)
                        )
                    }

                    // Invisible wide drag target centered on divider for smooth dragging without fighting pinch-zoom
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(viewportSize) {
                                detectHorizontalDragGestures { change, _ ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val x = change.position.x
                                    if (kotlin.math.abs(x - w * compareSplit) < 110f || change.pressed) {
                                        change.consume()
                                        compareSplit = (x / w).coerceIn(0.05f, 0.95f)
                                    }
                                }
                            }
                    )

                    // BEFORE / AFTER Labels
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(color = ObsidianBlack.copy(alpha = 0.78f), shape = RoundedCornerShape(8.dp)) {
                            Text("BEFORE", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                        Surface(color = ObsidianBlack.copy(alpha = 0.78f), shape = RoundedCornerShape(8.dp)) {
                            Text("AFTER", style = MaterialTheme.typography.labelSmall, color = ProAmber, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    }
                }
            }

            // Top-right Split Toggle & Zoom Reset Chips
            if (src != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (zoomScale > 1.05f) {
                        Surface(
                            color = ObsidianBlack.copy(alpha = 0.80f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.clickable {
                                zoomScale = 1f
                                panOffset = Offset.Zero
                            }
                        ) {
                            Text(
                                text = "${String.format(Locale.US, "%.1f×", zoomScale)} Reset",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpticalCyan,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                    if (enh != null) {
                        Surface(
                            color = ObsidianBlack.copy(alpha = 0.80f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clickable { splitCompareEnabled = !splitCompareEnabled }
                                .testTag("ai_studio_split_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Compare, contentDescription = null, tint = ProAmber, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (splitCompareEnabled) "Split View" else "Full After",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ProAmber
                                )
                            }
                        }
                    }
                }
            }

            if (isProcessing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianBlack.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        CircularProgressIndicator(color = ProAmber)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Running ${config.mode.title}… ${(processingProgress * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { processingProgress.coerceIn(0f, 1f) },
                            color = ProAmber,
                            trackColor = TitaniumBorder,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Scene Advisor Note
        if (analysis != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TitaniumSurface,
                border = BorderStroke(1.dp, OpticalCyan.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 3.dp)
            ) {
                Column(modifier = Modifier.padding(9.dp)) {
                    Text(analysis!!.sceneSummary, style = MaterialTheme.typography.bodySmall, color = Color.White)
                    Text(analysis!!.exposureNote, style = MaterialTheme.typography.labelSmall, color = OpticalCyan)
                    analysis!!.notice?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = TitaniumTextSecondary)
                    }
                }
            }
        }

        if (statusText != null) {
            Text(
                text = statusText!!,
                style = MaterialTheme.typography.labelSmall,
                color = EmeraldActive,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(vertical = 2.dp)
            )
        }

        // Controls Panel
        Surface(
            color = TitaniumSurface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 10 AI Enhancement Modes
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiEnhancementMode.entries.forEach { mode ->
                        val active = config.mode == mode
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) ProAmber else ObsidianBlack,
                            border = BorderStroke(1.dp, if (active) ProAmber else TitaniumBorder),
                            modifier = Modifier
                                .clickable { config = config.copy(mode = mode) }
                                .testTag("ai_mode_${mode.name}")
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)) {
                                Text(
                                    text = mode.title,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) ObsidianBlack else Color.White
                                )
                                Text(
                                    text = mode.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) ObsidianBlack.copy(alpha = 0.78f) else TitaniumTextSecondary
                                )
                            }
                        }
                    }
                }

                // Intensity Presets (Low / Medium / High / Custom) + Natural Skin Protection
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AiIntensityPreset.entries.forEach { preset ->
                            val selected = config.intensityPreset == preset
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = if (selected) OpticalCyan else ObsidianBlack,
                                border = BorderStroke(1.dp, if (selected) OpticalCyan else TitaniumBorder),
                                modifier = Modifier
                                    .clickable {
                                        config = config.copy(
                                            intensityPreset = preset,
                                            intensity = preset.strength ?: config.intensity
                                        )
                                    }
                                    .testTag("ai_intensity_${preset.name}")
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (selected) ObsidianBlack else Color.White,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Natural Skin", style = MaterialTheme.typography.labelSmall, color = TitaniumTextSecondary)
                        Spacer(modifier = Modifier.width(4.dp))
                        Switch(
                            checked = config.preserveNaturalSkin,
                            onCheckedChange = { config = config.copy(preserveNaturalSkin = it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = ProAmber)
                        )
                    }
                }

                // Parameter Slider (Resolution Scale, Bokeh f-stop, or Custom Strength)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val isUpscale = config.mode == AiEnhancementMode.HD_ENHANCE || config.mode == AiEnhancementMode.ULTRA_HD_ENHANCE
                    val isPortrait = config.mode == AiEnhancementMode.PORTRAIT_ENHANCE
                    val effectiveStrength = config.intensityPreset.strength ?: config.intensity

                    Text(
                        text = when {
                            isUpscale -> "Scale ${String.format(Locale.US, "%.1f×", config.superResScale)}"
                            isPortrait -> "Bokeh f/${String.format(Locale.US, "%.1f", config.portraitBlurFStop)}"
                            else -> "Strength ${(effectiveStrength * 100).roundToInt()}%"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = ProAmber,
                        modifier = Modifier.width(102.dp)
                    )

                    when {
                        isUpscale -> Slider(
                            value = config.superResScale,
                            onValueChange = { config = config.copy(superResScale = it) },
                            valueRange = 1.25f..2.0f,
                            colors = SliderDefaults.colors(thumbColor = ProAmber, activeTrackColor = ProAmber),
                            modifier = Modifier.weight(1f)
                        )
                        isPortrait -> Slider(
                            value = config.portraitBlurFStop,
                            onValueChange = { config = config.copy(portraitBlurFStop = it) },
                            valueRange = 1.4f..16f,
                            colors = SliderDefaults.colors(thumbColor = ProAmber, activeTrackColor = ProAmber),
                            modifier = Modifier.weight(1f)
                        )
                        else -> Slider(
                            value = effectiveStrength,
                            onValueChange = { v ->
                                config = config.copy(
                                    intensityPreset = AiIntensityPreset.CUSTOM,
                                    intensity = v
                                )
                            },
                            valueRange = 0.1f..1.0f,
                            colors = SliderDefaults.colors(thumbColor = ProAmber, activeTrackColor = ProAmber),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Primary Action Buttons Row: Analyze | Enhance / Again | Save Copy | Share | Cancel
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val srcBmp = sourceBitmap ?: return@OutlinedButton
                            scope.launch {
                                val res = advisor.analyzePhoto(srcBmp)
                                analysis = res
                                config = config.copy(
                                    mode = res.recommendedMode,
                                    intensityPreset = AiIntensityPreset.CUSTOM,
                                    intensity = res.recommendedIntensity
                                )
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(0.95f)
                    ) {
                        Icon(Icons.Rounded.Insights, contentDescription = "Analyze scene", tint = OpticalCyan, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Auto", color = OpticalCyan, style = MaterialTheme.typography.labelMedium)
                    }

                    Button(
                        onClick = { runEnhancement() },
                        enabled = sourceBitmap != null && !isProcessing,
                        colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = ObsidianBlack),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1.35f)
                            .testTag("ai_studio_apply_button")
                    ) {
                        Icon(
                            imageVector = if (enhancedBitmap != null) Icons.Rounded.Refresh else Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (enhancedBitmap != null) "Again" else "Enhance",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    Button(
                        onClick = {
                            val bmp = enhancedBitmap ?: return@Button
                            scope.launch {
                                isProcessing = true
                                processingProgress = 0.7f
                                val saved = viewModel.mediaRepository.saveBitmapToGallery(
                                    bitmap = bmp,
                                    prefix = "DS_AI",
                                    quality = 98,
                                    exifAttributes = sourceExif
                                )
                                isProcessing = false
                                processingProgress = 1f
                                if (saved != null) {
                                    savedCopyUri = saved
                                    statusText = "Saved enhanced copy (${bmp.width}×${bmp.height}, original preserved)"
                                    onSavedEnhanced(saved)
                                } else {
                                    statusText = "Could not save enhanced copy"
                                }
                            }
                        },
                        enabled = enhancedBitmap != null && !isProcessing,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("ai_studio_save_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Save", style = MaterialTheme.typography.labelMedium)
                    }

                    IconButton(
                        onClick = {
                            val bmp = enhancedBitmap ?: return@IconButton
                            scope.launch {
                                val targetUri = savedCopyUri ?: viewModel.mediaRepository.saveBitmapToGallery(
                                    bitmap = bmp,
                                    prefix = "DS_AI",
                                    quality = 98,
                                    exifAttributes = sourceExif
                                ).also { savedCopyUri = it }
                                if (targetUri != null) {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/jpeg"
                                        putExtra(Intent.EXTRA_STREAM, targetUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share Enhanced Photo"))
                                }
                            }
                        },
                        enabled = enhancedBitmap != null && !isProcessing,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(ObsidianBlack)
                            .testTag("ai_studio_share_button")
                    ) {
                        Icon(
                            Icons.Rounded.Share,
                            contentDescription = "Share enhanced photo",
                            tint = if (enhancedBitmap != null) OpticalCyan else TitaniumTextSecondary
                        )
                    }

                    IconButton(
                        onClick = {
                            if (enhancedBitmap != null) {
                                enhancedBitmap = null
                                savedCopyUri = null
                                processingTimeMs = null
                                statusText = "Discarded preview — original untouched"
                            } else {
                                onBack()
                            }
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(ObsidianBlack)
                            .testTag("ai_studio_cancel_button")
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = if (enhancedBitmap != null) "Cancel enhancement" else "Close",
                            tint = RecordCrimson
                        )
                    }
                }
            }
        }
    }
}
