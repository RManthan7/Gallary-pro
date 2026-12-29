package com.amoled.gallery.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.amoled.gallery.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class MediaInspectorDetails(
    val cameraMakeModel: String? = null,
    val lens: String? = null,
    val aperture: String? = null,
    val shutterSpeed: String? = null,
    val iso: String? = null,
    val focalLength: String? = null,
    val dateTaken: String? = null,
    val gpsCoordinates: String? = null,
    val orientation: String? = null,
    val hasSensitiveExif: Boolean = false,
    val videoBitrateMbps: String? = null,
    val videoFrameRate: String? = null,
)

object MediaMetadataInspector {

    suspend fun inspect(context: Context, item: MediaItem): MediaInspectorDetails = withContext(Dispatchers.IO) {
        if (item.isVideo) {
            inspectVideo(context, item)
        } else {
            inspectPhoto(context, item)
        }
    }

    private fun inspectPhoto(context: Context, item: MediaItem): MediaInspectorDetails {
        return runCatching {
            context.contentResolver.openInputStream(item.uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
                val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
                val camera = when {
                    model.isNotEmpty() && make.isNotEmpty() && !model.startsWith(make, ignoreCase = true) -> "$make $model"
                    model.isNotEmpty() -> model
                    make.isNotEmpty() -> make
                    else -> null
                }
                val lens = exif.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotEmpty() }
                val fNum = exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.toDoubleOrNull()?.let {
                    String.format(Locale.US, "ƒ/%.1f", it)
                }
                val shutter = exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()?.let { sec ->
                    if (sec >= 1.0) String.format(Locale.US, "%.1fs", sec)
                    else if (sec > 0.0) "1/${Math.round(1.0 / sec)}s"
                    else null
                }
                val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                    ?.takeIf { it.isNotBlank() }?.let { "ISO $it" }
                val focal = exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { raw ->
                    val parts = raw.split('/')
                    val mm = if (parts.size == 2) {
                        val n = parts[0].toDoubleOrNull()
                        val d = parts[1].toDoubleOrNull()
                        if (n != null && d != null && d != 0.0) n / d else null
                    } else raw.toDoubleOrNull()
                    mm?.let { String.format(Locale.US, "%.1f mm", it) }
                }
                val dateTaken = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.takeIf { it.isNotBlank() }
                val latLong = exif.latLong
                val gps = latLong?.let {
                    String.format(Locale.US, "%.5f, %.5f", it[0], it[1])
                }
                val orientationInt = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                val orientation = when (orientationInt) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> "90° CW"
                    ExifInterface.ORIENTATION_ROTATE_180 -> "180°"
                    ExifInterface.ORIENTATION_ROTATE_270 -> "270° CW"
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> "Flipped H"
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> "Flipped V"
                    else -> null
                }
                val sensitive = gps != null || camera != null || lens != null || dateTaken != null
                MediaInspectorDetails(
                    cameraMakeModel = camera,
                    lens = lens,
                    aperture = fNum,
                    shutterSpeed = shutter,
                    iso = iso,
                    focalLength = focal,
                    dateTaken = dateTaken,
                    gpsCoordinates = gps,
                    orientation = orientation,
                    hasSensitiveExif = sensitive,
                )
            } ?: MediaInspectorDetails()
        }.getOrDefault(MediaInspectorDetails())
    }

    private fun inspectVideo(context: Context, item: MediaItem): MediaInspectorDetails {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, item.uri)
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull()
                ?.let { String.format(Locale.US, "%.1f Mbps", it / 1_000_000.0) }
            val fps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                    ?.toFloatOrNull()
                    ?.let { String.format(Locale.US, "%.0f fps", it) }
            } else null
            val location = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
                ?.takeIf { it.isNotBlank() }
            MediaInspectorDetails(
                videoBitrateMbps = bitrate,
                videoFrameRate = fps,
                gpsCoordinates = location,
                hasSensitiveExif = location != null,
            )
        } catch (_: Exception) {
            MediaInspectorDetails()
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Captures the exact video frame at [positionMs] as a lossless PNG in Pictures/Gallary.
     */
    suspend fun captureVideoFrameToPng(
        context: Context,
        item: MediaItem,
        positionMs: Long,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            val frame: Bitmap = try {
                retriever.setDataSource(context, item.uri)
                retriever.getFrameAtTime(
                    positionMs.coerceAtLeast(0L) * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                ) ?: throw IllegalStateException("Could not extract frame at ${positionMs}ms")
            } finally {
                runCatching { retriever.release() }
            }

            try {
                val baseName = item.displayName.substringBeforeLast('.')
                val sec = String.format(Locale.US, "%.2fs", positionMs / 1000.0).replace('.', '_')
                val fileName = "${baseName}_frame_${sec}_${System.currentTimeMillis() % 10000}.png"
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Gallary")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                }
                val resolver = context.contentResolver
                val outUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Failed to create MediaStore entry")

                resolver.openOutputStream(outUri)?.use { out ->
                    check(frame.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG compression failed" }
                } ?: throw IllegalStateException("Failed to open output stream")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(outUri, values, null, null)
                }
                outUri
            } finally {
                frame.recycle()
            }
        }
    }
}
