package com.amoled.gallery.phase2

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Real on-device StickerExtractor: lifts subject into a trimmed transparent PNG,
 * copies to Android ClipboardManager via FileProvider, and supports direct PNG sharing.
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
                    val clip = ClipData.newUri(context.contentResolver, "AMOLED Gallery Sticker", uri)
                    clipboard.setPrimaryClip(clip)
                }
                Phase2Result.Success(uri)
            } catch (e: Exception) {
                Phase2Result.Unavailable("Clipboard copy failed: ${e.message ?: "Error"}")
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
