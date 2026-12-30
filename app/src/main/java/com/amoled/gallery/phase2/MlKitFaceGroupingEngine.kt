package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.Rect
import android.media.FaceDetector
import android.net.Uri
import android.os.Build
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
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
import kotlinx.coroutines.yield
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Pure-Kotlin pose-tolerant face embedding similarity & agglomerative cluster consolidation.
 * Calibrated to avoid splitting the same person into 4-5 separate clusters across pose/lighting changes.
 */
object FaceClusteringMath {
    const val SIMILARITY_THRESHOLD = 0.74f
    const val CONSOLIDATION_THRESHOLD = 0.78f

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

    /**
     * Evaluates cosine similarity with horizontal mirror invariance for the grid part
     * so head turns (left/right profile tilt) still match the same person accurately.
     */
    fun similarityWithMirror(a: FloatArray, b: FloatArray, mirroredB: FloatArray? = null): Float {
        val direct = cosineSimilarity(a, b)
        val flipped = if (mirroredB != null) cosineSimilarity(a, mirroredB) else -1f
        return maxOf(direct, flipped)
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

    /**
     * Post-scan agglomerative consolidation: repeatedly merges the closest cluster pair
     * whose centroid cosine similarity exceeds [threshold]. Fixes order-dependent splitting.
     */
    fun consolidateClusters(
        input: List<FaceCluster>,
        threshold: Float = CONSOLIDATION_THRESHOLD,
    ): List<FaceCluster> {
        val clusters = input.toMutableList()
        var mergedAny = true
        while (mergedAny && clusters.size >= 2) {
            mergedAny = false
            var bestI = -1
            var bestJ = -1
            var bestScore = threshold
            for (i in 0 until clusters.size - 1) {
                for (j in i + 1 until clusters.size) {
                    val c1 = clusters[i]
                    val c2 = clusters[j]
                    if (c1.isHidden != c2.isHidden) continue
                    val score = cosineSimilarity(c1.sampleVector, c2.sampleVector)
                    if (score >= bestScore) {
                        bestScore = score
                        bestI = i
                        bestJ = j
                    }
                }
            }
            if (bestI >= 0 && bestJ >= 0) {
                val a = clusters[bestI]
                val b = clusters[bestJ]
                val keepFirst = a.itemUris.size >= b.itemUris.size
                val target = if (keepFirst) a else b
                val source = if (keepFirst) b else a
                val merged = target.copy(
                    itemUris = (target.itemUris + source.itemUris).distinct(),
                    sampleVector = averageVectors(target.sampleVector, target.itemUris.size, source.sampleVector),
                )
                clusters[bestI] = merged
                clusters.removeAt(bestJ)
                mergedAny = true
            }
        }
        return clusters.sortedByDescending { it.itemUris.size }
    }
}

private data class DetectedFaceSample(
    val rect: Rect,
    val rotationDeg: Float,
    val geomRatios: FloatArray,
    val yawPenalty: Float,
)

/**
 * Upgraded People & Faces engine:
 * - Eye-aligned de-rotated tight inner-face crop (strips background/hair noise)
 * - Multi-cue pose/lighting-invariant embedding (geometry + histogram-equalized LBP + YCbCr chroma)
 * - Mirror-aware cosine similarity + calibrated 0.72 threshold + post-scan agglomerative merge pass
 * - Rename, Merge, Move ("Not This Person"), Hide, and full Re-index controls
 */
class MlKitFaceGroupingEngine(private val context: Context) : FaceGroupingEngine {

    override val isAvailable: Boolean = true

    private val mutex = Mutex()
    private val clustersDir = File(context.filesDir, "face_crops").apply { mkdirs() }
    private val indexFile = File(context.filesDir, "face_clusters_v3.dat")
    private val scannedFile = File(context.filesDir, "face_scanned_uris_v3.dat")

    private val _clusters = MutableStateFlow<List<FaceCluster>>(emptyList())
    private val _progress = MutableStateFlow(FaceScanProgress(0, 0, isRunning = false))
    private val scannedUris = mutableSetOf<String>()

    private val mlKitDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
            .setMinFaceSize(0.10f)
            .build()
        FaceDetection.getClient(options)
    }

    init {
        loadPersistedState()
    }

