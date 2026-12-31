package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Share
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.sp
import com.example.ui.theme.EmeraldActive
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableIntStateOf
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Size
import com.example.media.MediaExifDetails
import com.example.media.MediaItem
import com.example.media.MediaType
import com.example.media.VideoEditorEngine
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.ProAmber
import com.example.ui.theme.RecordCrimson
import com.example.ui.theme.TitaniumBorder
import com.example.ui.theme.TitaniumSurface
import com.example.ui.theme.TitaniumTextSecondary
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    item: MediaItem,
    viewModel: CameraViewModel,
    onBack: () -> Unit,
    onEditPhoto: (Uri) -> Unit,
    onEditVideo: (Uri) -> Unit,
    onOpenAiEnhance: (Uri) -> Unit,
    onOpenGpsStampStudio: (Uri) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val favorites by viewModel.favoriteUris.collectAsStateWithLifecycle()
    val isFav = favorites.contains(item.uri.toString())

    var exifDetails by remember { mutableStateOf<MediaExifDetails?>(null) }
    var showInfoSheet by remember { mutableStateOf(false) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var detectedVideoFps by remember { mutableIntStateOf(30) }
    var slowMoPlaybackSpeed by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(item.uri) {
        exifDetails = viewModel.mediaRepository.readExifDetails(item)
        if (item.type == MediaType.VIDEO) {
            detectedVideoFps = VideoEditorEngine.detectVideoFrameRate(context, item.uri)
            slowMoPlaybackSpeed = when {
                detectedVideoFps >= 200 -> 0.125f
                detectedVideoFps >= 100 -> 0.25f
                else -> 1f
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        if (item.type == MediaType.PHOTO) {
            val fullResPainter = rememberAsyncImagePainter(
                model = ImageRequest.Builder(context)
                    .data(item.uri)
                    .size(Size.ORIGINAL)
                    .crossfade(false)
                    .build()
            )
            Image(
                painter = fullResPainter,
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = zoomScale,
                        scaleY = zoomScale,
                        translationX = panOffset.x,
                        translationY = panOffset.y
                    )
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (zoomScale * zoom).coerceIn(1f, 5f)
                            zoomScale = nextScale
                            panOffset = if (nextScale > 1f) panOffset + pan else Offset.Zero
                        }
                    }
            )
        } else {
            val exoPlayer = remember(item.uri) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(ExoMediaItem.fromUri(item.uri))
                    prepare()
                    playWhenReady = true
                }
            }
            LaunchedEffect(slowMoPlaybackSpeed) {
                exoPlayer.playbackParameters = PlaybackParameters(slowMoPlaybackSpeed)
            }
            DisposableEffect(exoPlayer) {
                onDispose { exoPlayer.release() }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 64.dp, bottom = 84.dp)
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
                // Slow-Motion Playback Bar (1x, 2x Slo-Mo, 4x Slo-Mo, 8x Slo-Mo when FPS permits)
                Surface(
                    color = TitaniumSurface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, TitaniumBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${detectedVideoFps} FPS",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (detectedVideoFps >= 100) OpticalCyan else TitaniumTextSecondary
                        )
                        val speeds = listOf(
                            1.0f to "1×",
                            0.5f to "2× Slo-Mo",
                            0.25f to "4× Slo-Mo",
                            0.125f to "8× Slo-Mo"
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            speeds.forEach { (spd, lbl) ->
                                val permitted = when (spd) {
                                    0.125f -> detectedVideoFps >= 200
                                    0.25f -> detectedVideoFps >= 60 || item.displayName.contains("SLOMO")
                                    else -> true
                                }
                                val selected = slowMoPlaybackSpeed == spd
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = when {
                                        selected -> ProAmber
                                        permitted -> ObsidianBlack
                                        else -> ObsidianBlack.copy(alpha = 0.45f)
                                    },
                                    modifier = Modifier
                                        .clickable(enabled = permitted) { slowMoPlaybackSpeed = spd }
                                        .testTag("viewer_speed_$lbl")
                                ) {
                                    Text(
                                        text = lbl,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            selected -> ObsidianBlack
                                            permitted -> Color.White
                                            else -> TitaniumTextSecondary.copy(alpha = 0.45f)
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .background(ObsidianBlack.copy(alpha = 0.65f))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("viewer_back_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            IconButton(onClick = { viewModel.toggleFavorite(item.uri) }) {
                Icon(
                    imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Favorite",
                    tint = if (isFav) RecordCrimson else Color.White
                )
            }
            IconButton(onClick = { showInfoSheet = true }, modifier = Modifier.testTag("viewer_info_button")) {
                Icon(Icons.Rounded.Info, contentDescription = "Media info", tint = Color.White)
            }
        }

        // Bottom Action Bar
        Surface(
            color = ObsidianBlack.copy(alpha = 0.85f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
            ) {
                TextButton(
                    onClick = {
                        if (item.type == MediaType.PHOTO) onEditPhoto(item.uri) else onEditVideo(item.uri)
                    },
                    modifier = Modifier.testTag("viewer_edit_button")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, tint = ProAmber)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Edit", color = Color.White, fontSize = 13.sp)
                }

                if (item.type == MediaType.PHOTO) {
                    TextButton(
                        onClick = { onOpenGpsStampStudio(item.uri) },
                        modifier = Modifier.testTag("viewer_gps_stamp_button")
                    ) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = EmeraldActive)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("GPS Stamp", color = EmeraldActive, fontSize = 13.sp)
                    }
                    TextButton(
                        onClick = { onOpenAiEnhance(item.uri) },
                        modifier = Modifier.testTag("viewer_ai_enhance_button")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = OpticalCyan)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("AI Studio", color = OpticalCyan, fontSize = 13.sp)
                    }
                }

                TextButton(onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = if (item.type == MediaType.PHOTO) "image/*" else "video/*"
                        putExtra(Intent.EXTRA_STREAM, item.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share Media"))
                }) {
                    Icon(Icons.Rounded.Share, contentDescription = null, tint = Color.White)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Share", color = Color.White, fontSize = 13.sp)
                }

                TextButton(onClick = {
                    scope.launch {
                        viewModel.mediaRepository.deleteMedia(item.uri)
                        onBack()
                    }
                }) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = RecordCrimson)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Delete", color = RecordCrimson, fontSize = 13.sp)
                }
            }
        }
    }

    if (showInfoSheet && exifDetails != null) {
        ModalBottomSheet(
            onDismissRequest = { showInfoSheet = false },
            containerColor = TitaniumSurface,
            contentColor = Color.White
        ) {
            val info = exifDetails!!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Capture & File Information", style = MaterialTheme.typography.titleLarge, color = ProAmber)
                InfoRow("Device", info.cameraModel)
                InfoRow("Resolution", info.resolution)
                InfoRow("File Size", info.fileSizeFormatted)
                InfoRow("Format", info.mimeType)
                if (item.type == MediaType.PHOTO) {
                    InfoRow("Exposure", "${info.iso} • ${info.shutterSpeed} • ${info.aperture}")
                    InfoRow("Focal Length", info.focalLength)
                }
                InfoRow("Captured", info.dateTaken)
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TitaniumTextSecondary)
        Text(value, style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}
