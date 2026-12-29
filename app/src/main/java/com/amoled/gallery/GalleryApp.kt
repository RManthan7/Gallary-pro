package com.amoled.gallery

import android.app.Application
import android.content.ComponentCallbacks2
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.imageLoader
import coil.memory.MemoryCache
import com.amoled.gallery.data.MediaStoreRepository
import com.amoled.gallery.data.SettingsRepository
import com.amoled.gallery.phase2.Phase2Registry
import com.amoled.gallery.util.MediaThumbnailFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi

/**
 * Lightweight Application subclass for Gallary.
 * Caps Coil thumbnail memory, uses OS loadThumbnail cache, and bounds decode concurrency
 * to eliminate OOMs, blank video thumbnails, and ANRs on large galleries.
 */
class GalleryApp : Application(), ImageLoaderFactory {

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var mediaStoreRepository: MediaStoreRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        mediaStoreRepository = MediaStoreRepository(this)
        Phase2Registry.initialize(this)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun newImageLoader(): ImageLoader {
        val boundedDecode = Dispatchers.IO.limitedParallelism(3)
        return ImageLoader.Builder(this)
            .components {
                add(MediaThumbnailFetcher.Factory(this@GalleryApp))
                add(VideoFrameDecoder.Factory())
            }
            .fetcherDispatcher(boundedDecode)
            .decoderDispatcher(boundedDecode)
            .transformationDispatcher(boundedDecode)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.18) // Smooth grid reuse while leaving headroom for AI/Editor bitmaps
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(512L * 1024L * 1024L)
                    .build()
            }
            .allowRgb565(false)
            .crossfade(false)
            .respectCacheHeaders(false)
            .build()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            imageLoader.memoryCache?.clear()
        }
    }
}