    override fun observeClusters(): Flow<List<FaceCluster>> = _clusters.asStateFlow()
    override fun observeScanProgress(): Flow<FaceScanProgress> = _progress.asStateFlow()

    override suspend fun reIndexLibrary(mediaUris: List<Uri>): Phase2Result<List<FaceCluster>> {
        clearClusters()
        return scanLibrary(mediaUris)
    }

    override suspend fun scanLibrary(mediaUris: List<Uri>): Phase2Result<List<FaceCluster>> =
        withContext(Dispatchers.IO) {
            if (!mutex.tryLock()) {
                return@withContext Phase2Result.Success(_clusters.value)
            }
            try {
                val pending = mediaUris.filter { !scannedUris.contains(it.toString()) }.take(350)
                if (pending.isEmpty()) {
                    // Still run consolidation pass in case older clusters were split
                    val consolidated = FaceClusteringMath.consolidateClusters(_clusters.value)
                    if (consolidated.size != _clusters.value.size) {
                        _clusters.value = consolidated
                        persistState(consolidated)
                    }
                    _progress.value = FaceScanProgress(mediaUris.size, mediaUris.size, isRunning = false)
                    return@withContext Phase2Result.Success(consolidated)
                }

                val workingClusters = _clusters.value.toMutableList()
                var usedFallback = false
                _progress.value = FaceScanProgress(0, pending.size, isRunning = true, engineLabel = "ML Kit Aligned")

                com.amoled.gallery.util.DevicePerfGuard.lowerThreadPriority()
                for ((index, uri) in pending.withIndex()) {
                    coroutineContext.ensureActive()
                    yield()
                    val bitmap = decodeScaledBitmap(uri, maxDimension = 720)
                    if (bitmap != null) {
                        val (samples, fallbackUsed) = detectFaceSamples(bitmap)
                        if (fallbackUsed) usedFallback = true

                        for (sample in samples) {
                            val alignedCrop = extractAlignedInnerFace(bitmap, sample) ?: continue
                            val flippedCrop = flipHorizontal(alignedCrop)

                            val descriptor = computeFaceEmbedding(alignedCrop, sample.geomRatios)
                            val flippedDescriptor = computeFaceEmbedding(flippedCrop, sample.geomRatios)

                            val bestIdx = workingClusters.indices.maxByOrNull { idx ->
                                val c = workingClusters[idx]
                                FaceClusteringMath.similarityWithMirror(c.sampleVector, descriptor, flippedDescriptor)
                            }
                            val bestScore = bestIdx?.let {
                                val c = workingClusters[it]
                                FaceClusteringMath.similarityWithMirror(c.sampleVector, descriptor, flippedDescriptor)
                            } ?: 0f

                            // Small relaxation only for steep profile angles so strangers never collapse into Person 1
                            val effectiveThreshold = (FaceClusteringMath.SIMILARITY_THRESHOLD - sample.yawPenalty)
                                .coerceAtLeast(0.68f)

                            if (bestIdx != null && bestScore >= effectiveThreshold) {
                                val existing = workingClusters[bestIdx]
                                val updatedUris = if (existing.itemUris.contains(uri)) existing.itemUris else existing.itemUris + uri
                                val chosenVec = if (
                                    FaceClusteringMath.cosineSimilarity(existing.sampleVector, flippedDescriptor) >
                                    FaceClusteringMath.cosineSimilarity(existing.sampleVector, descriptor)
                                ) flippedDescriptor else descriptor
                                workingClusters[bestIdx] = existing.copy(
                                    itemUris = updatedUris,
                                    sampleVector = FaceClusteringMath.averageVectors(
                                        existing.sampleVector,
                                        existing.itemUris.size,
                                        chosenVec,
                                    ),
                                )
                            } else {
                                val clusterId = "p_${UUID.randomUUID().toString().take(8)}"
                                val cropPath = saveCrop(clusterId, alignedCrop)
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
                            alignedCrop.recycle()
                            flippedCrop.recycle()
                        }
                        bitmap.recycle()
                    }
                    scannedUris.add(uri.toString())

                    if ((index + 1) % 3 == 0 || index == pending.lastIndex) {
                        val mergedSnapshot = if ((index + 1) % 24 == 0 || index == pending.lastIndex) {
                            FaceClusteringMath.consolidateClusters(workingClusters).also { consolidated ->
                                workingClusters.clear()
                                workingClusters.addAll(consolidated)
                                persistState(consolidated)
                            }
                        } else {
                            workingClusters.sortedByDescending { it.itemUris.size }
                        }
                        _clusters.value = mergedSnapshot
                        _progress.value = FaceScanProgress(
                            processedCount = index + 1,
                            totalCount = pending.size,
                            isRunning = index != pending.lastIndex,
                            engineLabel = if (usedFallback) "On-device Fallback" else "ML Kit Aligned",
                        )
                    }
                }

                // Final agglomerative consolidation merges any order-dependent duplicate person seeds
                val consolidated = FaceClusteringMath.consolidateClusters(workingClusters)
                _clusters.value = consolidated
                persistState(consolidated)
                Phase2Result.Success(consolidated)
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

    override suspend fun moveItemToCluster(
        sourceClusterId: String,
        targetClusterId: String?,
        uri: Uri,
    ): Phase2Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = _clusters.value.mapNotNull { cluster ->
                when (cluster.id) {
                    sourceClusterId -> {
                        val remaining = cluster.itemUris.filterNot { it == uri }
                        if (remaining.isEmpty()) null else cluster.copy(itemUris = remaining, coverUri = remaining.first())
                    }
                    targetClusterId -> {
                        val next = if (cluster.itemUris.contains(uri)) cluster.itemUris else cluster.itemUris + uri
                        cluster.copy(itemUris = next)
                    }
                    else -> cluster
                }
            }.toMutableList()

            if (targetClusterId == null) {
                // "Not This Person" creates a fresh standalone person group
                val newId = "p_${UUID.randomUUID().toString().take(8)}"
                updated.add(
                    FaceCluster(
                        id = newId,
                        label = "Person ${updated.size + 1}",
                        coverUri = uri,
                        itemUris = listOf(uri),
                    )
                )
            }

            val sorted = updated.sortedByDescending { it.itemUris.size }
            _clusters.value = sorted
            persistState(sorted)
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

    private suspend fun detectFaceSamples(bitmap: Bitmap): Pair<List<DetectedFaceSample>, Boolean> {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val faces = mlKitDetector.process(image).await()
            val samples = faces.map { face -> sampleFromMlKitFace(face) }
            samples to false
        } catch (_: Exception) {
            detectFallbackSamples(bitmap) to true
        }
    }

    private fun sampleFromMlKitFace(face: Face): DetectedFaceSample {
        val box = face.boundingBox
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position

        // Eye roll angle for horizontal alignment
        val rollDeg = if (leftEye != null && rightEye != null) {
            Math.toDegrees(atan2((rightEye.y - leftEye.y).toDouble(), (rightEye.x - leftEye.x).toDouble())).toFloat()
        } else {
            face.headEulerAngleZ
        }

        val h = box.height().coerceAtLeast(1).toFloat()
        val w = box.width().coerceAtLeast(1).toFloat()
        val eyeDist = if (leftEye != null && rightEye != null) {
            hypot(rightEye.x - leftEye.x, rightEye.y - leftEye.y)
        } else w * 0.42f
        val mouthW = if (mouthLeft != null && mouthRight != null) {
            hypot(mouthRight.x - mouthLeft.x, mouthRight.y - mouthLeft.y)
        } else w * 0.38f
        val noseDrop = if (nose != null && leftEye != null && rightEye != null) {
            val eyeMidY = (leftEye.y + rightEye.y) * 0.5f
            abs(nose.y - eyeMidY)
        } else h * 0.28f
        val mouthDrop = if (mouthLeft != null && mouthRight != null && nose != null) {
            val mouthMidY = (mouthLeft.y + mouthRight.y) * 0.5f
            abs(mouthMidY - nose.y)
        } else h * 0.16f

        val absYaw = abs(face.headEulerAngleY)
        val yawPenalty = when {
            absYaw > 28f -> 0.08f
            absYaw > 16f -> 0.04f
            else -> 0f
        }
        val ratios = floatArrayOf(
            eyeDist / w,
            eyeDist / h,
            mouthW / eyeDist.coerceAtLeast(1f),
            noseDrop / h,
            mouthDrop / h,
            (w / h).coerceIn(0.5f, 1.4f),
        )
        return DetectedFaceSample(
            rect = box,
            rotationDeg = rollDeg.coerceIn(-35f, 35f),
            geomRatios = ratios,
            yawPenalty = yawPenalty,
        )
    }

    private fun detectFallbackSamples(source: Bitmap): List<DetectedFaceSample> {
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
            val list = ArrayList<DetectedFaceSample>(count)
            val mid = PointF()
            for (i in 0 until count) {
                val f = found[i] ?: continue
                if (f.confidence() < 0.45f) continue
                f.getMidPoint(mid)
                val ed = f.eyesDistance()
                val rect = Rect(
                    (mid.x - ed * 1.1f).toInt(),
                    (mid.y - ed * 0.95f).toInt(),
                    (mid.x + ed * 1.1f).toInt(),
                    (mid.y + ed * 1.35f).toInt(),
                )
                list.add(
                    DetectedFaceSample(
                        rect = rect,
                        rotationDeg = 0f,
                        geomRatios = floatArrayOf(0.45f, 0.43f, 0.85f, 0.28f, 0.16f, 0.95f),
                        yawPenalty = 0.03f,
                    )
                )
            }
            cropped.recycle()
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractAlignedInnerFace(source: Bitmap, sample: DetectedFaceSample): Bitmap? {
        val box = sample.rect
        // Slightly expand crop for avatar display, then tighten inside descriptor extraction
        val padX = (box.width() * 0.14f).toInt()
        val padY = (box.height() * 0.14f).toInt()
        val l = (box.left - padX).coerceIn(0, source.width - 1)
        val t = (box.top - padY).coerceIn(0, source.height - 1)
        val r = (box.right + padX).coerceIn(1, source.width)
        val b = (box.bottom + padY).coerceIn(1, source.height)
        if (r - l < 28 || b - t < 28) return null

        val rawCrop = runCatching { Bitmap.createBitmap(source, l, t, r - l, b - t) }.getOrNull() ?: return null
        if (abs(sample.rotationDeg) < 2.5f) return rawCrop

        val matrix = Matrix().apply { postRotate(-sample.rotationDeg) }
        val rotated = runCatching {
            Bitmap.createBitmap(rawCrop, 0, 0, rawCrop.width, rawCrop.height, matrix, true)
        }.getOrNull() ?: return rawCrop
        if (rotated !== rawCrop) rawCrop.recycle()
        return rotated
    }

    private fun flipHorizontal(src: Bitmap): Bitmap {
        val m = Matrix().apply { postScale(-1f, 1f, src.width / 2f, src.height / 2f) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    /**
     * Illumination, pose & shift robust face embedding:
     * 1. Tight center 66% inner crop strips rotated corners, hair, collar & background drift.
     * 2. Histogram-equalized 24x24 grayscale -> circularly smoothed 4-quadrant orientation histogram (32 dims).
     * 3. Illumination-normalized 4x4 YCbCr chroma + equalized luma (48 dims, shift-tolerant).
     * 4. Pose-stable geometric facial landmark ratios (6 dims, highest weight for identity consistency).
     */
    private fun computeFaceEmbedding(crop: Bitmap, geomRatios: FloatArray): FloatArray {
        val iw = (crop.width * 0.66f).toInt().coerceAtLeast(16)
        val ih = (crop.height * 0.66f).toInt().coerceAtLeast(16)
        val ix = ((crop.width - iw) / 2).coerceAtLeast(0)
        val iy = ((crop.height - ih) / 2).coerceAtLeast(0)
        val inner = Bitmap.createBitmap(crop, ix, iy, iw, ih)

        // Part A: 24x24 equalized grayscale -> 4-quadrant circularly smoothed orientation histogram
        val texThumb = Bitmap.createScaledBitmap(inner, 24, 24, true)
        val lum24 = IntArray(24 * 24)
        val hist = IntArray(256)
        for (y in 0 until 24) {
            for (x in 0 until 24) {
                val px = texThumb.getPixel(x, y)
                val l = (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)).toInt().coerceIn(0, 255)
                lum24[y * 24 + x] = l
                hist[l]++
            }
        }
        texThumb.recycle()
        val cdf = IntArray(256)
        var acc = 0
        for (i in 0 until 256) { acc += hist[i]; cdf[i] = acc }
        val eqLum24 = IntArray(lum24.size) { ((cdf[lum24[it]] * 255f) / (24 * 24)).toInt().coerceIn(0, 255) }

        val rawLbp = FloatArray(32) // 4 quadrants x 8 orientation bins
        for (y in 1 until 23) {
            for (x in 1 until 23) {
                val idx = y * 24 + x
                val gx = (eqLum24[idx + 1] - eqLum24[idx - 1]).toFloat()
                val gy = (eqLum24[idx + 24] - eqLum24[idx - 24]).toFloat()
                val mag = sqrt(gx * gx + gy * gy)
                val angle = (atan2(gy.toDouble(), gx.toDouble()) + Math.PI) / (2.0 * Math.PI)
                val bin = (angle * 8.0).toInt().coerceIn(0, 7)
                val quad = (if (y >= 12) 2 else 0) + (if (x >= 12) 1 else 0)
                rawLbp[quad * 8 + bin] += mag
            }
        }
        // Circular [0.2, 0.6, 0.2] smoothing so slight head tilt doesn't drop cosine similarity
        val lbpVec = FloatArray(32)
        for (quad in 0 until 4) {
            val base = quad * 8
            for (b in 0 until 8) {
                val prev = rawLbp[base + (b + 7) % 8]
                val curr = rawLbp[base + b]
                val next = rawLbp[base + (b + 1) % 8]
                lbpVec[base + b] = prev * 0.2f + curr * 0.6f + next * 0.2f
            }
        }
        // Mean-center orientation bins so flat gradient bias doesn't inflate cosine similarity across strangers
        var lbpMean = 0f
        for (v in lbpVec) lbpMean += v
        lbpMean /= lbpVec.size.toFloat()
        for (i in lbpVec.indices) lbpVec[i] -= lbpMean
        val normLbp = FaceClusteringMath.normalize(lbpVec)

        // Part B: Shift-tolerant 4x4 normalized Y + Cb/Cr chroma (already zero-mean per channel!)
        val colThumb = Bitmap.createScaledBitmap(inner, 4, 4, true)
        if (inner !== crop) inner.recycle()
        val appVec = FloatArray(4 * 4 * 3)
        var sumY = 0f; var sumCb = 0f; var sumCr = 0f
        val yArr = FloatArray(16); val cbArr = FloatArray(16); val crArr = FloatArray(16)
        for (y in 0 until 4) {
            for (x in 0 until 4) {
                val px = colThumb.getPixel(x, y)
                val r = Color.red(px) / 255f
                val g = Color.green(px) / 255f
                val b = Color.blue(px) / 255f
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                val cb = (b - lum) * 0.564f
                val cr = (r - lum) * 0.713f
                val k = y * 4 + x
                yArr[k] = lum; cbArr[k] = cb; crArr[k] = cr
                sumY += lum; sumCb += cb; sumCr += cr
            }
        }
        colThumb.recycle()
        val mY = sumY / 16f; val mCb = sumCb / 16f; val mCr = sumCr / 16f
        for (k in 0 until 16) {
            appVec[k * 3] = (yArr[k] - mY) * 0.9f
            appVec[k * 3 + 1] = (cbArr[k] - mCb) * 1.15f
            appVec[k * 3 + 2] = (crArr[k] - mCr) * 1.15f
        }
        val normApp = FaceClusteringMath.normalize(appVec)

        // Mean-center geometric ratios against typical human template so every person doesn't score ~0.98!
        val avgHuman = floatArrayOf(0.43f, 0.42f, 0.88f, 0.28f, 0.16f, 0.85f)
        val centeredGeom = FloatArray(geomRatios.size) { i ->
            val baseline = avgHuman.getOrElse(i) { 0.5f }
            (geomRatios[i] - baseline) * 6f
        }
        val normGeom = FaceClusteringMath.normalize(centeredGeom)

        // Balanced zero-mean fusion: texture 0.62 + appearance 0.56 + centered geometry 0.22
        val out = FloatArray(normLbp.size + normApp.size + normGeom.size)
        var pos = 0
        for (v in normLbp) out[pos++] = v * 0.62f
        for (v in normApp) out[pos++] = v * 0.56f
        for (v in normGeom) out[pos++] = v * 0.22f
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
            // Non-fatal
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
            // Ignore corrupt cache
        }
    }
}
