package com.amoled.gallery.util

import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.amoled.gallery.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pure-Kotlin sequential filename formatter for batch rename preview & execution.
 */
object BatchRenamePattern {
    private val illegalChars = Regex("""[\\/:*?"<>|\x00-\x1F]""")

    fun sanitizePrefix(raw: String): String {
        val cleaned = raw.trim().replace(illegalChars, "_").trim('.').trim()
        return cleaned.ifEmpty { "Gallary" }
    }

    fun formatName(prefix: String, index: Int, totalCount: Int, originalDisplayName: String): String {
        val safePrefix = sanitizePrefix(prefix)
        val ext = originalDisplayName.substringAfterLast('.', "").lowercase()
        val digits = when {
            totalCount >= 1000 -> 4
            totalCount >= 100 -> 3
            else -> 2
        }
        val num = index.toString().padStart(digits, '0')
        return if (ext.isNotEmpty()) "${safePrefix}_${num}.${ext}" else "${safePrefix}_${num}"
    }

    fun preview(prefix: String, items: List<MediaItem>, limit: Int = 3): List<String> =
        items.take(limit).mapIndexed { idx, item ->
            formatName(prefix, idx + 1, items.size, item.displayName)
        }
}

sealed interface BatchRenameOutcome {
    data class Renamed(val count: Int, val failedCount: Int) : BatchRenameOutcome
    data class NeedsPermission(val intentSender: IntentSender, val prefix: String, val uris: List<String>) : BatchRenameOutcome
}

object MediaRenameHelper {

    suspend fun renameBatch(
        context: Context,
        items: List<MediaItem>,
        prefix: String,
    ): BatchRenameOutcome = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext BatchRenameOutcome.Renamed(0, 0)
        val resolver = context.contentResolver
        var renamed = 0
        var failed = 0

        for ((idx, item) in items.withIndex()) {
            val newName = BatchRenamePattern.formatName(prefix, idx + 1, items.size, item.displayName)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
            }
            try {
                val rows = resolver.update(item.uri, values, null, null)
                if (rows > 0) renamed++ else failed++
            } catch (sec: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val urisToRequest = items.subList(idx, items.size).map { it.uri }
                    val pending = MediaStore.createWriteRequest(resolver, urisToRequest)
                    return@withContext BatchRenameOutcome.NeedsPermission(
                        intentSender = pending.intentSender,
                        prefix = prefix,
                        uris = items.map { it.uriString },
                    )
                }
                failed++
            } catch (_: Exception) {
                failed++
            }
        }
        BatchRenameOutcome.Renamed(renamed, failed)
    }

    fun buildWriteRequestIntent(context: Context, items: List<MediaItem>): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || items.isEmpty()) return null
        return runCatching {
            MediaStore.createWriteRequest(context.contentResolver, items.map { it.uri }).intentSender
        }.getOrNull()
    }
}
