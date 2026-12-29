package com.velocity.browser.browser

import androidx.compose.runtime.Immutable
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.adblock.DetectedMedia
import com.velocity.browser.downloader.DohProvider
import com.velocity.browser.downloader.DownloadRequest
import com.velocity.browser.privacy.CustomProxyConfig
import com.velocity.browser.privacy.PrivacyMode
import com.velocity.browser.privacy.PrivacyServerProfile
import java.util.UUID

enum class SearchEngine(
    val id: String,
    val displayName: String,
    val shortBadge: String,
    val searchTemplate: String,
    val homeUrl: String,
    val isPrivate: Boolean = true
) {
    DUCKDUCKGO(
        id = "duckduckgo",
        displayName = "DuckDuckGo",
        shortBadge = "DDG",
        searchTemplate = "https://duckduckgo.com/?q=%s",
        homeUrl = "https://duckduckgo.com"
    ),
    STARTPAGE(
        id = "startpage",
        displayName = "Startpage",
        shortBadge = "SP",
        searchTemplate = "https://www.startpage.com/sp/search?query=%s",
        homeUrl = "https://www.startpage.com"
    ),
    BRAVE(
        id = "brave",
        displayName = "Brave Search",
        shortBadge = "BRV",
        searchTemplate = "https://search.brave.com/search?q=%s",
        homeUrl = "https://search.brave.com"
    ),
    GOOGLE(
        id = "google",
        displayName = "Google (Opt-In)",
        shortBadge = "G",
        searchTemplate = "https://www.google.com/search?q=%s",
        homeUrl = "https://www.google.com",
        isPrivate = false
    );

    fun buildQueryUrl(query: String): String {
        val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        return searchTemplate.format(encoded)
    }

    companion object {
        fun fromId(id: String?): SearchEngine =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: DUCKDUCKGO
    }
}

enum class AppScreen {
    BROWSER,
    TABS,
    DOWNLOADS,
    HISTORY_BOOKMARKS,
    SETTINGS
}

@Immutable
data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val url: String = "",
    val title: String = "New Tab",
    val isIncognito: Boolean = false,
    val isDesktopMode: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isSecure: Boolean = false,
    val blockedCount: Int = 0,
    val strippedParamsCount: Int = 0,
    val detectedMedia: List<DetectedMedia> = emptyList(),
    val findActiveIndex: Int = 0,
    val findTotalMatches: Int = 0,
    val scrollY: Int = 0,
    val isHibernated: Boolean = false,
    val lastActiveAt: Long = System.currentTimeMillis()
) {
    val isHomePage: Boolean
        get() = url.isBlank() || url == "about:blank" || url == HOME_URL

    companion object {
        const val HOME_URL = "velocity://home"
    }
}

@Immutable
data class BrowserSettings(
    val defaultThreadCount: Int = DownloadRequest.DEFAULT_THREAD_COUNT,
    val maxConcurrentDownloads: Int = 3,
    val wifiOnlyDownloads: Boolean = true,
    val downloadSpeedLimitBps: Long = 0L,
    val clipboardCatcherEnabled: Boolean = true,
    val toolbarAtBottom: Boolean = true,
    val adBlockEnabled: Boolean = true,
    val popupBlockerEnabled: Boolean = true,
    val cosmeticFilteringEnabled: Boolean = true,
    val allowlistedSites: Set<String> = emptySet(),
    val customBlockedDomains: Set<String> = emptySet(),
    val filterListUrl: String = AdBlocker.DEFAULT_EASYLIST_URL,
    val httpsOnlyMode: Boolean = true,
    val ghostPrivacyEnabled: Boolean = true,
    val antiFingerprintEnabled: Boolean = true,
    val webrtcBlockEnabled: Boolean = true,
    val stripTrackingParamsEnabled: Boolean = true,
    val screenStealthEnabled: Boolean = false,
    val autoSortDownloads: Boolean = true,
    val tabSuspensionMinutes: Int = 15,
    val autoWipeOnExit: Boolean = false,
    val networkSuggestionsEnabled: Boolean = false,
    val forceDarkWebPages: Boolean = true,
    val desktopModeDefault: Boolean = false,
    val liteModeEnabled: Boolean = false,
    val backgroundAudioEnabled: Boolean = false,
    val readerThemeId: String = ReaderTheme.OLED.id,
    val readerFontSizeSp: Int = 16,
    val speedDialPins: List<SpeedDialItem> = SpeedDialItem.DEFAULT_ITEMS,
    val sitePrefs: Map<String, PerSitePreference> = emptyMap(),
    val dohProvider: DohProvider = DohProvider.QUAD9,
    val privacyMode: PrivacyMode = PrivacyMode.OFF,
    val privacyProfile: PrivacyServerProfile = PrivacyServerProfile.QUAD9,
    val customProxy: CustomProxyConfig = CustomProxyConfig(),
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    val updateApiUrl: String = AppUpdateManager.DEFAULT_RELEASE_API_URL,
    val appLockEnabled: Boolean = false,
    val appLockPinHash: String? = null
)

@Immutable
data class SpeedDialItem(
    val title: String,
    val url: String,
    val shortCode: String,
    val accentHex: Long
) {
    companion object {
        val DEFAULT_ITEMS = listOf(
            SpeedDialItem("DuckDuckGo", "https://duckduckgo.com", "DD", 0xFFFF9E80),
            SpeedDialItem("Brave", "https://search.brave.com", "BR", 0xFFFF7043),
            SpeedDialItem("Startpage", "https://www.startpage.com", "SP", 0xFF7C4DFF),
            SpeedDialItem("GitHub", "https://github.com", "GH", 0xFF00E5FF),
            SpeedDialItem("Wikipedia", "https://en.m.wikipedia.org", "W", 0xFF90CAF9),
            SpeedDialItem("Archive", "https://archive.org", "IA", 0xFF4DD0E1),
            SpeedDialItem("Reddit", "https://www.reddit.com", "R", 0xFFFF8A65),
            SpeedDialItem("APKMirror", "https://www.apkmirror.com", "AP", 0xFF00E676)
        )
    }
}
