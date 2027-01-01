package com.videosaver.app.ui.screens

import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.videosaver.app.engine.DirectMediaFallback
import java.util.Locale

data class CapturedMedia(
    val url: String,
    val referer: String?,
    val userAgent: String,
    val cookies: String?,
    val pageTitle: String?
)

class VideoCaptureWebViewClient(
    private val defaultUserAgent: String,
    private val onPageUrlChanged: (url: String, isNewNavigation: Boolean, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    private val onPageLoaded: (view: WebView, url: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    private val onMediaDetected: (CapturedMedia) -> Unit
) : WebViewClient() {

    @Volatile
    private var lastPageUrl: String? = null

    @Volatile
    private var lastPageTitle: String? = null

    fun updatePageMetadata(url: String?, title: String?) {
        if (!url.isNullOrBlank()) lastPageUrl = url
        if (!title.isNullOrBlank()) lastPageTitle = title
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        if (!url.isNullOrBlank()) {
            val isNew = url != lastPageUrl
            lastPageUrl = url
            onPageUrlChanged(
                url,
                isNew,
                view?.canGoBack() == true,
                view?.canGoForward() == true
            )
        }
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        if (!url.isNullOrBlank()) {
            lastPageUrl = url
            val title = view?.title
            if (!title.isNullOrBlank()) lastPageTitle = title
            if (view != null) {
                onPageLoaded(view, url, view.canGoBack(), view.canGoForward())
            }
        }
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        if (!url.isNullOrBlank() && url != lastPageUrl) {
            lastPageUrl = url
            val title = view?.title
            if (!title.isNullOrBlank()) lastPageTitle = title
            onPageUrlChanged(
                url,
                false,
                view?.canGoBack() == true,
                view?.canGoForward() == true
            )
        }
    }

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest
    ): WebResourceResponse? {
        val url = request.url.toString()
        val headers = request.requestHeaders ?: emptyMap()
        val lower = url.lowercase(Locale.ROOT)
        val path = lower.substringBefore('?').substringBefore('#')

        val isVideoCandidate = lower.contains(".m3u8") ||
            lower.contains(".mpd") ||
            lower.contains(".mp4") ||
            lower.contains(".webm") ||
            lower.contains(".mkv") ||
            lower.contains(".mov") ||
            lower.contains(".m4v") ||
            lower.contains(".mp3") ||
            lower.contains(".m4a") ||
            lower.contains("format=m3u8") ||
            (lower.contains("fbcdn.net") && lower.contains("video")) ||
            (lower.contains("cdninstagram.com") && lower.contains("video")) ||
            lower.contains("video.twimg.com") ||
            (lower.contains("tiktokcdn") && (lower.contains("/video/") || lower.contains("mime_type=video")))

        val isSegmentOrPreview = path.endsWith(".ts") ||
            path.endsWith(".m4s") ||
            lower.contains(".ts?") ||
            lower.contains(".m4s?") ||
            DirectMediaFallback.isPreviewOrThumbUrl(lower)

        if (isVideoCandidate && !isSegmentOrPreview) {
            val cookies = try {
                CookieManager.getInstance().getCookie(url)
            } catch (_: Exception) {
                null
            }
            val referer = headerIgnoreCase(headers, "Referer") ?: lastPageUrl
            val userAgent = headerIgnoreCase(headers, "User-Agent") ?: defaultUserAgent
            val titleSnapshot = lastPageTitle

            val captured = CapturedMedia(
                url = url,
                referer = referer,
                userAgent = userAgent,
                cookies = cookies,
                pageTitle = titleSnapshot
            )
            // Dispatch onto WebView's UI thread safely without touching WebView methods off-thread
            view.post {
                val resolvedTitle = view.title?.takeIf { it.isNotBlank() } ?: captured.pageTitle
                val resolvedReferer = captured.referer ?: view.url
                onMediaDetected(
                    captured.copy(
                        referer = resolvedReferer,
                        pageTitle = resolvedTitle
                    )
                )
            }
        }

        // لا تمنع التحميل الأصلي؛ دع WebView يكمل عمله
        return super.shouldInterceptRequest(view, request)
    }

    private fun headerIgnoreCase(headers: Map<String, String>, name: String): String? {
        headers[name]?.takeIf { it.isNotBlank() }?.let { return it }
        return headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }
            ?.value
            ?.takeIf { it.isNotBlank() }
    }
}
