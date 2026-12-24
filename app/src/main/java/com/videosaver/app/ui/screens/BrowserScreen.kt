package com.videosaver.app.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.videosaver.app.data.model.QualityPreset
import com.videosaver.app.engine.DirectMediaFallback
import com.videosaver.app.ui.components.QualityBadge
import java.net.URLEncoder
import java.util.Locale

data class SniffedVideo(
    val mediaUrl: String,
    val pageUrl: String,
    val pageTitle: String,
    val cookie: String?,
    val typeBadge: String,
    val priority: Int = 0,
    val isAudio: Boolean = false
)

private data class QuickBookmark(
    val label: String,
    val url: String
)

private val QUICK_BOOKMARKS = listOf(
    QuickBookmark("جوجل", "https://www.google.com"),
    QuickBookmark("يوتيوب", "https://m.youtube.com"),
    QuickBookmark("تيك توك", "https://www.tiktok.com"),
    QuickBookmark("إنستغرام", "https://www.instagram.com"),
    QuickBookmark("فيسبوك", "https://m.facebook.com"),
    QuickBookmark("إكس", "https://x.com"),
    QuickBookmark("فيميو", "https://vimeo.com"),
    QuickBookmark("ديلي موشن", "https://www.dailymotion.com")
)

/**
 * Probes DOM <video>/<source>, flashvars/mediaDefinitions objects, and hooks fetch/XHR
 * so full videos, shorties, and MSE/HLS players are captured automatically.
 */
