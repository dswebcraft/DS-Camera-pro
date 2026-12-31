package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

enum class VideoFilterPreset(val label: String) {
    NONE("Natural"),
    CINEMATIC("Cinematic"),
    VIVID("Vivid"),
    WARM("Golden"),
    MONO("Monochrome")
}

enum class VideoExportQuality(val label: String, val maxBitrateNote: String) {
    ORIGINAL("Original Lossless Trim", "Fast remux"),
    FHD_1080P("1080p High", "16 Mbps"),
    HD_720P("720p Compact", "8 Mbps")
}

data class VideoMetadataInfo(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val thumbnails: List<Bitmap>
)

data class VideoEditConfig(
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val rotationDegrees: Int = 0,
    val speedFactor: Float = 1.0f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val filter: VideoFilterPreset = VideoFilterPreset.NONE,
    val quality: VideoExportQuality = VideoExportQuality.ORIGINAL
)

object VideoEditorEngine {

    suspend fun inspectVideo(context: Context, uri: Uri, thumbCount: Int = 8): VideoMetadataInfo =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 1920
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 1080
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0

                val thumbs = mutableListOf<Bitmap>()
                if (duration > 0L) {
                    val stepUs = (duration * 1000L) / max(1, thumbCount)
                    for (i in 0 until thumbCount) {
                        val timeUs = (i * stepUs) + stepUs / 2
                        val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (frame != null) {
                            val scaled = Bitmap.createScaledBitmap(frame, 140, 100, true)
                            if (scaled !== frame) frame.recycle()
                            thumbs.add(scaled)
                        }
                    }
                }
                VideoMetadataInfo(duration, width, height, rotation, thumbs)
            } finally {
                runCatching { retriever.release() }
            }
        }

    /**
     * Trims and applies orientation/speed adjustments via MediaExtractor + MediaMuxer
     * directly to a temporary MP4 file, then returns it for MediaStore saving.
     */
    suspend fun exportTrimmedVideo(
        context: Context,
        sourceUri: Uri,
        config: VideoEditConfig,
        baseRotation: Int
    ): File = withContext(Dispatchers.IO) {
        val outFile = File(context.cacheDir, "ds_edited_${System.currentTimeMillis()}.mp4")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            extractor.setDataSource(context, sourceUri, null)
            val trackCount = extractor.trackCount
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackIndexMap = mutableMapOf<Int, Int>()
            var maxBufferSize = 1024 * 1024

            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                val isVideo = mime.startsWith("video/")
                val isAudio = mime.startsWith("audio/")
                // Skip audio when speed != 1.0x to prevent pitch desync on remux
                if (isVideo || (isAudio && config.speedFactor == 1.0f)) {
                    extractor.selectTrack(i)
                    val dstIndex = muxer.addTrack(format)
                    trackIndexMap[i] = dstIndex
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = max(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }

            val totalRotation = (baseRotation + config.rotationDegrees) % 360
            muxer.setOrientationHint(totalRotation)
            muxer.start()

            val startUs = max(0L, config.trimStartMs * 1000L)
            val endUs = if (config.trimEndMs > config.trimStartMs) config.trimEndMs * 1000L else Long.MAX_VALUE
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()
            val speed = config.speedFactor.coerceIn(0.125f, 4.0f)

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break

                if (sampleTimeUs >= startUs) {
                    val trackIndex = extractor.sampleTrackIndex
                    val dstTrack = trackIndexMap[trackIndex]
                    if (dstTrack != null) {
                        bufferInfo.presentationTimeUs = ((sampleTimeUs - startUs) / speed).toLong()
                        bufferInfo.flags = extractor.sampleFlags
                        muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                    }
                }
                extractor.advance()
            }
            outFile
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    suspend fun detectVideoFrameRate(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        val fps = fmt.getInteger(MediaFormat.KEY_FRAME_RATE)
                        if (fps > 0) return@withContext fps
                    }
                    extractor.selectTrack(i)
                    var firstTs = -1L
                    var lastTs = -1L
                    var count = 0
                    while (count < 24) {
                        val ts = extractor.sampleTime
                        if (ts < 0) break
                        if (firstTs < 0) firstTs = ts
                        lastTs = ts
                        count++
                        extractor.advance()
                    }
                    if (count > 2 && lastTs > firstTs) {
                        val avgUs = (lastTs - firstTs).toDouble() / (count - 1)
                        return@withContext ((1_000_000.0 / avgUs).toInt()).coerceIn(1, 480)
                    }
                }
            }
            30
        } catch (_: Exception) {
            30
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Encodes a sequence of Bitmaps captured during Time-Lapse mode into a smooth MP4 file.
     */
    suspend fun encodeTimeLapseMp4(
        context: Context,
        frames: List<Bitmap>,
        fps: Int = 30
    ): File = withContext(Dispatchers.IO) {
        val outFile = File(context.cacheDir, "ds_timelapse_${System.currentTimeMillis()}.mp4")
        if (frames.isEmpty()) throw IllegalArgumentException("No time-lapse frames")

        // Align dimensions to multiples of 16 for hardware MediaCodec compatibility
        val width = ((min(1280, frames.first().width)) / 16) * 16
        val height = ((min(720, frames.first().height)) / 16) * 16
        val safeW = max(320, width)
        val safeH = max(240, height)

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, safeW, safeH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val frameDurationUs = 1_000_000L / fps

            frames.forEachIndexed { idx, bmp ->
                val scaled = if (bmp.width == safeW && bmp.height == safeH) bmp
                else Bitmap.createScaledBitmap(bmp, safeW, safeH, true)
                val yuv = bitmapToNV12(scaled, safeW, safeH)
                if (scaled !== bmp) scaled.recycle()

                val inputIndex = codec.dequeueInputBuffer(10_000L)
                if (inputIndex >= 0) {
                    val inputBuf = codec.getInputBuffer(inputIndex)
                    inputBuf?.clear()
                    inputBuf?.put(yuv)
                    codec.queueInputBuffer(inputIndex, 0, yuv.size, idx * frameDurationUs, 0)
                }

                drainEncoder(codec, muxer, bufferInfo, trackIndex, muxerStarted) { ti, started ->
                    trackIndex = ti
                    muxerStarted = started
                }
            }

            // Signal EOS
            val eosIndex = codec.dequeueInputBuffer(10_000L)
            if (eosIndex >= 0) {
                codec.queueInputBuffer(eosIndex, 0, 0, frames.size * frameDurationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            var eos = false
            while (!eos) {
                val outStatus = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                if (outStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                } else if (outStatus >= 0) {
                    val outBuf = codec.getOutputBuffer(outStatus)
                    if (outBuf != null && bufferInfo.size > 0 && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outStatus, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        eos = true
                    }
                } else if (outStatus == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    eos = true
                }
            }
            outFile
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private inline fun drainEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        currentTrack: Int,
        currentlyStarted: Boolean,
        onMuxerState: (Int, Boolean) -> Unit
    ) {
        var track = currentTrack
        var started = currentlyStarted
        while (true) {
            val outStatus = codec.dequeueOutputBuffer(bufferInfo, 0)
            if (outStatus == MediaCodec.INFO_TRY_AGAIN_LATER) break
            if (outStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!started) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    started = true
                    onMuxerState(track, started)
                }
            } else if (outStatus >= 0) {
                val outBuf = codec.getOutputBuffer(outStatus)
                if (outBuf != null && bufferInfo.size > 0 && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && started) {
                    outBuf.position(bufferInfo.offset)
                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(track, outBuf, bufferInfo)
                }
                codec.releaseOutputBuffer(outStatus, false)
            }
        }
    }

    private fun bitmapToNV12(bitmap: Bitmap, w: Int, h: Int): ByteArray {
        val argb = IntArray(w * h)
        bitmap.getPixels(argb, 0, w, 0, 0, w, h)
        val yuv = ByteArray(w * h * 3 / 2)
        var yIndex = 0
        var uvIndex = w * h
        for (j in 0 until h) {
            for (i in 0 until w) {
                val p = argb[j * w + i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yuv[yIndex++] = y.coerceIn(0, 255).toByte()
                if (j % 2 == 0 && i % 2 == 0 && uvIndex + 1 < yuv.size) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    yuv[uvIndex++] = u.coerceIn(0, 255).toByte()
                    yuv[uvIndex++] = v.coerceIn(0, 255).toByte()
                }
            }
        }
        return yuv
    }
}
