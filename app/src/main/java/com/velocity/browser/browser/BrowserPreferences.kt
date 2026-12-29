package com.velocity.browser.browser

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.velocity.browser.downloader.DownloadRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.velocityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "velocity_settings"
)

class BrowserPreferences(private val context: Context) {

    private object Keys {
        val DEFAULT_THREADS = intPreferencesKey("default_threads")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent_downloads")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        val ADBLOCK = booleanPreferencesKey("adblock_enabled")
        val POPUP_BLOCKER = booleanPreferencesKey("popup_blocker_enabled")
        val HTTPS_ONLY = booleanPreferencesKey("https_only_mode")
        val FORCE_DARK = booleanPreferencesKey("force_dark_web_pages")
        val DESKTOP_DEFAULT = booleanPreferencesKey("desktop_mode_default")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
    }

    val settingsFlow: Flow<BrowserSettings> = context.velocityDataStore.data.map { prefs ->
        BrowserSettings(
            defaultThreadCount = (prefs[Keys.DEFAULT_THREADS] ?: DownloadRequest.DEFAULT_THREAD_COUNT)
                .coerceIn(DownloadRequest.MIN_THREAD_COUNT, DownloadRequest.MAX_THREAD_COUNT),
            maxConcurrentDownloads = (prefs[Keys.MAX_CONCURRENT] ?: 3).coerceIn(1, 6),
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY] ?: false,
            adBlockEnabled = prefs[Keys.ADBLOCK] ?: true,
            popupBlockerEnabled = prefs[Keys.POPUP_BLOCKER] ?: true,
            httpsOnlyMode = prefs[Keys.HTTPS_ONLY] ?: true,
            forceDarkWebPages = prefs[Keys.FORCE_DARK] ?: true,
            desktopModeDefault = prefs[Keys.DESKTOP_DEFAULT] ?: false,
            searchEngine = SearchEngine.fromId(prefs[Keys.SEARCH_ENGINE])
        )
    }

    suspend fun setDefaultThreadCount(threads: Int) {
        val clamped = threads.coerceIn(
            DownloadRequest.MIN_THREAD_COUNT,
            DownloadRequest.MAX_THREAD_COUNT
        )
        context.velocityDataStore.edit { it[Keys.DEFAULT_THREADS] = clamped }
    }

    suspend fun setMaxConcurrentDownloads(limit: Int) {
        context.velocityDataStore.edit { it[Keys.MAX_CONCURRENT] = limit.coerceIn(1, 6) }
    }

    suspend fun setWifiOnlyDownloads(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setAdBlockEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.ADBLOCK] = enabled }
    }

    suspend fun setPopupBlockerEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.POPUP_BLOCKER] = enabled }
    }

    suspend fun setHttpsOnlyMode(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.HTTPS_ONLY] = enabled }
    }

    suspend fun setForceDarkWebPages(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.FORCE_DARK] = enabled }
    }

    suspend fun setDesktopModeDefault(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.DESKTOP_DEFAULT] = enabled }
    }

    suspend fun setSearchEngine(engine: SearchEngine) {
        context.velocityDataStore.edit { it[Keys.SEARCH_ENGINE] = engine.id }
    }
}
