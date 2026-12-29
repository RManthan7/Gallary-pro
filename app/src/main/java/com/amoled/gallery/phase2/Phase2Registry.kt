package com.amoled.gallery.phase2

import android.content.Context

/**
 * Central registry exposing Phase 2 on-device ML capabilities.
 * Initialized with real lightweight implementations in GalleryApp.onCreate().
 */
object Phase2Registry {
    @Volatile
    var faceGroupingEngine: FaceGroupingEngine = StubFaceGroupingEngine()
        private set

    @Volatile
    var stickerExtractor: StickerExtractor = StubStickerExtractor()
        private set

    @Volatile
    var backgroundRemover: BackgroundRemover = StubBackgroundRemover()
        private set

    @Volatile
    var objectEraser: ObjectEraser = StubObjectEraser()
        private set

    @Volatile
    private var initialized = false

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appContext = context.applicationContext
            faceGroupingEngine = MlKitFaceGroupingEngine(appContext)
            stickerExtractor = OnDeviceStickerExtractor(appContext)
            backgroundRemover = OnDeviceBackgroundRemover(appContext)
            objectEraser = InpaintingObjectEraser(appContext)
            initialized = true
        }
    }
}
