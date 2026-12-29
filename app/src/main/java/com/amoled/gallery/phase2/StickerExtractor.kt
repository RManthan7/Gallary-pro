package com.amoled.gallery.phase2

import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri

data class ExtractedSticker(
    val bitmap: Bitmap,
    val sourceUri: Uri,
    val suggestedName: String,
)

/**
 * Phase 2 interface for long-press subject lift & sticker copy to clipboard / PNG export.
 */
interface StickerExtractor {
    val isAvailable: Boolean
    suspend fun extractAtPoint(
        imageUri: Uri,
        normalizedTouchPoint: PointF,
    ): Phase2Result<ExtractedSticker>
    suspend fun copyStickerToClipboard(sticker: ExtractedSticker): Phase2Result<Uri>
}

class StubStickerExtractor : StickerExtractor {
    override val isAvailable: Boolean = false

    override suspend fun extractAtPoint(
        imageUri: Uri,
        normalizedTouchPoint: PointF,
    ): Phase2Result<ExtractedSticker> =
        Phase2Result.NotImplemented("Long-Press Sticker Copy")

    override suspend fun copyStickerToClipboard(sticker: ExtractedSticker): Phase2Result<Uri> =
        Phase2Result.NotImplemented("Long-Press Sticker Copy")
}
