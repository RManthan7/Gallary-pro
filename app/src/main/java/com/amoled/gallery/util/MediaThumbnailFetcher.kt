package com.amoled.gallery.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import coil.size.pxOrElse

/**
 * Wraps a MediaStore content URI for fast OS-cached grid thumbnail loading
 * (never decodes full-res photos into grids, never shows black 0ms video frames).
 */
data class GridThumbnailKey(
    val uri: Uri,
    val isVideo: Boolean,
    val durationMs: Long,
    val targetSizePx: Int,
)

/**
 * Custom Coil [Fetcher] using Android 10+ [android.content.ContentResolver.loadThumbnail]
 * for instant hardware/OS-cached thumbnails on BOTH videos and photos, with a safe
 * [MediaMetadataRetriever] non-zero-frame fallback for videos on API 26-28 or codec edge cases.
 */
class MediaThumbnailFetcher(
    private val context: Context,
    private val data: GridThumbnailKey,
    private val options: Options,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val reqW = options.size.width.pxOrElse { data.targetSizePx }.coerceIn(96, 512)
        val reqH = options.size.height.pxOrElse { data.targetSizePx }.coerceIn(96, 512)

        // 1. Android 10+ native OS thumbnail cache (super fast, handles HEIC/4K/HDR videos)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val osThumb = runCatching {
                context.contentResolver.loadThumbnail(data.uri, Size(reqW, reqH), null)
            }.getOrNull()
            if (osThumb != null && !osThumb.isRecycled && osThumb.width > 0 && osThumb.height > 0) {
                return DrawableResult(
                    drawable = BitmapDrawable(context.resources, osThumb),
                    isSampled = true,
                    dataSource = DataSource.DISK,
                )
            }
        }

        // 2. Video non-zero frame fallback (avoids black fade-in frames at t=0ms)
        if (data.isVideo) {
            val frame = extractSafeVideoThumb(reqW, reqH)
            if (frame != null) {
                return DrawableResult(
                    drawable = BitmapDrawable(context.resources, frame),
                    isSampled = true,
                    dataSource = DataSource.DISK,
                )
            }
        }

        // 3. Bounded photo fallback on API 26-28 or when loadThumbnail is unavailable
        val bounded = HeifConverter.decodeBoundedBitmap(context, data.uri, maxSide = maxOf(reqW, reqH))
        if (bounded != null) {
            return DrawableResult(
                drawable = BitmapDrawable(context.resources, bounded),
                isSampled = true,
                dataSource = DataSource.DISK,
            )
        }
        return null
    }

    private fun extractSafeVideoThumb(reqW: Int, reqH: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, data.uri)
            val safeTimeUs = when {
                data.durationMs >= 2000L -> 500_000L
                data.durationMs >= 400L -> (data.durationMs * 250L)
                else -> 0L
            }
            val raw = retriever.getFrameAtTime(safeTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
                ?: return null
            val longest = maxOf(raw.width, raw.height)
            val target = maxOf(reqW, reqH)
            if (longest > target && longest > 0) {
                val scale = target.toFloat() / longest.toFloat()
                val scaled = Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
                if (scaled !== raw) raw.recycle()
                scaled
            } else raw
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    class Factory(private val context: Context) : Fetcher.Factory<GridThumbnailKey> {
        override fun create(
            data: GridThumbnailKey,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = MediaThumbnailFetcher(context, data, options)
    }
}
