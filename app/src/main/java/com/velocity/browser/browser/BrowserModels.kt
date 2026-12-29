package com.velocity.browser.browser

import com.velocity.browser.adblock.DetectedMedia
import com.velocity.browser.downloader.DownloadRequest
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
    val findTotalMatches: Int = 0
) {
    val isHomePage: Boolean
        get() = url.isBlank() || url == "about:blank" || url == HOME_URL

    companion object {
        const val HOME_URL = "velocity://home"
    }
}

data class BrowserSettings(
    val defaultThreadCount: Int = DownloadRequest.DEFAULT_THREAD_COUNT,
    val maxConcurrentDownloads: Int = 3,
    val wifiOnlyDownloads: Boolean = false,
    val adBlockEnabled: Boolean = true,
    val popupBlockerEnabled: Boolean = true,
    val httpsOnlyMode: Boolean = true,
    val forceDarkWebPages: Boolean = true,
    val desktopModeDefault: Boolean = false,
    val searchEngine: SearchEngine = SearchEngine.GOOGLE
)

data class SpeedDialItem(
    val title: String,
    val url: String,
    val shortCode: String,
    val accentHex: Long
) {
    companion object {
        val DEFAULT_ITEMS = listOf(
            SpeedDialItem("Google", "https://www.google.com", "G", 0xFF4285F4),
            SpeedDialItem("YouTube", "https://m.youtube.com", "YT", 0xFFFF3D57),
            SpeedDialItem("GitHub", "https://github.com", "GH", 0xFF00E5FF),
            SpeedDialItem("Wikipedia", "https://en.m.wikipedia.org", "W", 0xFF90CAF9),
            SpeedDialItem("Archive", "https://archive.org", "IA", 0xFF80CBC4),
            SpeedDialItem("DuckDuckGo", "https://duckduckgo.com", "DD", 0xFFFF8A65),
            SpeedDialItem("Reddit", "https://www.reddit.com", "R", 0xFFFF7043),
            SpeedDialItem("APKMirror", "https://www.apkmirror.com", "AP", 0xFF00E676)
        )
    }
}
