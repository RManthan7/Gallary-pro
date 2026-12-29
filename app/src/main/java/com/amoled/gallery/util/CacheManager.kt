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

    /**
     * Evicts oldest cached files until cacheDir fits strictly inside maxBytes.
     * Protects low/mid-RAM devices from runaway disk growth.
     */
    suspend fun enforceLimit(context: Context, maxBytes: Long): Long = withContext(Dispatchers.IO) {
        val files = collectFiles(context.cacheDir)
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return@withContext total

        val sortedOldestFirst = files.sortedBy { it.lastModified() }
        for (file in sortedOldestFirst) {
            if (total <= maxBytes) break
            val size = file.length()
            if (file.delete()) {
                total -= size
            }
        }
        total.coerceAtLeast(0L)
    }

    fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "%.2f GB", mb / 1024.0)
        } else {
            String.format(Locale.US, "%.1f MB", mb)
        }
    }

    private fun collectFiles(dir: File?): List<File> {
        if (dir == null || !dir.exists()) return emptyList()
        val out = ArrayList<File>()
        dir.walkBottomUp().forEach { f ->
            if (f.isFile) out.add(f)
        }
        return out
    }

    private fun directorySize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.listFiles()?.sumOf { directorySize(it) } ?: 0L
    }
}
