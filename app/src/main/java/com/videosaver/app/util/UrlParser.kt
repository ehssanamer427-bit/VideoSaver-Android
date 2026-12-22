package com.videosaver.app.util

import com.videosaver.app.data.model.PlatformType
import java.net.URI
import java.util.Locale

object UrlParser {

    private val URL_REGEX = Regex(
        """https?://[^\s<>"'\)\]]+""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Extracts all distinct valid HTTP/HTTPS URLs from raw text,
     * including multi-line paste lists or Android Share Intent text.
     */
    fun extractUrls(rawText: String): List<String> {
        if (rawText.isBlank()) return emptyList()
        return URL_REGEX.findAll(rawText)
            .map { match ->
                match.value.trimEnd('.', ',', ';', '!', '?', ')', ']', '"', '\'')
            }
            .filter { isValidHttpUrl(it) }
            .distinct()
            .toList()
    }

    fun isValidHttpUrl(url: String): Boolean {
        return try {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun detectPlatform(url: String): PlatformType {
        val host = try {
            URI(url.trim()).host?.lowercase(Locale.ROOT)?.removePrefix("www.")?.removePrefix("m.") ?: ""
        } catch (_: Exception) {
            ""
        }

        return when {
            host.contains("youtube.com") || host.contains("youtu.be") || host.contains("music.youtube") -> PlatformType.YOUTUBE
            host.contains("tiktok.com") -> PlatformType.TIKTOK
            host.contains("instagram.com") || host.contains("instagr.am") -> PlatformType.INSTAGRAM
            host.contains("facebook.com") || host.contains("fb.watch") || host.contains("fb.com") -> PlatformType.FACEBOOK
            host.contains("twitter.com") || host == "x.com" || host.endsWith(".x.com") -> PlatformType.TWITTER_X
            host.contains("vimeo.com") -> PlatformType.VIMEO
            host.contains("reddit.com") || host.contains("redd.it") -> PlatformType.REDDIT
            host.contains("soundcloud.com") -> PlatformType.SOUNDCLOUD
            host.contains("twitch.tv") -> PlatformType.TWITCH
            host.contains("dailymotion.com") || host.contains("dai.ly") -> PlatformType.DAILYMOTION
            else -> PlatformType.OTHER
        }
    }

    fun isLikelyPlaylistUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("/playlist") ||
            lower.contains("list=") ||
            lower.contains("/sets/") ||
            lower.contains("/album/") ||
            lower.contains("/collection/")
    }

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return "--:--"
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, secs)
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatEta(etaSeconds: Long): String {
        if (etaSeconds <= 0L) return ""
        val mins = etaSeconds / 60
        val secs = etaSeconds % 60
        return if (mins > 0) {
            "${mins}د ${secs}ث"
        } else {
            "${secs}ث"
        }
    }

    fun sanitizeFilename(name: String, maxLength: Int = 80): String {
        val cleaned = name
            .replace(Regex("""[\\/:*?"<>|\r\n\t]"""), "_")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.', '_')
        return if (cleaned.isBlank()) "video" else cleaned.take(maxLength)
    }
}
