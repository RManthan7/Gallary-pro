package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.coroutineContext

data class OcrScanProgress(
    val processedCount: Int,
    val totalCount: Int,
    val isRunning: Boolean,
    val indexedCount: Int = 0,
)

/**
 * Lightweight on-device OCR indexing engine using thin Play Services ML Kit Text Recognition.
 * Indexes text inside screenshots, notes, receipts, and documents completely off the main thread.
 */
class OcrSearchEngine(private val context: Context) {

    private val mutex = Mutex()
    private val indexFile = File(context.filesDir, "ocr_index.dat")
    private val _index = MutableStateFlow<Map<String, String>>(emptyMap())
    private val _progress = MutableStateFlow(OcrScanProgress(0, 0, isRunning = false))

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    init {
        loadPersistedIndex()
    }

    fun observeIndex(): Flow<Map<String, String>> = _index.asStateFlow()
    fun observeProgress(): Flow<OcrScanProgress> = _progress.asStateFlow()

    fun textFor(uriString: String): String = _index.value[uriString].orEmpty()

    fun matches(uriString: String, lowercaseQuery: String): Boolean {
        if (lowercaseQuery.isEmpty()) return true
        val text = _index.value[uriString] ?: return false
        return text.contains(lowercaseQuery)
    }

    suspend fun indexPhotos(urisInPriorityOrder: List<Uri>, maxBatch: Int = 180): Phase2Result<Int> =
        withContext(Dispatchers.IO) {
            if (!mutex.tryLock()) {
                return@withContext Phase2Result.Success(_index.value.size)
            }
            try {
                val existing = _index.value.toMutableMap()
                val pending = urisInPriorityOrder
                    .filter { !existing.containsKey(it.toString()) }
                    .take(maxBatch)

                if (pending.isEmpty()) {
                    _progress.value = OcrScanProgress(0, 0, isRunning = false, indexedCount = existing.size)
                    return@withContext Phase2Result.Success(existing.size)
                }

                _progress.value = OcrScanProgress(0, pending.size, isRunning = true, indexedCount = existing.size)
                var withText = 0
                com.amoled.gallery.util.DevicePerfGuard.lowerThreadPriority()

                for ((i, uri) in pending.withIndex()) {
                    coroutineContext.ensureActive()
                    com.amoled.gallery.util.DevicePerfGuard.awaitSmoothWindow(context)
                    val bitmap = decodeForOcr(uri, maxDimension = 1024)
                    val extracted = if (bitmap != null) {
                        val text = try {
                            val image = InputImage.fromBitmap(bitmap, 0)
                            withTimeoutOrNull(5_000L) {
                                recognizer.process(image).await().text
                            }.orEmpty()
                        } catch (_: Exception) {
                            ""
                        } finally {
                            bitmap.recycle()
                        }
                        text.lowercase()
                            .replace(Regex("\\s+"), " ")
                            .trim()
                            .take(600)
                    } else ""

                    existing[uri.toString()] = extracted
                    if (extracted.isNotEmpty()) withText++

                    if ((i + 1) % 2 == 0 || i == pending.lastIndex) {
                        _index.value = existing.toMap()
                        _progress.value = OcrScanProgress(
                            processedCount = i + 1,
                            totalCount = pending.size,
                            isRunning = i != pending.lastIndex,
                            indexedCount = existing.size,
                        )
                    }
                    if ((i + 1) % 12 == 0) {
                        persistIndex(existing)
                    }
                }

                persistIndex(existing)
                Phase2Result.Success(withText)
            } catch (ce: CancellationException) {
                runCatching { persistIndex(_index.value) }
                _progress.value = _progress.value.copy(isRunning = false)
                throw ce
            } catch (e: Exception) {
                _progress.value = _progress.value.copy(isRunning = false)
                Phase2Result.Unavailable("OCR scan failed: ${e.message ?: "Unknown"}")
            } finally {
                mutex.unlock()
            }
        }

    suspend fun clearIndex() = withContext(Dispatchers.IO) {
        mutex.withLock {
            indexFile.delete()
            _index.value = emptyMap()
            _progress.value = OcrScanProgress(0, 0, isRunning = false, indexedCount = 0)
        }
    }

    private fun decodeForOcr(uri: Uri, maxDimension: Int): Bitmap? {
        return try {
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    val maxSide = maxOf(info.size.width, info.size.height)
                    if (maxSide > maxDimension) {
                        val scale = maxDimension.toFloat() / maxSide
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1),
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                val maxSide = maxOf(opts.outWidth, opts.outHeight)
                var sample = 1
                while (maxSide / sample > maxDimension) sample *= 2
                val loadOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, loadOpts) }
            } ?: return null
            if (raw.config != Bitmap.Config.ARGB_8888) {
                raw.copy(Bitmap.Config.ARGB_8888, false).also { raw.recycle() }
            } else raw
        } catch (_: Exception) {
            null
        }
    }

    private fun persistIndex(map: Map<String, String>) {
        try {
            val content = map.entries.joinToString("\n") { (uri, text) ->
                val clean = text.replace("\t", " ").replace("\n", " ")
                "$uri\t$clean"
            }
            indexFile.writeText(content)
        } catch (_: Exception) {
            // Non-fatal
        }
    }

    private fun loadPersistedIndex() {
        try {
            if (!indexFile.exists()) return
            val loaded = HashMap<String, String>()
            indexFile.readLines().forEach { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) {
                    loaded[line.substring(0, tab)] = line.substring(tab + 1)
                }
            }
            _index.value = loaded
            _progress.value = OcrScanProgress(0, 0, isRunning = false, indexedCount = loaded.size)
        } catch (_: Exception) {
            // Ignore corrupt cache safely
        }
    }
}
