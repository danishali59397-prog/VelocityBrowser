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
    val searchTemplate: String,
    val homeUrl: String
) {
    GOOGLE(
        id = "google",
        displayName = "Google",
        searchTemplate = "https://www.google.com/search?q=%s",
        homeUrl = "https://www.google.com"
    ),
    DUCKDUCKGO(
        id = "duckduckgo",
        displayName = "DuckDuckGo",
        searchTemplate = "https://duckduckgo.com/?q=%s",
        homeUrl = "https://duckduckgo.com"
    );

    fun buildQueryUrl(query: String): String {
        val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        return searchTemplate.format(encoded)
    }

    companion object {
        fun fromId(id: String?): SearchEngine =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GOOGLE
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
    val wifiOnlyDownloads: Boolean = false,
    val adBlockEnabled: Boolean = true,
    val popupBlockerEnabled: Boolean = true,
    val cosmeticFilteringEnabled: Boolean = true,
    val allowlistedSites: Set<String> = emptySet(),
    val filterListUrl: String = AdBlocker.DEFAULT_EASYLIST_URL,
    val httpsOnlyMode: Boolean = true,
    val forceDarkWebPages: Boolean = true,
    val desktopModeDefault: Boolean = false,
    val liteModeEnabled: Boolean = false,
    val backgroundAudioEnabled: Boolean = false,
    val dohProvider: DohProvider = DohProvider.OFF,
    val privacyMode: PrivacyMode = PrivacyMode.OFF,
    val privacyProfile: PrivacyServerProfile = PrivacyServerProfile.CLOUDFLARE,
    val customProxy: CustomProxyConfig = CustomProxyConfig(),
    val searchEngine: SearchEngine = SearchEngine.GOOGLE,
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
            SpeedDialItem("Google", "https://www.google.com", "G", 0xFF4FC3F7),
            SpeedDialItem("YouTube", "https://m.youtube.com", "YT", 0xFFFF4D6D),
            SpeedDialItem("GitHub", "https://github.com", "GH", 0xFF00E5FF),
            SpeedDialItem("Wikipedia", "https://en.m.wikipedia.org", "W", 0xFF90CAF9),
            SpeedDialItem("Archive", "https://archive.org", "IA", 0xFF4DD0E1),
            SpeedDialItem("DuckDuckGo", "https://duckduckgo.com", "DD", 0xFFFF9E80),
            SpeedDialItem("Reddit", "https://www.reddit.com", "R", 0xFFFF7043),
            SpeedDialItem("APKMirror", "https://www.apkmirror.com", "AP", 0xFF00E676)
        )
    }
}
