package com.amoled.gallery.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalVideoPlayerHelperTest {

    @Test
    fun detectsPlayitLockedFilesByExtensionAndPath() {
        assertTrue(ExternalVideoPlayerHelper.isLikelyPlayitLocked("movie.playit", "Download/", "video/mp4"))
        assertTrue(ExternalVideoPlayerHelper.isLikelyPlayitLocked("clip.pdl", "Download/", "video/mp4"))
        assertTrue(ExternalVideoPlayerHelper.isLikelyPlayitLocked("video_playit_123.bin", "PLAYit/cache", "application/octet-stream"))
        assertTrue(ExternalVideoPlayerHelper.isLikelyPlayitLocked("raw_stream.mp4", "Movies/", "application/octet-stream"))
    }

    @Test
    fun ignoresStandardVideoFormats() {
        assertFalse(ExternalVideoPlayerHelper.isLikelyPlayitLocked("clip.mp4", "DCIM/Camera", "video/mp4"))
        assertFalse(ExternalVideoPlayerHelper.isLikelyPlayitLocked("movie.mkv", "Movies/", "video/x-matroska"))
        assertFalse(ExternalVideoPlayerHelper.isLikelyPlayitLocked("web.webm", "Download/", "video/webm"))
        assertFalse(ExternalVideoPlayerHelper.isLikelyPlayitLocked("sample.mov", "DCIM/", "video/quicktime"))
        assertFalse(ExternalVideoPlayerHelper.isLikelyPlayitLocked("old.avi", "Movies/", "video/x-msvideo"))
    }
}
