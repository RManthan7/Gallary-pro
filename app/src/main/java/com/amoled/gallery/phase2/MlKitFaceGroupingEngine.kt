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
import com.amoled.gallery.data.db.EmbeddingCodec
import com.amoled.gallery.data.db.FaceClusterEntity
import com.amoled.gallery.data.db.FaceDatabase
import com.amoled.gallery.data.db.FaceEmbeddingEntity
import com.amoled.gallery.data.db.ScannedFaceUriEntity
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
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Pure-Kotlin face embedding similarity, agglomerative cluster consolidation,
 * and automatic label renumbering (unit-testable on JVM).
 */
object FaceClusteringMath {
    // Calibrated for MobileFaceNet 192-D L2-normalized embeddings (same person ~0.58-0.88, strangers ~0.0-0.38)
    const val SIMILARITY_THRESHOLD = 0.56f
    const val CONSOLIDATION_THRESHOLD = 0.58f

    // Tighter fallback threshold when TFLite model isn't loaded
    const val FALLBACK_SIMILARITY_THRESHOLD = 0.74f
    const val FALLBACK_CONSOLIDATION_THRESHOLD = 0.78f

    private val autoLabelRegex = Regex("^Person \\d+$")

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

    fun l2Distance(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 2f
        var sum = 0f
        for (i in a.indices) {
            val d = a[i] - b[i]
            sum += d * d
        }
        return sqrt(sum)
    }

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

    fun isAutoLabel(label: String?): Boolean {
        return label.isNullOrBlank() || autoLabelRegex.matches(label.trim())
    }

    /**
     * Sorts clusters by photo count descending and cleanly renumbers unnamed clusters
     * as "Person 1", "Person 2", ... while preserving any custom user-entered names.
     */
    fun renumberAutoLabels(clusters: List<FaceCluster>): List<FaceCluster> {
        val sorted = clusters.sortedByDescending { it.itemUris.size }
        var nextNum = 1
        return sorted.map { c ->
            if (isAutoLabel(c.label)) {
                c.copy(label = "Person ${nextNum++}")
            } else {
                c
            }
        }
    }

    /**
     * Agglomerative post-scan consolidation merging duplicate seed clusters whose centroid
     * cosine similarity meets [threshold]. Preserves custom names when merging.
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
                val keepFirst = when {
                    !isAutoLabel(a.label) && isAutoLabel(b.label) -> true
                    !isAutoLabel(b.label) && isAutoLabel(a.label) -> false
                    else -> a.itemUris.size >= b.itemUris.size
                }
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
        return renumberAutoLabels(clusters)
    }
}

private data class DetectedFaceSample(
    val rect: Rect,
    val rotationDeg: Float,
    val geomRatios: FloatArray,
    val yawPenalty: Float,
)

/**
 * Neural People & Faces engine powered by:
 * - ML Kit FAST face detection + landmark eye-roll alignment
 * - MobileFaceNet 192-D TFLite neural embeddings (with XNNPACK + mirror-flip averaging)
 * - Persistent Room database storing clusters, raw 192-D embeddings, and scanned URIs
 * - Calibrated cosine similarity + agglomerative consolidation + clean renumbering
 */
class MlKitFaceGroupingEngine(private val context: Context) : FaceGroupingEngine {

    override val isAvailable: Boolean = true

    private val mutex = Mutex()
    private val db = FaceDatabase.get(context)
    private val dao = db.faceDao()
    private val embedder by lazy { MobileFaceNetEmbedder(context) }
    private val clustersDir = File(context.filesDir, "face_crops").apply { mkdirs() }

    private val _clusters = MutableStateFlow<List<FaceCluster>>(emptyList())
    private val _progress = MutableStateFlow(FaceScanProgress(0, 0, isRunning = false))
    private val scannedUris = mutableSetOf<String>()
    private val customLabelIds = mutableSetOf<String>()
    private var loadedFromDb = false

