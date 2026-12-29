package com.velocity.browser.browser

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.adblock.DetectedMedia
import com.velocity.browser.data.BookmarkEntity
import com.velocity.browser.data.HistoryEntity
import com.velocity.browser.downloader.DownloadCoordinator
import com.velocity.browser.downloader.DownloadRequest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class BrowserController(
    context: Context,
    private val preferences: BrowserPreferences,
    private val repository: BrowserRepository,
    val adBlocker: AdBlocker,
    private val downloadCoordinator: DownloadCoordinator
) : ViewModel(), WebViewCallbacks {

    val webViewManager = WebViewManager(context.applicationContext, adBlocker, this)

    val settings: StateFlow<BrowserSettings> = preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, BrowserSettings())

    val bookmarks: StateFlow<List<BookmarkEntity>> = repository.bookmarks
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val history: StateFlow<List<HistoryEntity>> = repository.history
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val initialTab = BrowserTab()
    private val _tabs = MutableStateFlow(listOf(initialTab))
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow(initialTab.id)
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    private val _currentScreen = MutableStateFlow(AppScreen.BROWSER)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _isFindBarVisible = MutableStateFlow(false)
    val isFindBarVisible: StateFlow<Boolean> = _isFindBarVisible.asStateFlow()

    private val _isCurrentBookmarked = MutableStateFlow(false)
    val isCurrentBookmarked: StateFlow<Boolean> = _isCurrentBookmarked.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        viewModelScope.launch {
            settings.collect { s ->
                adBlocker.globalEnabled = s.adBlockEnabled
                adBlocker.popupBlockerEnabled = s.popupBlockerEnabled
                webViewManager.httpsOnlyMode = s.httpsOnlyMode
                webViewManager.defaultThreadCount = s.defaultThreadCount
                webViewManager.updateForceDarkAll(s.forceDarkWebPages)
            }
        }
    }

    fun activeTab(): BrowserTab {
        val currentId = _activeTabId.value
        return _tabs.value.firstOrNull { it.id == currentId } ?: _tabs.value.first()
    }

    fun navigateTo(screen: AppScreen) {
        _currentScreen.value = screen
    }

    fun openUrlOrSearch(rawInput: String, targetTabId: String = _activeTabId.value) {
        val resolved = resolveInputToUrl(rawInput, settings.value.searchEngine, settings.value.httpsOnlyMode)
        if (resolved.isBlank()) return
        updateTab(targetTabId) {
            it.copy(
                url = resolved,
                title = resolved,
                isLoading = true,
                progress = 10,
                isSecure = resolved.startsWith("https://"),
                detectedMedia = emptyList()
            )
        }
        webViewManager.loadUrl(targetTabId, resolved)
        _currentScreen.value = AppScreen.BROWSER
        refreshBookmarkState(resolved)
    }

    fun openNewTab(url: String = "", incognito: Boolean = false) {
        val resolvedUrl = if (url.isNotBlank()) {
            resolveInputToUrl(url, settings.value.searchEngine, settings.value.httpsOnlyMode)
        } else {
            ""
        }
        val tab = BrowserTab(
            url = resolvedUrl,
            title = if (resolvedUrl.isBlank()) {
                if (incognito) "Private Tab" else "New Tab"
            } else resolvedUrl,
            isIncognito = incognito,
            isDesktopMode = settings.value.desktopModeDefault,
            isSecure = resolvedUrl.startsWith("https://")
        )
        _tabs.update { it + tab }
        _activeTabId.value = tab.id
        _currentScreen.value = AppScreen.BROWSER
        _isFindBarVisible.value = false
        refreshBookmarkState(resolvedUrl)
    }

    fun selectTab(tabId: String) {
        if (_tabs.value.any { it.id == tabId }) {
            _activeTabId.value = tabId
            _currentScreen.value = AppScreen.BROWSER
            _isFindBarVisible.value = false
            refreshBookmarkState(activeTab().url)
        }
    }

    fun closeTab(tabId: String) {
        val list = _tabs.value
        if (list.size == 1) {
            // Reset last tab to clean home page
            webViewManager.destroyTab(tabId)
            val replacement = BrowserTab(isDesktopMode = settings.value.desktopModeDefault)
            _tabs.value = listOf(replacement)
            _activeTabId.value = replacement.id
            refreshBookmarkState("")
            return
        }
        val idx = list.indexOfFirst { it.id == tabId }
        if (idx == -1) return
        webViewManager.destroyTab(tabId)
        val remaining = list.filterNot { it.id == tabId }
        _tabs.value = remaining
        if (_activeTabId.value == tabId) {
            val nextIdx = (idx - 1).coerceAtLeast(0).coerceAtMost(remaining.lastIndex)
            _activeTabId.value = remaining[nextIdx].id
            refreshBookmarkState(remaining[nextIdx].url)
        }
    }

    fun closeAllIncognitoTabs() {
        val incognitoIds = _tabs.value.filter { it.isIncognito }.map { it.id }
        incognitoIds.forEach { closeTab(it) }
        if (incognitoIds.isNotEmpty()) {
            _messages.tryEmit("Private session cleared")
        }
    }

    fun goHome() {
        val tab = activeTab()
        webViewManager.stopLoading(tab.id)
        updateTab(tab.id) {
            it.copy(
                url = "",
                title = if (it.isIncognito) "Private Tab" else "New Tab",
                isLoading = false,
                progress = 0,
                isSecure = false,
                detectedMedia = emptyList()
            )
        }
        _isFindBarVisible.value = false
        _currentScreen.value = AppScreen.BROWSER
        refreshBookmarkState("")
    }

    fun goBack(): Boolean {
        if (_currentScreen.value != AppScreen.BROWSER) {
            _currentScreen.value = AppScreen.BROWSER
            return true
        }
        if (_isFindBarVisible.value) {
            closeFindInPage()
            return true
        }
        val tab = activeTab()
        if (!tab.isHomePage && webViewManager.goBack(tab.id)) {
            return true
        }
        if (!tab.isHomePage) {
            goHome()
            return true
        }
        return false
    }

    fun goForward() {
        webViewManager.goForward(activeTab().id)
    }

    fun reloadOrStop() {
        val tab = activeTab()
        if (tab.isHomePage) return
        if (tab.isLoading) {
            webViewManager.stopLoading(tab.id)
            updateTab(tab.id) { it.copy(isLoading = false) }
        } else {
            webViewManager.reload(tab.id)
        }
    }

    fun toggleDesktopModeForActiveTab() {
        val tab = activeTab()
        val next = !tab.isDesktopMode
        updateTab(tab.id) { it.copy(isDesktopMode = next) }
        webViewManager.setDesktopMode(tab.id, next, reload = !tab.isHomePage)
        _messages.tryEmit(if (next) "Desktop site enabled" else "Mobile site enabled")
    }

    fun toggleSiteAdBlock() {
        val tab = activeTab()
        val host = AdBlocker.extractHost(tab.url) ?: return
        val currentlyAllowed = adBlocker.isSiteAllowlisted(host)
        adBlocker.setSiteAllowlisted(host, !currentlyAllowed)
        if (!currentlyAllowed) {
            _messages.tryEmit("Shield paused for $host")
        } else {
            _messages.tryEmit("Shield enabled for $host")
        }
        if (!tab.isHomePage) {
            webViewManager.reload(tab.id)
        }
    }

    fun isCurrentSiteAdBlockAllowed(): Boolean = adBlocker.isSiteAllowlisted(activeTab().url)

    fun toggleBookmarkCurrent() {
        val tab = activeTab()
        if (tab.isHomePage) return
        viewModelScope.launch {
            val saved = repository.toggleBookmark(tab.title, tab.url)
            _isCurrentBookmarked.value = saved
            _messages.tryEmit(if (saved) "Bookmark saved" else "Bookmark removed")
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch {
            repository.deleteBookmark(id)
            refreshBookmarkState(activeTab().url)
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { repository.deleteHistoryItem(id) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            _messages.tryEmit("Browsing history cleared")
        }
    }

    fun openFindInPage() {
        _isFindBarVisible.value = true
    }

    fun closeFindInPage() {
        _isFindBarVisible.value = false
        webViewManager.clearFind(activeTab().id)
    }

    fun searchInPage(query: String) {
        webViewManager.findInPage(activeTab().id, query)
    }

    fun findNextMatch(forward: Boolean) {
        webViewManager.findNext(activeTab().id, forward)
    }

    fun downloadDetectedMedia(media: DetectedMedia) {
        val tab = activeTab()
        val cookies = webViewManager.getCookiesForTab(tab.id, media.url)
        val headers = linkedMapOf<String, String>()
        if (!cookies.isNullOrBlank()) headers["Cookie"] = cookies
        val ua = webViewManager.getUserAgentForTab(tab.id)
            ?: if (tab.isDesktopMode) WebViewManager.DESKTOP_USER_AGENT else WebViewManager.MOBILE_USER_AGENT
        headers["User-Agent"] = ua
        val ref = media.referer ?: tab.url.takeIf { it.startsWith("http") }
        if (!ref.isNullOrBlank()) headers["Referer"] = ref

        viewModelScope.launch {
            downloadCoordinator.enqueue(
                DownloadRequest(
                    url = media.url,
                    suggestedFileName = media.fileName,
                    mimeType = media.mimeType,
                    contentLengthHint = media.contentLength,
                    headers = headers,
                    threadCount = settings.value.defaultThreadCount
                )
            )
            _messages.tryEmit("Turbo Download started: ${media.fileName}")
        }
    }

    // Settings updates
    fun setDefaultThreadCount(threads: Int) = viewModelScope.launch { preferences.setDefaultThreadCount(threads) }
    fun setMaxConcurrentDownloads(limit: Int) = viewModelScope.launch { preferences.setMaxConcurrentDownloads(limit) }
    fun setWifiOnlyDownloads(enabled: Boolean) = viewModelScope.launch { preferences.setWifiOnlyDownloads(enabled) }
    fun setAdBlockEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setAdBlockEnabled(enabled) }
    fun setPopupBlockerEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setPopupBlockerEnabled(enabled) }
    fun setHttpsOnlyMode(enabled: Boolean) = viewModelScope.launch { preferences.setHttpsOnlyMode(enabled) }
    fun setForceDarkWebPages(enabled: Boolean) = viewModelScope.launch { preferences.setForceDarkWebPages(enabled) }
    fun setDesktopModeDefault(enabled: Boolean) = viewModelScope.launch { preferences.setDesktopModeDefault(enabled) }
    fun setSearchEngine(engine: SearchEngine) = viewModelScope.launch { preferences.setSearchEngine(engine) }

    // WebViewCallbacks
    override fun onPageStarted(tabId: String, url: String) {
        updateTab(tabId) {
            it.copy(
                url = url,
                isLoading = true,
                progress = 15,
                isSecure = url.startsWith("https://"),
                detectedMedia = emptyList()
            )
        }
        if (tabId == _activeTabId.value) refreshBookmarkState(url)
    }

    override fun onPageFinished(tabId: String, url: String, title: String, canBack: Boolean, canForward: Boolean) {
        val tab = _tabs.value.firstOrNull { it.id == tabId }
        updateTab(tabId) {
            it.copy(
                url = if (url == "about:blank") "" else url,
                title = title.ifBlank { url },
                isLoading = false,
                progress = 100,
                canGoBack = canBack,
                canGoForward = canForward,
                isSecure = url.startsWith("https://")
            )
        }
        if (tab != null && !tab.isIncognito && url.startsWith("http")) {
            viewModelScope.launch { repository.recordHistory(title, url) }
        }
        if (tabId == _activeTabId.value) refreshBookmarkState(url)
    }

    override fun onProgressChanged(tabId: String, progress: Int, canBack: Boolean, canForward: Boolean) {
        updateTab(tabId) {
            it.copy(
                progress = progress,
                isLoading = progress in 1..99,
                canGoBack = canBack,
                canGoForward = canForward
            )
        }
    }

    override fun onTitleChanged(tabId: String, title: String) {
        updateTab(tabId) { it.copy(title = title) }
    }

    override fun onAdBlocked(tabId: String) {
        updateTab(tabId) { it.copy(blockedCount = it.blockedCount + 1) }
    }

    override fun onMediaDetected(tabId: String, media: DetectedMedia) {
        updateTab(tabId) { tab ->
            if (tab.detectedMedia.any { it.url == media.url }) {
                tab
            } else {
                tab.copy(detectedMedia = (listOf(media) + tab.detectedMedia).take(40))
            }
        }
    }

    override fun onDownloadRequested(tabId: String, request: DownloadRequest) {
        viewModelScope.launch {
            downloadCoordinator.enqueue(request)
            _messages.tryEmit("Turbo Download queued: ${request.suggestedFileName ?: "file"}")
        }
    }

    override fun onOpenNewTab(url: String, incognito: Boolean) {
        openNewTab(url, incognito)
    }

    override fun onFindMatches(tabId: String, activeOrdinal: Int, count: Int) {
        updateTab(tabId) {
            it.copy(findActiveIndex = activeOrdinal, findTotalMatches = count)
        }
    }

    override fun onPopupBlockedMessage(tabId: String) {
        _messages.tryEmit("Popup blocked")
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _tabs.update { list ->
            list.map { if (it.id == tabId) transform(it) else it }
        }
    }

    private fun refreshBookmarkState(url: String) {
        viewModelScope.launch {
            _isCurrentBookmarked.value = repository.isBookmarked(url)
        }
    }

    override fun onCleared() {
        webViewManager.destroyAll()
        super.onCleared()
    }

    companion object {
        fun resolveInputToUrl(raw: String, engine: SearchEngine, httpsOnly: Boolean): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            if (trimmed.startsWith("https://", ignoreCase = true)) return trimmed
            if (trimmed.startsWith("http://", ignoreCase = true)) {
                return if (httpsOnly) "https://" + trimmed.substring(7) else trimmed
            }
            val looksLikeHost = !trimmed.contains(' ') &&
                (trimmed.contains('.') || trimmed.equals("localhost", ignoreCase = true))
            return if (looksLikeHost) {
                "https://$trimmed"
            } else {
                engine.buildQueryUrl(trimmed)
            }
        }
    }
}
