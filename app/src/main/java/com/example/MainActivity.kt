package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.AccountAndPricingScreen
import com.example.ui.screens.AiEnhanceScreen
import com.example.ui.screens.CameraScreen
import com.example.ui.screens.GalleryScreen
import com.example.ui.screens.GpsStampStudioScreen
import com.example.ui.screens.MediaViewerScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PermissionScreen
import com.example.ui.screens.PhotoEditorScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.VideoEditorScreen
import com.example.ui.theme.DsCameraProTheme
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.launch

import android.view.KeyEvent
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

object Routes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val PERMISSIONS = "permissions"
    const val CAMERA = "camera"
    const val GALLERY = "gallery"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val ACCOUNT_PRICING = "account_pricing"
    const val VIEWER = "viewer/{uri}"
    const val PHOTO_EDITOR = "photo_editor/{uri}"
    const val VIDEO_EDITOR = "video_editor/{uri}"
    const val AI_STUDIO = "ai_studio?uri={uri}"
    const val GPS_STAMP_STUDIO = "gps_stamp_studio/{uri}"

    fun viewer(uri: Uri) = "viewer/${Uri.encode(uri.toString())}"
    fun photoEditor(uri: Uri) = "photo_editor/${Uri.encode(uri.toString())}"
    fun videoEditor(uri: Uri) = "video_editor/${Uri.encode(uri.toString())}"
    fun aiStudio(uri: Uri?) = if (uri != null) "ai_studio?uri=${Uri.encode(uri.toString())}" else "ai_studio"
    fun gpsStampStudio(uri: Uri) = "gps_stamp_studio/${Uri.encode(uri.toString())}"
}

class MainActivity : ComponentActivity() {
    private val volumeKeyEvents = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    private var interceptVolumeKeys = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: CameraViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()
            interceptVolumeKeys = settings.volumeShutterAction != com.example.data.VolumeShutterAction.SYSTEM_VOLUME