    private val mlKitDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
            .setMinFaceSize(0.11f)
            .build()
        FaceDetection.getClient(options)
    }

    override fun observeClusters(): Flow<List<FaceCluster>> = _clusters.asStateFlow()
    override fun observeScanProgress(): Flow<FaceScanProgress> = _progress.asStateFlow()

    private suspend fun ensureLoaded() {
        if (loadedFromDb) return
        runCatching {
            val savedScanned = dao.getAllScannedUriStrings()
            scannedUris.clear()
            scannedUris.addAll(savedScanned)

            val savedClusters = dao.getAllClusters().mapNotNull { entity ->
                val uris = entity.itemUrisJoined.split("|").filter { it.isNotBlank() }.map { Uri.parse(it) }
                if (uris.isEmpty()) return@mapNotNull null
                if (entity.isCustomLabel) customLabelIds.add(entity.id)
                FaceCluster(
                    id = entity.id,
                    label = entity.label,
                    coverUri = entity.coverUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
                    itemUris = uris,
                    cropPath = entity.cropPath?.takeIf { File(it).exists() },
                    sampleVector = EmbeddingCodec.bytesToFloats(entity.centroidBlob),
                    isHidden = entity.isHidden,
                )
            }
            _clusters.value = FaceClusteringMath.renumberAutoLabels(savedClusters)
        }
        loadedFromDb = true
    }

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
                ensureLoaded()
                val useNeural = embedder.isReady
                val baseThreshold = if (useNeural) FaceClusteringMath.SIMILARITY_THRESHOLD
                else FaceClusteringMath.FALLBACK_SIMILARITY_THRESHOLD
                val mergeThreshold = if (useNeural) FaceClusteringMath.CONSOLIDATION_THRESHOLD
                else FaceClusteringMath.FALLBACK_CONSOLIDATION_THRESHOLD
                val engineLabel = if (useNeural) "MobileFaceNet 192-D" else "ML Kit Aligned"

                val pending = mediaUris.filter { !scannedUris.contains(it.toString()) }
                if (pending.isEmpty()) {
                    val consolidated = FaceClusteringMath.consolidateClusters(_clusters.value, mergeThreshold)
                    _clusters.value = consolidated
                    persistClustersToRoom(consolidated)
                    _progress.value = FaceScanProgress(mediaUris.size, mediaUris.size, isRunning = false, engineLabel = engineLabel)
                    return@withContext Phase2Result.Success(consolidated)
                }

                val workingClusters = _clusters.value.toMutableList()
                val pendingEmbeddings = ArrayList<FaceEmbeddingEntity>(24)
                val pendingScanned = ArrayList<ScannedFaceUriEntity>(24)

                _progress.value = FaceScanProgress(0, pending.size, isRunning = true, engineLabel = engineLabel)
                com.amoled.gallery.util.DevicePerfGuard.lowerThreadPriority()

