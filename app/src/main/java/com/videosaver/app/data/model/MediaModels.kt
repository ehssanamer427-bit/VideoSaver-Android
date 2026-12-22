package com.videosaver.app.data.model

enum class QualityPreset(
    val labelAr: String,
    val shortBadge: String,
    val formatSelector: String,
    val maxHeight: Int? = null,
    val isAudioOnly: Boolean = false
) {
    BEST(
        labelAr = "أفضل جودة",
        shortBadge = "الأفضل",
        formatSelector = "bestvideo[vcodec^=avc1]+bestaudio[ext=m4a]/bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio/best"
    ),
    UHD_4K(
        labelAr = "4K فائقة الدقة",
        shortBadge = "4K",
        formatSelector = "bestvideo[height<=2160][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=2160]+bestaudio/best[height<=2160]/best",
        maxHeight = 2160
    ),
    FHD_1080(
        labelAr = "1080p عالية جداً",
        shortBadge = "1080p",
        formatSelector = "bestvideo[height<=1080][vcodec^=avc1]+bestaudio[ext=m4a]/bestvideo[height<=1080][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=1080]+bestaudio/best[height<=1080]/best",
        maxHeight = 1080
    ),
    HD_720(
        labelAr = "720p عالية HD",
        shortBadge = "720p",
        formatSelector = "bestvideo[height<=720][vcodec^=avc1]+bestaudio[ext=m4a]/bestvideo[height<=720][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=720]+bestaudio/best[height<=720]/best",
        maxHeight = 720
    ),
    SD_480(
        labelAr = "480p متوسطة",
        shortBadge = "480p",
        formatSelector = "bestvideo[height<=480][vcodec^=avc1]+bestaudio[ext=m4a]/bestvideo[height<=480][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=480]+bestaudio/best[height<=480]/best",
        maxHeight = 480
    ),
    SD_360(
        labelAr = "360p خفيفة",
        shortBadge = "360p",
        formatSelector = "bestvideo[height<=360][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=360]+bestaudio/best[height<=360]/best",
        maxHeight = 360
    ),
    AUDIO_MP3(
        labelAr = "صوت فقط MP3",
        shortBadge = "MP3",
        formatSelector = "bestaudio/best",
        isAudioOnly = true
    );

    fun progressiveFallbackSelector(): String {
        val h = maxHeight
        return if (h != null) {
            "best[height<=$h][ext=mp4]/best[ext=mp4]/best[height<=$h]/18/best"
        } else {
            "best[ext=mp4]/18/best"
        }
    }

    fun genericMergeFallbackSelector(): String {
        val h = maxHeight
        return if (h != null) {
            "bestvideo[height<=$h]+bestaudio/best[height<=$h]/best"
        } else {
            "bestvideo+bestaudio/best"
        }
    }

    companion object {
        fun fromNameOrDefault(name: String?): QualityPreset {
            return entries.firstOrNull { it.name == name } ?: HD_720
        }
    }
}

enum class PlatformType(
    val labelAr: String,
    val accentHex: Long
) {
    YOUTUBE("يوتيوب", 0xFFFF0033),
    TIKTOK("تيك توك", 0xFF00C2CB),
    INSTAGRAM("إنستغرام", 0xFFE1306C),
    FACEBOOK("فيسبوك", 0xFF1877F2),
    TWITTER_X("إكس / تويتر", 0xFF1DA1F2),
    VIMEO("فيميو", 0xFF1AB7EA),
    REDDIT("ريديت", 0xFFFF4500),
    SOUNDCLOUD("ساوند كلاود", 0xFFFF5500),
    TWITCH("تويتش", 0xFF9146FF),
    DAILYMOTION("ديلي موشن", 0xFF0066DC),
    OTHER("موقع ويب", 0xFF0E7490);

    companion object {
        fun fromNameOrDefault(name: String?): PlatformType {
            return entries.firstOrNull { it.name == name } ?: OTHER
        }
    }
}

enum class DownloadStatus(val labelAr: String) {
    QUEUED("في الانتظار"),
    FETCHING_INFO("جاري فحص الرابط"),
    DOWNLOADING("جاري التحميل"),
    MERGING("جاري المعالجة والدمج"),
    COMPLETED("مكتمل"),
    FAILED("فشل التحميل"),
    CANCELLED("تم الإلغاء");

    val isActive: Boolean
        get() = this == QUEUED || this == FETCHING_INFO || this == DOWNLOADING || this == MERGING

    companion object {
        fun fromNameOrDefault(name: String?): DownloadStatus {
            return entries.firstOrNull { it.name == name } ?: FAILED
        }
    }
}

enum class ThemeMode(val labelAr: String) {
    SYSTEM("تلقائي (النظام)"),
    DARK("الوضع الداكن"),
    LIGHT("الوضع الفاتح");

    companion object {
        fun fromNameOrDefault(name: String?): ThemeMode {
            return entries.firstOrNull { it.name == name } ?: SYSTEM
        }
    }
}

data class VideoFormatOption(
    val formatId: String,
    val label: String,
    val height: Int,
    val ext: String,
    val fileSizeBytes: Long,
    val isAudioOnly: Boolean = false
)

data class PlaylistEntry(
    val index: Int,
    val id: String,
    val title: String,
    val url: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    val selected: Boolean = true
)

data class VideoPreview(
    val url: String,
    val title: String,
    val uploader: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    val platform: PlatformType,
    val availableFormats: List<VideoFormatOption> = emptyList(),
    val isPlaylist: Boolean = false,
    val playlistEntries: List<PlaylistEntry> = emptyList()
)
