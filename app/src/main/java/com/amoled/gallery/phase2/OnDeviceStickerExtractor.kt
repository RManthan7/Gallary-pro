package com.amoled.gallery.phase2

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Real on-device StickerExtractor: lifts subject into a trimmed, anti-aliased transparent PNG,
 * copies to Android ClipboardManager via FileProvider, shares directly, or saves to Pictures/Gallary.
 */
class OnDeviceStickerExtractor(private val context: Context) : StickerExtractor {

    override val isAvailable: Boolean = true

    override suspend fun extractAtPoint(
        imageUri: Uri,
        normalizedTouchPoint: PointF,
    ): Phase2Result<ExtractedSticker> = withContext(Dispatchers.IO) {
        try {
            val segmented = OnDeviceSegmenter.segmentForeground(context, imageUri, normalizedTouchPoint)
            val trimmed = OnDeviceSegmenter.trimTransparentMargins(segmented, paddingPx = 14)
            if (trimmed !== segmented) segmented.recycle()
            Phase2Result.Success(
                ExtractedSticker(
                    bitmap = trimmed,
                    sourceUri = imageUri,
                    suggestedName = "sticker_${System.currentTimeMillis()}.png",
                )
            )
        } catch (e: Exception) {
            Phase2Result.Unavailable("Could not extract sticker: ${e.message ?: "Error"}")
        }
    }

    override suspend fun copyStickerToClipboard(sticker: ExtractedSticker): Phase2Result<Uri> =
        withContext(Dispatchers.IO) {
            try {
                val uri = writeStickerPng(sticker)
                withContext(Dispatchers.Main) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newUri(context.contentResolver, "Gallary Sticker", uri)
                    clipboard.setPrimaryClip(clip)
                }
                Phase2Result.Success(uri)
            } catch (e: Exception) {
                Phase2Result.Unavailable("Clipboard copy failed: ${e.message ?: "Error"}")
            }
        }

    suspend fun saveStickerToGallery(sticker: ExtractedSticker): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, sticker.suggestedName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Gallary")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Failed to create MediaStore entry")
            resolver.openOutputStream(uri)?.use { out ->
                sticker.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } ?: throw IllegalStateException("Failed to write sticker PNG")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        }
    }

    suspend fun shareSticker(sticker: ExtractedSticker): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = writeStickerPng(sticker)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share Sticker PNG")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            uri
        }
    }

    private fun writeStickerPng(sticker: ExtractedSticker): Uri {
        val dir = File(context.cacheDir, "stickers").apply { mkdirs() }
        val outFile = File(dir, sticker.suggestedName)
        FileOutputStream(outFile).use { out ->
            sticker.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }
}
