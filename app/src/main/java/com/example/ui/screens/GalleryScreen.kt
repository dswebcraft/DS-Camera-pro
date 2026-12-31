package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.rememberAsyncImagePainter
import com.example.ads.AdBannerView
import com.example.media.MediaItem
import com.example.media.MediaType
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

private enum class GalleryTab(val label: String) {
    RECENT("Recent"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    ALBUMS("Albums"),
    FAVORITES("Favorites")
}

private enum class SortOrder(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    LARGEST("Largest")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    viewModel: CameraViewModel,
    onBack: () -> Unit,
    onOpenViewer: (MediaItem) -> Unit,
    onOpenPickedPhotoEditor: (Uri) -> Unit,
    onOpenPickedVideoEditor: (Uri) -> Unit,
    onOpenAiStudio: (Uri?) -> Unit
) {
    val allItems by viewModel.mediaItems.collectAsStateWithLifecycle()
    val favorites by viewModel.favoriteUris.collectAsStateWithLifecycle()
    val licenseState by viewModel.licenseState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(SortOrder.NEWEST) }
    var multiSelectIds by remember { mutableStateOf(setOf<Uri>()) }
    var selectedAlbumFilter by remember { mutableStateOf<String?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            if (mime.startsWith("video/")) {
                onOpenPickedVideoEditor(uri)
            } else {
                onOpenPickedPhotoEditor(uri)
            }
        }
    }

    val currentTab = GalleryTab.entries[selectedTab]
    val filtered = remember(allItems, favorites, currentTab, searchQuery, sortOrder, selectedAlbumFilter) {
        val base = when (currentTab) {
            GalleryTab.RECENT -> allItems
            GalleryTab.PHOTOS -> allItems.filter { it.type == MediaType.PHOTO }
            GalleryTab.VIDEOS -> allItems.filter { it.type == MediaType.VIDEO }
            GalleryTab.FAVORITES -> allItems.filter { favorites.contains(it.uri.toString()) }
            GalleryTab.ALBUMS -> {
                if (selectedAlbumFilter != null) allItems.filter { it.bucketName == selectedAlbumFilter }
                else allItems
            }
        }.filter {
            searchQuery.isBlank() || it.displayName.contains(searchQuery, ignoreCase = true)
        }
        when (sortOrder) {
            SortOrder.NEWEST -> base.sortedByDescending { it.dateAddedSec }
            SortOrder.OLDEST -> base.sortedBy { it.dateAddedSec }
            SortOrder.LARGEST -> base.sortedByDescending { it.sizeBytes }
        }
    }

    val isMultiSelect = multiSelectIds.isNotEmpty()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                if (isMultiSelect) multiSelectIds = emptySet() else onBack()
                            },
                            modifier = Modifier.testTag("gallery_back_button")
                        ) {
                            Icon(
                                imageVector = if (isMultiSelect) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                        Text(
                            text = if (isMultiSelect) "${multiSelectIds.size} Selected" else "DS Gallery",
                            style = MaterialTheme.typography.headlineMedium
                        )
                    }

                    Row {
                        IconButton(
                            onClick = {
                                val next = SortOrder.entries[(SortOrder.entries.indexOf(sortOrder) + 1) % SortOrder.entries.size]
                                sortOrder = next
                            },
                            modifier = Modifier.testTag("gallery_sort_button")
                        ) {
                            Icon(Icons.Rounded.Sort, contentDescription = "Sort: ${sortOrder.label}")
                        }
                        IconButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            modifier = Modifier.testTag("gallery_import_picker_button")
                        ) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Pick media to edit", tint = ProAmber)
                        }
                        IconButton(
                            onClick = { onOpenAiStudio(allItems.firstOrNull { it.type == MediaType.PHOTO }?.uri) },
                            modifier = Modifier.testTag("gallery_ai_studio_button")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = "AI Studio", tint = OpticalCyan)
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search captures by name…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ProAmber,
                        unfocusedBorderColor = TitaniumBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                )

                ScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color.Transparent,
                    contentColor = ProAmber,
                    edgePadding = 4.dp,
                    divider = {}
                ) {
                    GalleryTab.entries.forEachIndexed { idx, tab ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = {
                                selectedTab = idx
                                selectedAlbumFilter = null
                            },
                            text = {
                                Text(
                                    text = tab.label,
                                    color = if (selectedTab == idx) ProAmber else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (isMultiSelect) {
                Surface(
                    color = TitaniumSurface,
                    tonalElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        val singleSelectedPhoto = multiSelectIds.singleOrNull()?.let { uri ->
                            allItems.firstOrNull { it.uri == uri && it.type == MediaType.PHOTO }
                        }
                        if (singleSelectedPhoto != null) {
                            TextButton(
                                onClick = {
                                    multiSelectIds = emptySet()
                                    onOpenAiStudio(singleSelectedPhoto.uri)
                                },
                                modifier = Modifier.testTag("gallery_selection_ai_enhance")
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = ProAmber)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("AI Enhance", color = ProAmber)
                            }
                        }
                        TextButton(onClick = {
                            multiSelectIds.forEach { viewModel.toggleFavorite(it) }
                            multiSelectIds = emptySet()
                        }) {
                            Icon(Icons.Rounded.Favorite, contentDescription = null, tint = ProAmber)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Favorite", color = Color.White)
                        }
                        TextButton(onClick = {
                            val uris = ArrayList(multiSelectIds)
                            val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = "*/*"
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share via DS Camera Pro"))
                        }) {
                            Icon(Icons.Rounded.Share, contentDescription = null, tint = OpticalCyan)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share", color = Color.White)
                        }
                        TextButton(onClick = {
                            scope.launch {
                                multiSelectIds.forEach { viewModel.mediaRepository.deleteMedia(it) }
                                multiSelectIds = emptySet()
                            }
                        }) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = RecordCrimson)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Delete", color = RecordCrimson)
                        }
                    }
                }
            } else if (!licenseState.shouldHideAds()) {
                AdBannerView(
                    hideAds = false,
                    modifier = Modifier.navigationBarsPadding()
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (currentTab == GalleryTab.ALBUMS && selectedAlbumFilter == null) {
                val grouped = allItems.groupBy { it.bucketName }
                val virtualAlbums = listOf(
                    "All Captures" to allItems,
                    "Pro & RAW Shots" to allItems.filter { it.displayName.contains("PRO") || it.displayName.contains("RAW") },
                    "Night & HDR" to allItems.filter { it.displayName.contains("NIGHT") || it.displayName.contains("AI") },
                    "Portraits" to allItems.filter { it.displayName.contains("PORTRAIT") },
                    "Videos & Time-Lapse" to allItems.filter { it.type == MediaType.VIDEO }
                ) + grouped.entries.map { it.key to it.value }

                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(virtualAlbums) { (albumName, albumItems) ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedTab = if (albumName.contains("Video")) GalleryTab.VIDEOS.ordinal else GalleryTab.RECENT.ordinal
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(ObsidianBlack),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val cover = albumItems.firstOrNull()?.uri
                                    if (cover != null) {
                                        Image(
                                            painter = rememberAsyncImagePainter(cover),
                                            contentDescription = albumName,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Folder, contentDescription = null, tint = ProAmber)
                                    }
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(albumName, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "${albumItems.size} items",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        tint = ProAmber.copy(alpha = 0.7f),
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text("No Captures Here Yet", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Take photos or videos with DS Camera Pro, or import any photo/video via the Android Photo Picker to edit or AI-enhance.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = onBack,
                            colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = ObsidianBlack)
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Camera")
                        }
                        Button(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            }
                        ) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import")
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.uri.toString() }) { item ->
                        val isSelected = multiSelectIds.contains(item.uri)
                        val isFav = favorites.contains(item.uri.toString())
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(TitaniumSurface)
                                .border(
                                    width = if (isSelected) 2.5.dp else 0.dp,
                                    color = if (isSelected) ProAmber else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (isMultiSelect) {
                                            multiSelectIds = if (isSelected) multiSelectIds - item.uri else multiSelectIds + item.uri
                                        } else {
                                            onOpenViewer(item)
                                        }
                                    },
                                    onLongClick = {
                                        multiSelectIds = if (isSelected) multiSelectIds - item.uri else multiSelectIds + item.uri
                                    }
                                )
                        ) {
                            Image(
                                painter = rememberAsyncImagePainter(item.uri),
                                contentDescription = item.displayName,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )

                            if (item.type == MediaType.VIDEO) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(ObsidianBlack.copy(alpha = 0.72f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.PlayCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        val s = (item.durationMs / 1000).coerceAtLeast(1)
                                        Text(
                                            text = String.format(Locale.US, "%d:%02d", s / 60, s % 60),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White
                                        )
                                    }
                                }
                            }

                            if (isFav) {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = "Favorite",
                                    tint = RecordCrimson,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(16.dp)
                                )
                            }

                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = ProAmber,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                        .size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
