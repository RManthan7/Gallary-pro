package com.amoled.gallery.data

/**
 * Pure-Kotlin album grouping policy powering smart Main Albums vs automatic "Others" bucket,
 * while strictly honoring persisted user overrides (DataStore).
 */
object AlbumGroupingPolicy {

    /** Ordered priority list of well-known primary Android folders. */
    private val defaultMainPriority: List<Set<String>> = listOf(
        setOf("camera"),
        setOf("screenshots", "screenshot"),
        setOf("whatsapp images"),
        setOf("whatsapp video", "whatsapp videos"),
        setOf("instagram"),
        setOf("download", "downloads"),
        setOf("pictures"),
        setOf("snapchat"),
    )

    private const val FALLBACK_TOP_COUNT = 4

    data class Result(
        val pinned: List<AlbumFolder>,
        val main: List<AlbumFolder>,
        val others: List<AlbumFolder>,
    )

    fun defaultPriorityIndex(albumName: String): Int {
        val normalized = normalizeName(albumName)
        return defaultMainPriority.indexOfFirst { aliases -> normalized in aliases }
    }

    fun isDefaultMainAlbum(albumName: String): Boolean = defaultPriorityIndex(albumName) >= 0

    fun classify(
        nonHiddenAlbums: List<AlbumFolder>,
        pinnedIds: Set<String>,
        explicitInOthersIds: Set<String>,
        explicitOutsideOthersIds: Set<String>,
    ): Result {
        val pinned = mutableListOf<AlbumFolder>()
        val main = mutableListOf<AlbumFolder>()
        val others = mutableListOf<AlbumFolder>()

        val undecided = mutableListOf<AlbumFolder>()

        for (album in nonHiddenAlbums) {
            when {
                pinnedIds.contains(album.bucketId) -> pinned.add(album.copy(isPinned = true, isInOthers = false))
                explicitInOthersIds.contains(album.bucketId) -> others.add(album.copy(isPinned = false, isInOthers = true))
                explicitOutsideOthersIds.contains(album.bucketId) -> main.add(album.copy(isPinned = false, isInOthers = false))
                isDefaultMainAlbum(album.name) -> main.add(album.copy(isPinned = false, isInOthers = false))
                else -> undecided.add(album)
            }
        }

        // If a device has no recognized default folders (e.g. clean test device) and nothing in main/pinned,
        // promote the top active folders automatically while keeping remaining folders inside Others.
        if (main.isEmpty() && pinned.isEmpty() && undecided.isNotEmpty()) {
            val ranked = undecided.sortedWith(
                compareByDescending<AlbumFolder> { it.itemCount }
                    .thenByDescending { it.latestDateSec }
            )
            val promoteCount = if (ranked.size <= FALLBACK_TOP_COUNT) {
                (ranked.size - 1).coerceAtLeast(1)
            } else {
                FALLBACK_TOP_COUNT
            }
            ranked.take(promoteCount).forEach { main.add(it.copy(isPinned = false, isInOthers = false)) }
            ranked.drop(promoteCount).forEach { others.add(it.copy(isPinned = false, isInOthers = true)) }
        } else {
            undecided.forEach { others.add(it.copy(isPinned = false, isInOthers = true)) }
        }

        val sortedPinned = pinned.sortedWith(
            compareBy<AlbumFolder> { defaultPriorityIndex(it.name).let { i -> if (i >= 0) i else Int.MAX_VALUE } }
                .thenByDescending { it.itemCount }
                .thenByDescending { it.latestDateSec }
        )

        val sortedMain = main.sortedWith(
            compareBy<AlbumFolder> { defaultPriorityIndex(it.name).let { i -> if (i >= 0) i else Int.MAX_VALUE } }
                .thenByDescending { it.itemCount }
                .thenByDescending { it.latestDateSec }
        )

        val sortedOthers = others.sortedWith(
            compareByDescending<AlbumFolder> { it.latestDateSec }
                .thenByDescending { it.itemCount }
                .thenBy { it.name.lowercase() }
        )

        return Result(
            pinned = sortedPinned,
            main = sortedMain,
            others = sortedOthers,
        )
    }

    private fun normalizeName(raw: String): String =
        raw.trim().lowercase().replace(Regex("\\s+"), " ")
}
