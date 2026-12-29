package com.amoled.gallery.phase2

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Real on-device BackgroundRemover exporting transparent ARGB PNGs directly into MediaStore.
 */
class OnDeviceBackgroundRemover(private val context: Context) : BackgroundRemover {

    override val isAvailable: Boolean = true

    override suspend fun removeBackground(imageUri: Uri): Phase2Result<Bitmap> =
        when (val res = removeBackgroundWithInfo(imageUri)) {
            is Phase2Result.Success -> Phase2Result.Success(res.value.bitmap)
            is Phase2Result.Unavailable -> res
            is Phase2Result.NotImplemented -> res
        }

    suspend fun removeBackgroundWithInfo(imageUri: Uri): Phase2Result<SegmentationOutput> =
        withContext(Dispatchers.IO) {
            try {
                val output = OnDeviceSegmenter.segmentForegroundDetailed(context, imageUri, focusPoint = null)
                Phase2Result.Success(output)
            } catch (e: Exception) {
                Phase2Result.Unavailable("Background removal failed: ${e.message ?: "Error"}")
            }
        }

    override suspend fun exportTransparentPng(cutout: Bitmap, displayName: String): Phase2Result<Uri> =
        withContext(Dispatchers.IO) {
            try {
                val safeBase = displayName.substringBeforeLast('.').ifBlank { "cutout" }
                val fileName = "${safeBase}_nobg_${System.currentTimeMillis()}.png"
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Gallary")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Phase2Result.Unavailable("Failed to create MediaStore entry")

                resolver.openOutputStream(uri)?.use { out ->
                    cutout.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: return@withContext Phase2Result.Unavailable("Failed to write PNG output")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                Phase2Result.Success(uri)
            } catch (e: Exception) {
                Phase2Result.Unavailable("Export failed: ${e.message ?: "Error"}")
            }
        }
}
