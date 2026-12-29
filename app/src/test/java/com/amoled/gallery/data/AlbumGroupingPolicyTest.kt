package com.amoled.gallery.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumGroupingPolicyTest {

    private fun album(id: String, name: String, count: Int, date: Long = 100L) =
        AlbumFolder(
            bucketId = id,
            name = name,
            itemCount = count,
            coverUri = null,
            latestDateSec = date,
        )

    @Test
    fun classify_separatesDefaultMainAlbumsAndAutoGroupsOthers() {
        val input = listOf(
            album("1", "Telegram Images", 12, 90L),
            album("2", "Snapchat", 40, 200L),
            album("3", "Screen Recordings", 5, 110L),
            album("4", "Camera", 900, 300L),
            album("5", "Downloads", 80, 150L),
            album("6", "Screenshots", 200, 250L),
            album("7", "WhatsApp Images", 500, 280L),
            album("8", "WhatsApp Video", 60, 190L),
            album("9", "Instagram", 120, 210L),
            album("10", "Pictures", 70, 180L),
            album("11", "Snapseed", 8, 95L),
        )

        val result = AlbumGroupingPolicy.classify(
            nonHiddenAlbums = input,
            pinnedIds = emptySet(),
            explicitInOthersIds = emptySet(),
            explicitOutsideOthersIds = emptySet(),
        )

        assertEquals(
            listOf("Camera", "Screenshots", "WhatsApp Images", "WhatsApp Video", "Instagram", "Downloads", "Pictures", "Snapchat"),
            result.main.map { it.name },
        )
        assertEquals(
            listOf("Screen Recordings", "Snapseed", "Telegram Images"),
            result.others.map { it.name },
        )
        assertTrue(result.others.all { it.isInOthers })
    }

    @Test
    fun classify_respectsUserOverridesBothWaysAndPinning() {
        val input = listOf(
            album("cam", "Camera", 500, 300L),
            album("tg", "Telegram", 50, 200L),
            album("rd", "Reddit", 20, 100L),
        )

        val result = AlbumGroupingPolicy.classify(
            nonHiddenAlbums = input,
            pinnedIds = setOf("rd"),
            explicitInOthersIds = setOf("cam"),
            explicitOutsideOthersIds = setOf("tg"),
        )

        assertEquals(listOf("Reddit"), result.pinned.map { it.name })
        assertEquals(listOf("Telegram"), result.main.map { it.name })
        assertEquals(listOf("Camera"), result.others.map { it.name })
    }

    @Test
    fun classify_fallbackPromotesTopFoldersWhenNoDefaultsExist() {
        val input = listOf(
            album("a", "TripA", 10, 100L),
            album("b", "TripB", 200, 150L),
            album("c", "TripC", 150, 140L),
            album("d", "TripD", 90, 130L),
            album("e", "TripE", 80, 120L),
            album("f", "Misc", 3, 50L),
        )

        val result = AlbumGroupingPolicy.classify(
            nonHiddenAlbums = input,
            pinnedIds = emptySet(),
            explicitInOthersIds = emptySet(),
            explicitOutsideOthersIds = emptySet(),
        )

        assertEquals(4, result.main.size)
        assertEquals(2, result.others.size)
        assertEquals(listOf("TripB", "TripC", "TripD", "TripE"), result.main.map { it.name })
    }
}
