package com.amoled.gallery.phase2

import com.amoled.gallery.data.GallerySettings
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.data.SmartCollectionsEngine
import com.amoled.gallery.data.SmartTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaQualityAndSmartTagsTest {

    @Test
    fun dHash_andHammingDistance_detectIdenticalAndDifferentPatterns() {
        val gradA = FloatArray(72) { (it % 9).toFloat() }
        val gradB = FloatArray(72) { (it % 9).toFloat() + 0.5f }
        val inverted = FloatArray(72) { 10f - (it % 9).toFloat() }

        val hashA = MediaQualityMath.computeDHashFromLuma(gradA)
        val hashB = MediaQualityMath.computeDHashFromLuma(gradB)
        val hashInv = MediaQualityMath.computeDHashFromLuma(inverted)

        assertEquals(0, MediaQualityMath.hammingDistance(hashA, hashB))
        assertTrue(MediaQualityMath.hammingDistance(hashA, hashInv) > MediaQualityMath.DUPLICATE_MAX_HAMMING)
    }

    @Test
    fun laplacianVariance_distinguishesFlatVsSharpImage() {
        val flat = FloatArray(16 * 16) { 128f }
        val checkerboard = FloatArray(16 * 16) { idx ->
            val x = idx % 16
            val y = idx / 16
            if ((x + y) % 2 == 0) 20f else 230f
        }
        val flatScore = MediaQualityMath.laplacianVariance(flat, 16, 16)
        val sharpScore = MediaQualityMath.laplacianVariance(checkerboard, 16, 16)

        assertTrue(flatScore < MediaQualityMath.BLUR_VARIANCE_THRESHOLD)
        assertTrue(sharpScore > MediaQualityMath.BLUR_VARIANCE_THRESHOLD)
    }

    @Test
    fun smartTags_matchesReceiptsAndDocumentsViaOcrIndex() {
        val img = MediaItem(
            id = 10L,
            uriString = "content://media/external/images/media/10",
            displayName = "IMG_9912.jpg",
            bucketId = "cam",
            bucketName = "Camera",
            relativePath = "DCIM/Camera",
            mimeType = "image/jpeg",
            isVideo = false,
            dateAddedSec = 500L,
            dateModifiedSec = 500L,
            sizeBytes = 20000L,
            width = 1080,
            height = 1920,
        )
        val ocr = mapOf(img.uriString to "tax invoice subtotal 450.00 grand total 531.00 paid via upi")
        val receipts = SmartCollectionsEngine.itemsForSmartTag(SmartTag.RECEIPTS, listOf(img), GallerySettings(), ocr)
        assertEquals(1, receipts.size)
    }
}
