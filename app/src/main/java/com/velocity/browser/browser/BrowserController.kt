package com.velocity.browser.browser

import android.content.Context
import android.content.Intent
import android.view.View
import android.webkit.WebChromeClient
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.velocity.browser.BuildConfig
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.adblock.DetectedMedia
import com.velocity.browser.adblock.MediaSniffer
import com.velocity.browser.data.BookmarkEntity
import com.velocity.browser.data.HistoryEntity
import com.velocity.browser.data.OfflinePageEntity
import java.io.File
import com.velocity.browser.downloader.DohProvider
import com.velocity.browser.downloader.DownloadCoordinator
import com.velocity.browser.downloader.DownloadRequest
import com.velocity.browser.downloader.HttpClientProvider
import com.velocity.browser.media.BackgroundAudioService
import com.velocity.browser.media.HlsDownloader
import com.velocity.browser.media.HlsPlaylistResult
import com.velocity.browser.media.HlsVariant
import com.velocity.browser.privacy.CustomProxyConfig
import com.velocity.browser.privacy.PrivacyMode
import com.velocity.browser.privacy.PrivacyProxyManager
import com.velocity.browser.privacy.PrivacyScoreCalculator
import com.velocity.browser.privacy.PrivacyScoreReport
import com.velocity.browser.privacy.PrivacyServerProfile
import com.velocity.browser.privacy.PrivacyTelemetry
import com.velocity.browser.privacy.PrivacyVpnService
import com.velocity.browser.privacy.UrlSanitizer
import com.velocity.browser.privacy.VpnConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

data class FullscreenVideoState(
    val view: View,
    val callback: WebChromeClient.CustomViewCallback
)

data class HlsPickerState(
    val sourceMedia: DetectedMedia,
    val variants: List<HlsVariant>,
    val isLoading: Boolean = false,
    val error: String? = null
)

