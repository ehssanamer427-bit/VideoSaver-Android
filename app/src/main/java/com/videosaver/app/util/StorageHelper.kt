package com.videosaver.app.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.videosaver.app.data.local.DownloadEntity
import java.io.File
import java.io.FileInputStream
import java.util.Locale

data class PublishedMediaFile(
    val filePath: String?,
    val contentUri: String?,
    val mimeType: String,
    val fileSizeBytes: Long
)

object StorageHelper {

    private const val PUBLIC_SUBFOLDER = "VideoSaver"

    fun createWorkDir(context: Context, taskTag: String): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(base, "work/$taskTag")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun guessMimeType(fileName: String, isAudioOnly: Boolean): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val guessed = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        if (!guessed.isNullOrBlank()) return guessed
        return when {
            isAudioOnly || ext == "mp3" -> "audio/mpeg"
            ext == "m4a" -> "audio/mp4"
            ext == "opus" -> "audio/opus"
            ext == "webm" -> "video/webm"
            ext == "mkv" -> "video/x-matroska"
            else -> "video/mp4"
        }
    }

    /**
     * Publishes a completed media file from app-private work dir to public Downloads/VideoSaver
     * so it is accessible in the system Files/Downloads app and Gallery.
     */
    fun publishToDownloads(
        context: Context,
        sourceFile: File,
        isAudioOnly: Boolean,
        desiredTitle: String? = null
    ): PublishedMediaFile {
        val ext = sourceFile.extension.ifBlank { if (isAudioOnly) "mp3" else "mp4" }
        val targetFileName = if (!desiredTitle.isNullOrBlank()) {
            "${UrlParser.sanitizeFilename(desiredTitle, maxLength = 72)}.$ext"
        } else {
            sourceFile.name
        }
        val mimeType = guessMimeType(targetFileName, isAudioOnly)
        val fileSize = sourceFile.length()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, targetFileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_SUBFOLDER"
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }

            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values)
                ?: return fallbackKeepInAppDir(context, sourceFile, targetFileName, mimeType, fileSize)

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, finalizeValues, null, null)
                val publicPath = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "$PUBLIC_SUBFOLDER/$targetFileName"
                ).absolutePath
                sourceFile.delete()
                PublishedMediaFile(
                    filePath = publicPath,
                    contentUri = uri.toString(),
                    mimeType = mimeType,
                    fileSizeBytes = fileSize
                )
            } catch (_: Exception) {
                resolver.delete(uri, null, null)
                fallbackKeepInAppDir(context, sourceFile, targetFileName, mimeType, fileSize)
            }
        } else {
            val publicDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                PUBLIC_SUBFOLDER
            )
            if (!publicDir.exists()) publicDir.mkdirs()

            val target = resolveUniqueFile(publicDir, targetFileName)
            val moved = try {
                if (sourceFile.renameTo(target)) {
                    true
                } else {
                    sourceFile.copyTo(target, overwrite = true)
                    sourceFile.delete()
                    true
                }
            } catch (_: Exception) {
                false
            }

            if (moved && target.exists()) {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(target.absolutePath),
                    arrayOf(mimeType),
                    null
                )
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    target
                )
                PublishedMediaFile(
                    filePath = target.absolutePath,
                    contentUri = uri.toString(),
                    mimeType = mimeType,
                    fileSizeBytes = target.length()
                )
            } else {
                fallbackKeepInAppDir(context, sourceFile, targetFileName, mimeType, fileSize)
            }
        }
    }

    private fun fallbackKeepInAppDir(
        context: Context,
        sourceFile: File,
        targetFileName: String,
        mimeType: String,
        fileSize: Long
    ): PublishedMediaFile {
        val savedDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, PUBLIC_SUBFOLDER)
        if (!savedDir.exists()) savedDir.mkdirs()
        val target = resolveUniqueFile(savedDir, targetFileName)
        if (sourceFile.absolutePath != target.absolutePath) {
            sourceFile.copyTo(target, overwrite = true)
            sourceFile.delete()
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            target
        )
        return PublishedMediaFile(
            filePath = target.absolutePath,
            contentUri = uri.toString(),
            mimeType = mimeType,
            fileSizeBytes = target.length().takeIf { it > 0 } ?: fileSize
        )
    }

    private fun resolveUniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "")
        var index = 1
        while (candidate.exists()) {
            val nextName = if (ext.isNotEmpty()) "${base}_$index.$ext" else "${base}_$index"
            candidate = File(dir, nextName)
            index++
        }
        return candidate
    }

    fun resolvePlayableUri(context: Context, item: DownloadEntity): Uri? {
        if (!item.contentUri.isNullOrBlank()) {
            return Uri.parse(item.contentUri)
        }
        val path = item.filePath ?: return null
        val file = File(path)
        if (!file.exists()) return null
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun openMediaFile(context: Context, item: DownloadEntity): Boolean {
        val uri = resolvePlayableUri(context, item) ?: return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(Intent.createChooser(intent, "فتح باستخدام").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (_: Exception) {
            false
        }
    }

    fun shareMediaFile(context: Context, item: DownloadEntity): Boolean {
        val uri = resolvePlayableUri(context, item) ?: return false
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, item.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            context.startActivity(Intent.createChooser(intent, "مشاركة الملف").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (_: Exception) {
            false
        }
    }

    fun deleteMediaFile(context: Context, item: DownloadEntity): Boolean {
        var deleted = false
        if (!item.contentUri.isNullOrBlank() && item.contentUri.startsWith("content://")) {
            try {
                val rows = context.contentResolver.delete(Uri.parse(item.contentUri), null, null)
                if (rows > 0) deleted = true
            } catch (_: Exception) {
                // Fall back to direct file path deletion
            }
        }
        val path = item.filePath
        if (!path.isNullOrBlank()) {
            val file = File(path)
            if (file.exists() && file.delete()) {
                deleted = true
            }
        }
        return deleted
    }
}
