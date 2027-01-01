package com.videosaver.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.videosaver.app.data.model.DownloadStatus
import com.videosaver.app.ui.screens.BrowserScreen
import com.videosaver.app.ui.screens.HistoryScreen
import com.videosaver.app.ui.screens.HomeScreen
import com.videosaver.app.ui.screens.QueueScreen
import com.videosaver.app.ui.screens.SettingsScreen
import com.videosaver.app.ui.theme.VideoSaverTheme
import com.videosaver.app.viewmodel.MainViewModel

private data class NavDestination(
    val label: String,
    val icon: ImageVector
)

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* Permissions are optional for MediaStore API 29+; handled gracefully */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNeededPermissions()
        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            VideoSaverTheme(themeMode = settings.themeMode) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    VideoSaverRootApp(viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                viewModel.onSharedTextReceived(sharedText)
            }
        }
    }

    private fun requestNeededPermissions() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                permissions.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                permissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        if (permissions.isNotEmpty()) {
            permissionLauncher.launch(permissions.toTypedArray())
        }
    }
}

@Composable
private fun VideoSaverRootApp(viewModel: MainViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val historyDownloads by viewModel.historyDownloads.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var pendingBrowserUrl by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val destinations = remember {
        listOf(
            NavDestination("الرئيسية", Icons.Rounded.Download),
            NavDestination("المتصفح", Icons.Rounded.Language),
            NavDestination("التحميلات", Icons.Rounded.Downloading),
            NavDestination("المكتبة", Icons.Rounded.Folder),
            NavDestination("الإعدادات", Icons.Rounded.Settings)
        )
    }

    val recentFailedDownloads = remember(historyDownloads) {
        historyDownloads
            .filter { it.downloadStatus == DownloadStatus.FAILED }
            .take(5)
    }

    fun openUrlInBrowser(url: String?) {
        if (!url.isNullOrBlank()) {
            pendingBrowserUrl = url
        }
        selectedTab = 1
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar {
                destinations.forEachIndexed { index, dest ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = {
                            if (index == 2 && activeDownloads.isNotEmpty()) {
                                BadgedBox(
                                    badge = {
                                        Badge { Text(activeDownloads.size.toString()) }
                                    }
                                ) {
                                    Icon(dest.icon, contentDescription = dest.label)
                                }
                            } else {
                                Icon(dest.icon, contentDescription = dest.label)
                            }
                        },
                        label = { Text(dest.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> HomeScreen(
                urlInput = uiState.urlInput,
                isBatchMode = uiState.isBatchMode,
                selectedQuality = uiState.selectedQuality,
                selectedFormatId = uiState.selectedFormatId,
                preview = uiState.preview,
                isAnalyzing = uiState.isAnalyzing,
                analyzeError = uiState.analyzeError,
                engineReady = uiState.engineReady,
                engineError = uiState.engineError,
                isUpdatingEngine = uiState.isUpdatingEngine,
                activeDownloadCount = activeDownloads.size,
                onUrlChange = viewModel::onUrlInputChange,
                onBatchModeChange = viewModel::onBatchModeChange,
                onQualitySelect = viewModel::onQualitySelected,
                onFormatSelect = viewModel::onFormatSelected,
                onAnalyzeClick = viewModel::analyzeCurrentUrl,
                onQuickDownloadClick = {
                    viewModel.startQuickDownload()
                    selectedTab = 2
                },
                onDownloadPreviewClick = {
                    viewModel.startPreviewDownload()
                    selectedTab = 2
                },
                onTogglePlaylistItem = viewModel::togglePlaylistEntry,
                onSelectAllPlaylist = viewModel::selectAllPlaylistEntries,
                onClearPreview = viewModel::clearPreview,
                onRetryEngineInit = viewModel::initializeEngine,
                onOpenQueueTab = { selectedTab = 2 },
                onOpenInBrowser = { url -> openUrlInBrowser(url) },
                modifier = Modifier.padding(innerPadding)
            )

            1 -> BrowserScreen(
                initialUrl = pendingBrowserUrl,
                selectedQuality = uiState.selectedQuality,
                onConsumeInitialUrl = { pendingBrowserUrl = null },
                onQualitySelect = viewModel::onQualitySelected,
                onDownloadSniffed = { sniffed, quality ->
                    viewModel.downloadSniffedMedia(
                        mediaUrl = sniffed.mediaUrl,
                        title = sniffed.pageTitle,
                        referer = sniffed.pageUrl,
                        cookie = sniffed.cookie,
                        userAgent = sniffed.userAgent,
                        quality = quality
                    )
                    selectedTab = 2
                },
                onDownloadCurrentPage = { pageUrl, pageTitle, cookie, quality ->
                    viewModel.downloadBrowserPage(
                        pageUrl = pageUrl,
                        pageTitle = pageTitle,
                        cookie = cookie,
                        quality = quality
                    )
                    selectedTab = 2
                },
                modifier = Modifier.padding(innerPadding)
            )

            2 -> QueueScreen(
                activeDownloads = activeDownloads,
                recentFailedDownloads = recentFailedDownloads,
                onCancelDownload = viewModel::cancelDownload,
                onRetryDownload = viewModel::retryDownload,
                onOpenInBrowser = { url -> openUrlInBrowser(url) },
                onClearFailed = viewModel::clearFailedHistory,
                onUpdateEngine = {
                    viewModel.updateYtDlpEngine()
                    selectedTab = 4
                },
                onGoToHome = { selectedTab = 0 },
                modifier = Modifier.padding(innerPadding)
            )

            3 -> HistoryScreen(
                historyItems = historyDownloads,
                onPlayItem = viewModel::playItem,
                onShareItem = viewModel::shareItem,
                onRetryItem = { item ->
                    viewModel.retryDownload(item)
                    selectedTab = 2
                },
                onDeleteItem = viewModel::deleteItem,
                onClearFailed = viewModel::clearFailedHistory,
                modifier = Modifier.padding(innerPadding)
            )

            4 -> SettingsScreen(
                settings = settings,
                isUpdatingEngine = uiState.isUpdatingEngine,
                engineUpdateMessage = uiState.engineUpdateMessage,
                onUpdateEngineClick = viewModel::updateYtDlpEngine,
                onDefaultQualityChange = viewModel::setDefaultQuality,
                onMaxConcurrentChange = viewModel::setMaxConcurrentDownloads,
                onEmbedThumbnailChange = viewModel::setEmbedThumbnail,
                onNightlyChannelChange = viewModel::setUseNightlyChannel,
                onThemeModeChange = viewModel::setThemeMode,
                modifier = Modifier.padding(innerPadding)
            )
        }
    }
}