private const val DOM_SNIFFER_JS = """
(function() {
  function report(u) {
    try {
      if (typeof u === 'string' && u.indexOf('http') === 0 && window.VideoSaverSniffer) {
        window.VideoSaverSniffer.onMediaUrl(u);
      }
    } catch (e) {}
  }
  function scanDom() {
    try {
      var els = document.querySelectorAll('video, audio, source');
      for (var i = 0; i < els.length; i++) {
        var el = els[i];
        var src = el.currentSrc || el.src || el.getAttribute('src');
        if (src) report(src);
      }
      for (var key in window) {
        if (key && key.indexOf('flashvars') === 0) {
          var fv = window[key];
          if (fv && Array.isArray(fv.mediaDefinitions)) {
            for (var j = 0; j < fv.mediaDefinitions.length; j++) {
              var def = fv.mediaDefinitions[j];
              if (def && def.videoUrl) report(def.videoUrl);
            }
          }
        }
      }
    } catch (e) {}
  }
  if (!window.__vsHooked) {
    window.__vsHooked = true;
    try {
      var origFetch = window.fetch;
      if (origFetch) {
        window.fetch = function() {
          var url = (arguments[0] && arguments[0].url) ? arguments[0].url : arguments[0];
          if (typeof url === 'string') report(url);
          var p = origFetch.apply(this, arguments);
          if (typeof url === 'string' && url.indexOf('get_media') !== -1) {
            p.then(function(resp) {
              return resp.clone().json();
            }).then(function(arr) {
              if (Array.isArray(arr)) {
                for (var k = 0; k < arr.length; k++) {
                  if (arr[k] && arr[k].videoUrl) report(arr[k].videoUrl);
                }
              }
            }).catch(function() {});
          }
          return p;
        };
      }
      var origOpen = XMLHttpRequest.prototype.open;
      XMLHttpRequest.prototype.open = function(method, url) {
        if (typeof url === 'string') report(url);
        return origOpen.apply(this, arguments);
      };
    } catch (e) {}
  }
  scanDom();
})();
"""

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    initialUrl: String?,
    selectedQuality: QualityPreset,
    onConsumeInitialUrl: () -> Unit,
    onQualitySelect: (QualityPreset) -> Unit,
    onDownloadSniffed: (SniffedVideo, QualityPreset) -> Unit,
    onDownloadCurrentPage: (pageUrl: String, pageTitle: String, cookie: String?, quality: QualityPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var addressText by remember { mutableStateOf(initialUrl ?: "https://www.google.com") }
    var currentUrl by remember { mutableStateOf(initialUrl ?: "https://www.google.com") }
    var currentTitle by remember { mutableStateOf("") }
    var loadProgress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var showSniffedSheet by remember { mutableStateOf(false) }

    val sniffedVideos = remember { mutableStateListOf<SniffedVideo>() }

    fun addCandidateMedia(rawUrl: String, pageUrlSnapshot: String, titleSnapshot: String) {
        val candidate = classifySniffableUrl(rawUrl) ?: return
        val cookie = try {
            CookieManager.getInstance().getCookie(rawUrl)
        } catch (_: Exception) {
            null
        }
        val item = SniffedVideo(
            mediaUrl = rawUrl,
            pageUrl = pageUrlSnapshot,
            pageTitle = titleSnapshot.ifBlank { Uri.parse(pageUrlSnapshot).host ?: "فيديو ويب" },
            cookie = cookie,
            typeBadge = candidate.badge,
            priority = candidate.priority,
            isAudio = candidate.isAudio
        )
        if (sniffedVideos.none { it.mediaUrl == item.mediaUrl }) {
            sniffedVideos.add(0, item)
            sniffedVideos.sortByDescending { it.priority }
            if (sniffedVideos.size > 30) {
                sniffedVideos.removeAt(sniffedVideos.lastIndex)
            }
        }
    }

    val webView = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                builtInZoomControls = true
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                userAgentString = DirectMediaFallback.MOBILE_UA
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun onMediaUrl(url: String) {
                        post {
                            addCandidateMedia(url, currentUrl, currentTitle)
                        }
                    }
                },
                "VideoSaverSniffer"
            )

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loadProgress = newProgress
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank()) {
                        currentTitle = title
                    }
                }
            }

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (!url.isNullOrBlank()) {
                        if (url != currentUrl) {
                            sniffedVideos.clear()
                        }
                        currentUrl = url
                        addressText = url
                    }
                    canGoBack = view?.canGoBack() == true
                    canGoForward = view?.canGoForward() == true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (!url.isNullOrBlank()) {
                        currentUrl = url
                        addressText = url
                    }
                    canGoBack = view?.canGoBack() == true
                    canGoForward = view?.canGoForward() == true
                    view?.evaluateJavascript(DOM_SNIFFER_JS, null)
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    if (!url.isNullOrBlank() && url != currentUrl) {
                        currentUrl = url
                        addressText = url
                        view?.evaluateJavascript(DOM_SNIFFER_JS, null)
                    }
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString()
                    if (!reqUrl.isNullOrBlank() && classifySniffableUrl(reqUrl) != null) {
                        val pageSnap = currentUrl
                        val titleSnap = currentTitle
                        view?.post {
                            addCandidateMedia(reqUrl, pageSnap, titleSnap)
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }
            }

            loadUrl(currentUrl)
        }
    }

    LaunchedEffect(initialUrl) {
        if (!initialUrl.isNullOrBlank()) {
            sniffedVideos.clear()
            currentUrl = initialUrl
            addressText = initialUrl
            webView.loadUrl(initialUrl)
            onConsumeInitialUrl()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    fun navigateToInput(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val target = when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${URLEncoder.encode(trimmed, "UTF-8")}"
        }
        focusManager.clearFocus()
        sniffedVideos.clear()
        currentUrl = target
        addressText = target
        webView.loadUrl(target)
    }

    if (showSniffedSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSniffedSheet = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "الفيديوهات الملتقطة (${sniffedVideos.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (sniffedVideos.isNotEmpty()) {
                        TextButton(onClick = { sniffedVideos.clear() }) {
                            Text("مسح القائمة")
                        }
                    }
                }
                Text(
                    text = "افتح الفيديو أو المقطع القصير واضغط تشغيل (Play) داخل الصفحة، ثم اختر أعلى بث (HLS M3U8 أو MP4) لتحميله.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(QualityPreset.entries) { preset ->
                        FilterChip(
                            selected = selectedQuality == preset,
                            onClick = { onQualitySelect(preset) },
                            label = { Text(preset.shortBadge) }
                        )
                    }
                }

                FilledTonalButton(
                    onClick = {
                        val cookie = runCatching { CookieManager.getInstance().getCookie(currentUrl) }.getOrNull()
                        showSniffedSheet = false
                        onDownloadCurrentPage(currentUrl, currentTitle, cookie, selectedQuality)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تحميل رابط الصفحة الحالية عبر yt-dlp (${selectedQuality.shortBadge})")
                }

                if (sniffedVideos.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = "لم يتم التقاط بث فيديو بعد. ادخل إلى صفحة الفيديو (وليس الصفحة الرئيسية للموقع) واضغط تشغيل، ثم اضغط هذا الزر مرة أخرى.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(290.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(sniffedVideos, key = { it.mediaUrl }) { sniffed ->
                            ElevatedCard(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.elevatedCardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            QualityBadge(
                                                text = sniffed.typeBadge,
                                                isAudio = sniffed.isAudio
                                            )
                                            Text(
                                                text = Uri.parse(sniffed.mediaUrl).host.orEmpty(),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = sniffed.pageTitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = sniffed.mediaUrl,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Button(
                                        onClick = {
                                            showSniffedSheet = false
                                            onDownloadSniffed(sniffed, selectedQuality)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Download,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("تحميل")
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { if (webView.canGoBack()) webView.goBack() },
                        enabled = canGoBack
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                    IconButton(
                        onClick = { if (webView.canGoForward()) webView.goForward() },
                        enabled = canGoForward
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "للأمام")
                    }

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = addressText,
                            onValueChange = { addressText = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("ابحث أو اكتب رابط أي موقع...") },
                            shape = RoundedCornerShape(12.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(
                                onGo = { navigateToInput(addressText) }
                            ),
                            trailingIcon = {
                                IconButton(onClick = { navigateToInput(addressText) }) {
                                    Icon(Icons.Rounded.Search, contentDescription = "انتقال")
                                }
                            }
                        )
                    }

                    IconButton(
                        onClick = {
                            webView.reload()
                            webView.evaluateJavascript(DOM_SNIFFER_JS, null)
                        }
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "تحديث")
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(QUICK_BOOKMARKS) { site ->
                        AssistChip(
                            onClick = { navigateToInput(site.url) },
                            label = { Text(site.label) }
                        )
                    }
                }

                if (loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AndroidView(
                factory = { webView },
                modifier = Modifier.fillMaxSize()
            )

            ExtendedFloatingActionButton(
                onClick = {
                    webView.evaluateJavascript(DOM_SNIFFER_JS, null)
                    showSniffedSheet = true
                },
                containerColor = if (sniffedVideos.isNotEmpty()) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                contentColor = if (sniffedVideos.isNotEmpty()) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
            ) {
                Icon(
                    imageVector = if (sniffedVideos.isNotEmpty()) Icons.Rounded.Download else Icons.Rounded.VideoLibrary,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (sniffedVideos.isNotEmpty()) {
                        "تم التقاط ${sniffedVideos.size} فيديو — اضغط للتحميل"
                    } else {
                        "التقاط / تحميل الفيديو من الصفحة"
                    },
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private data class SniffCandidate(
    val badge: String,
    val priority: Int,
    val isAudio: Boolean = false
)

private fun classifySniffableUrl(url: String): SniffCandidate? {
    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
    val lower = url.lowercase(Locale.ROOT)
    val path = lower.substringBefore('?').substringBefore('#')

    // Ignore static assets, tracking pixels, hover-preview thumbnails, and HLS segment chunks
    if (path.endsWith(".ts") ||
        path.endsWith(".m4s") ||
        path.endsWith(".vtt") ||
        path.endsWith(".srt") ||
        path.endsWith(".js") ||
        path.endsWith(".css") ||
        path.endsWith(".png") ||
        path.endsWith(".jpg") ||
        path.endsWith(".jpeg") ||
        path.endsWith(".webp") ||
        path.endsWith(".svg") ||
        path.endsWith(".gif") ||
        path.endsWith(".woff2") ||
        DirectMediaFallback.isPreviewOrThumbUrl(lower) ||
        lower.contains("doubleclick.net") ||
        lower.contains("googlesyndication") ||
        lower.contains("google-analytics") ||
        lower.contains("trafficjunky") ||
        lower.contains("exoclick")
    ) {
        return null
    }

    val qualityHint = when {
        lower.contains("2160p") || lower.contains("4k") -> " 4K"
        lower.contains("1080p") -> " 1080p"
        lower.contains("720p") -> " 720p"
        lower.contains("480p") -> " 480p"
        else -> ""
    }

    return when {
        (path.endsWith(".m3u8") || lower.contains(".m3u8?")) && lower.contains("master") ->
            SniffCandidate("HLS الرئيسي$qualityHint", priority = 100)
        path.endsWith(".m3u8") || lower.contains(".m3u8?") || lower.contains("format=m3u8") ->
            SniffCandidate("HLS M3U8$qualityHint", priority = 90)
        path.endsWith(".mpd") || lower.contains(".mpd?") ->
            SniffCandidate("DASH MPD$qualityHint", priority = 85)
        path.endsWith(".mp4") || lower.contains(".mp4?") ->
            SniffCandidate("MP4$qualityHint", priority = 80)
        path.endsWith(".webm") || lower.contains(".webm?") ->
            SniffCandidate("WEBM$qualityHint", priority = 60)
        path.endsWith(".mkv") || path.endsWith(".mov") || path.endsWith(".m4v") ->
            SniffCandidate("VIDEO$qualityHint", priority = 70)
        path.endsWith(".mp3") || lower.contains(".mp3?") ->
            SniffCandidate("MP3", priority = 50, isAudio = true)
        path.endsWith(".m4a") || path.endsWith(".aac") || lower.contains(".m4a?") ->
            SniffCandidate("صوت", priority = 45, isAudio = true)
        lower.contains("fbcdn.net") && lower.contains("video") ->
            SniffCandidate("فيسبوك MP4", priority = 75)
        lower.contains("cdninstagram.com") && lower.contains("video") ->
            SniffCandidate("إنستغرام MP4", priority = 75)
        lower.contains("video.twimg.com") ->
            SniffCandidate("إكس MP4", priority = 75)
        lower.contains("tiktokcdn") && (lower.contains("/video/") || lower.contains("mime_type=video")) ->
            SniffCandidate("تيك توك", priority = 75)
        else -> null
    }
}
