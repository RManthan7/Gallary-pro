package com.amoled.gallery.phase2

import android.graphics.Bitmap
import android.net.Uri

/**
 * Phase 2 interface for foreground subject segmentation and transparent background removal.
 */
interface BackgroundRemover {
    val isAvailable: Boolean
    suspend fun removeBackground(imageUri: Uri): Phase2Result<Bitmap>
    suspend fun exportTransparentPng(cutout: Bitmap, displayName: String): Phase2Result<Uri>
}

class StubBackgroundRemover : BackgroundRemover {
    override val isAvailable: Boolean = false

    override suspend fun removeBackground(imageUri: Uri): Phase2Result<Bitmap> =
        Phase2Result.NotImplemented("Background Removal")

    override suspend fun exportTransparentPng(cutout: Bitmap, displayName: String): Phase2Result<Uri> =
        Phase2Result.NotImplemented("Background Removal")
}
