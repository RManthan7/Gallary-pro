package com.amoled.gallery.phase2

import com.amoled.gallery.data.EventHighlightsEngine
import com.amoled.gallery.data.GallerySettings
import com.amoled.gallery.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceConsolidationAndHighlightsTest {

    @Test
    fun consolidateClusters_mergesSplitSeedsOfSamePersonIntoOneCluster() {
        val base = FaceClusteringMath.normalize(floatArrayOf(0.8f, 0.5f, 0.3f, 0.1f))
        val slightVar1 = FaceClusteringMath.normalize(floatArrayOf(0.79f, 0.52f, 0.31f, 0.11f))
        val slightVar2 = FaceClusteringMath.normalize(floatArrayOf(0.81f, 0.48f, 0.29f, 0.12f))
        val different = FaceClusteringMath.normalize(floatArrayOf(-0.6f, 0.2f, 0.7f, -0.3f))

        val clusters = listOf(
            FaceCluster("c1", "Person 1", null, listOf(), null, base),
            FaceCluster("c2", "Person 2", null, listOf(), null, slightVar1),
            FaceCluster("c3", "Person 3", null, listOf(), null, slightVar2),
            FaceCluster("c4", "Person 4", null, listOf(), null, different),
        )

        val merged = FaceClusteringMath.consolidateClusters(clusters)
        assertEquals(2, merged.size)
    }

    @Test
    fun eventHighlights_groupsBurstSeparatedByLongGap() {
        val day1 = 1_700_000_000L
        val day5 = day1 + 4L * 86_400L
        val items = listOf(
            sampleItem(1, day1),
            sampleItem(2, day1 + 600),
            sampleItem(3, day1 + 1200),
            sampleItem(4, day1 + 1800),
            sampleItem(5, day5),
            sampleItem(6, day5 + 300),
            sampleItem(7, day5 + 900),
            sampleItem(8, day5 + 1500),
            sampleItem(9, day5 + 86_400L * 3), // orphan single shot
        )
        val highlights = EventHighlightsEngine.buildHighlights(items, GallerySettings())
        assertEquals(2, highlights.size)
        assertTrue(highlights.all { it.itemUris.size == 4 })
    }

    private fun sampleItem(id: Long, epochSec: Long) = MediaItem(
        id = id,
        uriString = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        bucketId = "cam",
        bucketName = "Camera",
        relativePath = "DCIM/Camera",
        mimeType = "image/jpeg",
        isVideo = false,
        dateAddedSec = epochSec,
        dateModifiedSec = epochSec,
        sizeBytes = 10_000L,
        width = 1920,
        height = 1080,
    )
}
