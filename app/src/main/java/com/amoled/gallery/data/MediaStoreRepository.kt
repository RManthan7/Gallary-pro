package com.amoled.gallery.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.coroutineContext

/**
 * Queries photos and videos directly from Android MediaStore with zero heavy indexing.
 * Supports progressive initial load and fast incremental delta refresh so new files
 * appear immediately with minimal memory churn on mid/low-RAM devices.
 */
class MediaStoreRepository(private val context: Context) {

    @Volatile
    private var lastSyncEpochSec: Long = 0L

    suspend fun loadAllMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val items = ArrayList<MediaItem>(512)
        items.addAll(queryCollection(resolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, isVideo = false, minModifiedSec = 0L))
        coroutineContext.ensureActive()
        items.addAll(queryCollection(resolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, isVideo = true, minModifiedSec = 0L))
        items.sortByDescending { maxOf(it.dateAddedSec, it.dateModifiedSec) }
        lastSyncEpochSec = items.maxOfOrNull { maxOf(it.dateAddedSec, it.dateModifiedSec) } ?: lastSyncEpochSec
        items
    }

    /**
     * Progressive batch loading: delivers the newest items immediately so cold-start
     * grids render right away, then streams the full sorted library cleanly off the main thread.
     */
    suspend fun loadMediaInBatches(
        initialBatchSize: Int = 120,
        onBatch: (List<MediaItem>) -> Unit,
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val all = loadAllMedia()
        coroutineContext.ensureActive()
        if (all.size <= initialBatchSize) {
            onBatch(all)
        } else {
            onBatch(all.subList(0, initialBatchSize).toList())
            onBatch(all)
        }
        all
    }

    /**
     * Incremental delta refresh against [existingItems]: queries only items added/modified
     * since the previous sync (with a 2-second safety overlap) and drops deleted URIs via
     * an ID-only projection. Avoids re-allocating unchanged [MediaItem] rows.
     */
    suspend fun refreshDelta(existingItems: List<MediaItem>): List<MediaItem> = withContext(Dispatchers.IO) {
        if (existingItems.isEmpty() || lastSyncEpochSec <= 0L) {
            return@withContext loadAllMedia()
        }
        val resolver = context.contentResolver
        val sinceSec = (lastSyncEpochSec - 2L).coerceAtLeast(0L)

        val changedImages = queryCollection(resolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, isVideo = false, minModifiedSec = sinceSec)
        coroutineContext.ensureActive()
        val changedVideos = queryCollection(resolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, isVideo = true, minModifiedSec = sinceSec)
        coroutineContext.ensureActive()

        val existingIds = HashSet<String>(existingItems.size + changedImages.size + changedVideos.size)
        collectUriIds(resolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, existingIds)
        coroutineContext.ensureActive()
        collectUriIds(resolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, existingIds)

        val merged = LinkedHashMap<String, MediaItem>(existingItems.size + changedImages.size + changedVideos.size)
        for (item in existingItems) {
            if (existingIds.contains(item.uriString)) {
                merged[item.uriString] = item
            }
        }
        for (item in changedImages) {
            merged[item.uriString] = item
        }
        for (item in changedVideos) {
            merged[item.uriString] = item
        }

        val result = merged.values.sortedByDescending { maxOf(it.dateAddedSec, it.dateModifiedSec) }
        lastSyncEpochSec = result.maxOfOrNull { maxOf(it.dateAddedSec, it.dateModifiedSec) } ?: lastSyncEpochSec
        result
    }

    private fun collectUriIds(
        resolver: ContentResolver,
        collectionUri: android.net.Uri,
        out: MutableSet<String>,
    ) {
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val cursor = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val args = Bundle().apply {
                    putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                }
                resolver.query(collectionUri, projection, args, null)
            } else {
                resolver.query(collectionUri, projection, null, null, null)
            }
        } catch (_: SecurityException) {
            null
        }
        cursor?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            while (c.moveToNext()) {
                out.add(ContentUris.withAppendedId(collectionUri, c.getLong(idIdx)).toString())
            }
        }
    }

    private fun queryCollection(
        resolver: ContentResolver,
        collectionUri: android.net.Uri,
        isVideo: Boolean,
        minModifiedSec: Long,
    ): List<MediaItem> {
        val results = mutableListOf<MediaItem>()
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.BUCKET_ID)
            add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.DATE_ADDED)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.WIDTH)
            add(MediaStore.MediaColumns.HEIGHT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.MediaColumns.IS_TRASHED)
            }
            if (isVideo) {
                add(MediaStore.Video.VideoColumns.DURATION)
            }
        }.toTypedArray()

        val selection = if (minModifiedSec > 0L) {
            "${MediaStore.MediaColumns.DATE_MODIFIED} >= ? OR ${MediaStore.MediaColumns.DATE_ADDED} >= ?"
        } else null
        val selectionArgs = if (minModifiedSec > 0L) {
            arrayOf(minModifiedSec.toString(), minModifiedSec.toString())
        } else null

        val cursor = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val queryArgs = Bundle().apply {
                    putString(
                        ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                        "${MediaStore.MediaColumns.DATE_ADDED} DESC"
                    )
                    putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                    if (selection != null && selectionArgs != null) {
                        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                        putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
                    }
                }
                resolver.query(collectionUri, projection, queryArgs, null)
            } else {
                resolver.query(
                    collectionUri,
                    projection,
                    selection,
                    selectionArgs,
                    "${MediaStore.MediaColumns.DATE_ADDED} DESC"
                )
            }
        } catch (_: SecurityException) {
            return emptyList()
        }

        cursor?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val bucketIdIdx = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
            val bucketNameIdx = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val mimeIdx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val addedIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
            val modifiedIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
            val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val widthIdx = c.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val heightIdx = c.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val relPathIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            } else -1
            val trashedIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                c.getColumnIndex(MediaStore.MediaColumns.IS_TRASHED)
            } else -1
            val durationIdx = if (isVideo) {
                c.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)
            } else -1

            var rowCount = 0
            while (c.moveToNext()) {
                rowCount++
                if (rowCount % 250 == 0 && Thread.currentThread().isInterrupted) break
                val id = c.getLong(idIdx)
                val uri = ContentUris.withAppendedId(collectionUri, id)
                val displayName = nameIdx.takeIf { it >= 0 }?.let { c.getString(it) }.orEmpty()
                    .ifBlank { if (isVideo) "VIDEO_$id.mp4" else "IMG_$id.jpg" }
                val bucketId = bucketIdIdx.takeIf { it >= 0 }?.let { c.getString(it) }.orEmpty()
                    .ifBlank { "default" }
                val bucketName = bucketNameIdx.takeIf { it >= 0 }?.let { c.getString(it) }.orEmpty()
                    .ifBlank { "Unsorted" }
                val mime = mimeIdx.takeIf { it >= 0 }?.let { c.getString(it) }.orEmpty()
                val added = addedIdx.takeIf { it >= 0 }?.let { c.getLong(it) } ?: 0L
                val modified = modifiedIdx.takeIf { it >= 0 }?.let { c.getLong(it) } ?: added
                val size = sizeIdx.takeIf { it >= 0 }?.let { c.getLong(it) } ?: 0L
                val width = widthIdx.takeIf { it >= 0 }?.let { c.getInt(it) } ?: 0
                val height = heightIdx.takeIf { it >= 0 }?.let { c.getInt(it) } ?: 0
                val relPath = relPathIdx.takeIf { it >= 0 }?.let { c.getString(it) }.orEmpty()
                val isTrashed = trashedIdx.takeIf { it >= 0 }?.let { c.getInt(it) == 1 } ?: false
                val duration = durationIdx.takeIf { it >= 0 }?.let { c.getLong(it) } ?: 0L

                results.add(
                    MediaItem(
                        id = id,
                        uriString = uri.toString(),
                        displayName = displayName,
                        bucketId = bucketId,
                        bucketName = bucketName,
                        relativePath = relPath,
                        mimeType = mime,
                        isVideo = isVideo,
                        dateAddedSec = added,
                        dateModifiedSec = modified,
                        sizeBytes = size,
                        width = width,
                        height = height,
                        durationMs = duration,
                        isSystemTrashed = isTrashed,
                    )
                )
            }
        }
        return results
    }

    companion object {
        private val shortDateFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
        private val fullDateFormatter = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.getDefault())
        private val yearMonthFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

        fun groupByDate(items: List<MediaItem>): List<MediaDateGroup> {
            if (items.isEmpty()) return emptyList()
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val yesterday = today.minusDays(1)

            return items
                .groupBy { item ->
                    val epochSec = maxOf(item.dateAddedSec, item.dateModifiedSec)
                    if (epochSec <= 0L) LocalDate.EPOCH
                    else Instant.ofEpochSecond(epochSec).atZone(zone).toLocalDate()
                }
                .entries
                .sortedByDescending { it.key }
                .map { (date, groupItems) ->
                    val title = when (date) {
                        today -> "Today"
                        yesterday -> "Yesterday"
                        LocalDate.EPOCH -> "Earlier"
                        else -> if (date.year == today.year) {
                            date.format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
                        } else {
                            date.format(fullDateFormatter)
                        }
                    }
                    val subtitle = when (date) {
                        today -> today.format(shortDateFormatter)
                        yesterday -> yesterday.format(shortDateFormatter)
                        LocalDate.EPOCH -> "${groupItems.size} items"
                        else -> if (date.year == today.year) date.format(shortDateFormatter) else date.format(yearMonthFormatter)
                    }
                    MediaDateGroup(
                        key = date.toString(),
                        title = title,
                        subtitle = subtitle,
                        items = groupItems,
                    )
                }
        }
    }
}
