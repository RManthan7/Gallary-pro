package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.amoled.gallery.data.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

data class DuplicateGroup(
    val id: String,
    val items: List<MediaItem>,
    val bestItemUri: String,
    val lowResUris: Set<String> = emptySet(),
)

data class BlurryCandidate(
    val item: MediaItem,
    val sharpnessScore: Float,
)

data class CleanerScanProgress(
    val processedCount: Int,
    val totalCount: Int,
    val isRunning: Boolean,
)

data class CleanerReport(
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val blurryItems: List<BlurryCandidate> = emptyList(),
    val scannedCount: Int = 0,
) {
    val totalFlaggedCount: Int
        get() = duplicateGroups.sumOf { (it.items.size - 1).coerceAtLeast(0) } + blurryItems.size
}

/**
 * Pure-Kotlin perceptual hashing & sharpness math (unit-testable on JVM).
 */
object MediaQualityMath {
    const val DUPLICATE_MAX_HAMMING = 8
    const val BLUR_VARIANCE_THRESHOLD = 48f

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /**
     * Computes a 64-bit difference hash (dHash) from a 9x8 row-major grayscale luma array.
     */
    fun computeDHashFromLuma(luma9x8: FloatArray): Long {
        if (luma9x8.size < 72) return 0L
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val left = luma9x8[y * 9 + x]
                val right = luma9x8[y * 9 + (x + 1)]
                if (left > right) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    /**
     * Computes Laplacian variance across a width x height grayscale array.
     * Higher values mean sharper edges; low values indicate motion blur or out-of-focus shots.
     */
    fun laplacianVariance(luma: FloatArray, width: Int, height: Int): Float {
        if (width < 4 || height < 4 || luma.size < width * height) return 0f
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val center = luma[row + x]
                val lap = (luma[row + x - 1] + luma[row + x + 1] + luma[row - width + x] + luma[row + width + x] - 4f * center).toDouble()
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return 0f
        val mean = sum / count
        return (sumSq / count - mean * mean).coerceAtLeast(0.0).toFloat()
    }
}

/**
 * On-device Duplicate & Blurry Photo Cleaner running completely off the main thread
 * with coroutine cancellation and zero extra native blobs.
 */
class MediaQualityScanner(private val context: Context) {

    private val scanMutex = kotlinx.coroutines.sync.Mutex()
    private val _progress = MutableStateFlow(CleanerScanProgress(0, 0, isRunning = false))
    private val _report = MutableStateFlow(CleanerReport())

    fun observeProgress(): Flow<CleanerScanProgress> = _progress.asStateFlow()
    fun observeReport(): Flow<CleanerReport> = _report.asStateFlow()

