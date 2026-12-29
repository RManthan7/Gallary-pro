package com.amoled.gallery.data

import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Immutable
data class EventHighlight(
    val id: String,
    val title: String,
    val subtitle: String,
    val itemUris: List<String>,
    val coverUriString: String?,
)

/**
 * Pure-Kotlin temporal clustering engine grouping photos into Trips & Event Highlights
 * (clusters separated by >14 hours, minimum 4 photos per highlight).
 */
object EventHighlightsEngine {

    private const val GAP_THRESHOLD_SEC = 14L * 3600L
    private const val MIN_EVENT_ITEMS = 4
    private const val MAX_HIGHLIGHTS = 12

    fun buildHighlights(
        allMedia: List<MediaItem>,
        settings: GallerySettings,
    ): List<EventHighlight> {
        val visible = allMedia
            .filter {
                !SmartCollectionsEngine.isTrashed(it, settings) &&
                    (!settings.hiddenAlbumIds.contains(it.bucketId) || settings.showHiddenAlbums)
            }
            .filter { maxOf(it.dateAddedSec, it.dateModifiedSec) > 0L }
            .sortedByDescending { maxOf(it.dateAddedSec, it.dateModifiedSec) }

        if (visible.size < MIN_EVENT_ITEMS) return emptyList()

        val groups = mutableListOf<MutableList<MediaItem>>()
        var current = mutableListOf<MediaItem>()

        for (item in visible) {
            val ts = maxOf(item.dateAddedSec, item.dateModifiedSec)
            if (current.isEmpty()) {
                current.add(item)
            } else {
                val prevTs = maxOf(current.last().dateAddedSec, current.last().dateModifiedSec)
                if ((prevTs - ts) <= GAP_THRESHOLD_SEC) {
                    current.add(item)
                } else {
                    if (current.size >= MIN_EVENT_ITEMS) groups.add(current)
                    current = mutableListOf(item)
                }
            }
        }
        if (current.size >= MIN_EVENT_ITEMS) groups.add(current)

        val zone = ZoneId.systemDefault()
        val shortFmt = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
        val today = LocalDate.now(zone)

        return groups.take(MAX_HIGHLIGHTS).mapIndexed { index, list ->
            val newestSec = maxOf(list.first().dateAddedSec, list.first().dateModifiedSec)
            val oldestSec = maxOf(list.last().dateAddedSec, list.last().dateModifiedSec)
            val endDate = Instant.ofEpochSecond(newestSec).atZone(zone).toLocalDate()
            val startDate = Instant.ofEpochSecond(oldestSec).atZone(zone).toLocalDate()

            val title = when {
                startDate == endDate && endDate == today -> "Today's Highlight"
                startDate == endDate -> "${endDate.format(shortFmt)} Moment"
                else -> "${startDate.format(shortFmt)}–${endDate.format(shortFmt)}"
            }
            val topBucket = list.groupingBy { it.bucketName }.eachCount().maxByOrNull { it.value }?.key
            val subtitle = buildString {
                append("${list.size} items")
                if (!topBucket.isNullOrBlank()) append(" · $topBucket")
            }

            EventHighlight(
                id = "event_${index}_$newestSec",
                title = title,
                subtitle = subtitle,
                itemUris = list.map { it.uriString },
                coverUriString = list.firstOrNull()?.uriString,
            )
        }
    }
}
