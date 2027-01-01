package com.videosaver.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.videosaver.app.data.model.DownloadStatus
import com.videosaver.app.data.model.PlatformType

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val processId: String,
    val url: String,
    val title: String,
    val uploader: String = "",
    val thumbnailUrl: String? = null,
    val platform: String = PlatformType.OTHER.name,
    val qualityPreset: String,
    val qualityLabel: String,
    val customFormatId: String? = null,
    val isAudioOnly: Boolean = false,
    val status: String = DownloadStatus.QUEUED.name,
    val progress: Float = 0f,
    val etaSeconds: Long = -1L,
    val statusDetail: String = "",
    val filePath: String? = null,
    val contentUri: String? = null,
    val mimeType: String = "video/mp4",
    val fileSizeBytes: Long = 0L,
    val durationSeconds: Long = 0L,
    val errorMessage: String? = null,
    val referer: String? = null,
    val cookie: String? = null,
    val userAgent: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
) {
    val platformType: PlatformType
        get() = PlatformType.fromNameOrDefault(platform)

    val downloadStatus: DownloadStatus
        get() = DownloadStatus.fromNameOrDefault(status)
}
