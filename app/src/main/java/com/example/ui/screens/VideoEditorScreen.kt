package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.media.VideoEditConfig
import com.example.media.VideoEditorEngine
import com.example.media.VideoExportQuality
import com.example.media.VideoFilterPreset
import com.example.media.VideoMetadataInfo
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.ProAmber
import com.example.ui.theme.TitaniumBorder
import com.example.ui.theme.TitaniumSurface
import com.example.ui.theme.TitaniumTextSecondary
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun VideoEditorScreen(
    videoUri: Uri,
    viewModel: CameraViewModel,
    onBack: () -> Unit,
    onExportedVideo: (Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var meta by remember { mutableStateOf<VideoMetadataInfo?>(null) }
    var config by remember { mutableStateOf(VideoEditConfig()) }
    var isExporting by remember { mutableStateOf(false) }
    var exportedUri by remember { mutableStateOf<Uri?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }

    val exoPlayer = remember(videoUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(ExoMediaItem.fromUri(videoUri))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    LaunchedEffect(videoUri) {
        val loaded = VideoEditorEngine.inspectVideo(context, videoUri, thumbCount = 8)
        meta = loaded
        config = config.copy(trimStartMs = 0L, trimEndMs = loaded.durationMs)
    }

    LaunchedEffect(config.speedFactor) {
        exoPlayer.playbackParameters = PlaybackParameters(config.speedFactor)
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("video_editor_back")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text("Video Editor", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (exportedUri != null) {
                    IconButton(onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "video/mp4"
                            putExtra(Intent.EXTRA_STREAM, exportedUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Edited Video"))
                    }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share video", tint = OpticalCyan)
                    }
                }
                Button(
                    onClick = {
                        if (isExporting) return@Button
                        scope.launch {
                            isExporting = true
                            statusText = "Exporting trimmed MP4…"
                            try {
                                val outFile = VideoEditorEngine.exportTrimmedVideo(
                                    context = context,
                                    sourceUri = videoUri,
                                    config = config,
                                    baseRotation = meta?.rotationDegrees ?: 0
                                )
                                val saved = viewModel.mediaRepository.saveVideoFileToGallery(outFile, prefix = "DS_VEDIT")
                                outFile.delete()
                                if (saved != null) {
                                    exportedUri = saved
                                    statusText = "Saved edited video to Gallery"
                                    onExportedVideo(saved)
                                } else {
                                    statusText = "Failed to save video"
                                }
                            } catch (e: Exception) {
                                statusText = "Export failed: ${e.localizedMessage}"
                            } finally {
                                isExporting = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = ObsidianBlack),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("video_editor_export_button")
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ObsidianBlack)
                    } else {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Export", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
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

        // Video Player Preview
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(12.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(rotationZ = config.rotationDegrees.toFloat())
            )
        }

        // Video Edit Panel
        Surface(
            color = TitaniumSurface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Filmstrip + Trim Slider
                val durationMs = (meta?.durationMs ?: 1000L).coerceAtLeast(1000L)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Trim: ${formatMs(config.trimStartMs)} – ${formatMs(config.trimEndMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = ProAmber
                    )
                    Text(
                        text = "${meta?.width ?: 1920}×${meta?.height ?: 1080}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TitaniumTextSecondary
                    )
                }

                if (meta != null && meta!!.thumbnails.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(8.dp))
                    ) {
                        meta!!.thumbnails.forEach { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                            )
                        }
                    }
                }

                RangeSlider(
                    value = config.trimStartMs.toFloat()..config.trimEndMs.toFloat().coerceAtLeast(config.trimStartMs.toFloat() + 200f),
                    onValueChange = { range ->
                        config = config.copy(
                            trimStartMs = range.start.toLong(),
                            trimEndMs = range.endInclusive.toLong()
                        )
                    },
                    valueRange = 0f..durationMs.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = ProAmber, activeTrackColor = ProAmber)
                )

                // Speed + Rotate
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianBlack,
                        border = BorderStroke(1.dp, TitaniumBorder),
                        modifier = Modifier.clickable {
                            config = config.copy(rotationDegrees = (config.rotationDegrees + 90) % 360)
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, tint = ProAmber, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("${config.rotationDegrees}°", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    }
                    listOf(0.125f, 0.25f, 0.5f, 1.0f, 1.5f, 2.0f).forEach { spd ->
                        val active = config.speedFactor == spd
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) ProAmber else ObsidianBlack,
                            modifier = Modifier.clickable { config = config.copy(speedFactor = spd) }
                        ) {
                            Text(
                                text = if (spd == 0.125f) "8× Slo" else "${spd}×",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) ObsidianBlack else Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                // Filters + Export Quality
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoFilterPreset.entries.forEach { f ->
                        val active = config.filter == f
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) OpticalCyan else ObsidianBlack,
                            modifier = Modifier.clickable { config = config.copy(filter = f) }
                        ) {
                            Text(
                                text = f.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) ObsidianBlack else Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                    VideoExportQuality.entries.forEach { q ->
                        val active = config.quality == q
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) ProAmber.copy(alpha = 0.25f) else ObsidianBlack,
                            border = BorderStroke(1.dp, if (active) ProAmber else TitaniumBorder),
                            modifier = Modifier.clickable { config = config.copy(quality = q) }
                        ) {
                            Text(
                                text = q.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) ProAmber else Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatMs(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
}
