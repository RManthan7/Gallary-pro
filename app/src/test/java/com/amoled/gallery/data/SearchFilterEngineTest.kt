package com.amoled.gallery.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class SearchFilterEngineTest {

    private val today = LocalDate.of(2026, 12, 29)
    private val zone = ZoneOffset.UTC

    private fun epochOn(date: LocalDate): Long = date.atStartOfDay(zone).toEpochSecond()

    private fun item(
        name: String = "IMG_001.jpg",
        bucket: String = "Camera",
        bucketId: String = "cam",
        path: String = "DCIM/Camera/",
        isVideo: Boolean = false,
        date: LocalDate = today,
    ) = MediaItem(
        id = 1L,
        uriString = "content://media/$name",
        displayName = name,
        bucketId = bucketId,
        bucketName = bucket,
        relativePath = path,
        mimeType = if (isVideo) "video/mp4" else "image/jpeg",
        isVideo = isVideo,
        dateAddedSec = epochOn(date),
        dateModifiedSec = epochOn(date),
        sizeBytes = 1024L,
        width = 1080,
        height = 1920,
        durationMs = if (isVideo) 5000L else 0L,
        isSystemTrashed = false,
    )

    @Test
    fun matchesCombinedOcrAlbumMediaTypeAndDateRange() {
        val shot = item(name = "Screenshot_20261228.png", bucket = "Screenshots", path = "Pictures/Screenshots/", date = today.minusDays(1))
        val filters = SearchFilterState(
            query = "invoice screenshots",
            mediaType = SearchMediaType.SCREENSHOTS,
            dateRange = SearchDateRange.DAYS_7,
        )
        assertTrue(SearchFilterEngine.matches(shot, filters, ocrLowerText = "acme corp invoice #42", today = today, zone = zone))
        assertFalse(SearchFilterEngine.matches(shot, filters, ocrLowerText = "beach photo", today = today, zone = zone))
    }

    @Test
    fun rejectsOutOfRangeAndWrongMediaType() {
        val oldVideo = item(name = "CLIP.mp4", isVideo = true, date = today.minusDays(45))
        assertFalse(
            SearchFilterEngine.matches(
                oldVideo,
                SearchFilterState(mediaType = SearchMediaType.PHOTOS),
                today = today,
                zone = zone,
            )
        )
        assertFalse(
            SearchFilterEngine.matches(
                oldVideo,
                SearchFilterState(mediaType = SearchMediaType.VIDEOS, dateRange = SearchDateRange.DAYS_30),
                today = today,
                zone = zone,
            )
        )
        assertTrue(
            SearchFilterEngine.matches(
                oldVideo,
                SearchFilterState(mediaType = SearchMediaType.VIDEOS, dateRange = SearchDateRange.THIS_YEAR),
                today = today,
                zone = zone,
            )
        )
    }

    @Test
    fun respectsBucketIdFilter() {
        val pic = item(bucketId = "wa", bucket = "WhatsApp Images")
        assertTrue(SearchFilterEngine.matches(pic, SearchFilterState(bucketId = "wa"), today = today, zone = zone))
        assertFalse(SearchFilterEngine.matches(pic, SearchFilterState(bucketId = "cam"), today = today, zone = zone))
    }
}
