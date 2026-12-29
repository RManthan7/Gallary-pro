package com.amoled.gallery.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.amoled.gallery.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Converts HEIF/HEIC images into widely compatible JPEG files before sharing or export.
 */
object HeifConverter {
    suspend fun convertToJpegFile(
        context: Context,
        sourceUri: Uri,
        outputDir: File,
        baseName: String,
        quality: Int = 92,
    ): File = withContext(Dispatchers.IO) {
        outputDir.mkdirs()
        val bitmap = decodeBitmap(context, sourceUri)
            ?: throw IllegalStateException("Unable to decode image for HEIF conversion")
        val target = File(outputDir, "${baseName.substringBeforeLast('.')}.jpg")
        FileOutputStream(target).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(70, 100), out)
        }
        bitmap.recycle()
        target
    }

    fun decodeBitmap(context: Context, uri: Uri): Bitmap? =
        decodeBoundedBitmap(context, uri, maxSide = 2048)

    fun decodeBoundedBitmap(context: Context, uri: Uri, maxSide: Int): Bitmap? {
        val targetMax = maxSide.coerceAtLeast(128)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = true
                    val srcW = info.size.width
                    val srcH = info.size.height
                    val longest = maxOf(srcW, srcH)
                    if (longest > targetMax && longest > 0) {
                        val scale = targetMax.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (srcW * scale).toInt().coerceAtLeast(1),
                            (srcH * scale).toInt().coerceAtLeast(1),
                        )
                    }
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                val longest = maxOf(bounds.outWidth, bounds.outHeight)
                var sample = 1
                while (longest / (sample * 2) >= targetMax) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inMutable = true
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Prepares secure share intents with optional EXIF metadata stripping (GPS, device info,
 * timestamps) and HEIF-to-JPEG conversion using FileProvider.
 */
object SecureShareHelper {

    private val sensitiveExifTags = listOf(
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_SPEED,
        ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_CAMERA_OWNER_NAME,
        ExifInterface.TAG_BODY_SERIAL_NUMBER,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_USER_COMMENT,
    )

    suspend fun launchShare(
        context: Context,
        items: List<MediaItem>,
        stripMetadata: Boolean,
        convertHeif: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(items.isNotEmpty()) { "No media selected to share" }
            val shareDir = File(context.cacheDir, "secure_share").apply { mkdirs() }
            val uris = ArrayList<Uri>(items.size)
            val authority = "${context.packageName}.fileprovider"

            for (item in items) {
                val shouldProcessImage = !item.isVideo && (stripMetadata || (convertHeif && item.isHeif))
                if (shouldProcessImage) {
                    val tempFile = if (convertHeif && item.isHeif) {
                        HeifConverter.convertToJpegFile(
                            context = context,
                            sourceUri = item.uri,
                            outputDir = shareDir,
                            baseName = "safe_${item.id}_${item.displayName}"
                        )
                    } else {
                        val ext = item.displayName.substringAfterLast('.', "jpg")
                        val file = File(shareDir, "safe_${item.id}.$ext")
                        context.contentResolver.openInputStream(item.uri)?.use { input ->
                            FileOutputStream(file).use { output -> input.copyTo(output) }
                        } ?: throw IllegalStateException("Cannot read ${item.displayName}")
                        file
                    }

                    if (stripMetadata) {
                        stripExif(tempFile)
                    }

                    uris.add(FileProvider.getUriForFile(context, authority, tempFile))
                } else {
                    uris.add(item.uri)
                }
            }

            val mimeType = when {
                items.all { !it.isVideo } -> if (convertHeif) "image/jpeg" else "image/*"
                items.all { it.isVideo } -> "video/*"
                else -> "*/*"
            }

            val shareIntent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = mimeType
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                }
            }.apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            val chooser = Intent.createChooser(shareIntent, "Share via")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        }
    }

    private fun stripExif(file: File) {
        try {
            val exif = ExifInterface(file.absolutePath)
            sensitiveExifTags.forEach { tag ->
                exif.setAttribute(tag, null)
            }
            exif.saveAttributes()
        } catch (_: Exception) {
            // Non-EXIF formats (PNG/WebP) safely skip metadata stripping
        }
    }
}
