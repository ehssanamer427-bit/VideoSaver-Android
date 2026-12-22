package com.videosaver.app.util

import com.videosaver.app.data.model.PlatformType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlParserTest {

    @Test
    fun extractUrls_handlesMessySharedTextAndMultipleLines() {
        val raw = """
            شاهد هذا الفيديو الرائع: https://youtu.be/dQw4w9WgXcQ!
            وكذلك هذا المقطع https://www.tiktok.com/@creator/video/7123456789012345678.
            https://youtu.be/dQw4w9WgXcQ
            https://www.instagram.com/reel/C8abc123XYZ/
        """.trimIndent()

        val urls = UrlParser.extractUrls(raw)
        assertEquals(3, urls.size)
        assertEquals("https://youtu.be/dQw4w9WgXcQ", urls[0])
        assertEquals("https://www.tiktok.com/@creator/video/7123456789012345678", urls[1])
        assertEquals("https://www.instagram.com/reel/C8abc123XYZ/", urls[2])
    }

    @Test
    fun detectPlatform_identifiesMajorSocialMediaAndVideoSites() {
        assertEquals(PlatformType.YOUTUBE, UrlParser.detectPlatform("https://www.youtube.com/watch?v=abc"))
        assertEquals(PlatformType.YOUTUBE, UrlParser.detectPlatform("https://youtu.be/abc"))
        assertEquals(PlatformType.TIKTOK, UrlParser.detectPlatform("https://vm.tiktok.com/ZM8xyz/"))
        assertEquals(PlatformType.INSTAGRAM, UrlParser.detectPlatform("https://instagram.com/reel/123"))
        assertEquals(PlatformType.FACEBOOK, UrlParser.detectPlatform("https://fb.watch/abc123/"))
        assertEquals(PlatformType.TWITTER_X, UrlParser.detectPlatform("https://x.com/user/status/123"))
        assertEquals(PlatformType.VIMEO, UrlParser.detectPlatform("https://vimeo.com/123456"))
        assertEquals(PlatformType.OTHER, UrlParser.detectPlatform("https://example.org/video.mp4"))
    }

    @Test
    fun isLikelyPlaylistUrl_detectsPlaylistLinks() {
        assertTrue(UrlParser.isLikelyPlaylistUrl("https://www.youtube.com/playlist?list=PL12345"))
        assertTrue(UrlParser.isLikelyPlaylistUrl("https://www.youtube.com/watch?v=abc&list=PL12345"))
        assertTrue(UrlParser.isLikelyPlaylistUrl("https://soundcloud.com/artist/sets/album"))
        assertFalse(UrlParser.isLikelyPlaylistUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun formatters_produceExpectedOutput() {
        assertEquals("03:05", UrlParser.formatDuration(185))
        assertEquals("1:01:05", UrlParser.formatDuration(3665))
        assertEquals("--:--", UrlParser.formatDuration(0))
        assertEquals("1.5 MB", UrlParser.formatFileSize((1.5 * 1024 * 1024).toLong()))
        assertEquals("2د 15ث", UrlParser.formatEta(135))
        assertEquals("my_video_name", UrlParser.sanitizeFilename("my/video:name*"))
    }
}
