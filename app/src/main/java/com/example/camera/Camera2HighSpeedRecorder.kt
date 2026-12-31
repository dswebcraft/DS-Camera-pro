package com.example.camera

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.CamcorderProfile
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat
import com.example.data.SlowMotionPreset
import com.example.media.MediaRepository
import java.io.File
import java.util.concurrent.Executors

/**
 * Genuine Camera2 Constrained High-Speed Video Session recorder for 120/240 FPS
 * slow-motion capture on hardware where CameraX HighSpeedVideoSessionConfig is unavailable.
 */
class Camera2HighSpeedRecorder(
    private val context: Context,
    private val mediaRepository: MediaRepository
) {
    companion object {
        private const val TAG = "Camera2HighSpeed"
    }

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var highSpeedSession: CameraConstrainedHighSpeedCaptureSession? = null
    private var mediaRecorder: MediaRecorder? = null
    private var outputTempFile: File? = null
    private var isRecording = false
    private var recordingStartMs = 0L

    fun findBestSupportedFpsRange(
        cameraId: String,
        preset: SlowMotionPreset
    ): Pair<Size, Range<Int>>? {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
        val chars = runCatching { manager.getCameraCharacteristics(cameraId) }.getOrNull() ?: return null
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
        val hsSizes = runCatching { map.highSpeedVideoSizes?.toList().orEmpty() }.getOrElse { emptyList() }
        if (hsSizes.isEmpty()) return null

        val candidateSizes = hsSizes
            .filter { it.width >= preset.width && it.height >= preset.height }
            .sortedBy { it.width * it.height }
        val chosenSize = candidateSizes.firstOrNull()
            ?: hsSizes.minByOrNull { kotlin.math.abs(it.height - preset.height) }
            ?: return null

        val ranges = runCatching { map.getHighSpeedVideoFpsRangesFor(chosenSize)?.toList().orEmpty() }
            .getOrElse { emptyList() }
        if (ranges.isEmpty()) return null

        // Prefer fixed [targetFps, targetFps], else nearest range >= targetFps, else highest upper FPS
        val fixedMatch = ranges.firstOrNull { it.lower == preset.targetFps && it.upper == preset.targetFps }
        val upperMatch = ranges.filter { it.upper >= preset.targetFps }.minByOrNull { it.upper }
        val bestRange = fixedMatch ?: upperMatch ?: ranges.maxByOrNull { it.upper } ?: return null
        return chosenSize to bestRange
    }

    @SuppressLint("MissingPermission")
    fun startRecording(
        cameraId: String,
        previewSurface: Surface?,
        preset: SlowMotionPreset,
        orientationDegrees: Int,
        enableAudio: Boolean,
        onStarted: (actualFps: Int, size: Size) -> Unit,
        onError: (String) -> Unit
    ) {
        if (isRecording) return
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            onError("Camera permission missing for high-speed recording.")
            return
        }

        val resolved = findBestSupportedFpsRange(cameraId, preset)
        if (resolved == null) {
            onError("Constrained high-speed ${preset.label} is not supported on this sensor.")
            return
        }
        val (videoSize, fpsRange) = resolved
        val targetFps = fpsRange.upper

        startBackgroundThread()
        val tempFile = File(context.cacheDir, "ds_hs_${System.currentTimeMillis()}.mp4")
        outputTempFile = tempFile

        val hasAudioPerm = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val recordAudio = enableAudio && hasAudioPerm && targetFps <= 120

        val recorder = prepareMediaRecorder(
            outFile = tempFile,
            size = videoSize,
            fps = targetFps,
            orientationDegrees = orientationDegrees,
            withAudio = recordAudio
        ) ?: prepareMediaRecorder(
            outFile = tempFile,
            size = videoSize,
            fps = targetFps,
            orientationDegrees = orientationDegrees,
            withAudio = false
        )

        if (recorder == null) {
            onError("Unable to configure high-speed video encoder for ${videoSize.width}x${videoSize.height} @ ${targetFps}fps.")
            stopBackgroundThread()
            return
        }
        mediaRecorder = recorder

        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createConstrainedSession(
                        camera = camera,
                        previewSurface = previewSurface,
                        recorderSurface = recorder.surface,
                        fpsRange = fpsRange,
                        onReady = {
                            runCatching {
                                recorder.start()
                                isRecording = true
                                recordingStartMs = System.currentTimeMillis()
                                onStarted(targetFps, videoSize)
                            }.onFailure { e ->
                                Log.e(TAG, "MediaRecorder start failed", e)
                                cleanupInternal()
                                onError("High-speed recorder start failed: ${e.localizedMessage}")
                            }
                        },
                        onSessionError = { msg ->
                            cleanupInternal()
                            onError(msg)
                        }
                    )
                }

                override fun onDisconnected(camera: CameraDevice) {
                    cleanupInternal()
                    onError("Camera disconnected during high-speed session.")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    cleanupInternal()
                    onError("Camera2 high-speed error code $error")
                }
            }, cameraHandler)
        } catch (e: Exception) {
            cleanupInternal()
            onError(e.localizedMessage ?: "Failed to open Camera2 for high-speed video.")
        }
    }

    private fun createConstrainedSession(
        camera: CameraDevice,
        previewSurface: Surface?,
        recorderSurface: Surface,
        fpsRange: Range<Int>,
        onReady: () -> Unit,
        onSessionError: (String) -> Unit
    ) {
        val surfaces = buildList {
            if (previewSurface != null && previewSurface.isValid) add(previewSurface)
            add(recorderSurface)
        }
        val stateCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                val hs = session as? CameraConstrainedHighSpeedCaptureSession
                if (hs == null) {
                    onSessionError("Device did not return a Constrained High-Speed session.")
                    return
                }
                highSpeedSession = hs
                try {
                    val reqBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                        if (previewSurface != null && previewSurface.isValid) addTarget(previewSurface)
                        addTarget(recorderSurface)
                        set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                    }
                    val burstList = hs.createHighSpeedRequestList(reqBuilder.build())
                    hs.setRepeatingBurst(burstList, null, cameraHandler)
                    onReady()
                } catch (e: Exception) {
                    onSessionError("High-speed repeating burst failed: ${e.localizedMessage}")
                }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                onSessionError("High-speed session configuration failed on sensor.")
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val outputConfigs = surfaces.map { OutputConfiguration(it) }
                val config = SessionConfiguration(
                    SessionConfiguration.SESSION_HIGH_SPEED,
                    outputConfigs,
                    Executors.newSingleThreadExecutor(),
                    stateCallback
                )
                camera.createCaptureSession(config)
            } else {
                @Suppress("DEPRECATION")
                camera.createConstrainedHighSpeedCaptureSession(surfaces, stateCallback, cameraHandler)
            }
        } catch (e: Exception) {
            onSessionError(e.localizedMessage ?: "Cannot create high-speed session.")
        }
    }

    private fun prepareMediaRecorder(
        outFile: File,
        size: Size,
        fps: Int,
        orientationDegrees: Int,
        withAudio: Boolean
    ): MediaRecorder? {
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            if (withAudio) {
                mr.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            }
            mr.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setOutputFile(outFile.absolutePath)
            val bitrate = when {
                size.height >= 2160 -> 80_000_000
                fps >= 240 -> 45_000_000
                fps >= 120 -> 30_000_000
                else -> 18_000_000
            }
            mr.setVideoEncodingBitRate(bitrate)
            mr.setVideoFrameRate(fps)
            mr.setCaptureRate(fps.toDouble())
            mr.setVideoSize(size.width, size.height)
            mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (withAudio) {
                mr.setAudioEncodingBitRate(192_000)
                mr.setAudioSamplingRate(48_000)
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            }
            mr.setOrientationHint(orientationDegrees)
            mr.prepare()
            mr
        } catch (e: Exception) {
            Log.w(TAG, "MediaRecorder prepare failed (audio=$withAudio): ${e.message}")
            runCatching { mr.reset(); mr.release() }
            null
        }
    }

    suspend fun stopAndSave(): Uri? {
        if (!isRecording) {
            cleanupInternal()
            return null
        }
        isRecording = false
        runCatching { highSpeedSession?.stopRepeating() }
        runCatching { highSpeedSession?.abortCaptures() }
        runCatching { mediaRecorder?.stop() }
        val file = outputTempFile
        cleanupInternal()
        return if (file != null && file.exists() && file.length() > 1024L) {
            val uri = mediaRepository.saveVideoFileToGallery(file, prefix = "DS_SLOMO")
            file.delete()
            uri
        } else {
            file?.delete()
            null
        }
    }

    fun isActivelyRecording(): Boolean = isRecording

    fun getElapsedMs(): Long = if (isRecording) (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(0L) else 0L

    fun release() {
        isRecording = false
        cleanupInternal()
    }

    private fun cleanupInternal() {
        runCatching { highSpeedSession?.close() }
        highSpeedSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { mediaRecorder?.reset(); mediaRecorder?.release() }
        mediaRecorder = null
        stopBackgroundThread()
    }

    private fun startBackgroundThread() {
        if (cameraThread == null) {
            cameraThread = HandlerThread("DsHighSpeedCamThread").also { it.start() }
            cameraHandler = Handler(cameraThread!!.looper)
        }
    }

    private fun stopBackgroundThread() {
        runCatching {
            cameraThread?.quitSafely()
            cameraThread?.join(250L)
        }
        cameraThread = null
        cameraHandler = null
    }
}
