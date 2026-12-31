package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.location.GpsStampRenderer
import com.example.location.GpsTelemetrySnapshot
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.ProAmber
import com.example.ui.theme.RecordCrimson
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun GpsStampStudioScreen(
    photoUri: Uri,
    viewModel: CameraViewModel,
    onBack: () -> Unit,
    onSavedCopy: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val liveTelemetry by viewModel.gpsTelemetry.collectAsStateWithLifecycle()
    val liveMapTile by viewModel.mapTileBitmap.collectAsStateWithLifecycle()
    val licenseState by viewModel.licenseState.collectAsStateWithLifecycle()

    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var activeSnapshot by remember { mutableStateOf(liveTelemetry) }
    var activeMapTile by remember { mutableStateOf<Bitmap?>(liveMapTile) }
    var stampedPreview by remember { mutableStateOf<Bitmap?>(null) }

    var latText by remember {
        mutableStateOf(
            if (liveTelemetry.hasLocationFix) String.format(Locale.US, "%.6f", liveTelemetry.latitude) else ""
        )
    }
    var lonText by remember {
        mutableStateOf(
            if (liveTelemetry.hasLocationFix) String.format(Locale.US, "%.6f", liveTelemetry.longitude) else ""
        )
    }
    var locationNameText by remember {
        mutableStateOf(
            if (liveTelemetry.cityStateCountry.startsWith("Locating") ||
                liveTelemetry.cityStateCountry.startsWith("Resolving")
            ) "" else liveTelemetry.cityStateCountry
        )
    }
    var addressText by remember {
        mutableStateOf(
            if (liveTelemetry.streetAddress.startsWith("Tap GPS Edit") ||
                liveTelemetry.streetAddress.startsWith("Fetching")
            ) "" else liveTelemetry.streetAddress
        )
    }

    var isLoadingPhoto by remember { mutableStateOf(true) }
    var isFetchingGeo by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var errorBanner by remember { mutableStateOf<String?>(null) }

    val stampSettings = remember(settings.gpsStamp) {
        settings.gpsStamp.copy(enabled = true, timestampOnlyMode = false)
    }

    LaunchedEffect(photoUri) {
        isLoadingPhoto = true
        sourceBitmap = viewModel.mediaRepository.loadBitmap(photoUri, maxDim = 2048)
        isLoadingPhoto = false
    }

    // Re-render stamped preview whenever source, snapshot, tile, or settings change
    LaunchedEffect(sourceBitmap, activeSnapshot, activeMapTile, stampSettings, licenseState) {
        val base = sourceBitmap ?: return@LaunchedEffect
        val rendered = withContext(Dispatchers.Default) {
            val copy = base.copy(Bitmap.Config.ARGB_8888, true)
            GpsStampRenderer.applyOverlaysToBitmap(
                source = copy,
                gpsSettings = stampSettings,
                telemetry = activeSnapshot,
                mapTile = activeMapTile,
                customWatermarkEnabled = settings.customWatermarkEnabled,
                customWatermarkText = settings.customWatermarkText,
                showFreeAppWatermark = licenseState.shouldShowGpsWatermarkBadge()
            )
        }
        stampedPreview = rendered
    }

    fun applyCoordsAndFetch(lat: Double, lon: Double, customName: String, customAddr: String) {
        scope.launch {
            isFetchingGeo = true
            errorBanner = null
            statusBanner = "Fetching satellite map, address & live weather…"
            val (snap, tile) = viewModel.gpsTelemetryProvider.fetchSnapshotForCoordinates(
                latitude = lat,
                longitude = lon,
                customLocationName = customName,
                customStreetAddress = customAddr
            )
            activeSnapshot = snap
            if (tile != null) activeMapTile = tile
            if (locationNameText.isBlank()) locationNameText = snap.cityStateCountry
            if (addressText.isBlank()) addressText = snap.streetAddress
            isFetchingGeo = false
            statusBanner = "Stamp updated! Preview ready to save or share."
        }
    }

    fun renderFullResForExport(onReady: (Bitmap) -> Unit) {
        scope.launch {
            isSaving = true
            errorBanner = null
            val fullRes = withContext(Dispatchers.IO) {
                val base = viewModel.mediaRepository.loadBitmap(photoUri, maxDim = 4096)
                    ?: sourceBitmap
                    ?: return@withContext null
                val copy = base.copy(Bitmap.Config.ARGB_8888, true)
                GpsStampRenderer.applyOverlaysToBitmap(
                    source = copy,
                    gpsSettings = stampSettings,
                    telemetry = activeSnapshot,
                    mapTile = activeMapTile,
                    customWatermarkEnabled = settings.customWatermarkEnabled,
                    customWatermarkText = settings.customWatermarkText,
                    showFreeAppWatermark = licenseState.shouldShowGpsWatermarkBadge()
                )
            }
            isSaving = false
            if (fullRes != null) {
                onReady(fullRes)
            } else {
                errorBanner = "Unable to process this photo."
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("gps_studio_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text("GPS Stamp Studio", style = MaterialTheme.typography.titleLarge)
                }
                IconButton(
                    onClick = {
                        val cur = viewModel.gpsTelemetry.value
                        if (cur.hasLocationFix) {
                            latText = String.format(Locale.US, "%.6f", cur.latitude)
                            lonText = String.format(Locale.US, "%.6f", cur.longitude)
                            locationNameText = cur.cityStateCountry
                            addressText = cur.streetAddress
                            activeSnapshot = cur
                            activeMapTile = viewModel.mapTileBitmap.value
                            statusBanner = "Loaded current live GPS telemetry."
                        } else {
                            errorBanner = "No live GPS fix yet. Enter Latitude & Longitude manually."
                        }
                    },
                    modifier = Modifier.testTag("gps_studio_use_live_icon")
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = "Use live GPS", tint = EmeraldActive)
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            renderFullResForExport { stamped ->
                                scope.launch {
                                    val saved = viewModel.mediaRepository.saveBitmapToGallery(
                                        bitmap = stamped,
                                        prefix = "DS_GPS",
                                        quality = 98
                                    )
                                    if (saved != null) {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "image/jpeg"
                                            putExtra(Intent.EXTRA_STREAM, saved)
                                            putExtra(
                                                Intent.EXTRA_TEXT,
                                                "${activeSnapshot.cityStateCountry}\n${activeSnapshot.latLongLine}"
                                            )
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Share GPS Stamped Photo"))
                                    } else {
                                        errorBanner = "Could not save stamped photo for sharing."
                                    }
                                }
                            }
                        },
                        enabled = !isSaving && sourceBitmap != null,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("gps_studio_share_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save & Share")
                    }

                    Button(
                        onClick = {
                            renderFullResForExport { stamped ->
                                scope.launch {
                                    val saved = viewModel.mediaRepository.saveBitmapToGallery(
                                        bitmap = stamped,
                                        prefix = "DS_GPS",
                                        quality = 98
                                    )
                                    if (saved != null) {
                                        onSavedCopy()
                                    } else {
                                        errorBanner = "Failed to save stamped copy."
                                    }
                                }
                            }
                        },
                        enabled = !isSaving && sourceBitmap != null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldActive,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("gps_studio_save_button")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                color = ObsidianBlack,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save Copy", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Live Stamped Preview Box
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ObsidianBlack,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    val bmp = stampedPreview ?: sourceBitmap
                    when {
                        isLoadingPhoto -> CircularProgressIndicator(color = ProAmber)
                        bmp != null -> Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "GPS stamped photo preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        else -> Text("Unable to load photo", color = Color.White)
                    }
                }
            }

            if (errorBanner != null) {
                Text(errorBanner!!, color = RecordCrimson, style = MaterialTheme.typography.labelMedium)
            } else if (statusBanner != null) {
                Text(statusBanner!!, color = OpticalCyan, style = MaterialTheme.typography.labelMedium)
            }

            // Coordinate & Location Name Inputs
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.GpsFixed, contentDescription = null, tint = EmeraldActive)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Coordinates & Location Details",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = latText,
                            onValueChange = { latText = it; errorBanner = null },
                            label = { Text("Latitude") },
                            placeholder = { Text("26.903") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f).testTag("gps_studio_lat_input")
                        )
                        OutlinedTextField(
                            value = lonText,
                            onValueChange = { lonText = it; errorBanner = null },
                            label = { Text("Longitude") },
                            placeholder = { Text("83.982") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f).testTag("gps_studio_lon_input")
                        )
                    }

                    OutlinedTextField(
                        value = locationNameText,
                        onValueChange = { locationNameText = it },
                        label = { Text("Location Name (City, State, Country)") },
                        placeholder = { Text("Padrauna, Uttar Pradesh, India") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("gps_studio_name_input")
                    )

                    OutlinedTextField(
                        value = addressText,
                        onValueChange = { addressText = it },
                        label = { Text("Street Address (optional — auto-fetched)") },
                        placeholder = { Text("Dharampur Khurd, Uttar Pradesh 274309, India") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("gps_studio_address_input")
                    )

                    Button(
                        onClick = {
                            val lat = latText.trim().toDoubleOrNull()
                            val lon = lonText.trim().toDoubleOrNull()
                            when {
                                lat == null || lat !in -90.0..90.0 -> {
                                    errorBanner = "Enter a valid Latitude between -90 and 90."
                                }
                                lon == null || lon !in -180.0..180.0 -> {
                                    errorBanner = "Enter a valid Longitude between -180 and 180."
                                }
                                else -> {
                                    applyCoordsAndFetch(lat, lon, locationNameText.trim(), addressText.trim())
                                }
                            }
                        },
                        enabled = !isFetchingGeo,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ProAmber,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("gps_studio_apply_button")
                    ) {
                        if (isFetchingGeo) {
                            CircularProgressIndicator(
                                color = ObsidianBlack,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Resolving Map & Weather…")
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Apply & Fetch Map + Weather", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
