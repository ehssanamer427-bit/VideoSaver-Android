package com.videosaver.app.engine

import android.content.Context
import com.videosaver.app.data.local.DownloadDao
import com.videosaver.app.data.local.DownloadEntity
import com.videosaver.app.data.local.SettingsRepository
import com.videosaver.app.data.model.DownloadStatus
import com.videosaver.app.data.model.PlaylistEntry
import com.videosaver.app.data.model.QualityPreset
import com.videosaver.app.data.model.VideoPreview
import com.videosaver.app.service.DownloadForegroundService
import com.videosaver.app.util.StorageHelper
import com.videosaver.app.util.UrlParser
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class DownloadCoordinator(
    private val context: Context,
    private val dao: DownloadDao,
    private val engine: YtDlpEngine,
    private val settingsRepository: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<Long>()
    private val activeCounter = AtomicInteger(0)

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    @Volatile
    private var concurrencyLimit = 2
    @Volatile
    private var semaphore = Semaphore(2)

    init {
        scope.launch {
            dao.markInterruptedAsFailed()
            settingsRepository.settingsFlow.collect { settings ->
                if (settings.maxConcurrentDownloads != concurrencyLimit) {
                    concurrencyLimit = settings.maxConcurrentDownloads
                    semaphore = Semaphore(concurrencyLimit)
                }
            }
        }
    }

    fun enqueueSniffedMedia(
        mediaUrl: String,
        title: String,
        referer: String?,
        cookie: String?,
        userAgent: String? = null,
        quality: QualityPreset,
        isDirectStream: Boolean
    ) {
        scope.launch {
            val platform = UrlParser.detectPlatform(referer ?: mediaUrl)
            val entity = DownloadEntity(
                processId = UUID.randomUUID().toString(),
                url = mediaUrl,
                title = title.ifBlank { mediaUrl.substringAfter("://").take(64) },
                platform = platform.name,
                qualityPreset = quality.name,
                qualityLabel = quality.shortBadge,
                isAudioOnly = quality.isAudioOnly,
                referer = referer,
                cookie = cookie,
                userAgent = userAgent,
                status = DownloadStatus.QUEUED.name,
                statusDetail = "في قائمة الانتظار"
            )
            val id = dao.insert(entity)
            launchDownloadTask(
                entity = entity.copy(id = id),
                needsMetadataFetch = !isDirectStream
            )
        }
    }

    fun enqueueUrls(
        urls: List<String>,
        quality: QualityPreset,
        customFormatId: String? = null,
        customQualityLabel: String? = null
    ) {
        urls.distinct().forEach { url ->
            scope.launch {
                // If user hits quick download on a pure playlist URL, expand entries first
                if (UrlParser.isLikelyPlaylistUrl(url) && !url.contains("watch?v=")) {
                    val inspected = engine.inspectUrl(url).getOrNull()
                    if (inspected != null && inspected.isPlaylist && inspected.playlistEntries.isNotEmpty()) {
                        enqueuePlaylistEntries(inspected.playlistEntries, quality)
                        return@launch
                    }
                }

                val platform = UrlParser.detectPlatform(url)
                val label = customQualityLabel ?: quality.shortBadge
                val entity = DownloadEntity(
                    processId = UUID.randomUUID().toString(),
                    url = url,
                    title = url.substringAfter("://").take(64),
                    platform = platform.name,
                    qualityPreset = quality.name,
                    qualityLabel = label,
                    customFormatId = customFormatId,
                    isAudioOnly = quality.isAudioOnly,
                    status = DownloadStatus.QUEUED.name,
                    statusDetail = "في قائمة الانتظار"
                )
                val id = dao.insert(entity)
                launchDownloadTask(entity.copy(id = id), needsMetadataFetch = true)
            }
        }
    }

    fun enqueuePreview(
        preview: VideoPreview,
        quality: QualityPreset,
        customFormatId: String? = null
    ) {
        if (preview.isPlaylist && preview.playlistEntries.isNotEmpty()) {
            val selected = preview.playlistEntries.filter { it.selected }
            enqueuePlaylistEntries(selected, quality)
            return
        }

        val formatLabel = customFormatId?.let { id ->
            preview.availableFormats.firstOrNull { it.formatId == id }?.label
        } ?: quality.shortBadge

        scope.launch {
            val entity = DownloadEntity(
                processId = UUID.randomUUID().toString(),
                url = preview.url,
                title = preview.title,
                uploader = preview.uploader,
                thumbnailUrl = preview.thumbnailUrl,
                platform = preview.platform.name,
                qualityPreset = quality.name,
                qualityLabel = formatLabel,
                customFormatId = customFormatId,
                isAudioOnly = quality.isAudioOnly,
                durationSeconds = preview.durationSeconds,
                status = DownloadStatus.QUEUED.name,
                statusDetail = "في قائمة الانتظار"
            )
            val id = dao.insert(entity)
            launchDownloadTask(entity.copy(id = id), needsMetadataFetch = false)
        }
    }

    fun enqueuePlaylistEntries(entries: List<PlaylistEntry>, quality: QualityPreset) {
        entries.forEach { entry ->
            scope.launch {
                val platform = UrlParser.detectPlatform(entry.url)
                val entity = DownloadEntity(
                    processId = UUID.randomUUID().toString(),
                    url = entry.url,
                    title = entry.title,
                    thumbnailUrl = entry.thumbnailUrl,
                    platform = platform.name,
                    qualityPreset = quality.name,
                    qualityLabel = quality.shortBadge,
                    isAudioOnly = quality.isAudioOnly,
                    durationSeconds = entry.durationSeconds,
                    status = DownloadStatus.QUEUED.name,
                    statusDetail = "في قائمة الانتظار"
                )
                val id = dao.insert(entity)
                launchDownloadTask(entity.copy(id = id), needsMetadataFetch = entry.thumbnailUrl == null)
            }
        }
    }

    fun retryDownload(item: DownloadEntity) {
        scope.launch {
            val fresh = item.copy(
                id = 0,
                processId = UUID.randomUUID().toString(),
                status = DownloadStatus.QUEUED.name,
                progress = 0f,
                etaSeconds = -1L,
                statusDetail = "جاري إعادة المحاولة",
                errorMessage = null,
                createdAt = System.currentTimeMillis(),
                completedAt = null
            )
            dao.deleteById(item.id)
            val newId = dao.insert(fresh)
            launchDownloadTask(fresh.copy(id = newId), needsMetadataFetch = item.thumbnailUrl == null)
        }
    }

    fun cancelDownload(item: DownloadEntity) {
        cancelledIds.add(item.id)
        engine.cancelProcess(item.processId)
        activeJobs.remove(item.id)?.cancel()
        scope.launch {
            dao.markEnded(
                id = item.id,
                status = DownloadStatus.CANCELLED.name,
                errorMessage = null,
                statusDetail = "تم إلغاء التحميل"
            )
            if (activeCounter.get() <= 0) {
                DownloadForegroundService.stop(context)
            }
        }
    }

    private fun launchDownloadTask(entity: DownloadEntity, needsMetadataFetch: Boolean) {
        val job = scope.launch {
            val currentSemaphore = semaphore
            currentSemaphore.withPermit {
                if (cancelledIds.contains(entity.id)) return@withPermit

                val runningNow = activeCounter.incrementAndGet()
                val workDir = StorageHelper.createWorkDir(context, entity.processId)
                try {
                    var currentTitle = entity.title
                    var hasRealTitle = !needsMetadataFetch
                    DownloadForegroundService.startOrUpdate(
                        context = context,
                        title = currentTitle,
                        progress = -1,
                        activeCount = runningNow
                    )

                    if (needsMetadataFetch) {
                        dao.updateProgress(
                            id = entity.id,
                            status = DownloadStatus.FETCHING_INFO.name,
                            progress = 0f,
                            etaSeconds = -1L,
                            statusDetail = "جاري جلب معلومات الفيديو..."
                        )
                        val info = engine.inspectUrl(entity.url).getOrNull()
                        if (info != null && !info.isPlaylist) {
                            currentTitle = info.title
                            hasRealTitle = true
                            dao.updateMetadata(
                                id = entity.id,
                                title = info.title,
                                uploader = info.uploader,
                                thumbnailUrl = info.thumbnailUrl,
                                durationSeconds = info.durationSeconds
                            )
                        }
                    }

                    if (cancelledIds.contains(entity.id)) return@withPermit

                    val settings = settingsRepository.settingsFlow.first()
                    val preset = QualityPreset.fromNameOrDefault(entity.qualityPreset)
                    var lastEmitTime = 0L

                    dao.updateProgress(
                        id = entity.id,
                        status = DownloadStatus.DOWNLOADING.name,
                        progress = 0f,
                        etaSeconds = -1L,
                        statusDetail = "جاري بدء التحميل..."
                    )

                    val downloadResult = engine.downloadMedia(
                        url = entity.url,
                        processId = entity.processId,
                        workDir = workDir,
                        qualityPreset = preset,
                        customFormatId = entity.customFormatId,
                        embedThumbnail = settings.embedThumbnail,
                        referer = entity.referer,
                        cookie = entity.cookie,
                        userAgent = entity.userAgent,
                        isCancelled = { cancelledIds.contains(entity.id) }
                    ) { progress, etaSeconds, line ->
                        if (cancelledIds.contains(entity.id)) return@downloadMedia
                        val now = System.currentTimeMillis()
                        val isMerging = line.contains("[Merger]", ignoreCase = true) ||
                            line.contains("[ExtractAudio]", ignoreCase = true) ||
                            line.contains("ffmpeg", ignoreCase = true)
                        val isFallbackNote = line.startsWith("جاري المحاولة")

                        if (isMerging || isFallbackNote || now - lastEmitTime >= 300L || progress >= 99.5f) {
                            lastEmitTime = now
                            val nextStatus = if (isMerging) {
                                DownloadStatus.MERGING
                            } else {
                                DownloadStatus.DOWNLOADING
                            }
                            val detail = when {
                                isFallbackNote -> line
                                isMerging -> if (preset.isAudioOnly) "جاري التحويل إلى MP3..." else "جاري دمج الفيديو والصوت..."
                                else -> "جاري التحميل..."
                            }
                            val safeProgress = if (progress in 0f..100f) progress else 0f

                            scope.launch {
                                dao.updateProgress(
                                    id = entity.id,
                                    status = nextStatus.name,
                                    progress = safeProgress,
                                    etaSeconds = etaSeconds,
                                    statusDetail = detail
                                )
                            }
                            DownloadForegroundService.startOrUpdate(
                                context = context,
                                title = currentTitle,
                                progress = if (isMerging) -1 else safeProgress.toInt(),
                                activeCount = activeCounter.get().coerceAtLeast(1)
                            )
                        }
                    }

                    if (cancelledIds.contains(entity.id)) return@withPermit

                    downloadResult.fold(
                        onSuccess = { downloadedFile ->
                            val published = StorageHelper.publishToDownloads(
                                context = context,
                                sourceFile = downloadedFile,
                                isAudioOnly = entity.isAudioOnly,
                                desiredTitle = if (hasRealTitle) currentTitle else null
                            )
                            dao.markCompleted(
                                id = entity.id,
                                filePath = published.filePath,
                                contentUri = published.contentUri,
                                mimeType = published.mimeType,
                                fileSizeBytes = published.fileSizeBytes
                            )
                            _events.tryEmit("تم حفظ الملف بنجاح في Downloads/VideoSaver")
                        },
                        onFailure = { error ->
                            if (cancelledIds.contains(entity.id) || error is YoutubeDL.CanceledException) {
                                dao.markEnded(
                                    id = entity.id,
                                    status = DownloadStatus.CANCELLED.name,
                                    errorMessage = null,
                                    statusDetail = "تم الإلغاء"
                                )
                                return@fold
                            }
                            val readable = formatErrorMessage(error.message)
                            dao.markEnded(
                                id = entity.id,
                                status = DownloadStatus.FAILED.name,
                                errorMessage = readable,
                                statusDetail = "فشل التحميل"
                            )
                            _events.tryEmit("فشل التحميل — راجع سبب الخطأ في قائمة التحميلات")
                        }
                    )
                } catch (_: CancellationException) {
                    dao.markEnded(
                        id = entity.id,
                        status = DownloadStatus.CANCELLED.name,
                        errorMessage = null,
                        statusDetail = "تم الإلغاء"
                    )
                } catch (_: YoutubeDL.CanceledException) {
                    dao.markEnded(
                        id = entity.id,
                        status = DownloadStatus.CANCELLED.name,
                        errorMessage = null,
                        statusDetail = "تم الإلغاء"
                    )
                } catch (e: Exception) {
                    if (!cancelledIds.contains(entity.id)) {
                        val readable = formatErrorMessage(e.message)
                        dao.markEnded(
                            id = entity.id,
                            status = DownloadStatus.FAILED.name,
                            errorMessage = readable,
                            statusDetail = "فشل التحميل"
                        )
                        _events.tryEmit("فشل التحميل — راجع سبب الخطأ في قائمة التحميلات")
                    }
                } finally {
                    workDir.deleteRecursively()
                    activeJobs.remove(entity.id)
                    cancelledIds.remove(entity.id)
                    val remaining = activeCounter.decrementAndGet().coerceAtLeast(0)
                    if (remaining == 0) {
                        DownloadForegroundService.stop(context)
                    }
                }
            }
        }
        activeJobs[entity.id] = job
    }

    private fun formatErrorMessage(raw: String?): String {
        if (raw.isNullOrBlank()) return "حدث خطأ غير متوقع أثناء التحميل"
        val lower = raw.lowercase()
        val summary = when {
            lower.contains("libc++_shared") || lower.contains("cannot link executable") ->
                "مشكلة في مكتبة FFmpeg، يرجى تحديث التطبيق أو اختيار جودة أقل"
            lower.contains("private video") || lower.contains("sign in") || lower.contains("login") ->
                "هذا الفيديو خاص أو يتطلب تسجيل الدخول"
            lower.contains("unavailable") || lower.contains("not available") ->
                "الفيديو غير متاح أو محذوف"
            lower.contains("timed out") || lower.contains("network") || lower.contains("unable to resolve") || lower.contains("getaddrinfo") ->
                "تعذر الاتصال بالإنترنت، تحقق من الشبكة"
            lower.contains("unsupported url") ->
                "الرابط غير مدعوم أو غير صحيح"
            lower.contains("http error 403") || lower.contains("forbidden") ->
                "تم رفض التحميل من الموقع (403) — جرّب تحديث محرك yt-dlp من الإعدادات"
            else -> "تعذر تحميل الفيديو — جرّب تحديث محرك yt-dlp من الإعدادات"
        }

        val technicalTail = raw.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .takeLast(3)
            .joinToString("\n")
            .take(360)

        return if (technicalTail.isNotBlank()) {
            "$summary\n[$technicalTail]"
        } else {
            summary
        }
    }
}
