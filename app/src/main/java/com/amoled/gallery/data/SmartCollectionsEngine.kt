package com.amoled.gallery.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Lightweight metadata-driven Smart Collections engine for Phase 1.
 * Avoids heavy ML while delivering Collages, Selfies, Portrait, HD & 4K Video,
 * Trash, On This Day, and user-defined custom collections.
 */
object SmartCollectionsEngine {

    const val TRASH_RETENTION_DAYS = 30L
    val TRASH_RETENTION_OPTIONS = listOf(7, 15, 30)

    fun retentionDays(settings: GallerySettings): Long =
        settings.trashRetentionDays.takeIf { it in TRASH_RETENTION_OPTIONS }?.toLong() ?: TRASH_RETENTION_DAYS

    fun expiredTrashUris(settings: GallerySettings, nowMs: Long = System.currentTimeMillis()): List<String> {
        val maxAgeMs = TimeUnit.DAYS.toMillis(retentionDays(settings))
        return settings.galleryTrashEntries.entries
            .filter { (_, trashedAtMs) -> (nowMs - trashedAtMs) >= maxAgeMs }
            .map { it.key }
    }

    fun itemsForSmartCollection(
        type: SmartCollectionType,
        allMedia: List<MediaItem>,
        settings: GallerySettings,
    ): List<MediaItem> {
        val visibleMedia = allMedia.filterNot { settings.hiddenAlbumIds.contains(it.bucketId) && !settings.showHiddenAlbums }
        val nonTrashed = visibleMedia.filterNot { isTrashed(it, settings) }

        return when (type) {
            SmartCollectionType.COLLAGES -> nonTrashed.filter { item ->
                matchesAny(item, "collage", "stitch", "grid", "layout", "picmix")
            }
            SmartCollectionType.SELFIES -> nonTrashed.filter { item ->
                matchesAny(item, "selfie", "front", "cam_front", "mirror")
            }
            SmartCollectionType.PORTRAIT -> nonTrashed.filter { item ->
                !item.isVideo && (
                    matchesAny(item, "portrait", "bokeh", "depth", "pxl_portrait") ||
                        (item.relativePath.contains("Portrait", ignoreCase = true))
                    )
            }
            SmartCollectionType.HD_4K_VIDEO -> nonTrashed.filter { item ->
                item.isHighDefVideo || item.is4KVideo
            }
            SmartCollectionType.TRASH -> allMedia.filter { isTrashed(it, settings) }
        }
    }

    fun summarizeAll(
        allMedia: List<MediaItem>,
        settings: GallerySettings,
    ): List<SmartCollectionSummary> {
        val nowMs = System.currentTimeMillis()
        val retention = retentionDays(settings)
        return SmartCollectionType.entries.map { type ->
            val items = itemsForSmartCollection(type, allMedia, settings)
            val trailingBadge = if (type == SmartCollectionType.TRASH && items.isNotEmpty()) {
                val oldestMs = items.minOfOrNull { item ->
                    settings.galleryTrashEntries[item.uriString] ?: nowMs
                } ?: nowMs
                val elapsedDays = TimeUnit.MILLISECONDS.toDays((nowMs - oldestMs).coerceAtLeast(0L))
                val daysLeft = (retention - elapsedDays).coerceIn(0L, retention)
                "${items.size} · ${daysLeft}d"
            } else {
                items.size.toString()
            }
            SmartCollectionSummary(
                type = type,
                count = items.size,
                trailingBadge = trailingBadge,
                coverUri = items.firstOrNull()?.uri,
            )
        }
    }

    fun itemsForCustomCollection(
        collection: CustomCollection,
        allMedia: List<MediaItem>,
        settings: GallerySettings,
    ): List<MediaItem> {
        val term = collection.keyword.ifBlank { collection.name }.lowercase()
        return allMedia.filter { item ->
            !isTrashed(item, settings) &&
                (!settings.hiddenAlbumIds.contains(item.bucketId) || settings.showHiddenAlbums) &&
                (item.displayName.lowercase().contains(term) ||
                    item.bucketName.lowercase().contains(term) ||
                    item.relativePath.lowercase().contains(term) ||
                    item.mimeType.lowercase().contains(term))
        }
    }

    fun onThisDayItems(
        allMedia: List<MediaItem>,
        settings: GallerySettings,
    ): List<MediaItem> {
        if (!settings.onThisDayEnabled) return emptyList()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        return allMedia.filter { item ->
            if (isTrashed(item, settings)) return@filter false
            if (settings.hiddenAlbumIds.contains(item.bucketId) && !settings.showHiddenAlbums) return@filter false
            val epochSec = maxOf(item.dateAddedSec, item.dateModifiedSec)
            if (epochSec <= 0L) return@filter false
            val date = Instant.ofEpochSecond(epochSec).atZone(zone).toLocalDate()
            date.month == today.month && date.dayOfMonth == today.dayOfMonth && date.year < today.year
        }
    }

    fun isTrashed(item: MediaItem, settings: GallerySettings): Boolean {
        return item.isSystemTrashed || settings.galleryTrashEntries.containsKey(item.uriString)
    }

    fun itemsForSmartTag(
        tag: SmartTag,
        allMedia: List<MediaItem>,
        settings: GallerySettings,
        ocrIndex: Map<String, String> = emptyMap(),
    ): List<MediaItem> {
        val visible = allMedia.filter {
            !isTrashed(it, settings) &&
                (!settings.hiddenAlbumIds.contains(it.bucketId) || settings.showHiddenAlbums)
        }
        return when (tag) {
            SmartTag.SCREENSHOTS -> visible.filter { item ->
                matchesAny(item, "screenshot", "screen_shot", "screen capture")
            }
            SmartTag.RECEIPTS -> visible.filter { item ->
                !item.isVideo && (
                    matchesAny(item, "receipt", "invoice", "bill", "payment", "order") ||
                        ocrMatchesAny(ocrIndex[item.uriString], "receipt", "invoice", "subtotal", "grand total", "total due", "tax invoice", "paid", "upi", "₹")
                    )
            }
            SmartTag.DOCUMENTS -> visible.filter { item ->
                !item.isVideo && (
                    matchesAny(item, "document", "scan", "camscanner", "adobe scan", "note", "id_card", "passport", "license") ||
                        ocrMatchesAny(ocrIndex[item.uriString], "certificate", "agreement", "statement", "signature", "policy", "form", "application", "account number")
                    )
            }
        }
    }

    fun summarizeSmartTags(
        allMedia: List<MediaItem>,
        settings: GallerySettings,
        ocrIndex: Map<String, String> = emptyMap(),
    ): List<SmartTagSummary> = SmartTag.entries.map { tag ->
        SmartTagSummary(
            tag = tag,
            count = itemsForSmartTag(tag, allMedia, settings, ocrIndex).size,
        )
    }

    private fun ocrMatchesAny(text: String?, vararg tokens: String): Boolean {
        if (text.isNullOrBlank()) return false
        return tokens.any { text.contains(it) }
    }

    private fun matchesAny(item: MediaItem, vararg tokens: String): Boolean {
        val haystack = "${item.displayName} ${item.bucketName} ${item.relativePath}".lowercase()
        return tokens.any { haystack.contains(it) }
    }
}

enum class SmartTag(val id: String, val title: String) {
    RECEIPTS("tag_receipts", "Receipts"),
    SCREENSHOTS("tag_screenshots", "Screenshots"),
    DOCUMENTS("tag_documents", "Documents"),
}

data class SmartTagSummary(
    val tag: SmartTag,
    val count: Int,
)
