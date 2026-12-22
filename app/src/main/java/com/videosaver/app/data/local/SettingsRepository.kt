package com.videosaver.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.videosaver.app.data.model.QualityPreset
import com.videosaver.app.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "videosaver_settings")

data class AppSettings(
    val defaultQuality: QualityPreset = QualityPreset.FHD_1080,
    val maxConcurrentDownloads: Int = 2,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val embedThumbnail: Boolean = true,
    val useNightlyChannel: Boolean = false,
    val ytDlpVersion: String = "غير معروف"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val EMBED_THUMBNAIL = booleanPreferencesKey("embed_thumbnail")
        val USE_NIGHTLY = booleanPreferencesKey("use_nightly")
        val YTDLP_VERSION = stringPreferencesKey("ytdlp_version")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            defaultQuality = QualityPreset.fromNameOrDefault(prefs[Keys.DEFAULT_QUALITY]),
            maxConcurrentDownloads = (prefs[Keys.MAX_CONCURRENT] ?: 2).coerceIn(1, 3),
            themeMode = ThemeMode.fromNameOrDefault(prefs[Keys.THEME_MODE]),
            embedThumbnail = prefs[Keys.EMBED_THUMBNAIL] ?: true,
            useNightlyChannel = prefs[Keys.USE_NIGHTLY] ?: false,
            ytDlpVersion = prefs[Keys.YTDLP_VERSION] ?: "مدمج (yt-dlp)"
        )
    }

    suspend fun setDefaultQuality(quality: QualityPreset) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_QUALITY] = quality.name }
    }

    suspend fun setMaxConcurrentDownloads(count: Int) {
        context.settingsDataStore.edit { it[Keys.MAX_CONCURRENT] = count.coerceIn(1, 3) }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setEmbedThumbnail(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.EMBED_THUMBNAIL] = enabled }
    }

    suspend fun setUseNightlyChannel(nightly: Boolean) {
        context.settingsDataStore.edit { it[Keys.USE_NIGHTLY] = nightly }
    }

    suspend fun setYtDlpVersion(version: String) {
        context.settingsDataStore.edit { it[Keys.YTDLP_VERSION] = version }
    }
}
