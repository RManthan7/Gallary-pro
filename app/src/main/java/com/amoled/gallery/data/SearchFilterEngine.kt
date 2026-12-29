package com.amoled.gallery.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class SearchMediaType(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    SCREENSHOTS("Screenshots"),
}

enum class SearchDateRange(val label: String) {
    ALL("Any time"),
    TODAY("Today"),
    DAYS_7("7 days"),
    DAYS_30("30 days"),
    THIS_YEAR("This year"),
}

data class SearchFilterState(
    val query: String = "",
    val mediaType: SearchMediaType = SearchMediaType.ALL,
    val dateRange: SearchDateRange = SearchDateRange.ALL,
    val bucketId: String? = null,
) {
    val hasActiveFilters: Boolean
        get() = query.isNotBlank() ||
            mediaType != SearchMediaType.ALL ||
            dateRange != SearchDateRange.ALL ||
            bucketId != null
}

/**
 * Pure-Kotlin combined search matcher (OCR text + filename + album/folder + media type + date range).
 */
object SearchFilterEngine {

    fun matches(
        item: MediaItem,
        filters: SearchFilterState,
        ocrLowerText: String = "",
        today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (filters.bucketId != null && item.bucketId != filters.bucketId) {
            return false
        }

        when (filters.mediaType) {
            SearchMediaType.ALL -> Unit
            SearchMediaType.PHOTOS -> if (item.isVideo) return false
            SearchMediaType.VIDEOS -> if (!item.isVideo) return false
            SearchMediaType.SCREENSHOTS -> if (!isScreenshot(item)) return false
        }

        if (filters.dateRange != SearchDateRange.ALL) {
            val epochSec = maxOf(item.dateAddedSec, item.dateModifiedSec)
            if (epochSec <= 0L) return false
            val itemDate = Instant.ofEpochSecond(epochSec).atZone(zone).toLocalDate()
            val ok = when (filters.dateRange) {
                SearchDateRange.ALL -> true
                SearchDateRange.TODAY -> itemDate == today
                SearchDateRange.DAYS_7 -> !itemDate.isBefore(today.minusDays(6))
                SearchDateRange.DAYS_30 -> !itemDate.isBefore(today.minusDays(29))
                SearchDateRange.THIS_YEAR -> itemDate.year == today.year
            }
            if (!ok) return false
        }

        val q = filters.query.trim().lowercase()
        if (q.isNotEmpty()) {
            val terms = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val haystack = buildString {
                append(item.displayName.lowercase()).append(' ')
                append(item.bucketName.lowercase()).append(' ')
                append(item.relativePath.lowercase()).append(' ')
                append(item.mimeType.lowercase()).append(' ')
                append(item.badgeLabel.lowercase()).append(' ')
                if (ocrLowerText.isNotEmpty()) append(ocrLowerText)
            }
            if (terms.any { term -> !haystack.contains(term) }) {
                return false
            }
        }
        return true
    }

    private fun isScreenshot(item: MediaItem): Boolean {
        if (item.isVideo) return false
        val name = item.displayName.lowercase()
        val bucket = item.bucketName.lowercase()
        val path = item.relativePath.lowercase()
        return name.contains("screenshot") || name.contains("screen_shot") ||
            bucket.contains("screenshot") || path.contains("screenshot")
    }
}
