package com.velocity.browser.browser

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.downloader.DohProvider
import com.velocity.browser.downloader.DownloadRequest
import com.velocity.browser.privacy.CustomProxyConfig
import com.velocity.browser.privacy.PrivacyMode
import com.velocity.browser.privacy.PrivacyServerProfile
import com.velocity.browser.privacy.ProxyType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.velocityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "velocity_settings"
)

class BrowserPreferences(private val context: Context) {

    private object Keys {
        val DEFAULT_THREADS = intPreferencesKey("default_threads")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent_downloads")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        val SPEED_LIMIT_BPS = longPreferencesKey("download_speed_limit_bps")
        val CLIPBOARD_CATCHER = booleanPreferencesKey("clipboard_catcher_enabled")
        val TOOLBAR_AT_BOTTOM = booleanPreferencesKey("toolbar_at_bottom")
        val ADBLOCK = booleanPreferencesKey("adblock_enabled")
        val POPUP_BLOCKER = booleanPreferencesKey("popup_blocker_enabled")
        val COSMETIC_FILTER = booleanPreferencesKey("cosmetic_filtering_enabled")
        val ALLOWLISTED_SITES = stringSetPreferencesKey("allowlisted_sites")
        val CUSTOM_BLOCKED_DOMAINS = stringSetPreferencesKey("custom_blocked_domains")
        val FILTER_LIST_URL = stringPreferencesKey("filter_list_url")
        val HTTPS_ONLY = booleanPreferencesKey("https_only_mode")
        val GHOST_PRIVACY = booleanPreferencesKey("ghost_privacy_enabled")
        val ANTI_FINGERPRINT = booleanPreferencesKey("anti_fingerprint_enabled")
        val WEBRTC_BLOCK = booleanPreferencesKey("webrtc_block_enabled")
        val STRIP_TRACKING_PARAMS = booleanPreferencesKey("strip_tracking_params_enabled")
        val SCREEN_STEALTH = booleanPreferencesKey("screen_stealth_enabled")
        val AUTO_WIPE_ON_EXIT = booleanPreferencesKey("auto_wipe_on_exit")
        val NETWORK_SUGGESTIONS = booleanPreferencesKey("network_suggestions_enabled")
        val FORCE_DARK = booleanPreferencesKey("force_dark_web_pages")
        val DESKTOP_DEFAULT = booleanPreferencesKey("desktop_mode_default")
        val LITE_MODE = booleanPreferencesKey("lite_mode_enabled")
        val BG_AUDIO = booleanPreferencesKey("background_audio_enabled")
        val READER_THEME = stringPreferencesKey("reader_theme_id")
        val READER_FONT_SIZE = intPreferencesKey("reader_font_size_sp")
        val SPEED_DIAL_JSON = stringPreferencesKey("speed_dial_pins_json")
        val SITE_PREFS_JSON = stringPreferencesKey("per_site_prefs_json")
        val DOH_PROVIDER = stringPreferencesKey("doh_provider")
        val PRIVACY_MODE = stringPreferencesKey("privacy_mode")
        val PRIVACY_PROFILE = stringPreferencesKey("privacy_profile")
        val PROXY_TYPE = stringPreferencesKey("proxy_type")
        val PROXY_HOST = stringPreferencesKey("proxy_host")
        val PROXY_PORT = intPreferencesKey("proxy_port")
        val PROXY_USER = stringPreferencesKey("proxy_user")
        val PROXY_PASS = stringPreferencesKey("proxy_pass")
        val PROXY_BYPASS_DL = booleanPreferencesKey("proxy_bypass_downloads")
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
                wifiOnlyDownloads = prefs[Keys.WIFI_ONLY] ?: true,
                downloadSpeedLimitBps = (prefs[Keys.SPEED_LIMIT_BPS] ?: 0L).coerceAtLeast(0L),
                clipboardCatcherEnabled = prefs[Keys.CLIPBOARD_CATCHER] ?: true,
                toolbarAtBottom = prefs[Keys.TOOLBAR_AT_BOTTOM] ?: true,
                adBlockEnabled = prefs[Keys.ADBLOCK] ?: true,
                popupBlockerEnabled = prefs[Keys.POPUP_BLOCKER] ?: true,
                cosmeticFilteringEnabled = prefs[Keys.COSMETIC_FILTER] ?: true,
                allowlistedSites = prefs[Keys.ALLOWLISTED_SITES] ?: emptySet(),
                customBlockedDomains = prefs[Keys.CUSTOM_BLOCKED_DOMAINS] ?: emptySet(),
                filterListUrl = prefs[Keys.FILTER_LIST_URL]?.takeIf { it.isNotBlank() }
                    ?: AdBlocker.DEFAULT_EASYLIST_URL,
                httpsOnlyMode = prefs[Keys.HTTPS_ONLY] ?: true,
                ghostPrivacyEnabled = prefs[Keys.GHOST_PRIVACY] ?: true,
                antiFingerprintEnabled = prefs[Keys.ANTI_FINGERPRINT] ?: true,
                webrtcBlockEnabled = prefs[Keys.WEBRTC_BLOCK] ?: true,
                stripTrackingParamsEnabled = prefs[Keys.STRIP_TRACKING_PARAMS] ?: true,
                screenStealthEnabled = prefs[Keys.SCREEN_STEALTH] ?: false,
                autoWipeOnExit = prefs[Keys.AUTO_WIPE_ON_EXIT] ?: false,
                networkSuggestionsEnabled = prefs[Keys.NETWORK_SUGGESTIONS] ?: false,
                forceDarkWebPages = prefs[Keys.FORCE_DARK] ?: true,
                desktopModeDefault = prefs[Keys.DESKTOP_DEFAULT] ?: false,
                liteModeEnabled = prefs[Keys.LITE_MODE] ?: false,
                backgroundAudioEnabled = prefs[Keys.BG_AUDIO] ?: false,
                readerThemeId = prefs[Keys.READER_THEME] ?: ReaderTheme.OLED.id,
                readerFontSizeSp = (prefs[Keys.READER_FONT_SIZE] ?: 16).coerceIn(13, 28),
                speedDialPins = LocalBackupManager.parseSpeedDial(prefs[Keys.SPEED_DIAL_JSON]),
                sitePrefs = LocalBackupManager.parseSitePrefs(prefs[Keys.SITE_PREFS_JSON]),
                dohProvider = DohProvider.fromId(prefs[Keys.DOH_PROVIDER]),
                privacyMode = PrivacyMode.fromId(prefs[Keys.PRIVACY_MODE]),
                privacyProfile = PrivacyServerProfile.fromId(prefs[Keys.PRIVACY_PROFILE]),
                customProxy = CustomProxyConfig(
                    type = ProxyType.fromId(prefs[Keys.PROXY_TYPE]),
                    host = prefs[Keys.PROXY_HOST].orEmpty(),
                    port = (prefs[Keys.PROXY_PORT] ?: 1080).coerceIn(1, 65535),
                    username = prefs[Keys.PROXY_USER].orEmpty(),
                    password = prefs[Keys.PROXY_PASS].orEmpty(),
                    bypassForDownloads = prefs[Keys.PROXY_BYPASS_DL] ?: true
                ),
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

