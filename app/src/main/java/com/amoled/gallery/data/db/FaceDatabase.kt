package com.amoled.gallery.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import java.nio.ByteBuffer
import java.nio.ByteOrder

@Entity(tableName = "face_clusters")
data class FaceClusterEntity(
    @PrimaryKey val id: String,
    val label: String?,
    val isCustomLabel: Boolean = false,
    val isHidden: Boolean = false,
    val coverUri: String?,
    val cropPath: String?,
    val centroidBlob: ByteArray,
    val itemUrisJoined: String,
)

@Entity(tableName = "face_embeddings")
data class FaceEmbeddingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val clusterId: String,
    val uriString: String,
    val embeddingBlob: ByteArray,
    val cropPath: String?,
    val detectedAtMs: Long,
)

@Entity(tableName = "scanned_face_uris")
data class ScannedFaceUriEntity(
    @PrimaryKey val uriString: String,
    val scannedAtMs: Long,
    val faceCount: Int,
)

object EmbeddingCodec {
    fun floatsToBytes(vec: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(vec.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in vec) buf.putFloat(v)
        return buf.array()
    }

    fun bytesToFloats(bytes: ByteArray): FloatArray {
        if (bytes.isEmpty() || bytes.size % 4 != 0) return FloatArray(0)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buf.getFloat() }
    }
}

@Dao
interface FaceDao {
    @Query("SELECT * FROM face_clusters")
    suspend fun getAllClusters(): List<FaceClusterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertClusters(clusters: List<FaceClusterEntity>)

    @Query("DELETE FROM face_clusters")
    suspend fun deleteAllClusters()

    @Query("DELETE FROM face_clusters WHERE id NOT IN (:keepIds)")
    suspend fun deleteClustersNotIn(keepIds: List<String>)

    @Query("SELECT * FROM face_embeddings")
    suspend fun getAllEmbeddings(): List<FaceEmbeddingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEmbeddings(items: List<FaceEmbeddingEntity>)

    @Query("UPDATE face_embeddings SET clusterId = :targetId WHERE clusterId = :sourceId")
    suspend fun reassignEmbeddings(sourceId: String, targetId: String)

    @Query("UPDATE face_embeddings SET clusterId = :targetId WHERE clusterId = :sourceId AND uriString = :uriString")
    suspend fun reassignSingleUriEmbedding(sourceId: String, targetId: String, uriString: String)

    @Query("DELETE FROM face_embeddings")
    suspend fun deleteAllEmbeddings()

    @Query("SELECT uriString FROM scanned_face_uris")
    suspend fun getAllScannedUriStrings(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScannedUris(items: List<ScannedFaceUriEntity>)

    @Query("DELETE FROM scanned_face_uris")
    suspend fun deleteAllScannedUris()
}

@Database(
    entities = [FaceClusterEntity::class, FaceEmbeddingEntity::class, ScannedFaceUriEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class FaceDatabase : RoomDatabase() {
    abstract fun faceDao(): FaceDao

    companion object {
        @Volatile
        private var instance: FaceDatabase? = null

        fun get(context: Context): FaceDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FaceDatabase::class.java,
                    "gallary_faces.db",
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
        }
    }
}
