package com.videosaver.app.engine

import com.videosaver.app.data.model.PlatformType
import com.videosaver.app.data.model.VideoPreview
import com.videosaver.app.util.UrlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Native Android HTTP fallback extractor (uses Android BoringSSL TLS stack)
 * for platforms like TikTok that frequently block Python urllib TLS fingerprints
 * in youtubedl-android when curl_cffi is not available.
 */
object DirectMediaFallback {

    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    data class TikTokResolvedMedia(
        val id: String,
        val title: String,
        val author: String,
        val durationSeconds: Long,
        val coverUrl: String?,
        val videoUrl: String?,
        val audioUrl: String?
    )

    suspend fun inspectTikTok(url: String): Result<VideoPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val resolved = resolveTikTokViaTikWm(url)
            VideoPreview(
                url = url,
                title = resolved.title,
                uploader = resolved.author,
                durationSeconds = resolved.durationSeconds,
                thumbnailUrl = resolved.coverUrl,
                platform = PlatformType.TIKTOK,
                isPlaylist = false
            )
        }
    }

    suspend fun downloadTikTok(
        url: String,
        workDir: File,
        isAudioOnly: Boolean,
        isCancelled: () -> Boolean,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!workDir.exists()) workDir.mkdirs()
            onProgress(0f, -1L, "جاري استخراج رابط تيك توك مباشرة...")

            val resolved = resolveTikTokViaTikWm(url)
            val mediaUrl = if (isAudioOnly) {
                resolved.audioUrl ?: resolved.videoUrl
            } else {
                resolved.videoUrl
            } ?: error("لم يتم العثور على رابط التحميل المباشر لفيديو تيك توك")

            val ext = if (isAudioOnly && resolved.audioUrl != null) "mp3" else "mp4"
            val targetFile = File(workDir, "${resolved.id}.$ext")
            streamDownloadFile(
                downloadUrl = mediaUrl,
                targetFile = targetFile,
                referer = "https://www.tiktok.com/",
                isCancelled = isCancelled,
                onProgress = onProgress
            )
            targetFile
        }
    }

    fun isDirectMediaUrl(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".mp4") ||
            path.endsWith(".webm") ||
            path.endsWith(".mkv") ||
            path.endsWith(".mp3") ||
            path.endsWith(".m4a") ||
            path.endsWith(".mov")
    }

    suspend fun downloadDirectUrl(
        url: String,
        workDir: File,
        isCancelled: () -> Boolean,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!workDir.exists()) workDir.mkdirs()
            val cleanPath = url.substringBefore('?').substringBefore('#')
            val ext = cleanPath.substringAfterLast('.', "mp4").lowercase().take(5)
            val targetFile = File(workDir, "direct_${System.currentTimeMillis()}.$ext")
            streamDownloadFile(
                downloadUrl = url,
                targetFile = targetFile,
                referer = url,
                isCancelled = isCancelled,
                onProgress = onProgress
            )
            targetFile
        }
    }

    private fun resolveTikTokViaTikWm(url: String): TikTokResolvedMedia {
        val encoded = URLEncoder.encode(url.trim(), "UTF-8")
        val apiUrl = "https://www.tikwm.com/api/?url=$encoded&hd=1"
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 25_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", MOBILE_UA)
            setRequestProperty("Accept", "application/json")
        }

        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()

            if (code !in 200..299 || body.isBlank()) {
                error("تعذر الاتصال بخدمة استخراج تيك توك (HTTP $code)")
            }

            val root = JSONObject(body)
            if (root.optInt("code", -1) != 0) {
                val msg = root.optString("msg").ifBlank { "فشل استخراج رابط تيك توك" }
                error(msg)
            }

            val data = root.optJSONObject("data")
                ?: error("لم تُعد خدمة تيك توك بيانات للفيديو")

            val id = data.optString("id").ifBlank { "tiktok_${System.currentTimeMillis()}" }
            val title = data.optString("title")
                .trim()
                .ifBlank { "فيديو تيك توك $id" }
            val author = data.optJSONObject("author")?.optString("nickname").orEmpty()
            val duration = data.optLong("duration", 0L).coerceAtLeast(0L)
            val cover = normalizeTikWmUrl(data.optString("cover"))
            val hdPlay = normalizeTikWmUrl(data.optString("hdplay"))
            val play = normalizeTikWmUrl(data.optString("play"))
            val music = normalizeTikWmUrl(data.optString("music"))

            return TikTokResolvedMedia(
                id = UrlParser.sanitizeFilename(id, 40),
                title = title,
                author = author,
                durationSeconds = duration,
                coverUrl = cover,
                videoUrl = hdPlay ?: play,
                audioUrl = music
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun normalizeTikWmUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else if (trimmed.startsWith("/")) {
            "https://www.tikwm.com$trimmed"
        } else {
            null
        }
    }

    private fun streamDownloadFile(
        downloadUrl: String,
        targetFile: File,
        referer: String?,
        isCancelled: () -> Boolean,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ) {
        var currentUrl = downloadUrl
        var redirects = 0
        var conn: HttpURLConnection? = null

        while (redirects < 6) {
            val nextConn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", MOBILE_UA)
                if (!referer.isNullOrBlank()) {
                    setRequestProperty("Referer", referer)
                }
            }
            val status = nextConn.responseCode
            if (status in 300..399) {
                val loc = nextConn.getHeaderField("Location")
                nextConn.disconnect()
                if (loc.isNullOrBlank()) error("إعادة توجيه فارغة أثناء التحميل")
                currentUrl = URL(URL(currentUrl), loc).toString()
                redirects++
            } else {
                conn = nextConn
                break
            }
        }

        val activeConn = conn ?: error("عدد كبير من إعادة التوجيه أثناء التحميل")
        try {
            val status = activeConn.responseCode
            if (status !in 200..299) {
                error("فشل التحميل المباشر (HTTP $status)")
            }

            val totalBytes = activeConn.contentLengthLong
            val startTime = System.currentTimeMillis()
            var downloaded = 0L
            var lastEmit = 0L

            activeConn.inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        if (isCancelled()) {
                            targetFile.delete()
                            throw InterruptedException("Cancelled")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 250L) {
                            lastEmit = now
                            val percent = if (totalBytes > 0L) {
                                (downloaded.toFloat() * 100f / totalBytes.toFloat()).coerceIn(0f, 99.5f)
                            } else {
                                0f
                            }
                            val elapsedSec = ((now - startTime) / 1000.0).coerceAtLeast(0.5)
                            val speed = downloaded / elapsedSec
                            val eta = if (totalBytes > 0L && speed > 1.0) {
                                ((totalBytes - downloaded) / speed).toLong().coerceAtLeast(0L)
                            } else {
                                -1L
                            }
                            onProgress(percent, eta, "جاري التحميل المباشر...")
                        }
                    }
                }
            }

            if (!targetFile.exists() || targetFile.length() == 0L) {
                error("الملف المحمّل فارغ")
            }
            onProgress(100f, 0L, "مكتمل")
        } finally {
            activeConn.disconnect()
        }
    }
}