    suspend fun scan(photos: List<MediaItem>, maxItems: Int = 320): CleanerReport =
        withContext(Dispatchers.IO) {
            if (!scanMutex.tryLock()) {
                return@withContext _report.value
            }
            val targets = photos.filter { !it.isVideo }.take(maxItems)
            if (targets.isEmpty()) {
                val empty = CleanerReport()
                _report.value = empty
                _progress.value = CleanerScanProgress(0, 0, isRunning = false)
                scanMutex.unlock()
                return@withContext empty
            }

            _progress.value = CleanerScanProgress(0, targets.size, isRunning = true)
            data class Fingerprinted(val item: MediaItem, val dHash: Long, val sharpness: Float)

            val fingerprints = ArrayList<Fingerprinted>(targets.size)
            try {
                com.amoled.gallery.util.DevicePerfGuard.lowerThreadPriority()
                for ((idx, item) in targets.withIndex()) {
                    coroutineContext.ensureActive()
                    val bitmap = decodeSmallBitmap(item.uri, maxDimension = 180)
                    if (bitmap != null) {
                        runCatching {
                            val dHash = computeDHash(bitmap)
                            val sharpness = computeSharpness(bitmap)
                            fingerprints.add(Fingerprinted(item, dHash, sharpness))
                        }
                        bitmap.recycle()
                    }
                    if ((idx + 1) % 3 == 0 || idx == targets.lastIndex) {
                        _progress.value = CleanerScanProgress(
                            processedCount = idx + 1,
                            totalCount = targets.size,
                            isRunning = idx != targets.lastIndex,
                        )
                    }
                }

                // Group near-duplicate shots by dHash Hamming distance
                val visited = BooleanArray(fingerprints.size)
                val duplicateGroups = ArrayList<DuplicateGroup>()
                for (i in fingerprints.indices) {
                    if (visited[i]) continue
                    val seed = fingerprints[i]
                    val group = mutableListOf(seed)
                    visited[i] = true
                    for (j in i + 1 until fingerprints.size) {
                        if (visited[j]) continue
                        val candidate = fingerprints[j]
                        if (MediaQualityMath.hammingDistance(seed.dHash, candidate.dHash) <= MediaQualityMath.DUPLICATE_MAX_HAMMING) {
                            group.add(candidate)
                            visited[j] = true
                        }
                    }
                    if (group.size >= 2) {
                        val best = group.maxByOrNull {
                            it.sharpness * 1.2f + (it.item.sizeBytes / 1_000_000f)
                        } ?: group.first()
                        val bestPixels = maxOf(1L, best.item.width.toLong() * best.item.height.toLong())
                        val lowRes = group.mapNotNull { candidate ->
                            if (candidate.item.uriString == best.item.uriString) null
                            else {
                                val px = candidate.item.width.toLong() * candidate.item.height.toLong()
                                if (px in 1L..(bestPixels * 3L / 4L)) candidate.item.uriString else null
                            }
                        }.toSet()
                        duplicateGroups.add(
                            DuplicateGroup(
                                id = "dup_${seed.item.id}",
                                items = group.map { it.item },
                                bestItemUri = best.item.uriString,
                                lowResUris = lowRes,
                            )
                        )
                    }
                }

                val blurry = fingerprints
                    .filter { it.sharpness < MediaQualityMath.BLUR_VARIANCE_THRESHOLD }
                    .sortedBy { it.sharpness }
                    .map { BlurryCandidate(it.item, it.sharpness) }

                val report = CleanerReport(
                    duplicateGroups = duplicateGroups,
                    blurryItems = blurry,
                    scannedCount = fingerprints.size,
                )
                _report.value = report
                _progress.value = CleanerScanProgress(targets.size, targets.size, isRunning = false)
                report
            } catch (ce: CancellationException) {
                _progress.value = _progress.value.copy(isRunning = false)
                throw ce
            } catch (_: Exception) {
                _progress.value = _progress.value.copy(isRunning = false)
                _report.value
            } finally {
                scanMutex.unlock()
            }
        }

    fun pruneTrashedUris(trashedUris: Set<String>) {
        val current = _report.value
        val nextGroups = current.duplicateGroups.mapNotNull { group ->
            val kept = group.items.filterNot { trashedUris.contains(it.uriString) }
            if (kept.size < 2) null
            else group.copy(
                items = kept,
                bestItemUri = kept.firstOrNull { it.uriString == group.bestItemUri }?.uriString ?: kept.first().uriString,
            )
        }
        val nextBlurry = current.blurryItems.filterNot { trashedUris.contains(it.item.uriString) }
        _report.value = current.copy(duplicateGroups = nextGroups, blurryItems = nextBlurry)
    }

    private fun computeDHash(source: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(source, 9, 8, true)
        val luma = FloatArray(72)
        var i = 0
        for (y in 0 until 8) {
            for (x in 0 until 9) {
                val px = scaled.getPixel(x, y)
                luma[i++] = 0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)
            }
        }
        scaled.recycle()
        return MediaQualityMath.computeDHashFromLuma(luma)
    }

    private fun computeSharpness(source: Bitmap): Float {
        // Center crop avoids false blurry scores on wide bokeh backgrounds
        val cw = (source.width * 0.7f).toInt().coerceAtLeast(16)
        val ch = (source.height * 0.7f).toInt().coerceAtLeast(16)
        val cx = ((source.width - cw) / 2).coerceAtLeast(0)
        val cy = ((source.height - ch) / 2).coerceAtLeast(0)
        val crop = Bitmap.createBitmap(source, cx, cy, cw, ch)
        val scaled = Bitmap.createScaledBitmap(crop, 128, 128, true)
        if (crop !== source) crop.recycle()
        val px = IntArray(128 * 128)
        scaled.getPixels(px, 0, 128, 0, 0, 128, 128)
        scaled.recycle()
        val luma = FloatArray(px.size) {
            val c = px[it]
            0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
        }
        return MediaQualityMath.laplacianVariance(luma, 128, 128)
    }

    private fun decodeSmallBitmap(uri: Uri, maxDimension: Int): Bitmap? {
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
            raw
        } catch (_: Exception) {
            null
        }
    }
}