            LaunchedEffect(Unit) {
                volumeKeyEvents.asSharedFlow().collect { keyCode ->
                    when (settings.volumeShutterAction) {
                        com.example.data.VolumeShutterAction.SHUTTER -> vm.onShutterPressed()
                        com.example.data.VolumeShutterAction.ZOOM -> {
                            val delta = if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) 1.15f else 0.87f
                            vm.stepZoomByDelta(delta)
                        }
                        com.example.data.VolumeShutterAction.SYSTEM_VOLUME -> Unit
                    }
                }
            }
            DsCameraProApp(viewModel = vm)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (interceptVolumeKeys && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            volumeKeyEvents.tryEmit(keyCode)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
fun DsCameraProApp(viewModel: CameraViewModel = viewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val mediaItems by viewModel.mediaItems.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val startDestination = remember {
        val hasCam = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        when {
            viewModel.settingsRepository.isOnboardingCompletedFast() && hasCam -> Routes.CAMERA
            viewModel.settingsRepository.isOnboardingCompletedFast() -> Routes.PERMISSIONS
            else -> Routes.SPLASH
        }
    }

    DsCameraProTheme(themeMode = settings.themeMode) {
        NavHost(
            navController = navController,
            startDestination = startDestination
        ) {
            composable(Routes.SPLASH) {
                SplashScreen(
                    onSplashComplete = {
                        val hasCam = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        val target = when {
                            !viewModel.settingsRepository.isOnboardingCompletedFast() && !settings.onboardingCompleted -> Routes.ONBOARDING
                            !hasCam -> Routes.PERMISSIONS
                            else -> Routes.CAMERA
                        }
                        navController.navigate(target) {
                            popUpTo(Routes.SPLASH) { inclusive = true }
                        }
                    }
                )
            }

            composable(Routes.ONBOARDING) {
                OnboardingScreen(
                    onFinishOnboarding = {
                        scope.launch {
                            viewModel.settingsRepository.setOnboardingCompleted(true)
                        }
                        val hasCam = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        navController.navigate(if (hasCam) Routes.CAMERA else Routes.PERMISSIONS) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                        }
                    }
                )
            }

            composable(Routes.PERMISSIONS) {
                PermissionScreen(
                    onPermissionsGranted = {
                        navController.navigate(Routes.CAMERA) {
                            popUpTo(Routes.PERMISSIONS) { inclusive = true }
                        }
                    }
                )
            }

            composable(Routes.CAMERA) {
                DsCameraProTheme(themeMode = settings.themeMode, forceDarkViewfinder = true) {
                    CameraScreen(
                        viewModel = viewModel,
                        onOpenGallery = { navController.navigate(Routes.GALLERY) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onOpenAiStudio = {
                            val latestPhoto = viewModel.uiState.value.lastCapturedUri
                                ?: mediaItems.firstOrNull()?.uri
                            navController.navigate(Routes.aiStudio(latestPhoto))
                        },
                        onOpenAbout = { navController.navigate(Routes.ABOUT) }
                    )
                }
            }

            composable(Routes.GALLERY) {
                GalleryScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenViewer = { item -> navController.navigate(Routes.viewer(item.uri)) },
                    onOpenPickedPhotoEditor = { uri -> navController.navigate(Routes.photoEditor(uri)) },
                    onOpenPickedVideoEditor = { uri -> navController.navigate(Routes.videoEditor(uri)) },
                    onOpenAiStudio = { uri -> navController.navigate(Routes.aiStudio(uri)) }
                )
            }

            composable(
                route = Routes.VIEWER,
                arguments = listOf(navArgument("uri") { type = NavType.StringType })
            ) { backStackEntry ->
                val encoded = backStackEntry.arguments?.getString("uri") ?: return@composable
                val targetUri = Uri.parse(Uri.decode(encoded))
                val item = mediaItems.firstOrNull { it.uri == targetUri }
                if (item != null) {
                    MediaViewerScreen(
                        item = item,
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() },
                        onEditPhoto = { uri -> navController.navigate(Routes.photoEditor(uri)) },
                        onEditVideo = { uri -> navController.navigate(Routes.videoEditor(uri)) },
                        onOpenAiEnhance = { uri -> navController.navigate(Routes.aiStudio(uri)) },
                        onOpenGpsStampStudio = { uri -> navController.navigate(Routes.gpsStampStudio(uri)) }
                    )
                } else {
                    navController.popBackStack()
                }
            }

            composable(
                route = Routes.PHOTO_EDITOR,
                arguments = listOf(navArgument("uri") { type = NavType.StringType })
            ) { backStackEntry ->
                val encoded = backStackEntry.arguments?.getString("uri") ?: return@composable
                val targetUri = Uri.parse(Uri.decode(encoded))
                PhotoEditorScreen(
                    photoUri = targetUri,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onSavedCopy = { navController.popBackStack() },
                    onOpenAiEnhance = { uri -> navController.navigate(Routes.aiStudio(uri)) }
                )
            }

            composable(
                route = Routes.VIDEO_EDITOR,
                arguments = listOf(navArgument("uri") { type = NavType.StringType })
            ) { backStackEntry ->
                val encoded = backStackEntry.arguments?.getString("uri") ?: return@composable
                val targetUri = Uri.parse(Uri.decode(encoded))
                VideoEditorScreen(
                    videoUri = targetUri,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onExportedVideo = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.AI_STUDIO,
                arguments = listOf(
                    navArgument("uri") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val encoded = backStackEntry.arguments?.getString("uri")
                val targetUri = encoded?.let { Uri.parse(Uri.decode(it)) }
                AiEnhanceScreen(
                    initialPhotoUri = targetUri,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onSavedEnhanced = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.GPS_STAMP_STUDIO,
                arguments = listOf(navArgument("uri") { type = NavType.StringType })
            ) { backStackEntry ->
                val encoded = backStackEntry.arguments?.getString("uri") ?: return@composable
                val targetUri = Uri.parse(Uri.decode(encoded))
                GpsStampStudioScreen(
                    photoUri = targetUri,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onSavedCopy = { navController.popBackStack() }
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenAbout = { navController.navigate(Routes.ABOUT) },
                    onOpenAccountPricing = { navController.navigate(Routes.ACCOUNT_PRICING) }
                )
            }

            composable(Routes.ACCOUNT_PRICING) {
                AccountAndPricingScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.ABOUT) {
                AboutScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
