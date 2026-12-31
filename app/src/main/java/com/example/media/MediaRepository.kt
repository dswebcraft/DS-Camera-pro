package com.example.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class MediaType { PHOTO, VIDEO }

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val type: MediaType,
    val dateAddedSec: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long = 0L,
    val bucketName: String = "DS Camera Pro",
    val mimeType: String = ""
)

data class MediaExifDetails(
    val resolution: String,
    val fileSizeFormatted: String,
    val mimeType: String,
    val cameraModel: String,
    val iso: String,
    val shutterSpeed: String,
    val aperture: String,
    val focalLength: String,
    val dateTaken: String
)

class MediaRepository(private val context: Context) {

    companion object {
        const val PHOTO_ALBUM_PATH = "Pictures/DS Camera Pro"
        const val VIDEO_ALBUM_PATH = "Movies/DS Camera Pro"
        const val BUCKET_LABEL = "DS Camera Pro"
    }

    fun observeDeviceMedia(): Flow<List<MediaItem>> = callbackFlow {
        val resolver = context.contentResolver
        val sendUpdate = {
            trySend(queryMediaSync())
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                sendUpdate()
            }
        }
        resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        sendUpdate()
        awaitClose {
            resolver.unregisterContentObserver(observer)
        }
    }

    suspend fun refreshMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        queryMediaSync()
    }

    private fun queryMediaSync(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        items += queryImages()
        items += queryVideos()
        return items.sortedByDescending { it.dateAddedSec }
    }

    private fun queryImages(): List<MediaItem> {
        val list = mutableListOf<MediaItem>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE
        )
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        } else {
            "${MediaStore.Images.Media.DATA} LIKE ?"
        }
        val selectionArgs = arrayOf("%DS Camera Pro%")

        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    list.add(
                        MediaItem(
                            id = id,
                            uri = uri,
                            displayName = cursor.getString(nameCol) ?: "IMG_$id",
                            type = MediaType.PHOTO,
                            dateAddedSec = cursor.getLong(dateCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            width = cursor.getInt(wCol),
                            height = cursor.getInt(hCol),
                            bucketName = cursor.getString(bucketCol) ?: BUCKET_LABEL,
                            mimeType = cursor.getString(mimeCol) ?: "image/jpeg"
                        )
                    )
                }
            }
        }
        return list
    }

    private fun queryVideos(): List<MediaItem> {
        val list = mutableListOf<MediaItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.MIME_TYPE
        )
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
        } else {
            "${MediaStore.Video.Media.DATA} LIKE ?"
        }
        val selectionArgs = arrayOf("%DS Camera Pro%")

        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    list.add(
                        MediaItem(
                            id = id,
                            uri = uri,
                            displayName = cursor.getString(nameCol) ?: "VID_$id",
                            type = MediaType.VIDEO,
                            dateAddedSec = cursor.getLong(dateCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            width = cursor.getInt(wCol),
                            height = cursor.getInt(hCol),
                            durationMs = cursor.getLong(durCol),
                            bucketName = cursor.getString(bucketCol) ?: BUCKET_LABEL,
                            mimeType = cursor.getString(mimeCol) ?: "video/mp4"
                        )
                    )
                }
            }
        }
        return list
    }

    fun createPhotoContentValues(
        fileName: String,
        mimeType: String = "image/jpeg",
        markPending: Boolean = false
    ): ContentValues {
        return ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, PHOTO_ALBUM_PATH)
                if (markPending) {
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
        }
    }

    fun createVideoContentValues(fileName: String): ContentValues {
        return ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, VIDEO_ALBUM_PATH)
            }
        }
    }

    fun notifyMediaSaved(uri: Uri) {
        runCatching {
            context.contentResolver.notifyChange(uri, null)
            context.contentResolver.notifyChange(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null)
        }
    }

    suspend fun saveBitmapToGallery(
        bitmap: Bitmap,
        prefix: String = "DS_PRO",
        mimeType: String = "image/jpeg",
        quality: Int = 98,
        exifAttributes: Map<String, String> = emptyMap()
    ): Uri? = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val isPng = mimeType.contains("png", ignoreCase = true)
        val effectiveMime = if (isPng) "image/png" else "image/jpeg"
        val ext = if (isPng) "png" else "jpg"
        val fileName = "${prefix}_$stamp.$ext"
        val resolver = context.contentResolver
        val values = createPhotoContentValues(fileName, effectiveMime, markPending = true)
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                val format = if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                val ok = bitmap.compress(format, quality.coerceIn(85, 100), out)
                if (!ok) throw IllegalStateException("Bitmap compression failed")
                out.flush()
            } ?: throw IllegalStateException("Unable to open gallery output stream")

            if (!isPng) {
                runCatching {
                    resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                        val exif = ExifInterface(pfd.fileDescriptor)
                        exifAttributes.forEach { (tag, value) ->
                            // Bitmap pixels are already oriented & mirrored cleanly, so avoid inheriting old Orientation flips
                            if (tag != ExifInterface.TAG_ORIENTATION) {
                                exif.setAttribute(tag, value)
                            }
                        }
                        if (!exifAttributes.containsKey(ExifInterface.TAG_MAKE)) {
                            exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
                        }
                        if (!exifAttributes.containsKey(ExifInterface.TAG_MODEL)) {
                            exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
                        }
                        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "DS Camera Pro (DSWebcraft)")
                        if (!exifAttributes.containsKey(ExifInterface.TAG_DATETIME_ORIGINAL)) {
                            exif.setAttribute(
                                ExifInterface.TAG_DATETIME_ORIGINAL,
                                SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date())
                            )
                        }
                        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                        exif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, bitmap.width.toString())
                        exif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, bitmap.height.toString())
                        exif.saveAttributes()
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val publishValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, publishValues, null, null)
            }
            notifyMediaSaved(uri)
            uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    suspend fun readExifTagMap(uri: Uri): Map<String, String> = withContext(Dispatchers.IO) {
        val tags = mutableMapOf<String, String>()
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                listOf(
                    ExifInterface.TAG_MAKE,
                    ExifInterface.TAG_MODEL,
                    ExifInterface.TAG_ISO_SPEED_RATINGS,
                    ExifInterface.TAG_EXPOSURE_TIME,
                    ExifInterface.TAG_F_NUMBER,
                    ExifInterface.TAG_FOCAL_LENGTH,
                    ExifInterface.TAG_WHITE_BALANCE,
                    ExifInterface.TAG_DATETIME_ORIGINAL
                ).forEach { key ->
                    exif.getAttribute(key)?.let { tags[key] = it }
                }
            }
        }
        tags
    }

    suspend fun saveVideoFileToGallery(
        sourceFile: File,
        prefix: String = "DS_VID"
    ): Uri? = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "${prefix}_$stamp.mp4"
        val resolver = context.contentResolver
        val values = createVideoContentValues(fileName)
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }
            notifyMediaSaved(uri)
            uri
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    suspend fun loadBitmap(uri: Uri, maxDim: Int = 4096): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return@withContext null

            val orientation = resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL

            val m = Matrix()
            var needsTransform = true
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    m.postRotate(90f)
                    m.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    m.postRotate(270f)
                    m.postScale(-1f, 1f)
                }
                else -> needsTransform = false
            }

            if (needsTransform) {
                val transformed = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
                if (transformed !== decoded) decoded.recycle()
                transformed
            } else {
                decoded
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun deleteMedia(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }

    suspend fun readExifDetails(item: MediaItem): MediaExifDetails = withContext(Dispatchers.IO) {
        var iso = "Auto"
        var shutter = "Auto"
        var aperture = "f/1.8"
        var focal = "24mm eq"
        var model = Build.MODEL
        var dateTaken = SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault())
            .format(Date(item.dateAddedSec * 1000L))

        if (item.type == MediaType.PHOTO) {
            runCatching {
                context.contentResolver.openInputStream(item.uri)?.use { stream ->
                    val exif = ExifInterface(stream)
                    exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let { iso = "ISO $it" }
                    exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()?.let { exp ->
                        shutter = if (exp > 0 && exp < 1.0) "1/${(1.0 / exp).toInt()}s" else String.format(Locale.US, "%.2fs", exp)
                    }
                    exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { aperture = "f/$it" }
                    exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { focal = "${it}mm" }
                    exif.getAttribute(ExifInterface.TAG_MODEL)?.let { model = it }
                    exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { dateTaken = it }
                }
            }
        }

        val sizeMb = item.sizeBytes / (1024f * 1024f)
        val sizeText = if (sizeMb >= 1f) String.format(Locale.US, "%.2f MB", sizeMb)
        else "${(item.sizeBytes / 1024L).coerceAtLeast(1)} KB"

        MediaExifDetails(
            resolution = "${item.width} × ${item.height}",
            fileSizeFormatted = sizeText,
            mimeType = item.mimeType.ifBlank { if (item.type == MediaType.PHOTO) "image/jpeg" else "video/mp4" },
            cameraModel = model,
            iso = iso,
            shutterSpeed = shutter,
            aperture = aperture,
            focalLength = focal,
            dateTaken = dateTaken
        )
    }
}
