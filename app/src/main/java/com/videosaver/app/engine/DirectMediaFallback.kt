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
 * Native Android HTTP fallback extractors (using Android's BoringSSL TLS stack)
 * for TikTok, X/Twitter, Facebook, Instagram, and generic foreign websites
 * that block Python urllib TLS fingerprints or require HTML/embed inspection.
 */
object DirectMediaFallback {

    const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    data class ResolvedWebMedia(
        val mediaUrl: String,
        val title: String,
        val author: String = "",
        val durationSeconds: Long = 0L,
        val thumbnailUrl: String? = null,
        val isHlsOrDash: Boolean = false,
        val isAudioOnly: Boolean = false,
        val referer: String? = null
    )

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
                cookie = null,
                isCancelled = isCancelled,
                onProgress = onProgress
            )
            targetFile
        }
    }

    /**
     * Resolves X/Twitter, Facebook, Instagram, or generic foreign webpage video URLs
     * using Android's native HTTP/TLS stack.
     */
    suspend fun resolveFallbackMedia(
        url: String,
        platform: PlatformType
    ): Result<ResolvedWebMedia> = withContext(Dispatchers.IO) {
        runCatching {
            when (platform) {
                PlatformType.TWITTER_X -> resolveTwitterX(url)
                PlatformType.FACEBOOK -> resolveFacebook(url)
                PlatformType.INSTAGRAM -> resolveInstagram(url)
                else -> resolveGenericWebPage(url)
            }
        }
    }

    fun isDirectMediaUrl(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".mp4") ||
            path.endsWith(".webm") ||
            path.endsWith(".mkv") ||
            path.endsWith(".mp3") ||
            path.endsWith(".m4a") ||
            path.endsWith(".mov") ||
            path.endsWith(".m4v") ||
            path.endsWith(".aac")
    }

    fun isHlsOrDashUrl(url: String): Boolean {
        val lower = url.lowercase()
        val path = lower.substringBefore('?').substringBefore('#')
        return path.endsWith(".m3u8") ||
            path.endsWith(".mpd") ||
            lower.contains(".m3u8?") ||
            lower.contains(".mpd?") ||
            lower.contains("format=m3u8")
    }

    suspend fun downloadDirectUrl(
        url: String,
        workDir: File,
        referer: String? = null,
        cookie: String? = null,
        userAgent: String? = null,
        isAudioOnly: Boolean = false,
        isCancelled: () -> Boolean,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!workDir.exists()) workDir.mkdirs()
            val cleanPath = url.substringBefore('?').substringBefore('#')
            val rawExt = cleanPath.substringAfterLast('.', "").lowercase()
            val ext = when {
                rawExt in setOf("mp4", "webm", "mkv", "mov", "m4v", "mp3", "m4a", "aac", "ogg") -> rawExt
                isAudioOnly -> "m4a"
                else -> "mp4"
            }
            val targetFile = File(workDir, "media_${System.currentTimeMillis()}.$ext")
            streamDownloadFile(
                downloadUrl = url,
                targetFile = targetFile,
                referer = referer ?: url,
                cookie = cookie,
                userAgent = userAgent,
                isCancelled = isCancelled,
                onProgress = onProgress
            )
            targetFile
        }
    }

    private fun resolveTwitterX(url: String): ResolvedWebMedia {
        val statusMatch = Regex("""(?:twitter\.com|x\.com)/([^/\s]+)/status/(\d+)""", RegexOption.IGNORE_CASE)
            .find(url)
            ?: Regex("""(?:twitter\.com|x\.com)/i/status/(\d+)""", RegexOption.IGNORE_CASE).find(url)
            ?: error("لم يتم التعرف على معرف تغريدة X")

        val user = if (statusMatch.groupValues.size >= 3) statusMatch.groupValues[1] else "i"
        val statusId = statusMatch.groupValues.last()

        // Try FxTwitter API first
        runCatching {
            val body = httpGetText("https://api.fxtwitter.com/$user/status/$statusId", accept = "application/json")
            val tweet = JSONObject(body).optJSONObject("tweet") ?: error("No tweet")
            val videos = tweet.optJSONObject("media")?.optJSONArray("videos")
            if (videos != null && videos.length() > 0) {
                val first = videos.getJSONObject(0)
                val videoUrl = first.optString("url")
                if (videoUrl.startsWith("http")) {
                    return ResolvedWebMedia(
                        mediaUrl = videoUrl,
                        title = tweet.optString("text").trim().take(80).ifBlank { "X Video $statusId" },
                        author = tweet.optJSONObject("author")?.optString("name").orEmpty(),
                        durationSeconds = first.optDouble("duration", 0.0).toLong(),
                        thumbnailUrl = first.optString("thumbnail_url").takeIf { it.isNotBlank() },
                        referer = "https://x.com/"
                    )
                }
            }
        }

        // Fallback to VxTwitter API
        val vxBody = httpGetText("https://api.vxtwitter.com/$user/status/$statusId", accept = "application/json")
        val vxRoot = JSONObject(vxBody)
        val mediaArr = vxRoot.optJSONArray("media_extended")
        if (mediaArr != null) {
            for (i in 0 until mediaArr.length()) {
                val item = mediaArr.optJSONObject(i) ?: continue
                val type = item.optString("type")
                val mUrl = item.optString("url")
                if ((type == "video" || type == "gif") && mUrl.startsWith("http")) {
                    return ResolvedWebMedia(
                        mediaUrl = mUrl,
                        title = vxRoot.optString("text").trim().take(80).ifBlank { "X Video $statusId" },
                        author = vxRoot.optString("user_name"),
                        durationSeconds = item.optLong("duration_millis", 0L) / 1000L,
                        thumbnailUrl = item.optString("thumbnail_url").takeIf { it.isNotBlank() },
                        referer = "https://x.com/"
                    )
                }
            }
        }
        error("لم يتم العثور على فيديو في رابط X")
    }

    private fun resolveFacebook(url: String): ResolvedWebMedia {
        val (finalUrl, html) = httpGetTextFollowingRedirects(url)
        val patterns = listOf(
            Regex(""""browser_native_hd_url"\s*:\s*"(https?:[^"]+)""""),
            Regex(""""playable_url_quality_hd"\s*:\s*"(https?:[^"]+)""""),
            Regex(""""browser_native_sd_url"\s*:\s*"(https?:[^"]+)""""),
            Regex(""""playable_url"\s*:\s*"(https?:[^"]+)""""),
            Regex("""<meta[^>]+property=["']og:video(?::secure_url)?["'][^>]+content=["'](https?:[^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+content=["'](https?:[^"']+)["'][^>]+property=["']og:video(?::secure_url)?["']""", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val raw = regex.find(html)?.groupValues?.getOrNull(1) ?: continue
            val clean = unescapeHtmlAndJsonUrl(raw)
            if (clean.startsWith("http")) {
                return ResolvedWebMedia(
                    mediaUrl = clean,
                    title = extractHtmlTitle(html).ifBlank { "فيديو فيسبوك" },
                    thumbnailUrl = extractOgImage(html),
                    isHlsOrDash = isHlsOrDashUrl(clean),
                    referer = finalUrl
                )
            }
        }
        error("تعذر استخراج فيديو فيسبوك مباشرة — جرّب فتح الرابط في المتصفح المدمج")
    }

    private fun resolveInstagram(url: String): ResolvedWebMedia {
        val codeMatch = Regex("""instagram\.com/(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
            .find(url)
        val embedUrl = if (codeMatch != null) {
            "https://www.instagram.com/p/${codeMatch.groupValues[1]}/embed/captioned/"
        } else {
            url
        }

        val (finalUrl, html) = httpGetTextFollowingRedirects(embedUrl)
        val patterns = listOf(
            Regex(""""video_url"\s*:\s*"(https?:[^"]+)""""),
            Regex("""<video[^>]+src=["'](https?:[^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+property=["']og:video(?::secure_url)?["'][^>]+content=["'](https?:[^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val raw = regex.find(html)?.groupValues?.getOrNull(1) ?: continue
            val clean = unescapeHtmlAndJsonUrl(raw)
            if (clean.startsWith("http")) {
                return ResolvedWebMedia(
                    mediaUrl = clean,
                    title = extractHtmlTitle(html).ifBlank { "فيديو إنستغرام" },
                    thumbnailUrl = extractOgImage(html),
                    isHlsOrDash = isHlsOrDashUrl(clean),
                    referer = finalUrl
                )
            }
        }
        error("تعذر استخراج فيديو إنستغرام مباشرة — جرّب فتح الرابط في المتصفح المدمج")
    }

    private fun resolveGenericWebPage(url: String): ResolvedWebMedia {
        if (isDirectMediaUrl(url) || isHlsOrDashUrl(url)) {
            return ResolvedWebMedia(
                mediaUrl = url,
                title = url.substringAfterLast('/').substringBefore('?').ifBlank { "فيديو ويب" },
                isHlsOrDash = isHlsOrDashUrl(url),
                referer = url
            )
        }

        val normalized = if (url.contains("m.pornhub.", ignoreCase = true)) {
            url.replace("m.pornhub.", "www.pornhub.", ignoreCase = true)
        } else {
            url
        }
        val extraCookie = if (normalized.contains("pornhub.", ignoreCase = true)) {
            "age_verified=1; accessAgeDisclaimerPH=1; accessAgeDisclaimerUK=1; accessPH=1; platform=pc"
        } else {
            null
        }
        val (finalUrl, html) = httpGetTextFollowingRedirects(normalized, extraCookie = extraCookie)
        val baseUrl = URL(finalUrl)
        val title = extractHtmlTitle(html).ifBlank { baseUrl.host ?: "فيديو ويب" }
        val thumb = extractOgImage(html)

        // 0. Check embedded mediaDefinitions JSON (used by PornHub videos/shorties & similar video portals)
        extractFromMediaDefinitions(html, finalUrl, extraCookie)?.let { mediaUrl ->
            return ResolvedWebMedia(
                mediaUrl = mediaUrl,
                title = title,
                thumbnailUrl = thumb,
                isHlsOrDash = isHlsOrDashUrl(mediaUrl),
                referer = finalUrl
            )
        }

        // 1. OpenGraph / Twitter meta tags
        val metaPatterns = listOf(
            Regex("""<meta[^>]+property=["']og:video:secure_url["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:video:secure_url["']""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+property=["']og:video["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:video["']""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+name=["']twitter:player:stream["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (pattern in metaPatterns) {
            val raw = pattern.find(html)?.groupValues?.getOrNull(1) ?: continue
            val resolved = resolveUrl(baseUrl, unescapeHtmlAndJsonUrl(raw)) ?: continue
            if (!isPreviewOrThumbUrl(resolved) && (isDirectMediaUrl(resolved) || isHlsOrDashUrl(resolved))) {
                return ResolvedWebMedia(
                    mediaUrl = resolved,
                    title = title,
                    thumbnailUrl = thumb,
                    isHlsOrDash = isHlsOrDashUrl(resolved),
                    referer = finalUrl
                )
            }
        }

        // 2. HTML5 <video src="..."> / <source src="...">
        val tagPatterns = listOf(
            Regex("""<source[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<video[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (pattern in tagPatterns) {
            pattern.findAll(html).forEach { match ->
                val raw = match.groupValues.getOrNull(1) ?: return@forEach
                val resolved = resolveUrl(baseUrl, unescapeHtmlAndJsonUrl(raw)) ?: return@forEach
                if (resolved.startsWith("http") &&
                    !isPreviewOrThumbUrl(resolved) &&
                    !resolved.endsWith(".jpg", true) &&
                    !resolved.endsWith(".png", true)
                ) {
                    return ResolvedWebMedia(
                        mediaUrl = resolved,
                        title = title,
                        thumbnailUrl = thumb,
                        isHlsOrDash = isHlsOrDashUrl(resolved),
                        referer = finalUrl
                    )
                }
            }
        }

        // 3. Inline script/JSON URLs for .m3u8 or .mp4 (excluding hover preview thumbnails)
        val scriptMediaRegex = Regex(
            """https?:\\?/\\?/[^"'\\s<>]+?\.(?:m3u8|mp4|webm|mpd)(?:\?[^"'\\s<>]*)?""",
            RegexOption.IGNORE_CASE
        )
        val candidates = scriptMediaRegex.findAll(html)
            .map { unescapeHtmlAndJsonUrl(it.value) }
            .filter { it.startsWith("http") && !isPreviewOrThumbUrl(it) }
            .distinct()
            .toList()

        val chosen = candidates.firstOrNull { isHlsOrDashUrl(it) && it.contains("master", true) }
            ?: candidates.firstOrNull { isDirectMediaUrl(it) }
            ?: candidates.firstOrNull { isHlsOrDashUrl(it) }
        if (chosen != null) {
            return ResolvedWebMedia(
                mediaUrl = chosen,
                title = title,
                thumbnailUrl = thumb,
                isHlsOrDash = isHlsOrDashUrl(chosen),
                referer = finalUrl
            )
        }

        error("لم يُعثر على رابط فيديو مباشر في الصفحة — افتح الفيديو داخل «المتصفح المدمج» وشغّله ليُلتقط تلقائياً")
    }

    private fun extractFromMediaDefinitions(
        html: String,
        referer: String,
        extraCookie: String?
    ): String? {
        val videoUrlMatches = Regex(""""videoUrl"\s*:\s*"(https?:[^"]+)"""")
            .findAll(html)
            .map { unescapeHtmlAndJsonUrl(it.groupValues[1]) }
            .filter { it.startsWith("http") && !isPreviewOrThumbUrl(it) }
            .distinct()
            .toList()

        // If a JSON media list endpoint like /video/get_media?... exists, fetch it for direct MP4/HLS URLs
        val getMediaEndpoint = videoUrlMatches.firstOrNull { it.contains("get_media", ignoreCase = true) }
        if (getMediaEndpoint != null) {
            runCatching {
                val (_, jsonBody) = httpGetTextFollowingRedirects(
                    startUrl = getMediaEndpoint,
                    accept = "application/json, */*",
                    extraCookie = extraCookie,
                    referer = referer
                )
                val nestedUrls = Regex(""""videoUrl"\s*:\s*"(https?:[^"]+)"""")
                    .findAll(jsonBody)
                    .map { unescapeHtmlAndJsonUrl(it.groupValues[1]) }
                    .filter { it.startsWith("http") && !isPreviewOrThumbUrl(it) }
                    .toList()
                nestedUrls.firstOrNull { isDirectMediaUrl(it) }?.let { return it }
                nestedUrls.firstOrNull { isHlsOrDashUrl(it) }?.let { return it }
            }
        }

        return videoUrlMatches.firstOrNull { isDirectMediaUrl(it) }
            ?: videoUrlMatches.firstOrNull { isHlsOrDashUrl(it) }
    }

    fun isPreviewOrThumbUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/previews/") ||
            lower.contains("preview.mp4") ||
            lower.contains("preview.webm") ||
            lower.contains("_preview") ||
            lower.contains("-preview") ||
            lower.contains("thumb") ||
            lower.contains("sprite") ||
            lower.contains("160x") ||
            lower.contains("240x") ||
            lower.contains("180p_preview") ||
            lower.contains("webm_preview")
    }

    private fun resolveTikTokViaTikWm(url: String): TikTokResolvedMedia {
        val encoded = URLEncoder.encode(url.trim(), "UTF-8")
        val body = httpGetText("https://www.tikwm.com/api/?url=$encoded&hd=1", accept = "application/json")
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

    private fun httpGetText(url: String, accept: String = "*/*"): String {
        val (_, body) = httpGetTextFollowingRedirects(url, accept = accept)
        return body
    }

    private fun httpGetTextFollowingRedirects(
        startUrl: String,
        accept: String = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        extraCookie: String? = null,
        referer: String? = null
    ): Pair<String, String> {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 18_000
                readTimeout = 22_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", MOBILE_UA)
                setRequestProperty("Accept", accept)
                setRequestProperty("Accept-Language", "en-US,en;q=0.9,ar;q=0.8")
                if (!extraCookie.isNullOrBlank()) {
                    setRequestProperty("Cookie", extraCookie)
                }
                if (!referer.isNullOrBlank()) {
                    setRequestProperty("Referer", referer)
                }
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    if (loc.isNullOrBlank()) error("إعادة توجيه فارغة")
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    redirects++
                    continue
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(8192)
                    var total = 0
                    while (total < 1_500_000) {
                        val read = reader.read(buf)
                        if (read == -1) break
                        sb.append(buf, 0, read)
                        total += read
                    }
                    sb.toString()
                }.orEmpty()
                if (code !in 200..299 || text.isBlank()) {
                    error("HTTP $code")
                }
                return currentUrl to text
            } finally {
                conn.disconnect()
            }
        }
        error("عدد كبير من إعادة التوجيه")
    }

    private fun extractHtmlTitle(html: String): String {
        val og = Regex("""<meta[^>]+property=["']og:title["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)
        if (!og.isNullOrBlank()) return decodeBasicEntities(og).trim()

        val title = Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)
        return decodeBasicEntities(title.orEmpty()).trim()
    }

    private fun extractOgImage(html: String): String? {
        val raw = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)
            ?: return null
        return unescapeHtmlAndJsonUrl(raw).takeIf { it.startsWith("http") }
    }

    private fun unescapeHtmlAndJsonUrl(raw: String): String {
        return raw
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("\\u002F", "/")
            .replace("\\u003D", "=")
            .replace("&amp;", "&")
            .trim()
    }

    private fun decodeBasicEntities(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }

    private fun resolveUrl(base: URL, candidate: String): String? {
        return try {
            URL(base, candidate).toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun streamDownloadFile(
        downloadUrl: String,
        targetFile: File,
        referer: String?,
        cookie: String?,
        userAgent: String? = null,
        isCancelled: () -> Boolean,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ) {
        var currentUrl = downloadUrl
        var redirects = 0
        var conn: HttpURLConnection? = null
        val effectiveUa = userAgent?.takeIf { it.isNotBlank() } ?: MOBILE_UA

        while (redirects < 6) {
            val nextConn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", effectiveUa)
                if (!referer.isNullOrBlank()) {
                    setRequestProperty("Referer", referer)
                }
                if (!cookie.isNullOrBlank()) {
                    setRequestProperty("Cookie", cookie)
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