    suspend fun setDownloadSpeedLimitBps(bps: Long) {
        context.velocityDataStore.edit { it[Keys.SPEED_LIMIT_BPS] = bps.coerceAtLeast(0L) }
    }

    suspend fun setClipboardCatcherEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.CLIPBOARD_CATCHER] = enabled }
    }

    suspend fun setToolbarAtBottom(atBottom: Boolean) {
        context.velocityDataStore.edit { it[Keys.TOOLBAR_AT_BOTTOM] = atBottom }
    }

    suspend fun setAdBlockEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.ADBLOCK] = enabled }
    }

    suspend fun setPopupBlockerEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.POPUP_BLOCKER] = enabled }
    }

    suspend fun setCosmeticFilteringEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.COSMETIC_FILTER] = enabled }
    }

    suspend fun setAllowlistedSites(sites: Set<String>) {
        context.velocityDataStore.edit { it[Keys.ALLOWLISTED_SITES] = sites }
    }

    suspend fun setCustomBlockedDomains(domains: Set<String>) {
        context.velocityDataStore.edit { it[Keys.CUSTOM_BLOCKED_DOMAINS] = domains }
    }

    suspend fun setFilterListUrl(url: String) {
        context.velocityDataStore.edit { it[Keys.FILTER_LIST_URL] = url.trim().ifBlank { AdBlocker.DEFAULT_EASYLIST_URL } }
    }

    suspend fun setHttpsOnlyMode(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.HTTPS_ONLY] = enabled }
    }

    suspend fun setGhostPrivacyEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.GHOST_PRIVACY] = enabled }
    }

    suspend fun setAntiFingerprintEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.ANTI_FINGERPRINT] = enabled }
    }

    suspend fun setWebrtcBlockEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.WEBRTC_BLOCK] = enabled }
    }

    suspend fun setStripTrackingParamsEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.STRIP_TRACKING_PARAMS] = enabled }
    }

    suspend fun setScreenStealthEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.SCREEN_STEALTH] = enabled }
    }

    suspend fun setAutoWipeOnExit(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.AUTO_WIPE_ON_EXIT] = enabled }
    }

    suspend fun setNetworkSuggestionsEnabled(enabled: Boolean) {
        context.velocityDataStore.edit { it[Keys.NETWORK_SUGGESTIONS] = enabled }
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

    suspend fun setReaderPrefs(themeId: String, fontSizeSp: Int) {
        context.velocityDataStore.edit {
            it[Keys.READER_THEME] = themeId
            it[Keys.READER_FONT_SIZE] = fontSizeSp.coerceIn(13, 28)
        }
    }

    suspend fun setSpeedDialPins(items: List<SpeedDialItem>) {
        context.velocityDataStore.edit { it[Keys.SPEED_DIAL_JSON] = LocalBackupManager.serializeSpeedDial(items) }
    }

    suspend fun setSitePrefs(prefs: Map<String, PerSitePreference>) {
        context.velocityDataStore.edit { it[Keys.SITE_PREFS_JSON] = LocalBackupManager.serializeSitePrefs(prefs) }
    }

    suspend fun setDohProvider(provider: DohProvider) {
        context.velocityDataStore.edit { it[Keys.DOH_PROVIDER] = provider.id }
    }

    suspend fun setPrivacyMode(mode: PrivacyMode) {
        context.velocityDataStore.edit { it[Keys.PRIVACY_MODE] = mode.id }
    }

    suspend fun setPrivacyProfile(profile: PrivacyServerProfile) {
        context.velocityDataStore.edit {
            it[Keys.PRIVACY_PROFILE] = profile.id
            it[Keys.DOH_PROVIDER] = DohProvider.fromProfile(profile).id
        }
    }

    suspend fun setCustomProxy(config: CustomProxyConfig) {
        context.velocityDataStore.edit {
            it[Keys.PROXY_TYPE] = config.type.id
            it[Keys.PROXY_HOST] = config.host.trim()
            it[Keys.PROXY_PORT] = config.port.coerceIn(1, 65535)
            it[Keys.PROXY_USER] = config.username
            it[Keys.PROXY_PASS] = config.password
            it[Keys.PROXY_BYPASS_DL] = config.bypassForDownloads
        }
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

    suspend fun applyRestoredSettings(s: BrowserSettings, allowlist: Set<String>, customBlocked: Set<String>, pins: List<SpeedDialItem>, sitePrefs: Map<String, PerSitePreference>) {
        context.velocityDataStore.edit {
            it[Keys.DEFAULT_THREADS] = s.defaultThreadCount
            it[Keys.MAX_CONCURRENT] = s.maxConcurrentDownloads
            it[Keys.WIFI_ONLY] = s.wifiOnlyDownloads
            it[Keys.SPEED_LIMIT_BPS] = s.downloadSpeedLimitBps
            it[Keys.CLIPBOARD_CATCHER] = s.clipboardCatcherEnabled
            it[Keys.TOOLBAR_AT_BOTTOM] = s.toolbarAtBottom
            it[Keys.ADBLOCK] = s.adBlockEnabled
            it[Keys.POPUP_BLOCKER] = s.popupBlockerEnabled
            it[Keys.COSMETIC_FILTER] = s.cosmeticFilteringEnabled
            it[Keys.ALLOWLISTED_SITES] = allowlist
            it[Keys.CUSTOM_BLOCKED_DOMAINS] = customBlocked
            it[Keys.FILTER_LIST_URL] = s.filterListUrl
            it[Keys.HTTPS_ONLY] = s.httpsOnlyMode
            it[Keys.GHOST_PRIVACY] = s.ghostPrivacyEnabled
            it[Keys.ANTI_FINGERPRINT] = s.antiFingerprintEnabled
            it[Keys.WEBRTC_BLOCK] = s.webrtcBlockEnabled
            it[Keys.STRIP_TRACKING_PARAMS] = s.stripTrackingParamsEnabled
            it[Keys.SCREEN_STEALTH] = s.screenStealthEnabled
            it[Keys.AUTO_WIPE_ON_EXIT] = s.autoWipeOnExit
            it[Keys.NETWORK_SUGGESTIONS] = s.networkSuggestionsEnabled
            it[Keys.FORCE_DARK] = s.forceDarkWebPages
            it[Keys.DESKTOP_DEFAULT] = s.desktopModeDefault
            it[Keys.LITE_MODE] = s.liteModeEnabled
            it[Keys.BG_AUDIO] = s.backgroundAudioEnabled
            it[Keys.DOH_PROVIDER] = s.dohProvider.id
            it[Keys.PRIVACY_MODE] = s.privacyMode.id
            it[Keys.PRIVACY_PROFILE] = s.privacyProfile.id
            it[Keys.SEARCH_ENGINE] = s.searchEngine.id
            it[Keys.UPDATE_API_URL] = s.updateApiUrl
            it[Keys.SPEED_DIAL_JSON] = LocalBackupManager.serializeSpeedDial(pins)
            it[Keys.SITE_PREFS_JSON] = LocalBackupManager.serializeSitePrefs(sitePrefs)
        }
    }
}
