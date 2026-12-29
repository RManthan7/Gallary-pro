package com.amoled.gallery.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCollectionsEngineTest {

    @Test
    fun customCollection_roundTripsEncodeDecode() {
        val original = CustomCollection(id = "custom_1234", name = "Trips", keyword = "Japan")
        val decoded = CustomCollection.decode(original.encode())
        assertNotNull(decoded)
        assertEquals(original, decoded)
    }

    @Test
    fun smartCollections_filtersHd4kVideoAndCollages() {
        val collage = MediaItem(
            id = 1L,
            uriString = "content://media/external/images/media/1",
            displayName = "Summer_Collage_01.jpg",
            bucketId = "b1",
            bucketName = "Pictures",
            relativePath = "Pictures/Collages",
            mimeType = "image/jpeg",
            isVideo = false,
            dateAddedSec = 100L,
            dateModifiedSec = 100L,
            sizeBytes = 1000L,
            width = 1080,
            height = 1080,
        )
        val video4k = MediaItem(
            id = 2L,
            uriString = "content://media/external/video/media/2",
            displayName = "VID_4K.mp4",
            bucketId = "b2",
            bucketName = "Camera",
            relativePath = "DCIM/Camera",
            mimeType = "video/mp4",
            isVideo = true,
            dateAddedSec = 200L,
            dateModifiedSec = 200L,
            sizeBytes = 50000L,
            width = 3840,
            height = 2160,
            durationMs = 24_000L,
        )
        val settings = GallerySettings(
            galleryTrashEntries = mapOf(collage.uriString to System.currentTimeMillis())
        )
        val collages = SmartCollectionsEngine.itemsForSmartCollection(
            SmartCollectionType.COLLAGES,
            listOf(collage, video4k),
            GallerySettings(),
        )
        val trash = SmartCollectionsEngine.itemsForSmartCollection(
            SmartCollectionType.TRASH,
            listOf(collage, video4k),
            settings,
        )
        val hdVideos = SmartCollectionsEngine.itemsForSmartCollection(
            SmartCollectionType.HD_4K_VIDEO,
            listOf(collage, video4k),
            settings,
        )
        assertEquals(1, collages.size)
        assertEquals(1, trash.size)
        assertEquals(1, hdVideos.size)
        assertTrue(hdVideos.first().is4KVideo)
    }
}