                for ((index, uri) in pending.withIndex()) {
                    coroutineContext.ensureActive()
                    yield()
                    var detectedCount = 0
                    val bitmap = decodeScaledBitmap(uri, maxDimension = 560)
                    if (bitmap != null) {
                        val samples = detectFaceSamples(bitmap)
                        detectedCount = samples.size

                        for (sample in samples) {
                            val alignedCrop = extractAlignedInnerFace(bitmap, sample) ?: continue
                            val neuralVec = if (useNeural) embedder.embed(alignedCrop) else null
                            val descriptor = neuralVec ?: computeFallbackEmbedding(alignedCrop, sample.geomRatios)

                            val bestIdx = workingClusters.indices.maxByOrNull { idx ->
                                FaceClusteringMath.cosineSimilarity(workingClusters[idx].sampleVector, descriptor)
                            }
                            val bestScore = bestIdx?.let {
                                FaceClusteringMath.cosineSimilarity(workingClusters[it].sampleVector, descriptor)
                            } ?: 0f

                            val effectiveThreshold = (baseThreshold - sample.yawPenalty)
                                .coerceAtLeast(if (useNeural) 0.52f else 0.68f)

                            val assignedClusterId: String
                            val savedCropPath: String?
                            if (bestIdx != null && bestScore >= effectiveThreshold) {
                                val existing = workingClusters[bestIdx]
                                assignedClusterId = existing.id
                                savedCropPath = existing.cropPath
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
                                assignedClusterId = clusterId
                                savedCropPath = saveCrop(clusterId, alignedCrop)
                                workingClusters.add(
                                    FaceCluster(
                                        id = clusterId,
                                        label = "Person ${workingClusters.size + 1}",
                                        coverUri = uri,
                                        itemUris = listOf(uri),
                                        cropPath = savedCropPath,
                                        sampleVector = descriptor,
                                        isHidden = false,
                                    )
                                )
                            }

                            pendingEmbeddings.add(
                                FaceEmbeddingEntity(
                                    clusterId = assignedClusterId,
                                    uriString = uri.toString(),
                                    embeddingBlob = EmbeddingCodec.floatsToBytes(descriptor),
                                    cropPath = savedCropPath,
                                    detectedAtMs = System.currentTimeMillis(),
                                )
                            )
                            alignedCrop.recycle()
                        }
                        bitmap.recycle()
                    }

                    val uriStr = uri.toString()
                    scannedUris.add(uriStr)
                    pendingScanned.add(ScannedFaceUriEntity(uriStr, System.currentTimeMillis(), detectedCount))

                    if ((index + 1) % 4 == 0 || index == pending.lastIndex) {
                        val isFinal = index == pending.lastIndex
                        val snapshot = if ((index + 1) % 24 == 0 || isFinal) {
                            val consolidated = FaceClusteringMath.consolidateClusters(workingClusters, mergeThreshold)
                            workingClusters.clear()
                            workingClusters.addAll(consolidated)
                            persistClustersToRoom(consolidated)
                            if (pendingEmbeddings.isNotEmpty()) {
                                dao.insertEmbeddings(pendingEmbeddings.toList())
                                pendingEmbeddings.clear()
                            }
                            if (pendingScanned.isNotEmpty()) {
                                dao.insertScannedUris(pendingScanned.toList())
                                pendingScanned.clear()
                            }
                            consolidated
                        } else {
                            workingClusters.sortedByDescending { it.itemUris.size }
                        }
                        _clusters.value = snapshot
                        _progress.value = FaceScanProgress(
                            processedCount = index + 1,
                            totalCount = pending.size,
                            isRunning = !isFinal,
                            engineLabel = engineLabel,
                        )
                    }
                }

