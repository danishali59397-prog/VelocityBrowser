package com.velocity.browser.browser

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.velocity.browser.downloader.DohProvider
import com.velocity.browser.downloader.DownloadRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import androidx.datastore.preferences.core.emptyPreferences
import java.io.IOException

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
        val LITE_MODE = booleanPreferencesKey("lite_mode_enabled")
        val BG_AUDIO = booleanPreferencesKey("background_audio_enabled")
        val DOH_PROVIDER = stringPreferencesKey("doh_provider")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val UPDATE_API_URL = stringPreferencesKey("update_api_url")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val APP_LOCK_PIN_HASH = stringPreferencesKey("app_lock_pin_hash")
    }

    val settingsFlow: Flow<BrowserSettings> = context.velocityDataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else emit(emptyPreferences())
        }
        .map { prefs ->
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
            liteModeEnabled = prefs[Keys.LITE_MODE] ?: false,
            backgroundAudioEnabled = prefs[Keys.BG_AUDIO] ?: false,
            dohProvider = DohProvider.fromId(prefs[Keys.DOH_PROVIDER]),
            searchEngine = SearchEngine.fromId(prefs[Keys.SEARCH_ENGINE]),
            updateApiUrl = prefs[Keys.UPDATE_API_URL]?.takeIf { it.isNotBlank() }
                ?: AppUpdateManager.DEFAULT_RELEASE_API_URL,
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            appLockPinHash = prefs[Keys.APP_LOCK_PIN_HASH]
        )
    }

    suspend fun setDefaultThreadCount(threads: Int) {
        val clamped = threads.coerceIn(DownloadRequest.MIN_THREAD_COUNT, DownloadRequest.MAX_THREAD_COUNT)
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

    suspend fun setLiteModeEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.LITE_MODE] = enabled }
    }

    suspend fun setBackgroundAudioEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.BG_AUDIO] = enabled }
    }

    suspend fun setDohProvider(provider: DohProvider) {
        context.velocityDataStore.edit { it[Keys.DOH_PROVIDER] = provider.id }
    }

    suspend fun setSearchEngine(engine: SearchEngine) {
        context.velocityDataStore.edit { it[Keys.SEARCH_ENGINE] = engine.id }
    }

    suspend fun setUpdateApiUrl(url: String) {
        val clean = url.trim().ifBlank { AppUpdateManager.DEFAULT_RELEASE_API_URL }
        context.velocityDataStore.edit { it[Keys.UPDATE_API_URL] = clean }
    }

    suspend fun setAppLock(enabled: Boolean, pinHash: String? = null) {
        context.velocityDataStore.edit {
            it[Keys.APP_LOCK_ENABLED] = enabled
            if (pinHash != null) it[Keys.APP_LOCK_PIN_HASH] = pinHash
        }
    }
}
