package com.videosaver.app.engine

import android.app.Application
import com.videosaver.app.data.model.PlatformType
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

    companion object {
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    suspend fun initialize(): Result<String> = withContext(Dispatchers.IO) {
        initMutex.withLock {
            if (isInitialized) {
                return@withContext Result.success(getVersion())
            }
            runCatching {
                YoutubeDL.getInstance().init(application)
                FFmpeg.getInstance().init(application)
                ensureLibCppSharedInFfmpegLibDir()
                refreshBundledYtDlpIfOutdated()
                isInitialized = true
                getVersion()
            }
        }
    }

    /**
     * If upgrading from an older APK that left 2025.11.12 on disk,
     * replace it immediately with the fresh 2026 yt-dlp bundled in res/raw/ytdlp.
     */
    private fun refreshBundledYtDlpIfOutdated() {
        try {
            val currentVersion = getVersion()
            if (!isBundledVersionOutdated(currentVersion)) return

            val ytdlpDir = File(application.noBackupFilesDir, "youtubedl-android/yt-dlp")
            val ytdlpFile = File(ytdlpDir, "yt-dlp")
            val rawId = application.resources.getIdentifier("ytdlp", "raw", application.packageName)
            if (rawId != 0) {
                if (!ytdlpDir.exists()) ytdlpDir.mkdirs()
                application.resources.openRawResource(rawId).use { input ->
                    ytdlpFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }
        } catch (_: Exception) {
            // Best-effort refresh; user can still update via Settings
        }
    }

    /**
     * Workaround for youtubedl-android ffmpeg:0.18.1 (Issue #369):
     * librubberband.so inside FFmpeg 7.1.1 declares NEEDED libc++_shared.so,
     * which was omitted from the upstream AAR.
     */
    private fun ensureLibCppSharedInFfmpegLibDir() {
        try {
            val nativeDir = application.applicationInfo.nativeLibraryDir ?: return
            val src = File(nativeDir, "libc++_shared.so")
            if (!src.isFile) return

            val ffmpegUsrLib = File(
                application.noBackupFilesDir,
                "youtubedl-android/packages/ffmpeg/usr/lib"
            )
            if (!ffmpegUsrLib.exists()) ffmpegUsrLib.mkdirs()

            val dst = File(ffmpegUsrLib, "libc++_shared.so")
            if (!dst.exists() || dst.length() != src.length()) {
                src.copyTo(dst, overwrite = true)
            }
        } catch (_: Exception) {
            // Best-effort mirror; nativeLibraryDir is already searched by Android linker
        }
    }

    fun getVersion(): String {
        return try {
            YoutubeDL.getInstance().version(application).orEmpty().ifBlank { "yt-dlp (مدمج)" }
        } catch (_: Exception) {
            "yt-dlp (مدمج)"
        }
    }

    fun isBundledVersionOutdated(version: String): Boolean {
        val trimmed = version.trim()
        return trimmed.startsWith("2025.") ||
            trimmed.startsWith("2024.") ||
            trimmed.startsWith("2023.")
    }

    suspend fun updateEngine(useNightly: Boolean): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!isInitialized) {
                    initialize().getOrThrow()
                }
                val primaryChannel = if (useNightly) {
                    YoutubeDL.UpdateChannel.NIGHTLY
                } else {
                    YoutubeDL.UpdateChannel.STABLE
                }
                val status = try {
                    YoutubeDL.getInstance().updateYoutubeDL(application, primaryChannel)
                } catch (firstErr: Exception) {
                    if (!useNightly) {
                        YoutubeDL.getInstance().updateYoutubeDL(application, YoutubeDL.UpdateChannel.NIGHTLY)
                    } else {
                        throw firstErr
                    }
                }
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
        val platform = UrlParser.detectPlatform(url)

        if (platform == PlatformType.TIKTOK) {
            val directPreview = DirectMediaFallback.inspectTikTok(url)
            if (directPreview.isSuccess) return@withContext directPreview
        }

        val ytDlpPreview = runCatching {
            if (!isInitialized) {
                initialize().getOrThrow()
            }
            val isYoutube = platform == PlatformType.YOUTUBE

            val response = try {
                executeInspectRequest(url, platform, useFallbackClients = false)
            } catch (primaryErr: Exception) {
                if (isYoutube || platform == PlatformType.TIKTOK) {
                    executeInspectRequest(url, platform, useFallbackClients = true)
                } else {
                    throw primaryErr
                }
            }

            val jsonText = extractJsonPayload(response.out)
            val root = JSONObject(jsonText)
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

        if (ytDlpPreview.isSuccess) return@withContext ytDlpPreview

        // Native Android TLS fallback for X/Twitter, Facebook, Instagram, and generic foreign websites
        if (platform != PlatformType.YOUTUBE) {
            val fallback = DirectMediaFallback.resolveFallbackMedia(url, platform).getOrNull()
            if (fallback != null) {
                return@withContext Result.success(
                    VideoPreview(
                        url = url,
                        title = fallback.title,
                        uploader = fallback.author,
                        durationSeconds = fallback.durationSeconds,
                        thumbnailUrl = fallback.thumbnailUrl,
                        platform = platform,
                        isPlaylist = false
                    )
                )
            }
        }

        ytDlpPreview
    }

    private fun executeInspectRequest(
        url: String,
        platform: PlatformType,
        useFallbackClients: Boolean
    ) = YoutubeDL.getInstance().execute(
        YoutubeDLRequest(normalizeSiteUrl(url)).apply {
            addOption("--dump-single-json")
            addOption("--flat-playlist")
            addOption("--no-warnings")
            addOption("--skip-download")
            addOption("--force-ipv4")
            addOption("--no-check-certificates")
            addOption("--geo-bypass")
            addOption("--socket-timeout", "25")
            addOption("--playlist-end", "60")
            when (platform) {
                PlatformType.YOUTUBE -> {
                    if (useFallbackClients) {
                        addOption("--remote-components", "ejs:github")
                        addOption("--extractor-args", "youtube:player_client=tv,mweb")
                    } else {
                        addOption("--extractor-args", "youtube:player_client=android_vr")
                    }
                }
                PlatformType.TIKTOK -> {
                    addOption("--extractor-args", "tiktok:api_hostname=api22-normal-c-useast2a.tiktokv.com")
                }
                else -> {
                    addOption("--user-agent", DESKTOP_UA)
                    addOption("--add-header", "Accept-Language:en-US,en;q=0.9")
                }
            }
        }
    )

    private fun normalizeSiteUrl(url: String): String {
        val trimmed = url.trim()
        // Convert mobile m.pornhub.* -> www.pornhub.* so yt-dlp's desktop extractor works
        if (trimmed.contains("m.pornhub.", ignoreCase = true)) {
            return trimmed.replace("m.pornhub.", "www.pornhub.", ignoreCase = true)
        }
        return trimmed
    }

    private fun sharesRootDomain(urlA: String?, urlB: String?): Boolean {
        if (urlA.isNullOrBlank() || urlB.isNullOrBlank()) return false
        return try {
            val hostA = java.net.URI(urlA).host?.lowercase()?.split('.')?.takeLast(2)?.joinToString(".")
            val hostB = java.net.URI(urlB).host?.lowercase()?.split('.')?.takeLast(2)?.joinToString(".")
            !hostA.isNullOrBlank() && hostA == hostB
        } catch (_: Exception) {
            false
        }
    }

    private data class DownloadStrategy(
        val name: String,
        val applyOptions: YoutubeDLRequest.() -> Unit
    )

    suspend fun downloadMedia(
        url: String,
        processId: String,
        workDir: File,
        qualityPreset: QualityPreset,
        customFormatId: String?,
        embedThumbnail: Boolean,
        referer: String? = null,
        cookie: String? = null,
        userAgent: String? = null,
        isCancelled: () -> Boolean,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val platform = UrlParser.detectPlatform(url)

        // 1. Direct media files (including browser-sniffed MP4/WEBM/MP3 with exact Referer, Cookie & User-Agent)
        if (DirectMediaFallback.isDirectMediaUrl(url) && !qualityPreset.isAudioOnly) {
            val direct = DirectMediaFallback.downloadDirectUrl(
                url = url,
                workDir = workDir,
                referer = referer,
                cookie = cookie,
                userAgent = userAgent,
                isAudioOnly = false,
                isCancelled = isCancelled,
                onProgress = onProgress
            )
            if (direct.isSuccess) return@withContext direct
            if (isCancelled()) return@withContext Result.failure(YoutubeDL.CanceledException())
            workDir.listFiles()?.forEach { it.delete() }
        }

        // 2. TikTok native Android BoringSSL direct HD/MP3 extractor first
        if (platform == PlatformType.TIKTOK) {
            val directResult = DirectMediaFallback.downloadTikTok(
                url = url,
                workDir = workDir,
                isAudioOnly = qualityPreset.isAudioOnly,
                isCancelled = isCancelled,
                onProgress = onProgress
            )
            if (directResult.isSuccess) return@withContext directResult
            if (isCancelled()) return@withContext Result.failure(YoutubeDL.CanceledException())
            workDir.listFiles()?.forEach { it.delete() }
            onProgress(0f, -1L, "جاري المحاولة عبر محرك yt-dlp...")
        }

        // 3. Primary yt-dlp + FFmpeg multi-strategy pipeline
        val ytDlpResult = runYtDlpStrategies(
            targetUrl = url,
            platform = platform,
            processId = processId,
            workDir = workDir,
            qualityPreset = qualityPreset,
            customFormatId = customFormatId,
            embedThumbnail = embedThumbnail,
            referer = referer,
            cookie = cookie,
            userAgent = userAgent,
            isCancelled = isCancelled,
            onProgress = onProgress
        )

        if (ytDlpResult.isSuccess) return@withContext ytDlpResult
        if (isCancelled()) return@withContext Result.failure(YoutubeDL.CanceledException())

        // 4. Native Android TLS webpage fallback for X/Twitter, Facebook, Instagram, and generic foreign websites
        if (platform != PlatformType.YOUTUBE) {
            onProgress(0f, -1L, "جاري فحص الصفحة بالمحرك البديل...")
            val resolved = DirectMediaFallback.resolveFallbackMedia(url, platform).getOrNull()
            if (resolved != null && resolved.mediaUrl != url) {
                workDir.listFiles()?.forEach { it.delete() }
                if (resolved.isHlsOrDash || qualityPreset.isAudioOnly) {
                    val hlsResult = runYtDlpStrategies(
                        targetUrl = resolved.mediaUrl,
                        platform = PlatformType.OTHER,
                        processId = "${processId}_fb",
                        workDir = workDir,
                        qualityPreset = qualityPreset,
                        customFormatId = null,
                        embedThumbnail = embedThumbnail,
                        referer = resolved.referer ?: referer ?: url,
                        cookie = cookie,
                        userAgent = userAgent,
                        isCancelled = isCancelled,
                        onProgress = onProgress
                    )
                    if (hlsResult.isSuccess) return@withContext hlsResult
                } else {
                    val directFile = DirectMediaFallback.downloadDirectUrl(
                        url = resolved.mediaUrl,
                        workDir = workDir,
                        referer = resolved.referer ?: referer ?: url,
                        cookie = cookie,
                        userAgent = userAgent,
                        isAudioOnly = qualityPreset.isAudioOnly,
                        isCancelled = isCancelled,
                        onProgress = onProgress
                    )
                    if (directFile.isSuccess) return@withContext directFile
                }
            }
        }

        ytDlpResult
    }

    private suspend fun runYtDlpStrategies(
        targetUrl: String,
        platform: PlatformType,
        processId: String,
        workDir: File,
        qualityPreset: QualityPreset,
        customFormatId: String?,
        embedThumbnail: Boolean,
        referer: String?,
        cookie: String?,
        userAgent: String?,
        isCancelled: () -> Boolean,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ): Result<File> = runCatching {
        if (!isInitialized) {
            initialize().getOrThrow()
        }
        if (!workDir.exists()) workDir.mkdirs()

        val isHlsOrDash = DirectMediaFallback.isHlsOrDashUrl(targetUrl)
        val normalizedUrl = normalizeSiteUrl(targetUrl)
        val strategies = buildDownloadStrategies(
            platform = platform,
            qualityPreset = qualityPreset,
            customFormatId = customFormatId,
            embedThumbnail = embedThumbnail,
            isHlsOrDash = isHlsOrDash
        )

        var lastError: Throwable? = null
        for ((index, strategy) in strategies.withIndex()) {
            if (isCancelled()) {
                throw YoutubeDL.CanceledException()
            }

            if (index > 0) {
                workDir.listFiles()?.forEach { it.delete() }
                onProgress(0f, -1L, "جاري المحاولة بطريقة بديلة (${strategy.name})...")
            }

            val attemptProcessId = if (index == 0) processId else "${processId}_r$index"
            val request = YoutubeDLRequest(normalizedUrl).apply {
                addOption("--no-mtime")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--newline")
                addOption("--force-ipv4")
                addOption("--no-check-certificates")
                addOption("--geo-bypass")
                addOption("--retries", "5")
                addOption("--fragment-retries", "5")
                addOption("--socket-timeout", "30")
                addOption("-o", "${workDir.absolutePath}/%(id)s.%(ext)s")

                if (!referer.isNullOrBlank()) {
                    addOption("--referer", referer)
                }
                // Only send site cookies when target URL shares root domain (prevents CDN 400/403 on phncdn/etc.)
                val cleanCookie = cookie?.replace("\r", "")?.replace("\n", "")?.trim()
                if (!cleanCookie.isNullOrBlank() && (referer.isNullOrBlank() || sharesRootDomain(normalizedUrl, referer))) {
                    addOption("--add-header", "Cookie:$cleanCookie")
                }
                val capturedUa = userAgent?.replace("\r", "")?.replace("\n", "")?.trim()
                if (isHlsOrDash) {
                    addOption("--concurrent-fragments", "4")
                    addOption("--hls-use-mpegts")
                    addOption("--user-agent", capturedUa?.takeIf { it.isNotBlank() } ?: DirectMediaFallback.MOBILE_UA)
                } else if (!capturedUa.isNullOrBlank() && platform == PlatformType.OTHER) {
                    addOption("--user-agent", capturedUa)
                } else if (platform != PlatformType.YOUTUBE && platform != PlatformType.TIKTOK) {
                    addOption("--user-agent", DESKTOP_UA)
                    addOption("--add-header", "Accept-Language:en-US,en;q=0.9")
                }
                strategy.applyOptions(this)
            }

            try {
                YoutubeDL.getInstance().execute(request, attemptProcessId) { progress, etaInSeconds, line ->
                    onProgress(progress, etaInSeconds, line.orEmpty())
                }
                val file = findDownloadedFile(workDir, qualityPreset.isAudioOnly)
                if (file != null) {
                    return@runCatching file
                }
                lastError = IllegalStateException("انتهى التنزيل لكن لم يتم العثور على الملف الناتج")
            } catch (e: YoutubeDL.CanceledException) {
                throw e
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Throwable) {
                if (isCancelled()) throw YoutubeDL.CanceledException()
                lastError = e
            }
        }

        throw lastError ?: IllegalStateException("فشل التحميل بجميع الطرق المتاحة")
    }

    private fun buildDownloadStrategies(
        platform: PlatformType,
        qualityPreset: QualityPreset,
        customFormatId: String?,
        embedThumbnail: Boolean,
        isHlsOrDash: Boolean = false
    ): List<DownloadStrategy> {
        val isYoutube = platform == PlatformType.YOUTUBE
        val isTikTok = platform == PlatformType.TIKTOK

        if (isHlsOrDash && !qualityPreset.isAudioOnly) {
            val maxH = qualityPreset.maxHeight
            val hlsFormat = if (maxH != null) {
                "best[height<=$maxH]/bestvideo[height<=$maxH]+bestaudio/best"
            } else {
                "best"
            }
            return listOf(
                DownloadStrategy("بث HLS MP4") {
                    addOption("-f", hlsFormat)
                    addOption("--merge-output-format", "mp4")
                },
                DownloadStrategy("بث HLS مباشر") {
                    addOption("-f", "best")
                }
            )
        }

        if (qualityPreset.isAudioOnly) {
            return buildList {
                add(
                    DownloadStrategy("MP3") {
                        addOption("-f", "bestaudio/best")
                        addOption("-x")
                        addOption("--audio-format", "mp3")
                        addOption("--audio-quality", "0")
                        addOption("--add-metadata")
                        if (embedThumbnail) addOption("--embed-thumbnail")
                        if (isYoutube) addOption("--extractor-args", "youtube:player_client=android_vr")
                        if (isTikTok) addOption("--extractor-args", "tiktok:api_hostname=api22-normal-c-useast2a.tiktokv.com")
                    }
                )
                if (isYoutube) {
                    add(
                        DownloadStrategy("يوتيوب EJS صوت MP3") {
                            addOption("-f", "bestaudio/best")
                            addOption("-x")
                            addOption("--audio-format", "mp3")
                            addOption("--audio-quality", "0")
                            addOption("--remote-components", "ejs:github")
                        }
                    )
                }
                add(
                    DownloadStrategy("صوت مباشر M4A") {
                        addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
                        if (isYoutube) {
                            addOption("--extractor-args", "youtube:player_client=android_vr,tv,mweb")
                        }
                    }
                )
            }
        }

        val primaryFormat = if (!customFormatId.isNullOrBlank()) {
            "$customFormatId+bestaudio[ext=m4a]/$customFormatId+bestaudio/$customFormatId/best"
        } else {
            qualityPreset.formatSelector
        }

        return buildList {
            if (isYoutube) {
                // Strategy 1: Android VR client (fast, avoids 403 PO-token & doesn't require GitHub EJS)
                add(
                    DownloadStrategy("يوتيوب Android VR") {
                        addOption("-f", primaryFormat)
                        addOption("--merge-output-format", "mp4")
                        addOption("--extractor-args", "youtube:player_client=android_vr")
                    }
                )
                // Strategy 2: Default yt-dlp 2026 + QuickJS EJS solver
                add(
                    DownloadStrategy("يوتيوب EJS") {
                        addOption("-f", qualityPreset.genericMergeFallbackSelector())
                        addOption("--merge-output-format", "mp4")
                        addOption("--remote-components", "ejs:github")
                    }
                )
                // Strategy 3: TV + MWeb fallback clients
                add(
                    DownloadStrategy("يوتيوب TV") {
                        addOption("-f", qualityPreset.genericMergeFallbackSelector())
                        addOption("--merge-output-format", "mp4")
                        addOption("--remote-components", "ejs:github")
                        addOption("--extractor-args", "youtube:player_client=tv,mweb")
                    }
                )
                // Strategy 4: Zero-FFmpeg single-stream progressive MP4 fallback
                add(
                    DownloadStrategy("تحميل مباشر MP4") {
                        addOption("-f", qualityPreset.progressiveFallbackSelector())
                        addOption("--extractor-args", "youtube:player_client=android_vr,android,tv")
                    }
                )
            } else {
                add(
                    DownloadStrategy("الجودة المختارة") {
                        addOption("-f", primaryFormat)
                        addOption("--merge-output-format", "mp4")
                        if (isTikTok) {
                            addOption("--extractor-args", "tiktok:api_hostname=api22-normal-c-useast2a.tiktokv.com")
                        }
                    }
                )
                add(
                    DownloadStrategy("تحميل مباشر MP4") {
                        addOption("-f", qualityPreset.progressiveFallbackSelector())
                        if (isTikTok) {
                            addOption("--extractor-args", "tiktok:api_hostname=api16-normal-c-useast1a.tiktokv.com")
                        }
                    }
                )
                add(
                    DownloadStrategy("أفضل صيغة متاحة") {
                        addOption("-f", "best")
                    }
                )
            }
        }
    }

    fun cancelProcess(processId: String): Boolean {
        var killed = false
        for (suffix in listOf("", "_r1", "_r2", "_r3", "_r4", "_fb", "_fb_r1", "_fb_r2")) {
            try {
                if (YoutubeDL.getInstance().destroyProcessById("$processId$suffix")) {
                    killed = true
                }
            } catch (_: Exception) {
                // Ignore if that attempt ID was not running
            }
        }
        return killed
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
            candidates.firstOrNull { it.extension.equals("m4a", ignoreCase = true) }?.let { return it }
        }
        return candidates.maxByOrNull { it.length() }
    }
}
