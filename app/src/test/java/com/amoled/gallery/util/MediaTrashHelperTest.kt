package com.amoled.gallery.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTrashHelperTest {

    @Test
    fun reportsTotalPermanentDeletionIncludingStaleEntries() {
        val msg = MediaTrashHelper.computeTrashRemovalMessage(
            deletedCount = 3,
            alreadyGoneCount = 2,
            failedCount = 0,
        )
        assertEquals("Permanently deleted 5 item(s)", msg)
    }

    @Test
    fun reportsPartialFailureClearly() {
        val msg = MediaTrashHelper.computeTrashRemovalMessage(
            deletedCount = 2,
            alreadyGoneCount = 0,
            failedCount = 1,
        )
        assertTrue(msg.contains("2"))
        assertTrue(msg.contains("1"))
    }

    @Test
    fun reportsAlreadyEmptyWhenZeroCounts() {
        val msg = MediaTrashHelper.computeTrashRemovalMessage(0, 0, 0)
        assertEquals("Recycle Bin is already empty", msg)
    }

    @Test
    fun reportsPermissionHintWhenOnlyFailures() {
        val msg = MediaTrashHelper.computeTrashRemovalMessage(0, 0, 4)
        assertTrue(msg.contains("4"))
        assertTrue(msg.contains("permissions"))
    }
}
