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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.videosaver.app.data.local.DownloadEntity
import com.videosaver.app.data.model.DownloadStatus
import com.videosaver.app.ui.components.EmptyStateCard
import com.videosaver.app.ui.components.MediaThumbnail
import com.videosaver.app.ui.components.PlatformBadge
import com.videosaver.app.ui.components.QualityBadge
import com.videosaver.app.util.UrlParser

@Composable
fun QueueScreen(
    activeDownloads: List<DownloadEntity>,
    onCancelDownload: (DownloadEntity) -> Unit,
    onGoToHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (activeDownloads.isEmpty()) {
        EmptyStateCard(
            icon = Icons.Rounded.CloudDownload,
            title = "لا توجد تحميلات نشطة حالياً",
            subtitle = "أضف رابط فيديو أو قائمة تشغيل من الصفحة الرئيسية لمتابعة شريط التقدم المباشر هنا.",
            modifier = modifier.fillMaxSize(),
            action = {
                FilledTonalButton(onClick = onGoToHome) {
                    Text("إضافة رابط جديد")
                }
            }
        )
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "التحميلات الجارية (${activeDownloads.size})",
                style = MaterialTheme.typography.titleLarge
            )
        }

        items(activeDownloads, key = { it.id }) { item ->
            ActiveDownloadCard(
                item = item,
                onCancel = { onCancelDownload(item) }
            )
        }
    }
}

@Composable
private fun ActiveDownloadCard(
    item: DownloadEntity,
    onCancel: () -> Unit
) {
    val status = item.downloadStatus
    val indeterminate = status == DownloadStatus.QUEUED ||
        status == DownloadStatus.FETCHING_INFO ||
        status == DownloadStatus.MERGING ||
        item.progress <= 0f

    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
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
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MediaThumbnail(
                    thumbnailUrl = item.thumbnailUrl,
                    durationSeconds = item.durationSeconds,
                    isAudioOnly = item.isAudioOnly,
                    modifier = Modifier
                        .width(96.dp)
                        .height(64.dp)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PlatformBadge(platform = item.platformType)
                        QualityBadge(
                            text = item.qualityLabel,
                            isAudio = item.isAudioOnly
                        )
                    }
                }
            }

            if (indeterminate) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            } else {
                LinearProgressIndicator(
                    progress = { (item.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val percentText = if (!indeterminate) "${item.progress.toInt()}% • " else ""
                    val etaText = if (item.etaSeconds > 0) {
                        " • المتبقي: ${UrlParser.formatEta(item.etaSeconds)}"
                    } else ""
                    Text(
                        text = "$percentText${item.statusDetail.ifBlank { status.labelAr }}$etaText",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cancel,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("إلغاء")
                }
            }
        }
    }
}
