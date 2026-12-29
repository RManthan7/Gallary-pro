package com.amoled.gallery.data

import android.net.Uri
import androidx.compose.runtime.Immutable

enum class StartupTab(val route: String, val label: String) {
    PHOTOS("photos", "Photos"),
    ALBUMS("albums", "Albums"),
    MEMORIES("memories", "Memories");

    companion object {
        fun fromRoute(route: String): StartupTab =
            entries.firstOrNull { it.route == route } ?: PHOTOS
    }
}

enum class MediaFilter {
    ALL,
    CAMERA
}

enum class SmartCollectionType(val id: String, val title: String) {
    COLLAGES("smart_collages", "Collages"),
    SELFIES("smart_selfies", "Selfies"),
    PORTRAIT("smart_portrait", "Portrait"),
    HD_4K_VIDEO("smart_hd_4k_video", "HD & 4K Video"),
    TRASH("smart_trash", "Trash"),
}

@Immutable
data class MediaItem(
    val id: Long,
    val uriString: String,
    val displayName: String,
    val bucketId: String,
    val bucketName: String,
    val relativePath: String,
    val mimeType: String,
    val isVideo: Boolean,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long = 0L,
    val isSystemTrashed: Boolean = false,
) {
    val uri: Uri
        get() = Uri.parse(uriString)
    val isCameraItem: Boolean
        get() = relativePath.contains("DCIM/Camera", ignoreCase = true) ||
            bucketName.equals("Camera", ignoreCase = true)

    val isHeif: Boolean
        get() = mimeType.contains("heif", ignoreCase = true) ||
            mimeType.contains("heic", ignoreCase = true) ||
            displayName.endsWith(".heic", ignoreCase = true) ||
            displayName.endsWith(".heif", ignoreCase = true)

    val isHighDefVideo: Boolean
        get() = isVideo && (maxOf(width, height) >= 1280 || minOf(width, height) >= 720)

    val is4KVideo: Boolean
        get() = isVideo && (maxOf(width, height) >= 3840 || minOf(width, height) >= 2160)

    val formattedDuration: String
        get() {
            if (!isVideo || durationMs <= 0L) return ""
            val totalSeconds = (durationMs / 1000L).coerceAtLeast(1L)
            val minutes = totalSeconds / 60L
            val seconds = totalSeconds % 60L
            return "$minutes:${seconds.toString().padStart(2, '0')}"
        }

    val badgeLabel: String
        get() = when {
            is4KVideo -> "4K · $formattedDuration"
            isHighDefVideo -> "HD · $formattedDuration"
            isVideo -> formattedDuration.ifEmpty { "VIDEO" }
            isHeif -> "HEIC"
            mimeType.contains("dng", ignoreCase = true) ||
                displayName.endsWith(".dng", ignoreCase = true) -> "RAW"
            else -> ""
        }

    val metadataSummary: String
        get() {
            val mp = if (!isVideo && width > 0 && height > 0) {
                val megapixels = (width.toLong() * height.toLong()) / 1_000_000.0
                if (megapixels >= 1.0) "${megapixels.toInt()} MP" else "${width}×${height}"
            } else ""
            val parts = listOfNotNull(
                mp.takeIf { it.isNotEmpty() },
                badgeLabel.takeIf { it.isNotEmpty() },
                bucketName.takeIf { it.isNotEmpty() },
            )
            return parts.joinToString(" · ")
        }
}

@Immutable
data class MediaDateGroup(
    val key: String,
    val title: String,
    val subtitle: String,
    val items: List<MediaItem>,
)

@Immutable
data class AlbumFolder(
    val bucketId: String,
    val name: String,
    val itemCount: Int,
    val coverUri: Uri?,
    val isPinned: Boolean = false,
    val isInOthers: Boolean = false,
    val isHidden: Boolean = false,
    val latestDateSec: Long = 0L,
)

@Immutable
data class CustomCollection(
    val id: String,
    val name: String,
    val keyword: String = "",
) {
    /** Simple serialization for DataStore persistence without extra JSON dependency. */
    fun encode(): String = "$id\t${name.replace("\t", " ").replace("\n", " ")}\t${keyword.replace("\t", " ").replace("\n", " ")}"

    companion object {
        fun decode(raw: String): CustomCollection? {
            val parts = raw.split("\t")
            if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) return null
            return CustomCollection(
                id = parts[0],
                name = parts[1],
                keyword = parts.getOrNull(2).orEmpty()
            )
        }
    }
}

@Immutable
data class SmartCollectionSummary(
    val type: SmartCollectionType,
    val count: Int,
    val trailingBadge: String? = null,
    val coverUri: Uri? = null,
)
