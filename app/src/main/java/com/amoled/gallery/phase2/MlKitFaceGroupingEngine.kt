package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.PointF
import android.graphics.Rect
import android.media.FaceDetector
import android.net.Uri
import android.os.Build
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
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
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/**
 * Pure-Kotlin perceptual descriptor & cosine-similarity helpers for lightweight
 * on-device face clustering without bundled multi-MB embedding models.
 */
object FaceClusteringMath {
    const val SIMILARITY_THRESHOLD = 0.86f

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 1e-6f) 0f else (dot / denom).coerceIn(-1f, 1f)
    }

    fun averageVectors(a: FloatArray, aWeight: Int, b: FloatArray): FloatArray {
        if (a.size != b.size || a.isEmpty()) return b
        val w = aWeight.coerceAtLeast(1).toFloat()
        val out = FloatArray(a.size)
        for (i in a.indices) {
            out[i] = (a[i] * w + b[i]) / (w + 1f)
        }
        return normalize(out)
    }

    fun normalize(vec: FloatArray): FloatArray {
        var sumSq = 0f
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq)
        if (norm <= 1e-6f) return vec
        return FloatArray(vec.size) { vec[it] / norm }
    }
}

/**
 * Upgraded on-device FaceGroupingEngine backed by thin Play Services ML Kit Face Detection
 * with automatic offline android.media.FaceDetector fallback, improved 8x8 RGB + luminance-gradient
 * descriptors, rename/merge/hide persistence, and incremental cancellable scanning.
 */
class MlKitFaceGroupingEngine(private val context: Context) : FaceGroupingEngine {

    override val isAvailable: Boolean = true

    private val mutex = Mutex()
    private val clustersDir = File(context.filesDir, "face_crops").apply { mkdirs() }
    private val indexFile = File(context.filesDir, "face_clusters.dat")
    private val scannedFile = File(context.filesDir, "face_scanned_uris.dat")

    private val _clusters = MutableStateFlow<List<FaceCluster>>(emptyList())
    private val _progress = MutableStateFlow(FaceScanProgress(0, 0, isRunning = false))
    private val scannedUris = mutableSetOf<String>()

