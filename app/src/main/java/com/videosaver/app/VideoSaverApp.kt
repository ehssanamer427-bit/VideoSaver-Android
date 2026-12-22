package com.videosaver.app

import android.app.Application
import com.videosaver.app.data.local.AppDatabase
import com.videosaver.app.data.local.SettingsRepository
import com.videosaver.app.engine.DownloadCoordinator
import com.videosaver.app.engine.YtDlpEngine

class VideoSaverApp : Application() {

    lateinit var database: AppDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var ytDlpEngine: YtDlpEngine
        private set
    lateinit var downloadCoordinator: DownloadCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        settingsRepository = SettingsRepository(this)
        ytDlpEngine = YtDlpEngine(this)
        downloadCoordinator = DownloadCoordinator(
            context = this,
            dao = database.downloadDao(),
            engine = ytDlpEngine,
            settingsRepository = settingsRepository
        )
    }
}
