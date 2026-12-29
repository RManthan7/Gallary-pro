package com.amoled.gallery.ui.screens

import com.amoled.gallery.data.MediaDateGroup
import com.amoled.gallery.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimelineScrubberMathTest {

    private fun item(id: Long) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = "IMG_$id.jpg",
        bucketId = "cam",
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        mimeType = "image/jpeg",
        isVideo = false,
        dateAddedSec = 100L,
        dateModifiedSec = 100L,
        sizeBytes = 100L,
        width = 100,
        height = 100,
        durationMs = 0L,
        isSystemTrashed = false,
    )

    @Test
    fun buildsFlatRowsAndUniqueMonthAnchors() {
        val groups = listOf(
            MediaDateGroup("2026-12-29", "Today", "Dec 29", listOf(item(1), item(2), item(3), item(4))),
            MediaDateGroup("2026-12-10", "Dec 10", "Dec 10", listOf(item(5))),
            MediaDateGroup("2026-11-05", "Nov 5", "Nov 5", listOf(item(6), item(7))),
        )
        val (rows, anchors) = TimelineScrubberMath.buildRowsAndAnchors(groups, columns = 3)
        // Group 1: Header + 2 rows; Group 2: Header + 1 row; Group 3: Header + 1 row = 7 rows
        assertEquals(7, rows.size)
        assertEquals(2, anchors.size)
        assertEquals("December 2026", anchors[0].label)
        assertEquals(0, anchors[0].listIndex)
        assertEquals("November 2026", anchors[1].label)
        assertEquals(5, anchors[1].listIndex)
    }

    @Test
    fun anchorForFractionHandlesEmptyAndBoundaries() {
        assertNull(TimelineScrubberMath.anchorForFraction(emptyList(), 0.5f))
        val anchors = listOf(
            MonthScrubAnchor("December 2026", 0),
            MonthScrubAnchor("November 2026", 5),
            MonthScrubAnchor("October 2026", 9),
        )
        assertEquals("December 2026", TimelineScrubberMath.anchorForFraction(anchors, 0f)?.label)
        assertEquals("November 2026", TimelineScrubberMath.anchorForFraction(anchors, 0.5f)?.label)
        assertEquals("October 2026", TimelineScrubberMath.anchorForFraction(anchors, 1f)?.label)
    }
}
