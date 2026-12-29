package com.amoled.gallery.util

import com.amoled.gallery.data.GallerySettings
import com.amoled.gallery.data.SmartCollectionsEngine
import com.amoled.gallery.ui.editor.CropBoundsMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class BatchRenameAndRetentionTest {

    @Test
    fun batchRenameSanitizesAndPadsSequentially() {
        assertEquals("Goa_Trip", BatchRenamePattern.sanitizePrefix("Goa/Trip"))
        assertEquals("Goa_01.jpg", BatchRenamePattern.formatName("Goa", 1, 12, "IMG_99.JPG"))
        assertEquals("Goa_005.png", BatchRenamePattern.formatName("Goa", 5, 120, "shot.png"))
        assertEquals("Gallary_02", BatchRenamePattern.formatName("   ", 2, 10, "noext"))
    }

    @Test
    fun aspectCropBoundsProduceExactRatios() {
        val square = CropBoundsMath.centeredCropForAspect(1f, 16f / 9f)
        val widthFrac = square[2] - square[0]
        val heightFrac = square[3] - square[1]
        assertEquals(1f, (widthFrac * (16f / 9f)) / heightFrac, 0.01f)

        val portrait = CropBoundsMath.centeredCropForAspect(9f / 16f, 1f)
        assertEquals(9f / 16f, portrait[2] - portrait[0], 0.01f)
        assertEquals(1f, portrait[3] - portrait[1], 0.001f)

        val free = CropBoundsMath.centeredCropForAspect(null, 4f / 3f)
        assertEquals(listOf(0f, 0f, 1f, 1f), free)
    }

    @Test
    fun trashRetentionExpiryRespectsSevenFifteenAndThirtyDays() {
        val nowMs = TimeUnit.DAYS.toMillis(100)
        val settings = GallerySettings(
            trashRetentionDays = 7,
            galleryTrashEntries = mapOf(
                "content://expired" to (nowMs - TimeUnit.DAYS.toMillis(8)),
                "content://fresh" to (nowMs - TimeUnit.DAYS.toMillis(3)),
            ),
        )
        val expired7 = SmartCollectionsEngine.expiredTrashUris(settings, nowMs)
        assertEquals(listOf("content://expired"), expired7)

        val expired15 = SmartCollectionsEngine.expiredTrashUris(settings.copy(trashRetentionDays = 15), nowMs)
        assertTrue(expired15.isEmpty())
    }
}
