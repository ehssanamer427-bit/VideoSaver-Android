package com.videosaver.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.videosaver.app.data.local.DownloadEntity
import com.videosaver.app.data.model.DownloadStatus
import com.videosaver.app.ui.components.EmptyStateCard
import com.videosaver.app.ui.components.MediaThumbnail
import com.videosaver.app.ui.components.PlatformBadge
import com.videosaver.app.ui.components.QualityBadge
import com.videosaver.app.ui.theme.BrandEmerald
import com.videosaver.app.util.UrlParser

enum class HistoryFilter(val labelAr: String) {
    ALL("الكل"),
    VIDEO("فيديو"),
    AUDIO("صوت MP3"),
    COMPLETED("مكتمل"),
    FAILED("فشل / ملغى")
}

@Composable
fun HistoryScreen(
    historyItems: List<DownloadEntity>,
    onPlayItem: (DownloadEntity) -> Unit,
    onShareItem: (DownloadEntity) -> Unit,
    onRetryItem: (DownloadEntity) -> Unit,
    onDeleteItem: (DownloadEntity, Boolean) -> Unit,
    onClearFailed: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var pendingDelete by remember { mutableStateOf<DownloadEntity?>(null) }
    var deletePhysicalFile by remember { mutableStateOf(true) }

    val completedItems = remember(historyItems) {
        historyItems.filter { it.downloadStatus == DownloadStatus.COMPLETED }
    }
    val totalBytes = remember(completedItems) {
        completedItems.sumOf { it.fileSizeBytes }
    }
    val hasFailedItems = remember(historyItems) {
        historyItems.any {
            it.downloadStatus == DownloadStatus.FAILED || it.downloadStatus == DownloadStatus.CANCELLED
        }
    }

    val filteredItems = remember(historyItems, searchQuery, selectedFilter) {
        historyItems.filter { item ->
            val matchesFilter = when (selectedFilter) {
                HistoryFilter.ALL -> true
                HistoryFilter.VIDEO -> !item.isAudioOnly
                HistoryFilter.AUDIO -> item.isAudioOnly
                HistoryFilter.COMPLETED -> item.downloadStatus == DownloadStatus.COMPLETED
                HistoryFilter.FAILED -> item.downloadStatus == DownloadStatus.FAILED ||
                    item.downloadStatus == DownloadStatus.CANCELLED
            }
            val q = searchQuery.trim()
            val matchesSearch = q.isEmpty() ||
                item.title.contains(q, ignoreCase = true) ||
                item.uploader.contains(q, ignoreCase = true) ||
                item.platformType.labelAr.contains(q, ignoreCase = true)
            matchesFilter && matchesSearch
        }
    }

    if (pendingDelete != null) {
        val target = pendingDelete!!
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("حذف من السجل") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "هل تريد حذف «${target.title}» من سجل التحميلات؟",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (target.downloadStatus == DownloadStatus.COMPLETED) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = deletePhysicalFile,
                                onCheckedChange = { deletePhysicalFile = it }
                            )
                            Text(
                                text = "حذف الملف من ذاكرة الهاتف أيضاً",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteItem(target, deletePhysicalFile && target.downloadStatus == DownloadStatus.COMPLETED)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("حذف")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("إلغاء")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Storage & Library Summary Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "مكتبة التحميلات",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        val sizeLabel = UrlParser.formatFileSize(totalBytes).ifBlank { "0 MB" }
                        Text(
                            text = "${completedItems.size} ملف مكتمل • الحجم الإجمالي: $sizeLabel",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                    }
                    if (hasFailedItems) {
                        TextButton(onClick = onClearFailed) {
                            Text("مسح الفاشلة")
                        }
                    }
                }
            }
        }

        // Search input
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("ابحث بالعنوان أو المنصة...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "مسح البحث")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )
        }

        // Filter Chips
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(HistoryFilter.entries) { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.labelAr) }
                    )
                }
            }
        }

        if (filteredItems.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.FolderOpen,
                    title = if (historyItems.isEmpty()) "سجل التحميلات فارغ" else "لا توجد نتائج مطابقة",
                    subtitle = if (historyItems.isEmpty()) {
                        "ستظهر جميع الفيديوهات والملفات الصوتية التي تقوم بتحميلها هنا مع إمكانية تشغيلها ومشاركتها وحذفها."
                    } else {
                        "جرّب تغيير كلمة البحث أو الفلتر المحدد."
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            items(filteredItems, key = { it.id }) { item ->
                HistoryItemCard(
                    item = item,
                    onPlay = { onPlayItem(item) },
                    onShare = { onShareItem(item) },
                    onRetry = { onRetryItem(item) },
                    onDelete = {
                        deletePhysicalFile = true
                        pendingDelete = item
                    }
                )
            }
        }
    }
}

@Composable
private fun HistoryItemCard(
    item: DownloadEntity,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    val status = item.downloadStatus
    val clipboard = LocalClipboardManager.current
    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MediaThumbnail(
                    thumbnailUrl = item.thumbnailUrl,
                    durationSeconds = item.durationSeconds,
                    isAudioOnly = item.isAudioOnly,
                    modifier = Modifier
                        .width(104.dp)
                        .height(68.dp)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlatformBadge(platform = item.platformType)
                        QualityBadge(
                            text = item.qualityLabel,
                            isAudio = item.isAudioOnly
                        )
                    }

                    val sizeText = UrlParser.formatFileSize(item.fileSizeBytes)
                    val metaLine = buildString {
                        if (status == DownloadStatus.COMPLETED) {
                            append("مكتمل")
                            if (sizeText.isNotEmpty()) append(" • $sizeText")
                        } else {
                            append(status.labelAr)
                            if (!item.errorMessage.isNullOrBlank()) {
                                append(" • ${item.errorMessage}")
                            }
                        }
                    }

                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (status == DownloadStatus.COMPLETED) {
                            BrandEmerald
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (status == DownloadStatus.COMPLETED) {
                    FilledTonalButton(
                        onClick = onPlay,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("تشغيل", fontWeight = FontWeight.SemiBold)
                    }

                    OutlinedButton(
                        onClick = onShare,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("مشاركة")
                    }
                } else {
                    FilledTonalButton(
                        onClick = onRetry,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("إعادة المحاولة")
                    }

                    if (!item.errorMessage.isNullOrBlank()) {
                        IconButton(
                            onClick = { clipboard.setText(AnnotatedString(item.errorMessage)) }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "نسخ الخطأ"
                            )
                        }
                    }
                }

                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "حذف",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
