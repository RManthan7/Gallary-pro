package com.amoled.gallery.phase2

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

data class FaceCluster(
    val id: String,
    val label: String?,
    val coverUri: Uri?,
    val itemUris: List<Uri>,
)

data class FaceScanProgress(
    val processedCount: Int,
    val totalCount: Int,
    val isRunning: Boolean,
)

/**
 * Phase 2 interface for on-device face detection, embeddings, and clustering.
 */
interface FaceGroupingEngine {
    val isAvailable: Boolean
    fun observeClusters(): Flow<List<FaceCluster>>
    fun observeScanProgress(): Flow<FaceScanProgress>
    suspend fun scanLibrary(mediaUris: List<Uri>): Phase2Result<List<FaceCluster>>
    suspend fun renameCluster(clusterId: String, newName: String): Phase2Result<Unit>
    suspend fun mergeClusters(sourceId: String, targetId: String): Phase2Result<FaceCluster>
}

class StubFaceGroupingEngine : FaceGroupingEngine {
    override val isAvailable: Boolean = false
    override fun observeClusters(): Flow<List<FaceCluster>> = flowOf(emptyList())
    override fun observeScanProgress(): Flow<FaceScanProgress> =
        flowOf(FaceScanProgress(processedCount = 0, totalCount = 0, isRunning = false))

    override suspend fun scanLibrary(mediaUris: List<Uri>): Phase2Result<List<FaceCluster>> =
        Phase2Result.NotImplemented("Face Grouping")

    override suspend fun renameCluster(clusterId: String, newName: String): Phase2Result<Unit> =
        Phase2Result.NotImplemented("Face Grouping")

    override suspend fun mergeClusters(sourceId: String, targetId: String): Phase2Result<FaceCluster> =
        Phase2Result.NotImplemented("Face Grouping")
}