                val finalClusters = FaceClusteringMath.consolidateClusters(workingClusters, mergeThreshold)
                _clusters.value = finalClusters
                persistClustersToRoom(finalClusters)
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
                ensureLoaded()
                val trimmed = newName.trim()
                if (trimmed.isEmpty()) return@withContext Phase2Result.Unavailable("Name cannot be empty")
                customLabelIds.add(clusterId)
                val updated = _clusters.value.map {
                    if (it.id == clusterId) it.copy(label = trimmed) else it
                }
                _clusters.value = updated
                persistClustersToRoom(updated)
                Phase2Result.Success(Unit)
            }
        }

    override suspend fun setClusterHidden(clusterId: String, hidden: Boolean): Phase2Result<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                ensureLoaded()
                val updated = _clusters.value.map {
                    if (it.id == clusterId) it.copy(isHidden = hidden) else it
                }
                _clusters.value = updated
                persistClustersToRoom(updated)
                Phase2Result.Success(Unit)
            }
        }

    override suspend fun moveItemToCluster(
        sourceClusterId: String,
        targetClusterId: String?,
        uri: Uri,
    ): Phase2Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoaded()
            var newTargetId = targetClusterId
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
                val newId = "p_${UUID.randomUUID().toString().take(8)}"
                newTargetId = newId
                updated.add(
                    FaceCluster(
                        id = newId,
                        label = "Person ${updated.size + 1}",
                        coverUri = uri,
                        itemUris = listOf(uri),
                    )
                )
            }

            if (newTargetId != null) {
                dao.reassignSingleUriEmbedding(sourceClusterId, newTargetId, uri.toString())
            }
            val renumbered = FaceClusteringMath.renumberAutoLabels(updated)
            _clusters.value = renumbered
            persistClustersToRoom(renumbered)
            Phase2Result.Success(Unit)
        }
    }

    override suspend fun mergeClusters(sourceId: String, targetId: String): Phase2Result<FaceCluster> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                ensureLoaded()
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
                dao.reassignEmbeddings(sourceId, targetId)
                val updated = FaceClusteringMath.renumberAutoLabels(
                    _clusters.value
                        .filterNot { it.id == sourceId }
                        .map { if (it.id == targetId) merged else it }
                )
                _clusters.value = updated
                persistClustersToRoom(updated)
                Phase2Result.Success(updated.firstOrNull { it.id == targetId } ?: merged)
            }
        }

    override suspend fun clearClusters(): Phase2Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            clustersDir.listFiles()?.forEach { it.delete() }
            dao.deleteAllClusters()
            dao.deleteAllEmbeddings()
            dao.deleteAllScannedUris()
            scannedUris.clear()
            customLabelIds.clear()
            _clusters.value = emptyList()
            _progress.value = FaceScanProgress(0, 0, isRunning = false)
            Phase2Result.Success(Unit)
        }
    }

    private suspend fun persistClustersToRoom(clusters: List<FaceCluster>) {
        runCatching {
            val entities = clusters.map { c ->
                FaceClusterEntity(
                    id = c.id,
                    label = c.label,
                    isCustomLabel = customLabelIds.contains(c.id) || !FaceClusteringMath.isAutoLabel(c.label),
                    isHidden = c.isHidden,
                    coverUri = c.coverUri?.toString(),
                    cropPath = c.cropPath,
                    centroidBlob = EmbeddingCodec.floatsToBytes(c.sampleVector),
                    itemUrisJoined = c.itemUris.joinToString("|") { it.toString() },
                )
            }
            if (entities.isEmpty()) {
                dao.deleteAllClusters()
            } else {
                dao.upsertClusters(entities)
                dao.deleteClustersNotIn(entities.map { it.id })
            }
        }
    }

    private suspend fun detectFaceSamples(bitmap: Bitmap): List<DetectedFaceSample> {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val faces = withTimeoutOrNull(3_000L) {
                mlKitDetector.process(image).await()
            }
            if (faces != null) {
                faces.map { sampleFromMlKitFace(it) }
            } else {
                detectFallbackSamples(bitmap)
            }
        } catch (_: Exception) {
            detectFallbackSamples(bitmap)
        }
    }

    private fun sampleFromMlKitFace(face: Face): DetectedFaceSample {
        val box = face.boundingBox
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position

        val rollDeg = if (leftEye != null && rightEye != null) {
            Math.toDegrees(atan2((rightEye.y - leftEye.y).toDouble(), (rightEye.x - leftEye.x).toDouble())).toFloat()
        } else {
            face.headEulerAngleZ
        }

        val h = box.height().coerceAtLeast(1).toFloat()
        val w = box.width().coerceAtLeast(1).toFloat()
        val eyeDist = if (leftEye != null && rightEye != null) hypot(rightEye.x - leftEye.x, rightEye.y - leftEye.y) else w * 0.42f
        val mouthW = if (mouthLeft != null && mouthRight != null) hypot(mouthRight.x - mouthLeft.x, mouthRight.y - mouthLeft.y) else w * 0.38f
        val noseDrop = if (nose != null && leftEye != null && rightEye != null) abs(nose.y - (leftEye.y + rightEye.y) * 0.5f) else h * 0.28f
        val mouthDrop = if (mouthLeft != null && mouthRight != null && nose != null) abs((mouthLeft.y + mouthRight.y) * 0.5f - nose.y) else h * 0.16f

        val yawPenalty = when {
            abs(face.headEulerAngleY) > 28f -> 0.04f
            abs(face.headEulerAngleY) > 16f -> 0.02f
            else -> 0f
        }
        return DetectedFaceSample(
            rect = box,
            rotationDeg = rollDeg.coerceIn(-35f, 35f),
            geomRatios = floatArrayOf(eyeDist / w, eyeDist / h, mouthW / eyeDist.coerceAtLeast(1f), noseDrop / h, mouthDrop / h, (w / h).coerceIn(0.5f, 1.4f)),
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
                list.add(
                    DetectedFaceSample(
                        rect = Rect((mid.x - ed * 1.1f).toInt(), (mid.y - ed * 0.95f).toInt(), (mid.x + ed * 1.1f).toInt(), (mid.y + ed * 1.35f).toInt()),
                        rotationDeg = 0f,
                        geomRatios = floatArrayOf(0.43f, 0.42f, 0.88f, 0.28f, 0.16f, 0.85f),
                        yawPenalty = 0.02f,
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
        val padX = (box.width() * 0.12f).toInt()
        val padY = (box.height() * 0.12f).toInt()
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

    private fun computeFallbackEmbedding(crop: Bitmap, geomRatios: FloatArray): FloatArray {
        val iw = (crop.width * 0.66f).toInt().coerceAtLeast(16)
        val ih = (crop.height * 0.66f).toInt().coerceAtLeast(16)
        val inner = Bitmap.createBitmap(crop, ((crop.width - iw) / 2).coerceAtLeast(0), ((crop.height - ih) / 2).coerceAtLeast(0), iw, ih)
        val colThumb = Bitmap.createScaledBitmap(inner, 6, 6, true)
        if (inner !== crop) inner.recycle()

        val vec = FloatArray(36 * 3 + geomRatios.size)
        var sumY = 0f; var sumCb = 0f; var sumCr = 0f
        val yA = FloatArray(36); val cbA = FloatArray(36); val crA = FloatArray(36)
        for (y in 0 until 6) {
            for (x in 0 until 6) {
                val px = colThumb.getPixel(x, y)
                val r = Color.red(px) / 255f; val g = Color.green(px) / 255f; val b = Color.blue(px) / 255f
                val l = 0.299f * r + 0.587f * g + 0.114f * b
                val k = y * 6 + x
                yA[k] = l; cbA[k] = (b - l) * 0.564f; crA[k] = (r - l) * 0.713f
                sumY += l; sumCb += cbA[k]; sumCr += crA[k]
            }
        }
        colThumb.recycle()
        for (k in 0 until 36) {
            vec[k * 3] = yA[k] - sumY / 36f
            vec[k * 3 + 1] = (cbA[k] - sumCb / 36f) * 1.15f
            vec[k * 3 + 2] = (crA[k] - sumCr / 36f) * 1.15f
        }
        val avgHuman = floatArrayOf(0.43f, 0.42f, 0.88f, 0.28f, 0.16f, 0.85f)
        for (i in geomRatios.indices) {
            vec[108 + i] = (geomRatios[i] - avgHuman.getOrElse(i) { 0.5f }) * 1.2f
        }
        return FaceClusteringMath.normalize(vec)
    }

    private fun saveCrop(clusterId: String, crop: Bitmap): String? {
        return try {
            val scaled = Bitmap.createScaledBitmap(crop, 160, 160, true)
            val file = File(clustersDir, "$clusterId.jpg")
            FileOutputStream(file).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 86, out) }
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
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }
            } ?: return null
            if (raw.config != Bitmap.Config.ARGB_8888) {
                raw.copy(Bitmap.Config.ARGB_8888, false).also { raw.recycle() }
            } else raw
        } catch (_: Exception) {
            null
        }
    }
}
