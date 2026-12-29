package com.amoled.gallery.util

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object CacheManager {
    suspend fun computeCacheBytes(context: Context): Long = withContext(Dispatchers.IO) {
        directorySize(context.cacheDir)
    }

    suspend fun clearCache(context: Context): Long = withContext(Dispatchers.IO) {
        context.cacheDir.listFiles()?.forEach { child ->
            child.deleteRecursively()
        }
        directorySize(context.cacheDir)
    }

    fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "%.2f GB", mb / 1024.0)
        } else {
            String.format(Locale.US, "%.1f MB", mb)
        }
    }

    private fun directorySize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.listFiles()?.sumOf { directorySize(it) } ?: 0L
    }
}