    private val mlKitDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.11f)
            .build()
        FaceDetection.getClient(options)
    }

    init {
        loadPersistedState()
    }

    override fun observeClusters(): Flow<List<FaceCluster>> = _clusters.asStateFlow()
    override fun observeScanProgress(): Flow<FaceScanProgress> = _progress.asStateFlow()

    override suspend fun scanLibrary(mediaUris: List<Uri>): Phase2Result<List<FaceCluster>> =
        withContext(Dispatchers.IO) {
            if (!mutex.tryLock()) {
                return@withContext Phase2Result.Success(_clusters.value)
            }
            try {
                val pending = mediaUris.filter { !scannedUris.contains(it.toString()) }.take(300)
                if (pending.isEmpty()) {
                    _progress.value = FaceScanProgress(mediaUris.size, mediaUris.size, isRunning = false)
                    return@withContext Phase2Result.Success(_clusters.value)
                }

                val workingClusters = _clusters.value.toMutableList()
                var usedFallback = false
                _progress.value = FaceScanProgress(0, pending.size, isRunning = true, engineLabel = "ML Kit")

                for ((index, uri) in pending.withIndex()) {
                    coroutineContext.ensureActive()
                    val bitmap = decodeScaledBitmap(uri, maxDimension = 720)
                    if (bitmap != null) {
                        val (boxes, fallbackUsed) = detectFaceBoxes(bitmap)
                        if (fallbackUsed) usedFallback = true

                        for (box in boxes) {
                            val clamped = clampRect(box, bitmap.width, bitmap.height, paddingFraction = 0.24f)
                            if (clamped.width() < 28 || clamped.height() < 28) continue

                            val crop = runCatching {
                                Bitmap.createBitmap(
                                    bitmap,
                                    clamped.left,
                                    clamped.top,
                                    clamped.width(),
                                    clamped.height(),
                                )
                            }.getOrNull() ?: continue

                            val descriptor = computeFaceDescriptor(crop)
                            val bestIdx = workingClusters.indices.maxByOrNull { idx ->
                                FaceClusteringMath.cosineSimilarity(workingClusters[idx].sampleVector, descriptor)
                            }
                            val bestScore = bestIdx?.let {
                                FaceClusteringMath.cosineSimilarity(workingClusters[it].sampleVector, descriptor)
                            } ?: 0f

                            if (bestIdx != null && bestScore >= FaceClusteringMath.SIMILARITY_THRESHOLD) {
                                val existing = workingClusters[bestIdx]
                                val updatedUris = if (existing.itemUris.contains(uri)) existing.itemUris else existing.itemUris + uri
                                workingClusters[bestIdx] = existing.copy(
                                    itemUris = updatedUris,
                                    sampleVector = FaceClusteringMath.averageVectors(
                                        existing.sampleVector,
                                        existing.itemUris.size,
                                        descriptor,
                                    ),
                                )
                            } else {
                                val clusterId = "p_${UUID.randomUUID().toString().take(8)}"
                                val cropPath = saveCrop(clusterId, crop)
                                val nextIndex = workingClusters.size + 1
                                workingClusters.add(
                                    FaceCluster(
                                        id = clusterId,
                                        label = "Person $nextIndex",
                                        coverUri = uri,
                                        itemUris = listOf(uri),
                                        cropPath = cropPath,
                                        sampleVector = descriptor,
                                        isHidden = false,
                                    )
                                )
                            }
                            crop.recycle()
                        }
                        bitmap.recycle()
                    }
                    scannedUris.add(uri.toString())

                    if ((index + 1) % 3 == 0 || index == pending.lastIndex) {
                        val sorted = workingClusters.sortedByDescending { it.itemUris.size }
                        _clusters.value = sorted
                        _progress.value = FaceScanProgress(
                            processedCount = index + 1,
                            totalCount = pending.size,
                            isRunning = index != pending.lastIndex,
                            engineLabel = if (usedFallback) "On-device Fallback" else "ML Kit",
                        )
                    }
                }

                val finalClusters = workingClusters.sortedByDescending { it.itemUris.size }
                _clusters.value = finalClusters
                persistState(finalClusters)
                Phase2Result.Success(finalClusters)
            } catch (ce: CancellationException) {
                _progress.value = _progress.value.copy(isRunning = false)
                throw ce
            } catch (e: Exception) {
                _progress.value = _progress.value.copy(isRunning = false)
                Phase2Result.Unavailable("Face scan error: ${e.message ?: "Unknown"}")
            } finally {
                mutex.unlock()
            }
        }

    override suspend fun renameCluster(clusterId: String, newName: String): Phase2Result<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val trimmed = newName.trim()
                if (trimmed.isEmpty()) return@withContext Phase2Result.Unavailable("Name cannot be empty")
                val updated = _clusters.value.map {
                    if (it.id == clusterId) it.copy(label = trimmed) else it
                }
                _clusters.value = updated
                persistState(updated)
                Phase2Result.Success(Unit)
            }
        }

    override suspend fun setClusterHidden(clusterId: String, hidden: Boolean): Phase2Result<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val updated = _clusters.value.map {
                    if (it.id == clusterId) it.copy(isHidden = hidden) else it
                }
                _clusters.value = updated
                persistState(updated)
                Phase2Result.Success(Unit)
            }
        }

    override suspend fun mergeClusters(sourceId: String, targetId: String): Phase2Result<FaceCluster> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (sourceId == targetId) {
                    return@withContext Phase2Result.Unavailable("Select two different people to merge")
                }
                val src = _clusters.value.firstOrNull { it.id == sourceId }
                    ?: return@withContext Phase2Result.Unavailable("Source cluster not found")
                val dst = _clusters.value.firstOrNull { it.id == targetId }
                    ?: return@withContext Phase2Result.Unavailable("Target cluster not found")
                val merged = dst.copy(
                    itemUris = (dst.itemUris + src.itemUris).distinct(),
                    sampleVector = FaceClusteringMath.averageVectors(dst.sampleVector, dst.itemUris.size, src.sampleVector),
                )
                val updated = _clusters.value
                    .filterNot { it.id == sourceId }
                    .map { if (it.id == targetId) merged else it }
                    .sortedByDescending { it.itemUris.size }
                _clusters.value = updated
                persistState(updated)
                Phase2Result.Success(merged)
            }
        }

    override suspend fun clearClusters(): Phase2Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            clustersDir.listFiles()?.forEach { it.delete() }
            indexFile.delete()
            scannedFile.delete()
            scannedUris.clear()
            _clusters.value = emptyList()
            _progress.value = FaceScanProgress(0, 0, isRunning = false)
            Phase2Result.Success(Unit)
        }
    }

    private suspend fun detectFaceBoxes(bitmap: Bitmap): Pair<List<Rect>, Boolean> {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val faces = mlKitDetector.process(image).await()
            faces.map { it.boundingBox } to false
        } catch (_: Exception) {
            detectFacesFallback(bitmap) to true
        }
    }

    private fun detectFacesFallback(source: Bitmap): List<Rect> {
        return try {
            val evenWidth = if (source.width % 2 == 0) source.width else source.width - 1
            if (evenWidth < 32 || source.height < 32) return emptyList()
            val rgb565 = source.copy(Bitmap.Config.RGB_565, false)
            val cropped = if (rgb565.width != evenWidth) {
                Bitmap.createBitmap(rgb565, 0, 0, evenWidth, rgb565.height).also { rgb565.recycle() }
            } else rgb565
            val detector = FaceDetector(cropped.width, cropped.height, 4)
            val found = arrayOfNulls<FaceDetector.Face>(4)
            val count = detector.findFaces(cropped, found)
            val rects = ArrayList<Rect>(count)
            val mid = PointF()
            for (i in 0 until count) {
                val f = found[i] ?: continue
                if (f.confidence() < 0.45f) continue
                f.getMidPoint(mid)
                val eyeDist = f.eyesDistance()
                val halfW = eyeDist * 1.15f
                val halfH = eyeDist * 1.45f
                rects.add(
                    Rect(
                        (mid.x - halfW).toInt(),
                        (mid.y - halfH * 0.85f).toInt(),
                        (mid.x + halfW).toInt(),
                        (mid.y + halfH * 1.15f).toInt(),
                    )
                )
            }
            cropped.recycle()
            rects
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Upgraded lighting-robust 8x8 perceptual face descriptor combining:
     * - Center-weighted mean-centered RGB
     * - Horizontal/vertical luminance gradients (captures brow/eye/jaw structure)
     */
    private fun computeFaceDescriptor(crop: Bitmap): FloatArray {
        val grid = 8
        val thumb = Bitmap.createScaledBitmap(crop, grid, grid, true)
        val lum = FloatArray(grid * grid)
        val rgb = FloatArray(grid * grid * 3)
        var meanR = 0f
        var meanG = 0f
        var meanB = 0f
        for (y in 0 until grid) {
            for (x in 0 until grid) {
                val px = thumb.getPixel(x, y)
                val r = ((px shr 16) and 0xFF) / 255f
                val g = ((px shr 8) and 0xFF) / 255f
                val b = (px and 0xFF) / 255f
                val pIdx = y * grid + x
                lum[pIdx] = 0.299f * r + 0.587f * g + 0.114f * b
                rgb[pIdx * 3] = r
                rgb[pIdx * 3 + 1] = g
                rgb[pIdx * 3 + 2] = b
                meanR += r
                meanG += g
                meanB += b
            }
        }
        thumb.recycle()
        val count = (grid * grid).toFloat()
        meanR /= count
        meanG /= count
        meanB /= count

        val gradCount = (grid - 1) * (grid - 1) * 2
        val out = FloatArray(grid * grid * 3 + gradCount)
        var outIdx = 0
        for (y in 0 until grid) {
            for (x in 0 until grid) {
                val distCenter = sqrt(
                    ((x - (grid - 1) / 2f) * (x - (grid - 1) / 2f) +
                        (y - (grid - 1) / 2f) * (y - (grid - 1) / 2f))
                )
                val weight = (1.35f - distCenter * 0.15f).coerceIn(0.4f, 1.35f)
                val pIdx = (y * grid + x) * 3
                out[outIdx++] = (rgb[pIdx] - meanR) * weight
                out[outIdx++] = (rgb[pIdx + 1] - meanG) * weight
                out[outIdx++] = (rgb[pIdx + 2] - meanB) * weight
            }
        }
        // Structural gradient features (eyes, nose bridge, cheekbones)
        for (y in 0 until grid - 1) {
            for (x in 0 until grid - 1) {
                val idx = y * grid + x
                out[outIdx++] = (lum[idx + 1] - lum[idx]) * 1.4f
                out[outIdx++] = (lum[idx + grid] - lum[idx]) * 1.4f
            }
        }
        return FaceClusteringMath.normalize(out)
    }

    private fun saveCrop(clusterId: String, crop: Bitmap): String? {
        return try {
            val scaled = Bitmap.createScaledBitmap(crop, 180, 180, true)
            val file = File(clustersDir, "$clusterId.jpg")
            FileOutputStream(file).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            if (scaled !== crop) scaled.recycle()
            file.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    private fun clampRect(rect: Rect, width: Int, height: Int, paddingFraction: Float): Rect {
        val padX = (rect.width() * paddingFraction).toInt()
        val padY = (rect.height() * paddingFraction).toInt()
        return Rect(
            (rect.left - padX).coerceIn(0, width - 1),
            (rect.top - padY).coerceIn(0, height - 1),
            (rect.right + padX).coerceIn(1, width),
            (rect.bottom + padY).coerceIn(1, height),
        )
    }

    private fun decodeScaledBitmap(uri: Uri, maxDimension: Int): Bitmap? {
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
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
                val maxSide = maxOf(opts.outWidth, opts.outHeight)
                var sample = 1
                while (maxSide / sample > maxDimension) sample *= 2
                val loadOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, loadOpts)
                }
            } ?: return null
            if (raw.config != Bitmap.Config.ARGB_8888) {
                raw.copy(Bitmap.Config.ARGB_8888, false).also { raw.recycle() }
            } else raw
        } catch (_: Exception) {
            null
        }
    }

    private fun persistState(clusters: List<FaceCluster>) {
        try {
            val lines = clusters.map { c ->
                val safeLabel = (c.label ?: "").replace("\t", " ").replace("\n", " ")
                val uris = c.itemUris.joinToString("|") { it.toString() }
                val vec = c.sampleVector.joinToString(",") { String.format(Locale.US, "%.4f", it) }
                listOf(
                    c.id,
                    safeLabel,
                    c.coverUri?.toString().orEmpty(),
                    c.cropPath.orEmpty(),
                    uris,
                    vec,
                    if (c.isHidden) "1" else "0",
                ).joinToString("\t")
            }
            indexFile.writeText(lines.joinToString("\n"))
            scannedFile.writeText(scannedUris.joinToString("\n"))
        } catch (_: Exception) {
            // Non-fatal persistence failure
        }
    }

    private fun loadPersistedState() {
        try {
            if (scannedFile.exists()) {
                scannedUris.addAll(scannedFile.readLines().filter { it.isNotBlank() })
            }
            if (!indexFile.exists()) return
            val loaded = indexFile.readLines().mapNotNull { line ->
                val parts = line.split("\t")
                if (parts.size < 6) return@mapNotNull null
                val uris = parts[4].split("|").filter { it.isNotBlank() }.map { Uri.parse(it) }
                if (uris.isEmpty()) return@mapNotNull null
                val vec = parts[5].split(",").mapNotNull { it.toFloatOrNull() }.toFloatArray()
                val hidden = parts.getOrNull(6) == "1"
                FaceCluster(
                    id = parts[0],
                    label = parts[1].ifBlank { null },
                    coverUri = parts[2].takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
                    cropPath = parts[3].takeIf { it.isNotBlank() && File(it).exists() },
                    itemUris = uris,
                    sampleVector = vec,
                    isHidden = hidden,
                )
            }
            _clusters.value = loaded.sortedByDescending { it.itemUris.size }
        } catch (_: Exception) {
            // Ignore corrupt cache safely
        }
    }
}
