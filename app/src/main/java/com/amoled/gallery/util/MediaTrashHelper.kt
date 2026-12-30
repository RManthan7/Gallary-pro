package com.amoled.gallery.util

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Outcome of attempting to permanently delete trashed MediaStore items.
 */
sealed class TrashDeleteOutcome {
    data class Deleted(
        val deletedUris: List<String>,
        val alreadyGoneUris: List<String>,
        val failedUris: List<String>,
    ) : TrashDeleteOutcome()

    data class NeedsPermission(
        val intentSender: IntentSender,
        val pendingUris: List<String>,
        val alreadyGoneUris: List<String>,
    ) : TrashDeleteOutcome()
}

/**
 * Handles permanent MediaStore deletion for Recycle Bin ("Empty") across Android versions:
 * - Android 11+ (API 30+): builds a single MediaStore.createDeleteRequest confirmation prompt
 *   so scoped-storage items are actually deleted from disk instead of silently lingering.
 * - Android 8–10 (API 26–29): invokes ContentResolver.delete directly.
 * - Stale/missing URIs are detected and returned in alreadyGoneUris so DataStore stays clean.
 */
object MediaTrashHelper {

    suspend fun permanentlyDelete(
        context: Context,
        uriStrings: Collection<String>,
    ): TrashDeleteOutcome = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val unique = uriStrings.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) {
            return@withContext TrashDeleteOutcome.Deleted(emptyList(), emptyList(), emptyList())
        }

        val liveUris = ArrayList<Pair<String, Uri>>(unique.size)
        val alreadyGone = ArrayList<String>()

        for (uriStr in unique) {
            val uri = runCatching { Uri.parse(uriStr) }.getOrNull()
            if (uri == null || !existsInResolver(context, uri)) {
                alreadyGone.add(uriStr)
            } else {
                liveUris.add(uriStr to uri)
            }
        }

        if (liveUris.isEmpty()) {
            return@withContext TrashDeleteOutcome.Deleted(
                deletedUris = emptyList(),
                alreadyGoneUris = alreadyGone,
                failedUris = emptyList(),
            )
        }

        // Android 11+ (API 30+): use createDeleteRequest so system grants permanent deletion
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val contentUris = liveUris.map { it.second }
            val requestResult = runCatching {
                MediaStore.createDeleteRequest(resolver, contentUris)
            }
            val pendingIntent = requestResult.getOrNull()
            if (pendingIntent != null) {
                return@withContext TrashDeleteOutcome.NeedsPermission(
                    intentSender = pendingIntent.intentSender,
                    pendingUris = liveUris.map { it.first },
                    alreadyGoneUris = alreadyGone,
                )
            }
        }

        // Fallback / API 26-29: direct delete
        val deleted = ArrayList<String>()
        val failed = ArrayList<String>()
        for ((uriStr, uri) in liveUris) {
            val ok = runCatching {
                val rows = resolver.delete(uri, null, null)
                rows > 0 || !existsInResolver(context, uri)
            }.getOrDefault(false)
            if (ok) deleted.add(uriStr) else failed.add(uriStr)
        }

        TrashDeleteOutcome.Deleted(
            deletedUris = deleted,
            alreadyGoneUris = alreadyGone,
            failedUris = failed,
        )
    }

    /**
     * Checks whether a MediaStore content URI still resolves to an existing entry.
     */
    private fun existsInResolver(context: Context, uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns._ID),
                null,
                null,
                null,
            )?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        }.getOrDefault(false)
    }

    /**
     * Pure helper to compute final Trash cleanup sets (JVM-unit-testable).
     */
    fun computeTrashRemovalMessage(
        deletedCount: Int,
        alreadyGoneCount: Int,
        failedCount: Int,
    ): String {
        val totalRemoved = deletedCount + alreadyGoneCount
        return when {
            failedCount > 0 && totalRemoved > 0 ->
                "Deleted $totalRemoved item(s); $failedCount could not be removed"
            failedCount > 0 ->
                "Could not delete $failedCount item(s) — check storage permissions"
            totalRemoved > 0 ->
                "Permanently deleted $totalRemoved item(s)"
            else ->
                "Recycle Bin is already empty"
        }
    }
}
