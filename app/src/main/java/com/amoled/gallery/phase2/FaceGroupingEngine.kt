package com.amoled.gallery.phase2

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

data class FaceCluster(
    val id: String,
    val label: String?,
    val coverUri: Uri?,
    val itemUris: List<Uri>,
    val cropPath: String? = null,
    val sampleVector: FloatArray = FloatArray(0),
    val isHidden: Boolean = false,
) {
    val displayName: String
        get() = label?.takeIf { it.isNotBlank() } ?: "Person ${id.takeLast(3).uppercase()}"

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceCluster) return false
        return id == other.id &&
            label == other.label &&
            coverUri == other.coverUri &&
            itemUris == other.itemUris &&
            cropPath == other.cropPath &&
            isHidden == other.isHidden &&
            sampleVector.contentEquals(other.sampleVector)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + (label?.hashCode() ?: 0)
        result = 31 * result + (coverUri?.hashCode() ?: 0)
        result = 31 * result + itemUris.hashCode()
        result = 31 * result + (cropPath?.hashCode() ?: 0)
        result = 31 * result + isHidden.hashCode()
        result = 31 * result + sampleVector.contentHashCode()
        return result
    }
}

data class FaceScanProgress(
    val processedCount: Int,
    val totalCount: Int,
    val isRunning: Boolean,
    val engineLabel: String = "ML Kit + Alignment",
)

interface FaceGroupingEngine {
    val isAvailable: Boolean
    fun observeClusters(): Flow<List<FaceCluster>>
    fun observeScanProgress(): Flow<FaceScanProgress>
    suspend fun scanLibrary(mediaUris: List<Uri>): Phase2Result<List<FaceCluster>>
    suspend fun reIndexLibrary(mediaUris: List<Uri>): Phase2Result<List<FaceCluster>> = scanLibrary(mediaUris)
    suspend fun renameCluster(clusterId: String, newName: String): Phase2Result<Unit>
    suspend fun mergeClusters(sourceId: String, targetId: String): Phase2Result<FaceCluster>
    suspend fun moveItemToCluster(sourceClusterId: String, targetClusterId: String?, uri: Uri): Phase2Result<Unit> =
        Phase2Result.Success(Unit)
    suspend fun setClusterHidden(clusterId: String, hidden: Boolean): Phase2Result<Unit> = Phase2Result.Success(Unit)
    suspend fun clearClusters(): Phase2Result<Unit> = Phase2Result.Success(Unit)
}

class StubFaceGroupingEngine : FaceGroupingEngine {
    override val isAvailable: Boolean = false
    override fun observeClusters(): Flow<List<FaceCluster>> = flowOf(emptyList())
    override fun observeScanProgress(): Flow<FaceScanProgress> =
        flowOf(FaceScanProgress(processedCount = 0, totalCount = 0, isRunning = false, engineLabel = "Stub"))

    override suspend fun scanLibrary(mediaUris: List<Uri>): Phase2Result<List<FaceCluster>> =
        Phase2Result.NotImplemented("Face Grouping")

    override suspend fun renameCluster(clusterId: String, newName: String): Phase2Result<Unit> =
        Phase2Result.NotImplemented("Face Grouping")

    override suspend fun mergeClusters(sourceId: String, targetId: String): Phase2Result<FaceCluster> =
        Phase2Result.NotImplemented("Face Grouping")
}
