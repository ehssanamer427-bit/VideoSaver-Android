package com.videosaver.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'FETCHING_INFO', 'DOWNLOADING', 'MERGING') ORDER BY createdAt ASC")
    fun observeActive(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED') ORDER BY COALESCE(completedAt, createdAt) DESC")
    fun observeHistory(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity): Long

    @Query(
        """
        UPDATE downloads
        SET title = :title,
            uploader = :uploader,
            thumbnailUrl = :thumbnailUrl,
            durationSeconds = :durationSeconds
        WHERE id = :id
        """
    )
    suspend fun updateMetadata(
        id: Long,
        title: String,
        uploader: String,
        thumbnailUrl: String?,
        durationSeconds: Long
    )

    @Query(
        """
        UPDATE downloads
        SET status = :status,
            progress = :progress,
            etaSeconds = :etaSeconds,
            statusDetail = :statusDetail
        WHERE id = :id
        """
    )
    suspend fun updateProgress(
        id: Long,
        status: String,
        progress: Float,
        etaSeconds: Long,
        statusDetail: String
    )

    @Query(
        """
        UPDATE downloads
        SET status = 'COMPLETED',
            progress = 100.0,
            etaSeconds = 0,
            statusDetail = 'مكتمل',
            filePath = :filePath,
            contentUri = :contentUri,
            mimeType = :mimeType,
            fileSizeBytes = :fileSizeBytes,
            errorMessage = NULL,
            completedAt = :completedAt
        WHERE id = :id
        """
    )
    suspend fun markCompleted(
        id: Long,
        filePath: String?,
        contentUri: String?,
        mimeType: String,
        fileSizeBytes: Long,
        completedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = :status,
            errorMessage = :errorMessage,
            statusDetail = :statusDetail,
            completedAt = :completedAt
        WHERE id = :id
        """
    )
    suspend fun markEnded(
        id: Long,
        status: String,
        errorMessage: String?,
        statusDetail: String,
        completedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM downloads WHERE status IN ('FAILED', 'CANCELLED')")
    suspend fun clearFailedAndCancelled()

    @Query(
        """
        UPDATE downloads
        SET status = 'FAILED',
            errorMessage = 'توقف التحميل عند إغلاق التطبيق',
            statusDetail = 'توقف'
        WHERE status IN ('QUEUED', 'FETCHING_INFO', 'DOWNLOADING', 'MERGING')
        """
    )
    suspend fun markInterruptedAsFailed()
}
