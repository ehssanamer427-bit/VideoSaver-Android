package com.videosaver.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.videosaver.app.data.model.PlatformType
import com.videosaver.app.data.model.PlaylistEntry
import com.videosaver.app.data.model.QualityPreset
import com.videosaver.app.data.model.VideoFormatOption
import com.videosaver.app.data.model.VideoPreview
import com.videosaver.app.ui.components.MediaThumbnail
import com.videosaver.app.ui.components.PlatformBadge
import com.videosaver.app.ui.components.QualityBadge
import com.videosaver.app.ui.theme.BrandCyan
import com.videosaver.app.ui.theme.BrandTeal
import com.videosaver.app.util.UrlParser

@Composable
fun HomeScreen(
    urlInput: String,
    isBatchMode: Boolean,
    selectedQuality: QualityPreset,
    selectedFormatId: String?,
    preview: VideoPreview?,
    isAnalyzing: Boolean,
    analyzeError: String?,
    engineReady: Boolean,
    engineError: String?,
    isUpdatingEngine: Boolean,
    activeDownloadCount: Int,
    onUrlChange: (String) -> Unit,
    onBatchModeChange: (Boolean) -> Unit,
    onQualitySelect: (QualityPreset) -> Unit,
    onFormatSelect: (String?) -> Unit,
    onAnalyzeClick: () -> Unit,
    onQuickDownloadClick: () -> Unit,
    onDownloadPreviewClick: () -> Unit,
    onTogglePlaylistItem: (Int) -> Unit,
    onSelectAllPlaylist: (Boolean) -> Unit,
    onClearPreview: () -> Unit,
    onRetryEngineInit: () -> Unit,
    onOpenQueueTab: () -> Unit,
    onOpenInBrowser: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboardManager = LocalClipboardManager.current
    val extractedUrls = remember(urlInput) { UrlParser.extractUrls(urlInput) }
    val detectedPlatforms = remember(extractedUrls) {
        extractedUrls.map { UrlParser.detectPlatform(it) }.distinct()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Header Card
        item {
            HeroBannerCard(
                activeDownloadCount = activeDownloadCount,
                onOpenQueueTab = onOpenQueueTab
            )
        }

        // Engine initialization or auto-update banner
        if (!engineReady || engineError != null || isUpdatingEngine) {
            item {
                EngineStatusBanner(
                    engineError = engineError,
                    isUpdatingEngine = isUpdatingEngine,
                    onRetry = onRetryEngineInit
                )
            }
        }

        // Main URL Input + Quality Card
        item {
            ElevatedCard(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Single vs Batch mode selector
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = !isBatchMode,
                            onClick = { onBatchModeChange(false) },
                            label = { Text("رابط واحد / قائمة تشغيل") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                        FilterChip(
                            selected = isBatchMode,
                            onClick = { onBatchModeChange(true) },
                            label = { Text("روابط متعددة") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                    }

                    // URL Input Field (LTR inside field for clean URL reading)
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = onUrlChange,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = {
                                Text(
                                    text = if (isBatchMode) {
                                        "https://youtube.com/watch?v=...\nhttps://tiktok.com/@...\nhttps://instagram.com/reel/..."
                                    } else {
                                        "https://youtu.be/... أو رابط تيك توك / إنستغرام / فيسبوك"
                                    },
                                    maxLines = if (isBatchMode) 3 else 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            minLines = if (isBatchMode) 3 else 1,
                            maxLines = if (isBatchMode) 6 else 2,
                            shape = RoundedCornerShape(14.dp),
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (urlInput.isNotEmpty()) {
                                        IconButton(onClick = { onUrlChange("") }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Clear,
                                                contentDescription = "مسح"
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            val clip = clipboardManager.getText()?.text.orEmpty()
                                            if (clip.isNotBlank()) {
                                                if (isBatchMode && urlInput.isNotBlank()) {
                                                    onUrlChange("$urlInput\n$clip")
                                                } else {
                                                    onUrlChange(clip)
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentPaste,
                                            contentDescription = "لصق",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        )
                    }

                    // Detected URLs & platforms indicator
                    AnimatedVisibility(visible = extractedUrls.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (extractedUrls.size == 1) {
                                    "تم اكتشاف رابط صالح"
                                } else {
                                    "تم اكتشاف ${extractedUrls.size} روابط صالحة"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            detectedPlatforms.take(3).forEach { platform ->
                                PlatformBadge(platform = platform)
                            }
                        }
                    }

                    // Quality selector section
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.HighQuality,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "الجودة والصيغة المطلوبة",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(QualityPreset.entries) { preset ->
                                val selected = selectedQuality == preset && selectedFormatId == null
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onFormatSelect(null)
                                        onQualitySelect(preset)
                                    },
                                    label = { Text(preset.shortBadge) },
                                    leadingIcon = if (preset.isAudioOnly) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Audiotrack,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    } else null,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                )
                            }
                        }
                    }

                    // Action Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onQuickDownloadClick,
                            enabled = engineReady && extractedUrls.isNotEmpty() && !isAnalyzing,
                            modifier = Modifier
                                .weight(1.2f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (extractedUrls.size > 1) {
                                    "تحميل الكل (${extractedUrls.size})"
                                } else {
                                    "تحميل مباشر"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (!isBatchMode && extractedUrls.size <= 1) {
                            FilledTonalButton(
                                onClick = onAnalyzeClick,
                                enabled = engineReady && extractedUrls.isNotEmpty() && !isAnalyzing,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                if (isAnalyzing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isAnalyzing) "جاري الفحص..." else "معاينة")
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { onOpenInBrowser(extractedUrls.firstOrNull()) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (extractedUrls.isNotEmpty()) {
                                "فتح هذا الرابط في المتصفح المدمج لالتقاط الفيديو"
                            } else {
                                "تصفح المواقع الأجنبية والتقط الفيديو تلقائياً"
                            }
                        )
                    }

                    if (isAnalyzing) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }

                    if (!analyzeError.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = analyzeError,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        // Video or Playlist Preview Card
        if (preview != null) {
            item {
                if (preview.isPlaylist && preview.playlistEntries.isNotEmpty()) {
                    PlaylistPreviewCard(
                        preview = preview,
                        selectedQuality = selectedQuality,
                        onToggleEntry = onTogglePlaylistItem,
                        onSelectAll = onSelectAllPlaylist,
                        onDownloadSelected = onDownloadPreviewClick,
                        onDismiss = onClearPreview
                    )
                } else {
                    SingleVideoPreviewCard(
                        preview = preview,
                        selectedQuality = selectedQuality,
                        selectedFormatId = selectedFormatId,
                        onFormatSelect = onFormatSelect,
                        onDownloadClick = onDownloadPreviewClick,
                        onDismiss = onClearPreview
                    )
                }
            }
        }

        // Supported sites quick info card
        item {
            SupportedPlatformsCard()
        }
    }
}

@Composable
private fun HeroBannerCard(
    activeDownloadCount: Int,
    onOpenQueueTab: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        BrandTeal,
                        BrandCyan,
                        Color(0xFF0E7490)
                    )
                )
            )
            .padding(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "محمّل الفيديوهات الشامل",
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White
                        )
                        Surface(
                            color = Color.White.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "v${com.videosaver.app.BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "حمّل من يوتيوب وتيك توك وإنستغرام وفيسبوك وأكثر من 1000 موقع بجودة تصل إلى 4K أو MP3",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.9f)
                    )
                }
            }

            if (activeDownloadCount > 0) {
                Surface(
                    onClick = onOpenQueueTab,
                    color = Color.White.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "يوجد $activeDownloadCount تحميل نشط الآن — اضغط للمتابعة",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineStatusBanner(
    engineError: String?,
    isUpdatingEngine: Boolean,
    onRetry: () -> Unit
) {
    Surface(
        color = if (engineError != null) {
            MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (engineError != null) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
                Text(
                    text = engineError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onRetry) {
                    Text("إعادة")
                }
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Text(
                    text = if (isUpdatingEngine) {
                        "جاري تحديث محرك yt-dlp إلى آخر إصدار لضمان عمل يوتيوب ومواقع التواصل..."
                    } else {
                        "جاري تجهيز محرك yt-dlp و FFmpeg لأول مرة..."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

@Composable
private fun SingleVideoPreviewCard(
    preview: VideoPreview,
    selectedQuality: QualityPreset,
    selectedFormatId: String?,
    onFormatSelect: (String?) -> Unit,
    onDownloadClick: () -> Unit,
    onDismiss: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "معاينة الفيديو",
                        style = MaterialTheme.typography.titleMedium
                    )
                    PlatformBadge(platform = preview.platform)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Clear, contentDescription = "إغلاق المعاينة")
                }
            }

            MediaThumbnail(
                thumbnailUrl = preview.thumbnailUrl,
                durationSeconds = preview.durationSeconds,
                isAudioOnly = selectedQuality.isAudioOnly,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = preview.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (preview.uploader.isNotBlank()) {
                    Text(
                        text = preview.uploader,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (preview.availableFormats.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "الصيغ المتاحة لهذا الفيديو (اختياري):",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(preview.availableFormats) { option: VideoFormatOption ->
                            val isSelected = selectedFormatId == option.formatId
                            val sizeStr = UrlParser.formatFileSize(option.fileSizeBytes)
                            val label = if (sizeStr.isNotEmpty()) {
                                "${option.label} • $sizeStr"
                            } else {
                                option.label
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    onFormatSelect(if (isSelected) null else option.formatId)
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            Button(
                onClick = onDownloadClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                val qualityText = selectedFormatId?.let { id ->
                    preview.availableFormats.firstOrNull { it.formatId == id }?.label
                } ?: selectedQuality.labelAr
                Text(
                    text = "بدء التحميل ($qualityText)",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun PlaylistPreviewCard(
    preview: VideoPreview,
    selectedQuality: QualityPreset,
    onToggleEntry: (Int) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onDownloadSelected: () -> Unit,
    onDismiss: () -> Unit
) {
    val selectedCount = preview.playlistEntries.count { it.selected }
    val allSelected = selectedCount == preview.playlistEntries.size

    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "قائمة تشغيل",
                            style = MaterialTheme.typography.titleMedium
                        )
                        PlatformBadge(platform = preview.platform)
                        QualityBadge(text = "${preview.playlistEntries.size} عنصر")
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = preview.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Clear, contentDescription = "إغلاق")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "المحدد: $selectedCount من ${preview.playlistEntries.size}",
                    style = MaterialTheme.typography.labelLarge
                )
                OutlinedButton(
                    onClick = { onSelectAll(!allSelected) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(if (allSelected) "إلغاء تحديد الكل" else "تحديد الكل")
                }
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                preview.playlistEntries.forEach { entry: PlaylistEntry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .border(
                                width = 1.dp,
                                color = if (entry.selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                },
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onToggleEntry(entry.index) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(
                            checked = entry.selected,
                            onCheckedChange = { onToggleEntry(entry.index) }
                        )
                        MediaThumbnail(
                            thumbnailUrl = entry.thumbnailUrl,
                            durationSeconds = entry.durationSeconds,
                            isAudioOnly = selectedQuality.isAudioOnly,
                            modifier = Modifier
                                .width(78.dp)
                                .height(48.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${entry.index}. ${entry.title}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Button(
                onClick = onDownloadSelected,
                enabled = selectedCount > 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "تحميل المحدد ($selectedCount) • ${selectedQuality.shortBadge}",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun SupportedPlatformsCard() {
    val featured = listOf(
        PlatformType.YOUTUBE,
        PlatformType.TIKTOK,
        PlatformType.INSTAGRAM,
        PlatformType.FACEBOOK,
        PlatformType.TWITTER_X,
        PlatformType.VIMEO,
        PlatformType.REDDIT,
        PlatformType.SOUNDCLOUD,
        PlatformType.TWITCH
    )
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "المواقع والمنصات المدعومة",
                style = MaterialTheme.typography.titleMedium
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(featured) { platform ->
                    PlatformBadge(platform = platform)
                }
            }
            Text(
                text = "تلميح: يمكنك الضغط على «مشاركة» داخل تطبيق يوتيوب أو تيك توك أو إنستغرام أو فيسبوك واختيار «محمّل الفيديوهات» لبدء التحميل مباشرة.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
