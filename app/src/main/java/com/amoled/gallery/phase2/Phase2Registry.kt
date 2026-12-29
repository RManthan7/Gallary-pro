package com.amoled.gallery.phase2

/**
 * Central registry exposing Phase 2 capabilities.
 * Swap stub implementations with real on-device ML modules in Phase 2 without changing UI code.
 */
object Phase2Registry {
    val faceGroupingEngine: FaceGroupingEngine = StubFaceGroupingEngine()
    val stickerExtractor: StickerExtractor = StubStickerExtractor()
    val backgroundRemover: BackgroundRemover = StubBackgroundRemover()
    val objectEraser: ObjectEraser = StubObjectEraser()
}