class BrowserController(
    context: Context,
    private val preferences: BrowserPreferences,
    private val repository: BrowserRepository,
    val adBlocker: AdBlocker,
    private val downloadCoordinator: DownloadCoordinator,
    private val hlsDownloader: HlsDownloader = HlsDownloader()
) : ViewModel(), WebViewCallbacks {

    private val appContext = context.applicationContext
    private val wipeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val webViewManager = WebViewManager(appContext, adBlocker, this)

    val settings: StateFlow<BrowserSettings> = preferences.settingsFlow
        .catch { emit(BrowserSettings()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, BrowserSettings())

    val bookmarks: StateFlow<List<BookmarkEntity>> = repository.bookmarks
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val history: StateFlow<List<HistoryEntity>> = repository.history
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val offlinePages: StateFlow<List<OfflinePageEntity>> = repository.offlinePages
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _readerArticle = MutableStateFlow<ReaderArticle?>(null)
    val readerArticle: StateFlow<ReaderArticle?> = _readerArticle.asStateFlow()

    private val _isExtractingReader = MutableStateFlow(false)
    val isExtractingReader: StateFlow<Boolean> = _isExtractingReader.asStateFlow()

    private val _clipboardCandidate = MutableStateFlow<DetectedMedia?>(null)
    val clipboardCandidate: StateFlow<DetectedMedia?> = _clipboardCandidate.asStateFlow()
    private var lastClipboardSeenUrl: String? = null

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

    private val _fullscreenVideo = MutableStateFlow<FullscreenVideoState?>(null)
    val fullscreenVideo: StateFlow<FullscreenVideoState?> = _fullscreenVideo.asStateFlow()

    private val _hlsPicker = MutableStateFlow<HlsPickerState?>(null)
    val hlsPicker: StateFlow<HlsPickerState?> = _hlsPicker.asStateFlow()

    private val _availableUpdate = MutableStateFlow<UpdateInfo?>(null)
    val availableUpdate: StateFlow<UpdateInfo?> = _availableUpdate.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _isSessionUnlocked = MutableStateFlow(false)
    val isSessionUnlocked: StateFlow<Boolean> = _isSessionUnlocked.asStateFlow()

    private val _pendingProtectedScreen = MutableStateFlow<AppScreen?>(null)
    val pendingProtectedScreen: StateFlow<AppScreen?> = _pendingProtectedScreen.asStateFlow()

    private val _pendingProtectedIncognito = MutableStateFlow(false)
    val pendingProtectedIncognito: StateFlow<Boolean> = _pendingProtectedIncognito.asStateFlow()

    private val _privacyTelemetry = MutableStateFlow(PrivacyTelemetry())
    val privacyTelemetry: StateFlow<PrivacyTelemetry> = _privacyTelemetry.asStateFlow()

    private val _totalAdsBlocked = MutableStateFlow(0L)
    val totalAdsBlocked: StateFlow<Long> = _totalAdsBlocked.asStateFlow()

    private val _trackersStrippedTotal = MutableStateFlow(0L)
    val trackersStrippedTotal: StateFlow<Long> = _trackersStrippedTotal.asStateFlow()

    val privacyScore: StateFlow<PrivacyScoreReport> = combine(
        settings,
        _privacyTelemetry
    ) { s, t ->
        PrivacyScoreCalculator.evaluate(s, t.state == VpnConnectionState.CONNECTED)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        PrivacyScoreCalculator.evaluate(BrowserSettings(), isVpnOrProxyConnected = false)
    )

    private val _isTestingLatency = MutableStateFlow(false)
    val isTestingLatency: StateFlow<Boolean> = _isTestingLatency.asStateFlow()

    private val _isUpdatingFilters = MutableStateFlow(false)
    val isUpdatingFilters: StateFlow<Boolean> = _isUpdatingFilters.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var bgAudioServiceRunning = false

    init {
        restoreSessionTabs()
        viewModelScope.launch {
            PrivacyVpnService.telemetry.collect { vpn ->
                val s = settings.value
                val stripped = _trackersStrippedTotal.value
                if (s.privacyMode == PrivacyMode.CUSTOM_PROXY && s.customProxy.isValid) {
                    _privacyTelemetry.update {
                        it.copy(
                            state = VpnConnectionState.CONNECTED,
                            mode = PrivacyMode.CUSTOM_PROXY,
                            activeProfile = s.privacyProfile,
                            dnsQueriesHandled = vpn.dnsQueriesHandled,
                            dnsAdsBlocked = vpn.dnsAdsBlocked,
                            trackersStrippedCount = stripped
                        )
                    }
                } else {
                    _privacyTelemetry.value = vpn.copy(
                        activeProfile = s.privacyProfile,
                        trackersStrippedCount = stripped
                    )
                }
                refreshBlockedTotals()
            }
        }
        viewModelScope.launch {
            settings.collect { s ->
                adBlocker.globalEnabled = s.adBlockEnabled
                adBlocker.popupBlockerEnabled = s.popupBlockerEnabled
                adBlocker.cosmeticFilteringEnabled = s.cosmeticFilteringEnabled
                if (s.allowlistedSites.isNotEmpty() || adBlocker.getAllowlistedSites().isNotEmpty()) {
                    adBlocker.setAllowlistedSites(s.allowlistedSites)
                }
                if (s.customBlockedDomains.isNotEmpty() || adBlocker.getCustomBlockedDomains().isNotEmpty()) {
                    adBlocker.setCustomBlockedDomains(s.customBlockedDomains)
                }
                webViewManager.updateSitePrefs(s.sitePrefs)
                downloadCoordinator.exporter.autoSortEnabled = s.autoSortDownloads
                webViewManager.httpsOnlyMode = s.httpsOnlyMode
                webViewManager.defaultThreadCount = s.defaultThreadCount
                webViewManager.updateGhostPrivacyAll(
                    ghostEnabled = s.ghostPrivacyEnabled,
                    antiFingerprint = s.antiFingerprintEnabled,
                    webrtcBlock = s.webrtcBlockEnabled,
                    stripParams = s.stripTrackingParamsEnabled
                )
                webViewManager.updateForceDarkAll(s.forceDarkWebPages)
                webViewManager.updateLiteModeAll(s.liteModeEnabled)
                webViewManager.updateBackgroundAudioAll(s.backgroundAudioEnabled)
                runCatching {
                    PrivacyProxyManager.syncNetworkRouting(
                        mode = s.privacyMode,
                        profile = s.privacyProfile,
                        customProxy = s.customProxy,
                        fallbackDoh = s.dohProvider
                    )
                }
                if (s.privacyMode == PrivacyMode.CUSTOM_PROXY && s.customProxy.isValid) {
                    _privacyTelemetry.update {
                        it.copy(
                            state = VpnConnectionState.CONNECTED,
                            mode = PrivacyMode.CUSTOM_PROXY,
                            activeProfile = s.privacyProfile,
                            errorMessage = null
                        )
                    }
                }

                if (s.backgroundAudioEnabled && !bgAudioServiceRunning) {
                    bgAudioServiceRunning = true
                    BackgroundAudioService.start(appContext, activeTab().title)
                } else if (!s.backgroundAudioEnabled && bgAudioServiceRunning) {
                    bgAudioServiceRunning = false
                    BackgroundAudioService.stop(appContext)
                }
            }
        }
        // Delay startup update check until splash & first frame settle
        viewModelScope.launch {
            delay(1500L)
            checkForUpdates(silentIfUpToDate = true)
        }
        // RAM-Saver Tab Suspension: freeze inactive background tabs past idle timeout
        viewModelScope.launch {
            while (true) {
                delay(60_000L)
                val idleMinutes = settings.value.tabSuspensionMinutes
                if (idleMinutes <= 0) continue
                val cutoff = System.currentTimeMillis() - (idleMinutes * 60_000L)
                val activeId = _activeTabId.value
                _tabs.value.forEach { tab ->
                    if (tab.id != activeId && !tab.isHomePage && !tab.isHibernated && tab.lastActiveAt < cutoff) {
                        webViewManager.hibernateTab(tab.id)
                    }
                }
            }
        }
    }

    private fun refreshBlockedTotals() {
        _totalAdsBlocked.value =
            adBlocker.blockedRequestsCount.get() +
                adBlocker.blockedPopupsCount.get() +
                adBlocker.blockedDnsCount.get()
    }

    private fun restoreSessionTabs() {
        viewModelScope.launch {
            runCatching {
                val saved = repository.loadSavedTabs()
                if (saved.isNotEmpty() && _tabs.value.size == 1 && _tabs.value.first().isHomePage) {
                    val restoredTabs = saved.map { e ->
                        BrowserTab(
                            id = e.id,
                            url = e.url,
                            title = e.title,
                            scrollY = e.scrollY,
                            isDesktopMode = e.isDesktopMode,
                            isSecure = e.url.startsWith("https://"),
                            isHibernated = !e.isActive && e.url.isNotBlank(),
                            lastActiveAt = e.lastActiveAt
                        )
                    }
                    val activeId = saved.firstOrNull { it.isActive }?.id ?: restoredTabs.first().id
                    _tabs.value = restoredTabs
                    _activeTabId.value = activeId
                    refreshBookmarkState(activeTab().url)
                }
            }
        }
    }

    private fun persistSessionAsync() {
        val snapshotTabs = _tabs.value.map { tab ->
            val scroll = webViewManager.currentScrollY(tab.id).takeIf { it > 0 } ?: tab.scrollY
            tab.copy(scrollY = scroll)
        }
        val activeId = _activeTabId.value
        viewModelScope.launch {
            runCatching { repository.saveSessionTabs(snapshotTabs, activeId) }
        }
    }

    fun activeTab(): BrowserTab {
        val currentId = _activeTabId.value
        return _tabs.value.firstOrNull { it.id == currentId } ?: _tabs.value.firstOrNull() ?: initialTab
    }

    fun navigateTo(screen: AppScreen) {
        if (screen == AppScreen.DOWNLOADS && settings.value.appLockEnabled && !_isSessionUnlocked.value) {
            _pendingProtectedScreen.value = screen
            return
        }
        _currentScreen.value = screen
    }

    fun markSessionUnlocked() {
        _isSessionUnlocked.value = true
        _pendingProtectedScreen.value?.let {
            _pendingProtectedScreen.value = null
            _currentScreen.value = it
        }
        if (_pendingProtectedIncognito.value) {
            _pendingProtectedIncognito.value = false
            openNewTab(incognito = true, bypassLock = true)
        }
    }

    fun clearPendingUnlock() {
        _pendingProtectedScreen.value = null
        _pendingProtectedIncognito.value = false
    }

    fun relockOnBackground() {
        if (settings.value.appLockEnabled) {
            _isSessionUnlocked.value = false
        }
    }

    fun openUrlOrSearch(rawInput: String, targetTabId: String = _activeTabId.value) {
        val rawResolved = resolveInputToUrl(rawInput, settings.value.searchEngine, settings.value.httpsOnlyMode)
        if (rawResolved.isBlank()) return
        val resolved = if (settings.value.stripTrackingParamsEnabled) {
            val res = UrlSanitizer.sanitize(rawResolved)
            if (res.strippedCount > 0) onParamsStripped(targetTabId, res.strippedCount)
            res.url
        } else rawResolved
        updateTab(targetTabId) {
            it.copy(
                url = resolved,
                title = resolved,
                isLoading = true,
                progress = 10,
                isSecure = resolved.startsWith("https://"),
                detectedMedia = emptyList(),
                isHibernated = false,
                scrollY = 0,
                lastActiveAt = System.currentTimeMillis()
            )
        }
        webViewManager.loadUrl(targetTabId, resolved)
        _currentScreen.value = AppScreen.BROWSER
        refreshBookmarkState(resolved)
        persistSessionAsync()
    }

    fun openNewTab(url: String = "", incognito: Boolean = false, bypassLock: Boolean = false) {
        if (incognito && !bypassLock && settings.value.appLockEnabled && !_isSessionUnlocked.value) {
            _pendingProtectedIncognito.value = true
            return
        }
        val rawResolved = if (url.isNotBlank()) {
            resolveInputToUrl(url, settings.value.searchEngine, settings.value.httpsOnlyMode)
        } else ""
        var strippedNow = 0
        val resolvedUrl = if (rawResolved.isNotBlank() && settings.value.stripTrackingParamsEnabled) {
            val res = UrlSanitizer.sanitize(rawResolved)
            strippedNow = res.strippedCount
            res.url
        } else rawResolved
        val tab = BrowserTab(
            url = resolvedUrl,
            title = if (resolvedUrl.isBlank()) {
                if (incognito) "Private Tab" else "New Tab"
            } else resolvedUrl,
            isIncognito = incognito,
            isDesktopMode = settings.value.desktopModeDefault,
            isSecure = resolvedUrl.startsWith("https://"),
            strippedParamsCount = strippedNow
        )
        if (strippedNow > 0) {
            val total = _trackersStrippedTotal.updateAndGet { it + strippedNow }
            _privacyTelemetry.update { it.copy(trackersStrippedCount = total) }
        }
        _tabs.update { it + tab }
        _activeTabId.value = tab.id
        _currentScreen.value = AppScreen.BROWSER
        _isFindBarVisible.value = false
        refreshBookmarkState(resolvedUrl)
        persistSessionAsync()
    }

    fun selectTab(tabId: String) {
        if (_tabs.value.any { it.id == tabId }) {
            updateTab(tabId) { it.copy(isHibernated = false, lastActiveAt = System.currentTimeMillis()) }
            _activeTabId.value = tabId
            _currentScreen.value = AppScreen.BROWSER
            _isFindBarVisible.value = false
            refreshBookmarkState(activeTab().url)
            persistSessionAsync()
        }
    }

    fun switchTabRelative(delta: Int) {
        val list = _tabs.value
        if (list.size <= 1) return
        val currentIdx = list.indexOfFirst { it.id == _activeTabId.value }.coerceAtLeast(0)
        val nextIdx = (currentIdx + delta).coerceIn(0, list.lastIndex)
        if (nextIdx != currentIdx) {
            selectTab(list[nextIdx].id)
        }
    }

    fun closeTab(tabId: String) {
        val list = _tabs.value
        if (list.size == 1) {
            webViewManager.destroyTab(tabId)
            val replacement = BrowserTab(isDesktopMode = settings.value.desktopModeDefault)
            _tabs.value = listOf(replacement)
            _activeTabId.value = replacement.id
            refreshBookmarkState("")
            persistSessionAsync()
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
        persistSessionAsync()
    }

    fun closeAllIncognitoTabs() {
        val incognitoIds = _tabs.value.filter { it.isIncognito }.map { it.id }
        incognitoIds.forEach { closeTab(it) }
        if (incognitoIds.isNotEmpty()) _messages.tryEmit("Private session cleared")
    }

    /**
     * 1-Tap Burn / Nuke: destroys all WebView cookies, cache, storage, form data, open tabs,
     * and browsing history immediately while keeping Bookmarks and Downloads intact.
     */
    fun burnAllData(silent: Boolean = false) {
        _fullscreenVideo.value = null
        _isFindBarVisible.value = false
        webViewManager.burnAllBrowsingData()
        val freshTab = BrowserTab(
            isIncognito = false,
            isDesktopMode = settings.value.desktopModeDefault,
            title = "New Tab"
        )
        _tabs.value = listOf(freshTab)
        _activeTabId.value = freshTab.id
        _isCurrentBookmarked.value = false
        _currentScreen.value = AppScreen.BROWSER
        wipeScope.launch {
            runCatching { repository.clearHistory() }
            runCatching { repository.saveSessionTabs(emptyList(), "") }
        }
        if (!silent) {
            _messages.tryEmit("Session burned — cookies, cache, storage, tabs & history wiped")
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
                detectedMedia = emptyList(),
                scrollY = 0
            )
        }
        _isFindBarVisible.value = false
        _currentScreen.value = AppScreen.BROWSER
        refreshBookmarkState("")
        persistSessionAsync()
    }

    fun goBack(): Boolean {
        if (_fullscreenVideo.value != null) {
            exitFullscreenVideo()
            return true
        }
        if (_currentScreen.value != AppScreen.BROWSER) {
            _currentScreen.value = AppScreen.BROWSER
            return true
        }
        if (_isFindBarVisible.value) {
            closeFindInPage()
            return true
        }
        val tab = activeTab()
        if (!tab.isHomePage && webViewManager.goBack(tab.id)) return true
        if (!tab.isHomePage) {
            goHome()
            return true
        }
        return false
    }

    fun goForward() = webViewManager.goForward(activeTab().id)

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
        persistSessionAsync()
    }

    fun toggleSiteAdBlock() {
        val tab = activeTab()
        val host = AdBlocker.extractHost(tab.url) ?: return
        val currentlyAllowed = adBlocker.isSiteAllowlisted(host)
        adBlocker.setSiteAllowlisted(host, !currentlyAllowed)
        val updatedSites = adBlocker.getAllowlistedSites()
        viewModelScope.launch { preferences.setAllowlistedSites(updatedSites) }
        _messages.tryEmit(if (!currentlyAllowed) "Shield paused for $host" else "Shield enabled for $host")
        if (!tab.isHomePage) webViewManager.reload(tab.id)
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

    fun openFindInPage() { _isFindBarVisible.value = true }

    fun closeFindInPage() {
        _isFindBarVisible.value = false
        webViewManager.clearFind(activeTab().id)
    }

    fun searchInPage(query: String) = webViewManager.findInPage(activeTab().id, query)
    fun findNextMatch(forward: Boolean) = webViewManager.findNext(activeTab().id, forward)

    // Fullscreen video helpers
    fun exitFullscreenVideo() {
        val current = _fullscreenVideo.value ?: return
        _fullscreenVideo.value = null
        runCatching { current.callback.onCustomViewHidden() }
    }

    fun seekFullscreenVideo(deltaSeconds: Int) {
        webViewManager.seekActiveVideo(activeTab().id, deltaSeconds)
    }

    fun setFullscreenVideoSpeed(speed: Float) {
        webViewManager.setActiveVideoSpeed(activeTab().id, speed)
    }

    // Media / HLS downloading
    fun downloadDetectedMedia(media: DetectedMedia) {
        if (media.isHls) {
            inspectAndOpenHlsPicker(media)
            return
        }
        val tab = activeTab()
        val headers = buildSessionHeaders(tab, media.url, media.referer)
        viewModelScope.launch {
            runCatching {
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
            }.onSuccess { id ->
                if (id != null) _messages.tryEmit("Turbo Download started: ${media.fileName}")
            }.onFailure {
                _messages.tryEmit(it.message ?: "Unable to start download")
            }
        }
    }

    private fun inspectAndOpenHlsPicker(media: DetectedMedia) {
        val tab = activeTab()
        val headers = buildSessionHeaders(tab, media.url, media.referer)
        _hlsPicker.value = HlsPickerState(media, emptyList(), isLoading = true)
        viewModelScope.launch {
            runCatching {
                hlsDownloader.fetchPlaylist(media.url, headers)
            }.onSuccess { result ->
                when (result) {
                    is HlsPlaylistResult.Master -> {
                        if (result.isEncrypted) {
                            _hlsPicker.value = HlsPickerState(media, emptyList(), error = "Encrypted/DRM HLS streams cannot be downloaded")
                        } else {
                            _hlsPicker.value = HlsPickerState(media, result.variants, isLoading = false)
                        }
                    }
                    is HlsPlaylistResult.Media -> {
                        if (result.isEncrypted) {
                            _hlsPicker.value = HlsPickerState(media, emptyList(), error = "Encrypted/DRM HLS streams cannot be downloaded")
                        } else {
                            _hlsPicker.value = null
                            queueHlsVariant(media, media.url, "Default")
                        }
                    }
                    is HlsPlaylistResult.Invalid -> {
                        _hlsPicker.value = HlsPickerState(media, emptyList(), error = result.reason)
                    }
                }
            }.onFailure { err ->
                _hlsPicker.value = HlsPickerState(media, emptyList(), error = err.message ?: "Failed to parse HLS playlist")
            }
        }
    }

    fun queueHlsVariant(source: DetectedMedia, variantUrl: String, label: String) {
        _hlsPicker.value = null
        val tab = activeTab()
        val headers = buildSessionHeaders(tab, variantUrl, source.referer)
        val stem = source.fileName.substringBeforeLast('.').ifBlank { "stream" }
        val fileName = "${stem}_${label}.ts"
        viewModelScope.launch {
            runCatching {
                downloadCoordinator.enqueue(
                    DownloadRequest(
                        url = variantUrl,
                        suggestedFileName = fileName,
                        mimeType = "video/mp2t",
                        headers = headers,
                        threadCount = settings.value.defaultThreadCount,
                        isHls = true
                    )
                )
            }.onSuccess { id ->
                if (id != null) _messages.tryEmit("HLS Download queued: $fileName")
            }.onFailure {
                _messages.tryEmit(it.message ?: "Failed to queue HLS download")
            }
        }
    }

    fun dismissHlsPicker() { _hlsPicker.value = null }

    // Auto-Updater
    fun checkForUpdates(silentIfUpToDate: Boolean = false) {
        if (_isCheckingUpdate.value) return
        _isCheckingUpdate.value = true
        viewModelScope.launch {
            AppUpdateManager.checkForUpdate(
                apiUrl = settings.value.updateApiUrl,
                installedVersionCode = BuildConfig.VERSION_CODE,
                installedVersionName = BuildConfig.VERSION_NAME
            ).onSuccess { info ->
                _availableUpdate.value = info
                if (info == null && !silentIfUpToDate) {
                    _messages.tryEmit("You're on the latest version (v${BuildConfig.VERSION_NAME})")
                }
            }.onFailure { err ->
                if (!silentIfUpToDate) {
                    _messages.tryEmit(err.message ?: "Update check failed")
                }
            }
            _isCheckingUpdate.value = false
        }
    }

    fun dismissUpdateBanner() { _availableUpdate.value = null }

    fun downloadUpdateApk(info: UpdateInfo) {
        _availableUpdate.value = null
        viewModelScope.launch {
            runCatching {
                downloadCoordinator.enqueue(
                    DownloadRequest(
                        url = info.apkUrl,
                        suggestedFileName = "VelocityBrowser-${info.versionName}.apk",
                        mimeType = "application/vnd.android.package-archive",
                        threadCount = settings.value.defaultThreadCount
                    ),
                    forceDuplicate = true
                )
            }.onSuccess {
                _currentScreen.value = AppScreen.DOWNLOADS
                _messages.tryEmit("Downloading update v${info.versionName}… Tap Install when done!")
            }.onFailure {
                _messages.tryEmit(it.message ?: "Failed to download update")
            }
        }
    }

    private fun buildSessionHeaders(tab: BrowserTab, targetUrl: String, referer: String?): Map<String, String> {
        val cookies = webViewManager.getCookiesForTab(tab.id, targetUrl)
        val headers = linkedMapOf<String, String>()
        if (!cookies.isNullOrBlank()) headers["Cookie"] = cookies
        val ua = webViewManager.getUserAgentForTab(tab.id)
            ?: if (tab.isDesktopMode) WebViewManager.DESKTOP_USER_AGENT else WebViewManager.MOBILE_USER_AGENT
        headers["User-Agent"] = ua
        val ref = referer ?: tab.url.takeIf { it.startsWith("http") }
        if (!ref.isNullOrBlank()) headers["Referer"] = ref
        return headers
    }

    // Privacy VPN / Proxy & AdBlock Shield controls
    fun togglePrivacyShield(onRequestVpnConsent: (Intent) -> Unit) {
        val current = _privacyTelemetry.value
        val s = settings.value
        if (current.state == VpnConnectionState.CONNECTED || current.state == VpnConnectionState.CONNECTING) {
            disconnectPrivacy()
            return
        }
        if (s.privacyMode == PrivacyMode.CUSTOM_PROXY && s.customProxy.isValid) {
            applyAndEnableCustomProxy(s.customProxy)
            return
        }
        val consentIntent = PrivacyProxyManager.needsVpnConsent(appContext)
        if (consentIntent != null) {
            onRequestVpnConsent(consentIntent)
        } else {
            onVpnPermissionGranted()
        }
    }

    fun onVpnPermissionGranted() {
        val profile = settings.value.privacyProfile
        viewModelScope.launch {
            preferences.setPrivacyMode(PrivacyMode.DOH_VPN)
        }
        PrivacyProxyManager.syncNetworkRouting(PrivacyMode.DOH_VPN, profile, settings.value.customProxy)
        PrivacyVpnService.start(appContext, profile)
        _messages.tryEmit("Privacy DNS Shield connected (${profile.shortName})")
    }

    fun onVpnPermissionDenied() {
        _messages.tryEmit("VPN permission declined — browsing remains Direct")
    }

    fun selectPrivacyProfile(profile: PrivacyServerProfile) {
        viewModelScope.launch { preferences.setPrivacyProfile(profile) }
        _privacyTelemetry.update { it.copy(activeProfile = profile) }
        PrivacyVpnService.updateProfile(appContext, profile)
        if (_privacyTelemetry.value.state == VpnConnectionState.CONNECTED &&
            _privacyTelemetry.value.mode == PrivacyMode.DOH_VPN
        ) {
            PrivacyProxyManager.syncNetworkRouting(PrivacyMode.DOH_VPN, profile, settings.value.customProxy)
            testPrivacyLatency()
        }
        _messages.tryEmit("Switched DNS profile to ${profile.displayName}")
    }

    fun applyAndEnableCustomProxy(config: CustomProxyConfig) {
        if (!config.isValid) {
            _messages.tryEmit("Enter a valid proxy host and port (1–65535)")
            return
        }
        PrivacyVpnService.stop(appContext)
        viewModelScope.launch {
            preferences.setCustomProxy(config)
            preferences.setPrivacyMode(PrivacyMode.CUSTOM_PROXY)
        }
        PrivacyProxyManager.syncNetworkRouting(PrivacyMode.CUSTOM_PROXY, settings.value.privacyProfile, config)
        _privacyTelemetry.update {
            it.copy(
                state = VpnConnectionState.CONNECTED,
                mode = PrivacyMode.CUSTOM_PROXY,
                errorMessage = null
            )
        }
        testPrivacyLatency()
        _messages.tryEmit("${config.type.label} proxy enabled (${config.host}:${config.port})")
    }

    fun disconnectPrivacy() {
        PrivacyVpnService.stop(appContext)
        viewModelScope.launch { preferences.setPrivacyMode(PrivacyMode.OFF) }
        PrivacyProxyManager.syncNetworkRouting(PrivacyMode.OFF, settings.value.privacyProfile, settings.value.customProxy)
        _privacyTelemetry.update {
            it.copy(
                state = VpnConnectionState.DISCONNECTED,
                mode = PrivacyMode.OFF,
                latencyMs = -1L,
                errorMessage = null
            )
        }
        _messages.tryEmit("Privacy Shield disconnected (Direct)")
    }

    fun testPrivacyLatency() {
        if (_isTestingLatency.value) return
        _isTestingLatency.value = true
        viewModelScope.launch {
            val s = settings.value
            val ms = if (_privacyTelemetry.value.mode == PrivacyMode.CUSTOM_PROXY && s.customProxy.isValid) {
                PrivacyProxyManager.measureProxyLatencyMs(s.customProxy)
            } else {
                PrivacyProxyManager.measureDohLatencyMs(profile = s.privacyProfile)
            }
            _privacyTelemetry.update { it.copy(latencyMs = ms) }
            _isTestingLatency.value = false
            if (ms > 0) {
                _messages.tryEmit("Latency: ${ms}ms")
            } else {
                _messages.tryEmit("Latency probe unreachable")
            }
        }
    }

    fun setCosmeticFilteringEnabled(enabled: Boolean) = viewModelScope.launch {
        preferences.setCosmeticFilteringEnabled(enabled)
    }

    fun updateFilterList(url: String) {
        if (_isUpdatingFilters.value) return
        _isUpdatingFilters.value = true
        viewModelScope.launch {
            preferences.setFilterListUrl(url)
            PrivacyProxyManager.fetchAndImportFilterList(appContext, url, adBlocker)
                .onSuccess { summary ->
                    _messages.tryEmit(
                        "Rules updated: +${summary.domainsAdded} domains, +${summary.patternsAdded} patterns"
                    )
                }
                .onFailure { err ->
                    _messages.tryEmit(err.message ?: "Filter list update failed")
                }
            _isUpdatingFilters.value = false
        }
    }

    // Settings updates
    fun setDefaultThreadCount(threads: Int) = viewModelScope.launch { preferences.setDefaultThreadCount(threads) }
    fun setMaxConcurrentDownloads(limit: Int) = viewModelScope.launch { preferences.setMaxConcurrentDownloads(limit) }
    fun setWifiOnlyDownloads(enabled: Boolean) = viewModelScope.launch { preferences.setWifiOnlyDownloads(enabled) }
    fun setAdBlockEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setAdBlockEnabled(enabled) }
    fun setPopupBlockerEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setPopupBlockerEnabled(enabled) }
    fun setHttpsOnlyMode(enabled: Boolean) = viewModelScope.launch { preferences.setHttpsOnlyMode(enabled) }
    fun setGhostPrivacyEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setGhostPrivacyEnabled(enabled) }
    fun setAntiFingerprintEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setAntiFingerprintEnabled(enabled) }
    fun setWebrtcBlockEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setWebrtcBlockEnabled(enabled) }
    fun setStripTrackingParamsEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setStripTrackingParamsEnabled(enabled) }
    fun setScreenStealthEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setScreenStealthEnabled(enabled) }
    fun setAutoWipeOnExit(enabled: Boolean) = viewModelScope.launch { preferences.setAutoWipeOnExit(enabled) }
    fun setNetworkSuggestionsEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setNetworkSuggestionsEnabled(enabled) }
    fun setForceDarkWebPages(enabled: Boolean) = viewModelScope.launch { preferences.setForceDarkWebPages(enabled) }
    fun setDesktopModeDefault(enabled: Boolean) = viewModelScope.launch { preferences.setDesktopModeDefault(enabled) }
    fun setLiteModeEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setLiteModeEnabled(enabled) }
    fun setBackgroundAudioEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setBackgroundAudioEnabled(enabled) }
    fun setDohProvider(provider: DohProvider) = viewModelScope.launch { preferences.setDohProvider(provider) }
    fun setSearchEngine(engine: SearchEngine) = viewModelScope.launch { preferences.setSearchEngine(engine) }
    fun setUpdateApiUrl(url: String) = viewModelScope.launch { preferences.setUpdateApiUrl(url) }
    fun setAppLock(enabled: Boolean, pin: String? = null) = viewModelScope.launch {
        val hash = pin?.takeIf { it.length >= 4 }?.let { SecurityLockManager.hashPin(it) }
        preferences.setAppLock(enabled, hash)
        if (!enabled) _isSessionUnlocked.value = true
    }

    // Final Flagship Features: Speed Limiter, Clipboard Catcher, Toolbar Position, Per-Site Prefs
    fun setDownloadSpeedLimitBps(bps: Long) = viewModelScope.launch {
        preferences.setDownloadSpeedLimitBps(bps)
    }

    fun setClipboardCatcherEnabled(enabled: Boolean) = viewModelScope.launch {
        preferences.setClipboardCatcherEnabled(enabled)
        if (!enabled) _clipboardCandidate.value = null
    }

    fun setToolbarAtBottom(atBottom: Boolean) = viewModelScope.launch {
        preferences.setToolbarAtBottom(atBottom)
    }

    fun checkClipboardForMedia(rawText: String?) {
        if (!settings.value.clipboardCatcherEnabled) return
        val candidate = rawText?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return
        if (candidate == lastClipboardSeenUrl) return
        val detected = MediaSniffer.inspectUrl(candidate, referer = null, adBlocker = adBlocker) ?: return
        lastClipboardSeenUrl = candidate
        _clipboardCandidate.value = detected
    }

    fun dismissClipboardCandidate() {
        _clipboardCandidate.value = null
    }

    fun downloadClipboardCandidate() {
        val candidate = _clipboardCandidate.value ?: return
        _clipboardCandidate.value = null
        downloadDetectedMedia(candidate)
    }

    fun isCurrentSiteForceDarkEnabled(): Boolean =
        webViewManager.effectiveForceDarkForUrl(activeTab().url)

    fun isCurrentSiteDesktopEnabled(): Boolean =
        webViewManager.effectiveDesktopForTab(activeTab())

    fun togglePerSiteForceDark() {
        val tab = activeTab()
        val host = AdBlocker.extractHost(tab.url) ?: run {
            setForceDarkWebPages(!settings.value.forceDarkWebPages)
            return
        }
        val current = webViewManager.effectiveForceDarkForUrl(tab.url)
        val next = !current
        val updated = settings.value.sitePrefs.toMutableMap()
        val existing = updated[host] ?: PerSitePreference()
        updated[host] = existing.copy(forceDarkMode = next)
        webViewManager.updateSitePrefs(updated)
        webViewManager.applyForceDarkForTab(tab.id, next)
        viewModelScope.launch { preferences.setSitePrefs(updated) }
        _messages.tryEmit(if (next) "Smart OLED Dark ON for $host" else "Smart OLED Dark OFF for $host")
    }

    fun togglePerSiteDesktopMode() {
        val tab = activeTab()
        val host = AdBlocker.extractHost(tab.url) ?: run {
            toggleDesktopModeForActiveTab()
            return
        }
        val current = webViewManager.effectiveDesktopForTab(tab)
        val next = !current
        val updated = settings.value.sitePrefs.toMutableMap()
        val existing = updated[host] ?: PerSitePreference()
        updated[host] = existing.copy(desktopMode = next)
        webViewManager.updateSitePrefs(updated)
        updateTab(tab.id) { it.copy(isDesktopMode = next) }
        webViewManager.setDesktopMode(tab.id, next, reload = !tab.isHomePage)
        viewModelScope.launch { preferences.setSitePrefs(updated) }
        _messages.tryEmit(if (next) "Desktop saved for $host" else "Mobile saved for $host")
        persistSessionAsync()
    }

    fun rescanActivePageForBatchLinks() {
        val tab = activeTab()
        if (tab.isHomePage) {
            _messages.tryEmit("Open a webpage first to scan links")
            return
        }
        webViewManager.rescanPageLinks(tab.id)
        _messages.tryEmit("Scanning page for media & documents…")
    }

    // Reader Mode + Offline Save
    fun openReaderMode() {
        val tab = activeTab()
        if (tab.isHomePage) {
            _messages.tryEmit("Open an article first to use Reader Mode")
            return
        }
        _isExtractingReader.value = true
        webViewManager.extractReaderArticle(tab.id) { article ->
            _isExtractingReader.value = false
            if (article != null && article.blocks.isNotEmpty()) {
                _readerArticle.value = article
            } else {
                _messages.tryEmit("No readable article found on this page")
            }
        }
    }

    fun closeReaderMode() {
        _readerArticle.value = null
    }

    fun setReaderPrefs(themeId: String, fontSizeSp: Int) {
        viewModelScope.launch {
            preferences.setReaderPrefs(themeId, fontSizeSp)
        }
    }

    fun saveCurrentPageOffline(articleOverride: ReaderArticle? = _readerArticle.value) {
        val tab = activeTab()
        if (tab.isHomePage) {
            _messages.tryEmit("Open a webpage first to save offline")
            return
        }
        val offlineDir = File(appContext.filesDir, "offline_pages").apply { mkdirs() }
        val safeTitle = tab.title.replace(Regex("[^a-zA-Z0-9._-]+"), "_").take(40).ifBlank { "page" }
        val timestamp = System.currentTimeMillis()
        if (articleOverride != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    val file = File(offlineDir, "${safeTitle}_$timestamp.html")
                    val html = ReaderModeExtractor.buildStandaloneHtml(articleOverride)
                    file.writeText(html)
                    repository.saveOfflinePage(
                        OfflinePageEntity(
                            title = articleOverride.title.ifBlank { tab.title },
                            url = tab.url,
                            filePath = file.absolutePath,
                            mimeType = "text/html",
                            sizeBytes = file.length()
                        )
                    )
                    _messages.tryEmit("Saved offline (Reader HTML)")
                }.onFailure {
                    _messages.tryEmit("Failed to save offline page")
                }
            }
            return
        }

        val mhtFile = File(offlineDir, "${safeTitle}_$timestamp.mht")
        webViewManager.savePageOffline(tab.id, mhtFile.absolutePath) { savedPath ->
            if (savedPath != null) {
                val f = File(savedPath)
                viewModelScope.launch(Dispatchers.IO) {
                    repository.saveOfflinePage(
                        OfflinePageEntity(
                            title = tab.title.ifBlank { tab.url },
                            url = tab.url,
                            filePath = f.absolutePath,
                            mimeType = "multipart/related",
                            sizeBytes = f.length()
                        )
                    )
                    _messages.tryEmit("Saved offline (${f.name})")
                }
            } else {
                // Fallback to standalone Reader HTML
                webViewManager.extractReaderArticle(tab.id) { extracted ->
                    if (extracted != null) {
                        saveCurrentPageOffline(extracted)
                    } else {
                        _messages.tryEmit("Could not save this page offline")
                    }
                }
            }
        }
    }

    fun openOfflinePage(page: OfflinePageEntity) {
        val file = File(page.filePath)
        if (!file.exists()) {
            _messages.tryEmit("Offline file missing — removed from list")
            deleteOfflinePage(page.id)
            return
        }
        val fileUrl = android.net.Uri.fromFile(file).toString()
        val tab = BrowserTab(
            url = fileUrl,
            title = "[Offline] ${page.title}",
            isSecure = true
        )
        _tabs.update { it + tab }
        _activeTabId.value = tab.id
        _currentScreen.value = AppScreen.BROWSER
        persistSessionAsync()
    }

    fun deleteOfflinePage(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                offlinePages.value.firstOrNull { it.id == id }?.let { File(it.filePath).delete() }
                repository.deleteOfflinePage(id)
            }
        }
    }

    // Speed Dial pins
    fun addSpeedDialPin(title: String, rawUrl: String) {
        val cleanUrl = resolveInputToUrl(rawUrl, settings.value.searchEngine, httpsOnly = true)
        if (cleanUrl.isBlank()) return
        val label = title.trim().ifBlank { AdBlocker.extractHost(cleanUrl) ?: cleanUrl }
        val shortCode = label.take(2).uppercase()
        val updated = settings.value.speedDialPins.filterNot { it.url == cleanUrl } +
            SpeedDialItem(title = label, url = cleanUrl, shortCode = shortCode, accentHex = 0xFF00E5FF)
        viewModelScope.launch { preferences.setSpeedDialPins(updated) }
        _messages.tryEmit("Pinned $label to Speed Dial")
    }

    fun removeSpeedDialPin(url: String) {
        val updated = settings.value.speedDialPins.filterNot { it.url == url }
        viewModelScope.launch { preferences.setSpeedDialPins(updated) }
    }

    fun resetSpeedDialPins() {
        viewModelScope.launch { preferences.setSpeedDialPins(SpeedDialItem.DEFAULT_ITEMS) }
    }

    // Local Offline JSON Backup (Bookmarks, Speed Dial Pins, Custom Ad-block Lists, Site Prefs & Settings)
    suspend fun exportBackupJson(): String {
        val allBookmarks = repository.getAllBookmarksOnce()
        return LocalBackupManager.exportJson(
            bookmarks = allBookmarks,
            speedDialPins = settings.value.speedDialPins,
            allowlistedSites = adBlocker.getAllowlistedSites(),
            customBlockedDomains = adBlocker.getCustomBlockedDomains(),
            sitePrefs = settings.value.sitePrefs,
            settings = settings.value
        )
    }

    fun importBackupJson(rawJson: String) {
        viewModelScope.launch(Dispatchers.IO) {
            LocalBackupManager.importJson(rawJson)
                .onSuccess { imported ->
                    imported.bookmarks.forEach { (title, url) ->
                        runCatching { repository.insertBookmark(title, url) }
                    }
                    adBlocker.setAllowlistedSites(imported.allowlistedSites)
                    adBlocker.setCustomBlockedDomains(imported.customBlockedDomains)
                    webViewManager.updateSitePrefs(imported.sitePrefs)
                    val mergedSettings = imported.settingsJson?.let {
                        LocalBackupManager.applySettingsJson(settings.value, it)
                    } ?: settings.value
                    preferences.applyRestoredSettings(
                        s = mergedSettings,
                        allowlist = imported.allowlistedSites,
                        customBlocked = imported.customBlockedDomains,
                        pins = imported.speedDialPins,
                        sitePrefs = imported.sitePrefs
                    )
                    _messages.tryEmit(
                        "Backup restored (${imported.bookmarks.size} bookmarks, ${imported.speedDialPins.size} pins)"
                    )
                }
                .onFailure { err ->
                    _messages.tryEmit(err.message ?: "Invalid backup JSON file")
                }
        }
    }

    // Custom ad-block domain management
    fun addCustomBlockedDomain(rawDomain: String) {
        val clean = AdBlocker.extractHost(rawDomain) ?: rawDomain.trim().lowercase()
        if (clean.isBlank() || !clean.contains('.')) return
        val updated = adBlocker.getCustomBlockedDomains().toMutableSet().apply { add(clean) }
        adBlocker.setCustomBlockedDomains(updated)
        viewModelScope.launch { preferences.setCustomBlockedDomains(updated) }
        _messages.tryEmit("Blocked domain added: $clean")
    }

    fun removeCustomBlockedDomain(domain: String) {
        val updated = adBlocker.getCustomBlockedDomains().toMutableSet().apply { remove(domain) }
        adBlocker.setCustomBlockedDomains(updated)
        viewModelScope.launch { preferences.setCustomBlockedDomains(updated) }
    }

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
        persistSessionAsync()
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
        refreshBlockedTotals()
    }

    override fun onParamsStripped(tabId: String, count: Int) {
        if (count <= 0) return
        val total = _trackersStrippedTotal.updateAndGet { it + count }
        _privacyTelemetry.update { it.copy(trackersStrippedCount = total) }
        updateTab(tabId) { it.copy(strippedParamsCount = it.strippedParamsCount + count) }
    }

    override fun onMediaDetected(tabId: String, media: DetectedMedia) {
        updateTab(tabId) { tab ->
            if (tab.detectedMedia.any { it.url == media.url }) tab
            else tab.copy(detectedMedia = (listOf(media) + tab.detectedMedia).take(40))
        }
    }

    override fun onDownloadRequested(tabId: String, request: DownloadRequest) {
        viewModelScope.launch {
            runCatching {
                downloadCoordinator.enqueue(request)
            }.onSuccess { id ->
                if (id != null) _messages.tryEmit("Turbo Download queued: ${request.suggestedFileName ?: "file"}")
            }.onFailure {
                _messages.tryEmit(it.message ?: "Unable to start download")
            }
        }
    }

    override fun onOpenNewTab(url: String, incognito: Boolean) = openNewTab(url, incognito, bypassLock = true)

    override fun onFindMatches(tabId: String, activeOrdinal: Int, count: Int) {
        updateTab(tabId) { it.copy(findActiveIndex = activeOrdinal, findTotalMatches = count) }
    }

    override fun onPopupBlockedMessage(tabId: String) {
        _messages.tryEmit("Popunder / redirect blocked")
    }

    override fun onTabHibernated(tabId: String, scrollY: Int) {
        updateTab(tabId) { it.copy(isHibernated = true, scrollY = scrollY, isLoading = false) }
    }

    override fun onShowFullscreenVideo(view: View, callback: WebChromeClient.CustomViewCallback) {
        _fullscreenVideo.value = FullscreenVideoState(view, callback)
    }

    override fun onHideFullscreenVideo() {
        _fullscreenVideo.value = null
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _tabs.update { list -> list.map { if (it.id == tabId) transform(it) else it } }
    }

    private fun refreshBookmarkState(url: String) {
        viewModelScope.launch { _isCurrentBookmarked.value = repository.isBookmarked(url) }
    }

    override fun onCleared() {
        BackgroundAudioService.stop(appContext)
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
            return if (looksLikeHost) "https://$trimmed" else engine.buildQueryUrl(trimmed)
        }
    }
}
