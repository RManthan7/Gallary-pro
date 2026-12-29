package com.amoled.gallery.phase2

import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri

data class EraseMaskRequest(
    val sourceUri: Uri,
    val maskBitmap: Bitmap,
    val regionHint: RectF? = null,
)

/**
 * Phase 2 interface for mask-guided smart object removal / inpainting.
 */
interface ObjectEraser {
    val isAvailable: Boolean
    suspend fun eraseMaskedRegion(request: EraseMaskRequest): Phase2Result<Bitmap>
}

class StubObjectEraser : ObjectEraser {
    override val isAvailable: Boolean = false

    override suspend fun eraseMaskedRegion(request: EraseMaskRequest): Phase2Result<Bitmap> =
        Phase2Result.NotImplemented("Smart Object Erase")
}
