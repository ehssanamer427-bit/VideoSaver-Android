package com.videosaver.app.engine

import android.app.Application
import com.videosaver.app.data.model.PlaylistEntry
import com.videosaver.app.data.model.QualityPreset
import com.videosaver.app.data.model.VideoFormatOption
import com.videosaver.app.data.model.VideoPreview
import com.videosaver.app.util.UrlParser
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class YtDlpEngine(private val application: Application) {

    private val initMutex = Mutex()
    @Volatile
    var isInitialized: Boolean = false
        private set

    suspend fun initialize(): Result<String> = withContext(Dispatchers.IO) {
        initMutex.withLock {
            if (isInitialized) {
                return@withContext Result.success(getVersion())
            }
            runCatching {
                YoutubeDL.getInstance().init(application)
                FFmpeg.getInstance().init(application)
                isInitialized = true
                getVersion()
            }
        }
    }

    fun getVersion(): String {
        return try {
            YoutubeDL.getInstance().version(application).orEmpty().ifBlank { "yt-dlp (مدمج)" }
        } catch (_: Exception) {
            "yt-dlp (مدمج)"
        }
    }

    suspend fun updateEngine(useNightly: Boolean): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!isInitialized) {
                    initialize().getOrThrow()
                }
                val channel = if (useNightly) {
                    YoutubeDL.UpdateChannel.NIGHTLY
                } else {
                    YoutubeDL.UpdateChannel.STABLE
                }
                val status = YoutubeDL.getInstance().updateYoutubeDL(application, channel)
                val version = getVersion()
                val msg = when (status) {
                    YoutubeDL.UpdateStatus.DONE -> "تم تحديث محرك yt-dlp بنجاح إلى الإصدار $version"
                    YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "المحرك محدّث بالفعل ($version)"
                    null -> "تعذر التحقق من التحديث، يرجى المحاولة لاحقاً"
                }
                version to msg
            }
        }

    suspend fun inspectUrl(url: String): Result<VideoPreview> = withContext(Dispatchers.IO) {
        runCatching {
            if (!isInitialized) {
                initialize().getOrThrow()
            }
            val request = YoutubeDLRequest(url).apply {
                addOption("--dump-single-json")
                addOption("--flat-playlist")
                addOption("--no-warnings")
                addOption("--skip-download")
                addOption("--socket-timeout", "20")
                addOption("--playlist-end", "60")
            }

            val response = YoutubeDL.getInstance().execute(request)
            val jsonText = extractJsonPayload(response.out)
            val root = JSONObject(jsonText)
            val platform = UrlParser.detectPlatform(url)
            val type = root.optString("_type")
            val entriesArray = root.optJSONArray("entries")

            if (type == "playlist" || (entriesArray != null && entriesArray.length() > 1)) {
                val entries = parsePlaylistEntries(entriesArray, url)
                val playlistTitle = root.optString("title").ifBlank { "قائمة تشغيل (${entries.size})" }
                val uploader = root.optString("uploader")
                    .ifBlank { root.optString("channel") }
                val thumb = entries.firstOrNull()?.thumbnailUrl
                    ?: root.optString("thumbnail").takeIf { it.isNotBlank() }

                VideoPreview(
                    url = url,
                    title = playlistTitle,
                    uploader = uploader,
                    durationSeconds = entries.sumOf { it.durationSeconds },
                    thumbnailUrl = thumb,
                    platform = platform,
                    isPlaylist = true,
                    playlistEntries = entries
                )
            } else {
                val videoJson = if (entriesArray != null && entriesArray.length() == 1) {
                    entriesArray.optJSONObject(0) ?: root
                } else {
                    root
                }

                val title = videoJson.optString("title").ifBlank { "فيديو بدون عنوان" }
                val uploader = videoJson.optString("uploader")
                    .ifBlank { videoJson.optString("channel") }
                    .ifBlank { videoJson.optString("creator") }
                val duration = videoJson.optDouble("duration", 0.0).toLong().coerceAtLeast(0L)
                val thumbnail = videoJson.optString("thumbnail").takeIf { it.isNotBlank() }
                    ?: extractBestThumbnail(videoJson.optJSONArray("thumbnails"))
                val formats = parseAvailableFormats(videoJson.optJSONArray("formats"))

                VideoPreview(
                    url = url,
                    title = title,
                    uploader = uploader,
                    durationSeconds = duration,
                    thumbnailUrl = thumbnail,
                    platform = platform,
                    availableFormats = formats,
                    isPlaylist = false
                )
            }
        }
    }

    suspend fun downloadMedia(
        url: String,
        processId: String,
        workDir: File,
        qualityPreset: QualityPreset,
        customFormatId: String?,
        embedThumbnail: Boolean,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!isInitialized) {
                initialize().getOrThrow()
            }
            if (!workDir.exists()) workDir.mkdirs()

            val request = YoutubeDLRequest(url).apply {
                addOption("--no-mtime")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--newline")
                addOption("--retries", "5")
                addOption("--fragment-retries", "5")
                addOption("--socket-timeout", "30")
                addOption("--restrict-filenames")
                addOption("-o", "${workDir.absolutePath}/%(title).70B_%(id)s.%(ext)s")

                if (qualityPreset.isAudioOnly) {
                    addOption("-f", "bestaudio/best")
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    addOption("--audio-quality", "0")
                    addOption("--add-metadata")
                    if (embedThumbnail) {
                        addOption("--embed-thumbnail")
                    }
                } else {
                    val formatSpec = if (!customFormatId.isNullOrBlank()) {
                        "$customFormatId+bestaudio[ext=m4a]/$customFormatId+bestaudio/$customFormatId/best"
                    } else {
                        qualityPreset.formatSelector
                    }
                    addOption("-f", formatSpec)
                    addOption("--merge-output-format", "mp4")
                }
            }

            YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                onProgress(progress, etaInSeconds, line.orEmpty())
            }

            findDownloadedFile(workDir, qualityPreset.isAudioOnly)
                ?: error("لم يتم العثور على الملف المحمّل بعد انتهاء التنزيل")
        }
    }

    fun cancelProcess(processId: String): Boolean {
        return try {
            YoutubeDL.getInstance().destroyProcessById(processId)
        } catch (_: Exception) {
            false
        }
    }

    private fun extractJsonPayload(rawOutput: String): String {
        val trimmed = rawOutput.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return trimmed.substring(start, end + 1)
        }
        error("تعذر قراءة بيانات الفيديو من الرابط")
    }

    private fun parsePlaylistEntries(array: JSONArray?, parentUrl: String): List<PlaylistEntry> {
        if (array == null) return emptyList()
        val result = mutableListOf<PlaylistEntry>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").ifBlank { "${i + 1}" }
            val title = obj.optString("title").ifBlank { "فيديو #${i + 1}" }
            val rawEntryUrl = obj.optString("webpage_url")
                .ifBlank { obj.optString("url") }
            val resolvedUrl = when {
                rawEntryUrl.startsWith("http://") || rawEntryUrl.startsWith("https://") -> rawEntryUrl
                parentUrl.contains("youtube.com", ignoreCase = true) ||
                    parentUrl.contains("youtu.be", ignoreCase = true) ->
                    "https://www.youtube.com/watch?v=$id"
                else -> rawEntryUrl
            }
            if (resolvedUrl.isBlank()) continue
            val duration = obj.optDouble("duration", 0.0).toLong().coerceAtLeast(0L)
            val thumb = obj.optString("thumbnail").takeIf { it.isNotBlank() }
                ?: extractBestThumbnail(obj.optJSONArray("thumbnails"))

            result.add(
                PlaylistEntry(
                    index = result.size + 1,
                    id = id,
                    title = title,
                    url = resolvedUrl,
                    durationSeconds = duration,
                    thumbnailUrl = thumb,
                    selected = true
                )
            )
        }
        return result
    }

    private fun parseAvailableFormats(formatsArray: JSONArray?): List<VideoFormatOption> {
        if (formatsArray == null) return emptyList()
        val bestByHeight = linkedMapOf<Int, VideoFormatOption>()

        for (i in 0 until formatsArray.length()) {
            val obj = formatsArray.optJSONObject(i) ?: continue
            val formatId = obj.optString("format_id")
            if (formatId.isBlank()) continue
            val vcodec = obj.optString("vcodec", "none")
            val height = obj.optInt("height", 0)
            if (vcodec == "none" || height < 240) continue

            val ext = obj.optString("ext", "mp4").lowercase()
            val fileSize = obj.optLong("filesize", 0L)
                .takeIf { it > 0L }
                ?: obj.optLong("filesize_approx", 0L)
            val normalizedHeight = when {
                height >= 2000 -> 2160
                height >= 1400 -> 1440
                height >= 1000 -> 1080
                height >= 700 -> 720
                height >= 450 -> 480
                else -> 360
            }
            val label = when (normalizedHeight) {
                2160 -> "4K (2160p)"
                else -> "${normalizedHeight}p"
            }

            val existing = bestByHeight[normalizedHeight]
            val preferCurrent = existing == null ||
                (ext == "mp4" && existing.ext != "mp4") ||
                (ext == existing.ext && fileSize > existing.fileSizeBytes)

            if (preferCurrent) {
                bestByHeight[normalizedHeight] = VideoFormatOption(
                    formatId = formatId,
                    label = label,
                    height = normalizedHeight,
                    ext = ext,
                    fileSizeBytes = fileSize
                )
            }
        }

        return bestByHeight.values.sortedByDescending { it.height }
    }

    private fun extractBestThumbnail(array: JSONArray?): String? {
        if (array == null || array.length() == 0) return null
        for (i in array.length() - 1 downTo 0) {
            val url = array.optJSONObject(i)?.optString("url")
            if (!url.isNullOrBlank()) return url
        }
        return null
    }

    private fun findDownloadedFile(workDir: File, isAudioOnly: Boolean): File? {
        val ignoredExtensions = setOf("part", "ytdl", "tmp", "jpg", "jpeg", "png", "webp", "json")
        val candidates = workDir.listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.filterNot { it.extension.lowercase() in ignoredExtensions }
            .orEmpty()

        if (candidates.isEmpty()) return null
        if (isAudioOnly) {
            candidates.firstOrNull { it.extension.equals("mp3", ignoreCase = true) }?.let { return it }
        }
        return candidates.maxByOrNull { it.length() }
    }
}
