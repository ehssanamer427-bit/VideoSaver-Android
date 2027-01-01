package com.videosaver.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.videosaver.app.VideoSaverApp
import com.videosaver.app.data.local.AppSettings
import com.videosaver.app.data.local.DownloadEntity
import com.videosaver.app.data.model.QualityPreset
import com.videosaver.app.data.model.ThemeMode
import com.videosaver.app.data.model.VideoPreview
import com.videosaver.app.util.StorageHelper
import com.videosaver.app.util.UrlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val urlInput: String = "",
    val isBatchMode: Boolean = false,
    val selectedQuality: QualityPreset = QualityPreset.HD_720,
    val selectedFormatId: String? = null,
    val preview: VideoPreview? = null,
    val isAnalyzing: Boolean = false,
    val analyzeError: String? = null,
    val engineReady: Boolean = false,
    val engineError: String? = null,
    val isUpdatingEngine: Boolean = false,
    val engineUpdateMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VideoSaverApp
    private val dao = app.database.downloadDao()
    private val engine = app.ytDlpEngine
    private val coordinator = app.downloadCoordinator
    private val settingsRepo = app.settingsRepository

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    val activeDownloads: StateFlow<List<DownloadEntity>> = dao.observeActive().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val historyDownloads: StateFlow<List<DownloadEntity>> = dao.observeHistory().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents = _toastEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            val initialSettings = settingsRepo.settingsFlow.first()
            _uiState.update { it.copy(selectedQuality = initialSettings.defaultQuality) }
        }
        viewModelScope.launch {
            coordinator.events.collect { msg ->
                _toastEvents.tryEmit(msg)
            }
        }
        initializeEngine()
    }

    fun initializeEngine() {
        viewModelScope.launch {
            _uiState.update { it.copy(engineError = null) }
            engine.initialize().fold(
                onSuccess = { version ->
                    settingsRepo.setYtDlpVersion(version)
                    _uiState.update { it.copy(engineReady = true, engineError = null) }

                    // Bundled yt-dlp in library:0.18.1 is 2025.11.12; auto-update on first launch
                    if (engine.isBundledVersionOutdated(version)) {
                        autoUpdateYtDlpSilently()
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            engineReady = false,
                            engineError = "تعذر تهيئة محرك yt-dlp: ${error.localizedMessage ?: "خطأ غير معروف"}"
                        )
                    }
                }
            )
        }
    }

    private fun autoUpdateYtDlpSilently() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUpdatingEngine = true,
                    engineUpdateMessage = "جاري تحديث محرك yt-dlp تلقائياً لأحدث إصدار..."
                )
            }
            engine.updateEngine(useNightly = false).fold(
                onSuccess = { (version, message) ->
                    settingsRepo.setYtDlpVersion(version)
                    _uiState.update {
                        it.copy(isUpdatingEngine = false, engineUpdateMessage = message)
                    }
                    _toastEvents.tryEmit("تم تحديث محرك التحميل إلى $version")
                },
                onFailure = {
                    _uiState.update {
                        it.copy(
                            isUpdatingEngine = false,
                            engineUpdateMessage = "لم يكتمل التحديث التلقائي — يمكنك التحديث يدوياً من الإعدادات"
                        )
                    }
                }
            )
        }
    }

    fun onSharedTextReceived(sharedText: String) {
        val urls = UrlParser.extractUrls(sharedText)
        if (urls.isEmpty()) return
        val batch = urls.size > 1
        _uiState.update {
            it.copy(
                urlInput = urls.joinToString("\n"),
                isBatchMode = batch,
                analyzeError = null,
                preview = null,
                selectedFormatId = null
            )
        }
        if (!batch && _uiState.value.engineReady) {
            analyzeCurrentUrl()
        }
    }

    fun onUrlInputChange(value: String) {
        _uiState.update { state ->
            val extracted = UrlParser.extractUrls(value)
            state.copy(
                urlInput = value,
                isBatchMode = state.isBatchMode || extracted.size > 1,
                analyzeError = null
            )
        }
    }

    fun onBatchModeChange(batch: Boolean) {
        _uiState.update {
            it.copy(
                isBatchMode = batch,
                preview = if (batch) null else it.preview,
                analyzeError = null
            )
        }
    }

    fun onQualitySelected(preset: QualityPreset) {
        _uiState.update { it.copy(selectedQuality = preset) }
    }

    fun onFormatSelected(formatId: String?) {
        _uiState.update { it.copy(selectedFormatId = formatId) }
    }

    fun clearPreview() {
        _uiState.update {
            it.copy(preview = null, selectedFormatId = null, analyzeError = null)
        }
    }

    fun analyzeCurrentUrl() {
        val urls = UrlParser.extractUrls(_uiState.value.urlInput)
        val firstUrl = urls.firstOrNull()
        if (firstUrl == null) {
            _uiState.update { it.copy(analyzeError = "يرجى لصق رابط فيديو صحيح أولاً") }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzing = true,
                    analyzeError = null,
                    preview = null,
                    selectedFormatId = null
                )
            }
            engine.inspectUrl(firstUrl).fold(
                onSuccess = { preview ->
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            preview = preview,
                            analyzeError = null
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            analyzeError = "تعذر فحص الرابط: ${error.localizedMessage ?: "تأكد من صحة الرابط أو حدّث yt-dlp"}"
                        )
                    }
                }
            )
        }
    }

    fun startQuickDownload() {
        val state = _uiState.value
        val urls = UrlParser.extractUrls(state.urlInput)
        if (urls.isEmpty()) {
            _toastEvents.tryEmit("يرجى إدخال رابط واحد على الأقل")
            return
        }

        val currentPreview = state.preview
        if (currentPreview != null && urls.size == 1 && currentPreview.url == urls.first()) {
            startPreviewDownload()
            return
        }

        coordinator.enqueueUrls(
            urls = urls,
            quality = state.selectedQuality,
            customFormatId = state.selectedFormatId
        )
        _uiState.update {
            it.copy(urlInput = "", preview = null, selectedFormatId = null, analyzeError = null)
        }
        val msg = if (urls.size == 1) {
            "تمت إضافة الفيديو إلى قائمة التحميل"
        } else {
            "تمت إضافة ${urls.size} روابط إلى قائمة التحميل"
        }
        _toastEvents.tryEmit(msg)
    }

    fun startPreviewDownload() {
        val state = _uiState.value
        val preview = state.preview ?: return
        coordinator.enqueuePreview(
            preview = preview,
            quality = state.selectedQuality,
            customFormatId = state.selectedFormatId
        )
        val count = if (preview.isPlaylist) preview.playlistEntries.count { it.selected } else 1
        _uiState.update {
            it.copy(urlInput = "", preview = null, selectedFormatId = null, analyzeError = null)
        }
        _toastEvents.tryEmit(
            if (count > 1) "تمت إضافة $count فيديو إلى التحميل" else "بدأ التحميل بنجاح"
        )
    }

    fun downloadSniffedMedia(
        mediaUrl: String,
        title: String,
        referer: String?,
        cookie: String?,
        userAgent: String? = null,
        quality: QualityPreset
    ) {
        coordinator.enqueueSniffedMedia(
            mediaUrl = mediaUrl,
            title = title,
            referer = referer,
            cookie = cookie,
            userAgent = userAgent,
            quality = quality,
            isDirectStream = true
        )
        _toastEvents.tryEmit("تمت إضافة الفيديو الملتقط إلى التحميل")
    }

    fun downloadBrowserPage(
        pageUrl: String,
        pageTitle: String,
        cookie: String?,
        quality: QualityPreset
    ) {
        coordinator.enqueueSniffedMedia(
            mediaUrl = pageUrl,
            title = pageTitle,
            referer = pageUrl,
            cookie = cookie,
            quality = quality,
            isDirectStream = false
        )
        _toastEvents.tryEmit("تمت إضافة رابط الصفحة إلى التحميل")
    }

    fun togglePlaylistEntry(index: Int) {
        _uiState.update { state ->
            val current = state.preview ?: return@update state
            val updated = current.playlistEntries.map { entry ->
                if (entry.index == index) entry.copy(selected = !entry.selected) else entry
            }
            state.copy(preview = current.copy(playlistEntries = updated))
        }
    }

    fun selectAllPlaylistEntries(selectAll: Boolean) {
        _uiState.update { state ->
            val current = state.preview ?: return@update state
            val updated = current.playlistEntries.map { it.copy(selected = selectAll) }
            state.copy(preview = current.copy(playlistEntries = updated))
        }
    }

    fun cancelDownload(item: DownloadEntity) {
        coordinator.cancelDownload(item)
        _toastEvents.tryEmit("تم إلغاء التحميل")
    }

    fun retryDownload(item: DownloadEntity) {
        coordinator.retryDownload(item)
        _toastEvents.tryEmit("تمت إعادة إضافة الفيديو للتحميل")
    }

    fun playItem(item: DownloadEntity) {
        val opened = StorageHelper.openMediaFile(app, item)
        if (!opened) {
            _toastEvents.tryEmit("الملف غير موجود أو لا يوجد مشغل وسائط مناسب")
        }
    }

    fun shareItem(item: DownloadEntity) {
        val shared = StorageHelper.shareMediaFile(app, item)
        if (!shared) {
            _toastEvents.tryEmit("تعذر مشاركة الملف")
        }
    }

    fun deleteItem(item: DownloadEntity, deletePhysicalFile: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (deletePhysicalFile) {
                StorageHelper.deleteMediaFile(app, item)
            }
            dao.deleteById(item.id)
            _toastEvents.tryEmit(
                if (deletePhysicalFile) "تم حذف الملف والسجل" else "تم الحذف من السجل"
            )
        }
    }

    fun clearFailedHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearFailedAndCancelled()
            _toastEvents.tryEmit("تم تنظيف العناصر الفاشلة والملغاة")
        }
    }

    fun updateYtDlpEngine() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isUpdatingEngine = true, engineUpdateMessage = null)
            }
            val nightly = settings.value.useNightlyChannel
            engine.updateEngine(nightly).fold(
                onSuccess = { (version, message) ->
                    settingsRepo.setYtDlpVersion(version)
                    _uiState.update {
                        it.copy(
                            isUpdatingEngine = false,
                            engineUpdateMessage = message,
                            engineReady = true,
                            engineError = null
                        )
                    }
                    _toastEvents.tryEmit(message)
                },
                onFailure = { error ->
                    val err = "فشل التحديث: ${error.localizedMessage ?: "تحقق من الاتصال بالإنترنت"}"
                    _uiState.update {
                        it.copy(isUpdatingEngine = false, engineUpdateMessage = err)
                    }
                }
            )
        }
    }

    fun setDefaultQuality(quality: QualityPreset) {
        viewModelScope.launch {
            settingsRepo.setDefaultQuality(quality)
            _uiState.update { it.copy(selectedQuality = quality) }
        }
    }

    fun setMaxConcurrentDownloads(count: Int) {
        viewModelScope.launch { settingsRepo.setMaxConcurrentDownloads(count) }
    }

    fun setEmbedThumbnail(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setEmbedThumbnail(enabled) }
    }

    fun setUseNightlyChannel(nightly: Boolean) {
        viewModelScope.launch { settingsRepo.setUseNightlyChannel(nightly) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    }
}
