package com.velocity.browser.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.adblock.DetectedMedia
import com.velocity.browser.adblock.MediaSniffer
import com.velocity.browser.downloader.DownloadRequest
import com.velocity.browser.privacy.AntiFingerprintShield
import com.velocity.browser.privacy.UrlSanitizer
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Custom WebView subclass supporting Background Audio Play by keeping rendering visibility active
 * when the screen turns off or app backgrounds while audio playback mode is enabled.
 */
class VelocityWebView(context: Context) : WebView(context) {
    @Volatile
    var keepAudioAliveInBackground: Boolean = false

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (keepAudioAliveInBackground && visibility != View.VISIBLE) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }
}

interface WebViewCallbacks {
    fun onPageStarted(tabId: String, url: String)
    fun onPageFinished(tabId: String, url: String, title: String, canBack: Boolean, canForward: Boolean)
    fun onProgressChanged(tabId: String, progress: Int, canBack: Boolean, canForward: Boolean)
    fun onTitleChanged(tabId: String, title: String)
    fun onAdBlocked(tabId: String)
    fun onParamsStripped(tabId: String, count: Int)
    fun onMediaDetected(tabId: String, media: DetectedMedia)
    fun onDownloadRequested(tabId: String, request: DownloadRequest)
    fun onOpenNewTab(url: String, incognito: Boolean)
    fun onFindMatches(tabId: String, activeOrdinal: Int, count: Int)
    fun onPopupBlockedMessage(tabId: String)
    fun onTabHibernated(tabId: String, scrollY: Int)
    fun onShowFullscreenVideo(view: View, callback: WebChromeClient.CustomViewCallback)
    fun onHideFullscreenVideo()
}

/**
 * Manages live hardware-accelerated WebView + SwipeRefreshLayout instances with:
 * - Zero-Tracking / Ghost Privacy (Safe Browsing off, X-Requested-With stripped, 3P cookies off)
 * - Anti-Fingerprinting + WebRTC leak protection (document-start JS)
 * - URL tracking parameter stripping, Sec-GPC/DNT injection, and cross-origin Referer removal
 * - Smart Tab Hibernation (keeps at most [MAX_HOT_TABS] warm WebViews in RAM, freezes older tabs)
 * - Incognito Multi-Profile isolation & instant Burn/Nuke wipe
 * - Lite / Data Saver Mode, anti-popunder shield, media + HLS (.m3u8) sniffer, fullscreen video
 */
class WebViewManager(
    private val context: Context,
    private val adBlocker: AdBlocker,
    private val callbacks: WebViewCallbacks
) {
    private val webViews = ConcurrentHashMap<String, VelocityWebView>()
    private val containers = ConcurrentHashMap<String, SwipeRefreshLayout>()
    private val scriptHandlers = ConcurrentHashMap<String, ScriptHandler>()
    private val incognitoTabIds = ConcurrentHashMap.newKeySet<String>()
    private val lastPageUrls = ConcurrentHashMap<String, String>()
    private val pendingRestoreScroll = ConcurrentHashMap<String, Int>()
    private val hotTabOrder = ArrayDeque<String>()

    @Volatile
    private var sessionFingerprintSeed: Int = Random.nextInt(1, 32767)

    @Volatile
    var httpsOnlyMode: Boolean = true

    @Volatile
    var ghostPrivacyEnabled: Boolean = true

    @Volatile
    var antiFingerprintEnabled: Boolean = true

    @Volatile
    var webrtcBlockEnabled: Boolean = true

    @Volatile
    var stripTrackingParamsEnabled: Boolean = true

    @Volatile
    var forceDarkEnabled: Boolean = true

    @Volatile
    var sitePrefs: Map<String, PerSitePreference> = emptyMap()

    @Volatile
    var userScripts: List<UserScriptItem> = emptyList()

    @Volatile
    var liteModeEnabled: Boolean = false

    @Volatile
    var backgroundAudioEnabled: Boolean = false

    @Volatile
    var defaultThreadCount: Int = DownloadRequest.DEFAULT_THREAD_COUNT

    private val supportsMultiProfile: Boolean by lazy {
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    }

    fun effectiveForceDarkForUrl(url: String?): Boolean {
        val host = AdBlocker.extractHost(url)
        return if (host != null) {
            sitePrefs[host]?.forceDarkMode ?: forceDarkEnabled
        } else {
            forceDarkEnabled
        }
    }

    fun effectiveDesktopForTab(tab: BrowserTab): Boolean {
        val host = AdBlocker.extractHost(tab.url)
        return if (host != null) {
            sitePrefs[host]?.desktopMode ?: tab.isDesktopMode
        } else {
            tab.isDesktopMode
        }
    }

    fun getOrCreateContainer(tab: BrowserTab): SwipeRefreshLayout {
        markTabHot(tab.id)
        containers[tab.id]?.let { existing ->
            webViews[tab.id]?.let { wv ->
                applyForceDark(wv, effectiveForceDarkForUrl(tab.url))
                applyDesktopMode(wv, effectiveDesktopForTab(tab))
                applyLiteMode(wv, liteModeEnabled)
                wv.keepAudioAliveInBackground = backgroundAudioEnabled
            }
            return existing
        }

        if (tab.scrollY > 0) {
            pendingRestoreScroll[tab.id] = tab.scrollY
        }

        val webView = createConfiguredWebView(tab)
        val swipeLayout = SwipeRefreshLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setProgressBackgroundColorSchemeColor(Color.parseColor("#131A26"))
            setColorSchemeColors(Color.parseColor("#00E5FF"))
            setOnChildScrollUpCallback { _, _ -> webView.scrollY > 0 || webView.canScrollVertically(-1) }
            setOnRefreshListener {
                webView.reload()
                postDelayed({ isRefreshing = false }, 1200L)
            }
            addView(
                webView,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        webViews[tab.id] = webView
        containers[tab.id] = swipeLayout
        if (tab.isIncognito) incognitoTabIds.add(tab.id)

        if (!tab.isHomePage) {
            val sanitized = sanitizeIfNeeded(tab.id, tab.url)
            val normalized = normalizeForHttpsOnly(sanitized)
            lastPageUrls[tab.id] = normalized
            val headers = UrlSanitizer.buildPrivacyHeaders(normalized, null, ghostPrivacyEnabled)
            if (headers.isNotEmpty()) webView.loadUrl(normalized, headers) else webView.loadUrl(normalized)
        }
        enforceHibernationLimit(activeTabId = tab.id)
        return swipeLayout
    }

    private fun markTabHot(tabId: String) {
        synchronized(hotTabOrder) {
            hotTabOrder.remove(tabId)
            hotTabOrder.addLast(tabId)
        }
    }

    /**
     * Freezes oldest background WebViews when exceeding [MAX_HOT_TABS] so budget phones stay smooth.
     */
    fun enforceHibernationLimit(activeTabId: String) {
        val toHibernate = mutableListOf<String>()
        synchronized(hotTabOrder) {
            while (hotTabOrder.size > MAX_HOT_TABS) {
                val oldest = hotTabOrder.firstOrNull { it != activeTabId } ?: break
                hotTabOrder.remove(oldest)
                toHibernate.add(oldest)
            }
        }
        toHibernate.forEach { tabId -> hibernateTab(tabId) }
    }

    fun hibernateTab(tabId: String) {
        removeScriptHandler(tabId)
        val wv = webViews.remove(tabId) ?: return
        val scrollY = runCatching { wv.scrollY }.getOrDefault(0)
        val swipe = containers.remove(tabId)
        swipe?.removeAllViews()
        runCatching {
            wv.stopLoading()
            wv.destroy()
        }
        callbacks.onTabHibernated(tabId, scrollY)
    }

    fun currentScrollY(tabId: String): Int =
        runCatching { webViews[tabId]?.scrollY ?: 0 }.getOrDefault(0)

    fun getWebView(tabId: String): WebView? = webViews[tabId]

    fun getCookiesForTab(tabId: String, url: String): String? {
        val isIncognito = incognitoTabIds.contains(tabId)
        return runCatching { cookieManagerForTab(isIncognito).getCookie(url) }.getOrNull()
    }

    fun getUserAgentForTab(tabId: String): String? =
        runCatching { webViews[tabId]?.settings?.userAgentString }.getOrNull()

    fun loadUrl(tabId: String, url: String) {
        val wv = webViews[tabId] ?: return
        if (url.startsWith("file://")) {
            val offlineRoot = File(context.filesDir, "offline_pages").canonicalPath
            val requested = runCatching { File(android.net.Uri.parse(url).path.orEmpty()).canonicalPath }.getOrNull()
            if (requested != null && requested.startsWith(offlineRoot)) {
                wv.settings.allowFileAccess = true
                lastPageUrls[tabId] = url
                wv.loadUrl(url)
            }
            return
        }
        wv.settings.allowFileAccess = false
        val previousUrl = lastPageUrls[tabId]
        val sanitized = sanitizeIfNeeded(tabId, url)
        val normalized = normalizeForHttpsOnly(sanitized)
        lastPageUrls[tabId] = normalized
        val headers = UrlSanitizer.buildPrivacyHeaders(normalized, previousUrl, ghostPrivacyEnabled)
        if (headers.isNotEmpty()) {
            wv.loadUrl(normalized, headers)
        } else {
            wv.loadUrl(normalized)
        }
    }

    fun goBack(tabId: String): Boolean {
        val wv = webViews[tabId] ?: return false
        return if (wv.canGoBack()) {
            wv.goBack()
            true
        } else {
            false
        }
    }

    fun goForward(tabId: String) {
        webViews[tabId]?.let { if (it.canGoForward()) it.goForward() }
    }

    fun reload(tabId: String) {
        webViews[tabId]?.reload()
    }

    fun stopLoading(tabId: String) {
        webViews[tabId]?.stopLoading()
    }

    fun setDesktopMode(tabId: String, enabled: Boolean, reload: Boolean = true) {
        val wv = webViews[tabId] ?: return
        applyDesktopMode(wv, enabled)
        if (reload && !wv.url.isNullOrBlank()) wv.reload()
    }

    fun updateForceDarkAll(enabled: Boolean) {
        forceDarkEnabled = enabled
        webViews.forEach { (tabId, wv) ->
            val effective = effectiveForceDarkForUrl(lastPageUrls[tabId] ?: wv.url)
            applyForceDark(wv, effective)
            wv.evaluateJavascript(SmartOledDarkCss.buildInjectScript(effective), null)
        }
    }

    fun updateSitePrefs(prefs: Map<String, PerSitePreference>) {
        sitePrefs = prefs
    }

    fun applyForceDarkForTab(tabId: String, enabled: Boolean) {
        val wv = webViews[tabId] ?: return
        applyForceDark(wv, enabled)
        wv.evaluateJavascript(SmartOledDarkCss.buildInjectScript(enabled), null)
    }

    fun extractReaderArticle(tabId: String, onResult: (ReaderArticle?) -> Unit) {
        val wv = webViews[tabId] ?: run {
            onResult(null)
            return
        }
        wv.evaluateJavascript(ReaderModeExtractor.EXTRACTION_JS) { raw ->
            onResult(ReaderModeExtractor.parseEvaluateJsResult(raw))
        }
    }

    fun savePageOffline(
        tabId: String,
        targetPath: String,
        onComplete: (savedPath: String?) -> Unit
    ) {
        val wv = webViews[tabId] ?: run {
            onComplete(null)
            return
        }
        runCatching {
            wv.saveWebArchive(targetPath, false) { savedFilePath ->
                if (!savedFilePath.isNullOrBlank() && File(savedFilePath).exists()) {
                    onComplete(savedFilePath)
                } else {
                    onComplete(null)
                }
            }
        }.onFailure {
            onComplete(null)
        }
    }

    fun rescanPageLinks(tabId: String) {
        val wv = webViews[tabId] ?: return
        injectMediaSnifferScript(wv)
    }

    fun updateLiteModeAll(enabled: Boolean) {
        liteModeEnabled = enabled
        webViews.values.forEach { applyLiteMode(it, enabled) }
    }

    fun updateBackgroundAudioAll(enabled: Boolean) {
        backgroundAudioEnabled = enabled
        webViews.values.forEach { it.keepAudioAliveInBackground = enabled }
    }

    fun updateGhostPrivacyAll(
        ghostEnabled: Boolean,
        antiFingerprint: Boolean,
        webrtcBlock: Boolean,
        stripParams: Boolean
    ) {
        ghostPrivacyEnabled = ghostEnabled
        antiFingerprintEnabled = antiFingerprint
        webrtcBlockEnabled = webrtcBlock
        stripTrackingParamsEnabled = stripParams
        webViews.forEach { (tabId, wv) ->
            val isIncognito = incognitoTabIds.contains(tabId)
            applyGhostSettings(wv, isIncognito)
            installDocumentStartShield(tabId, wv)
        }
    }

    fun seekActiveVideo(tabId: String, deltaSeconds: Int) {
        val js = """
            (function(){
              var v = document.querySelector('video');
              if (v) { v.currentTime = Math.max(0, Math.min(v.duration || 1e9, v.currentTime + ($deltaSeconds))); }
            })();
        """.trimIndent()
        webViews[tabId]?.evaluateJavascript(js, null)
    }

    fun setActiveVideoSpeed(tabId: String, speed: Float) {
        val js = """
            (function(){
              var v = document.querySelector('video');
              if (v) { v.playbackRate = $speed; }
            })();
        """.trimIndent()
        webViews[tabId]?.evaluateJavascript(js, null)
    }

    fun findInPage(tabId: String, query: String) {
        val wv = webViews[tabId] ?: return
        if (query.isBlank()) {
            wv.clearMatches()
            callbacks.onFindMatches(tabId, 0, 0)
        } else {
            wv.findAllAsync(query)
        }
    }

    fun findNext(tabId: String, forward: Boolean) {
        webViews[tabId]?.findNext(forward)
    }

    fun clearFind(tabId: String) {
        webViews[tabId]?.clearMatches()
        callbacks.onFindMatches(tabId, 0, 0)
    }

    fun destroyTab(tabId: String) {
        synchronized(hotTabOrder) { hotTabOrder.remove(tabId) }
        removeScriptHandler(tabId)
        val isIncognito = incognitoTabIds.remove(tabId)
        lastPageUrls.remove(tabId)
        pendingRestoreScroll.remove(tabId)
        val swipe = containers.remove(tabId)
        val wv = webViews.remove(tabId)
        if (wv != null) {
            swipe?.removeAllViews()
            wv.stopLoading()
            wv.loadUrl("about:blank")
            if (isIncognito) {
                wv.clearHistory()
                wv.clearFormData()
                wv.clearCache(true)
            }
            wv.destroy()
        }
        if (isIncognito && incognitoTabIds.isEmpty()) {
            clearIncognitoSession()
        }
    }

    /**
     * 1-Tap Burn / Nuke: wipes all WebView cookies, cache, IndexedDB, LocalStorage, WebSQL,
     * form data, SSL preferences, HTTP auth, incognito profiles, and WebView cache dirs without
     * touching active or completed downloads. Also rotates the per-session anti-fingerprint seed.
     */
    fun burnAllBrowsingData() {
        synchronized(hotTabOrder) { hotTabOrder.clear() }
        scriptHandlers.keys.toList().forEach { removeScriptHandler(it) }
        lastPageUrls.clear()
        pendingRestoreScroll.clear()
        incognitoTabIds.clear()

        webViews.values.toList().forEach { wv ->
            runCatching {
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearHistory()
                wv.clearFormData()
                wv.clearCache(true)
                wv.clearSslPreferences()
                wv.destroy()
            }
        }
        webViews.clear()
        containers.values.forEach { runCatching { it.removeAllViews() } }
        containers.clear()

        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        runCatching { WebStorage.getInstance().deleteAllData() }
        runCatching {
            @Suppress("DEPRECATION")
            val db = WebViewDatabase.getInstance(context)
            db.clearFormData()
            @Suppress("DEPRECATION")
            db.clearHttpAuthUsernamePassword()
        }
        clearIncognitoSession()
        clearCachePreservingDownloads(context.cacheDir)
        sessionFingerprintSeed = Random.nextInt(1, 32767)
    }

    private fun clearCachePreservingDownloads(cacheDir: File?) {
        if (cacheDir == null || !cacheDir.exists()) return
        runCatching {
            cacheDir.listFiles()?.forEach { child ->
                val lower = child.name.lowercase()
                if (lower.contains("download") || lower.contains("hls")) return@forEach
                child.deleteRecursively()
            }
        }
    }

    fun destroyAll() {
        webViews.keys.toList().forEach { destroyTab(it) }
    }

    private fun clearIncognitoSession() {
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val store = ProfileStore.getInstance()
                val profile = store.getProfile(INCOGNITO_PROFILE_NAME)
                profile?.cookieManager?.removeAllCookies(null)
                profile?.webStorage?.deleteAllData()
                store.deleteProfile(INCOGNITO_PROFILE_NAME)
            } else {
                WebStorage.getInstance().deleteAllData()
            }
        }
    }

    private fun cookieManagerForTab(isIncognito: Boolean): CookieManager {
        if (isIncognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            runCatching {
                val profile = ProfileStore.getInstance().getOrCreateProfile(INCOGNITO_PROFILE_NAME)
                return profile.cookieManager
            }
        }
        return CookieManager.getInstance()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(tab: BrowserTab): VelocityWebView {
        val webView = VelocityWebView(context)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.keepAudioAliveInBackground = backgroundAudioEnabled

        if (tab.isIncognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            runCatching { WebViewCompat.setProfile(webView, INCOGNITO_PROFILE_NAME) }
        }

        webView.setBackgroundColor(Color.parseColor("#0A0D14"))
        webView.isVerticalScrollBarEnabled = true
        webView.isHorizontalScrollBarEnabled = false

        val cm = cookieManagerForTab(tab.isIncognito)
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, !(ghostPrivacyEnabled || tab.isIncognito))

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = !tab.isIncognito
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = if (tab.isIncognito || ghostPrivacyEnabled) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = liteModeEnabled
            blockNetworkImage = liteModeEnabled
            loadsImagesAutomatically = !liteModeEnabled
            allowFileAccess = false
            allowContentAccess = true
            @Suppress("DEPRECATION")
            saveFormData = !tab.isIncognito && !ghostPrivacyEnabled
            userAgentString = if (effectiveDesktopForTab(tab)) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
        }

        applyForceDark(webView, effectiveForceDarkForUrl(tab.url))
        applyGhostSettings(webView, tab.isIncognito)
        installDocumentStartShield(tab.id, webView)

        webView.setFindListener { activeMatchOrdinal, numberOfMatches, isDoneCounting ->
            if (isDoneCounting || numberOfMatches == 0) {
                callbacks.onFindMatches(
                    tab.id,
                    if (numberOfMatches > 0) activeMatchOrdinal + 1 else 0,
                    numberOfMatches
                )
            }
        }

        webView.addJavascriptInterface(MediaBridge(tab.id), "VelocitySniffer")

        // WebView session passthrough: Cookies + UA + Referer -> SegmentedDownloadEngine
        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            val referer = lastPageUrls[tab.id] ?: webView.url
            val activeCookies = runCatching { cookieManagerForTab(tab.isIncognito).getCookie(url) }.getOrNull()
            val headers = linkedMapOf<String, String>()
            if (!activeCookies.isNullOrBlank()) headers["Cookie"] = activeCookies
            val resolvedUa = userAgent?.takeIf { it.isNotBlank() } ?: webView.settings.userAgentString
            if (!resolvedUa.isNullOrBlank()) headers["User-Agent"] = resolvedUa
            if (!referer.isNullOrBlank() && referer.startsWith("http")) headers["Referer"] = referer

            val suggested = URLUtil.guessFileName(url, contentDisposition, mimetype)
            val isHls = url.substringBefore('?').lowercase().endsWith(".m3u8")
            callbacks.onDownloadRequested(
                tab.id,
                DownloadRequest(
                    url = url,
                    suggestedFileName = suggested,
                    mimeType = mimetype,
                    contentLengthHint = contentLength,
                    headers = headers,
                    threadCount = defaultThreadCount,
                    isHls = isHls
                )
            )
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString() ?: return null
                val pageUrl = lastPageUrls[tab.id]

                if (!request.isForMainFrame && adBlocker.shouldBlockRequest(reqUrl, pageUrl)) {
                    callbacks.onAdBlocked(tab.id)
                    return WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        204,
                        "Blocked by Velocity",
                        emptyMap(),
                        ByteArrayInputStream(ByteArray(0))
                    )
                }

                // Lite Mode blocks heavy web fonts & ad scripts to stay crisp on budget phones
                if (liteModeEnabled && !request.isForMainFrame) {
                    val lower = reqUrl.substringBefore('?').lowercase()
                    if (lower.endsWith(".woff2") || lower.endsWith(".ttf") || lower.endsWith(".otf")) {
                        return WebResourceResponse("text/plain", "utf-8", 204, "Lite Mode", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                    }
                }

                val detected = MediaSniffer.inspectUrl(
                    url = reqUrl,
                    referer = pageUrl,
                    mimeTypeHint = request.requestHeaders?.get("Accept")?.takeIf {
                        it.startsWith("video/") || it.startsWith("audio/") || it.contains("mpegurl")
                    },
                    adBlocker = adBlocker
                )
                if (detected != null) {
                    callbacks.onMediaDetected(tab.id, detected)
                }

                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val rawUrl = request?.url?.toString() ?: return false
                val sourceUrl = lastPageUrls[tab.id]

                // Aggressive fake-redirect & intent:// scheme blocker
                if (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://")) {
                    if (adBlocker.shouldBlockRedirect(rawUrl, sourceUrl)) {
                        callbacks.onAdBlocked(tab.id)
                        callbacks.onPopupBlockedMessage(tab.id)
                    }
                    return true
                }

                if (!request.hasGesture() && adBlocker.shouldBlockRedirect(rawUrl, sourceUrl)) {
                    callbacks.onAdBlocked(tab.id)
                    callbacks.onPopupBlockedMessage(tab.id)
                    return true
                }

                val upgraded = if (httpsOnlyMode && rawUrl.startsWith("http://") && !isLocalHostUrl(rawUrl)) {
                    "https://" + rawUrl.removePrefix("http://")
                } else {
                    rawUrl
                }
                val cleanUrl = sanitizeIfNeeded(tab.id, upgraded)
                val needsReloadWithPrivacy = cleanUrl != rawUrl ||
                    (request.isForMainFrame && ghostPrivacyEnabled && UrlSanitizer.isCrossOrigin(cleanUrl, sourceUrl) && cleanUrl != sourceUrl)

                if (needsReloadWithPrivacy) {
                    val headers = UrlSanitizer.buildPrivacyHeaders(cleanUrl, sourceUrl, ghostPrivacyEnabled)
                    lastPageUrls[tab.id] = cleanUrl
                    if (headers.isNotEmpty()) {
                        view?.loadUrl(cleanUrl, headers)
                    } else {
                        view?.loadUrl(cleanUrl)
                    }
                    return true
                }

                lastPageUrls[tab.id] = cleanUrl
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val safeUrl = url.orEmpty()
                if (safeUrl.isNotBlank() && safeUrl != "about:blank") {
                    lastPageUrls[tab.id] = safeUrl
                }
                // Fallback injection if WebView lacks DOCUMENT_START_SCRIPT support
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    AntiFingerprintShield.buildDocumentStartScript(
                        sessionSeed = sessionFingerprintSeed,
                        antiFingerprintEnabled = antiFingerprintEnabled,
                        webrtcBlockEnabled = webrtcBlockEnabled,
                        gpcEnabled = ghostPrivacyEnabled
                    )?.let { view?.evaluateJavascript(it, null) }
                }
                callbacks.onPageStarted(tab.id, safeUrl)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                containers[tab.id]?.isRefreshing = false
                val safeUrl = url.orEmpty()
                if (safeUrl.isNotBlank() && safeUrl != "about:blank") {
                    lastPageUrls[tab.id] = safeUrl
                }
                pendingRestoreScroll.remove(tab.id)?.let { targetScrollY ->
                    view?.postDelayed({ view.scrollTo(0, targetScrollY) }, 150L)
                }
                callbacks.onPageFinished(
                    tabId = tab.id,
                    url = safeUrl,
                    title = view?.title.orEmpty().ifBlank { safeUrl },
                    canBack = view?.canGoBack() == true,
                    canForward = view?.canGoForward() == true
                )
                injectMediaSnifferScript(view)
                adBlocker.buildCosmeticHideScript(safeUrl)?.let { cssJs ->
                    view?.evaluateJavascript(cssJs, null)
                }
                if (safeUrl.startsWith("http")) {
                    val effectiveDark = effectiveForceDarkForUrl(safeUrl)
                    view?.evaluateJavascript(SmartOledDarkCss.buildInjectScript(effectiveDark), null)
                    UserScriptManager.matchingScriptsForUrl(safeUrl, userScripts).forEach { script ->
                        view?.evaluateJavascript(UserScriptManager.wrapScriptForInjection(script), null)
                    }
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                callbacks.onProgressChanged(
                    tabId = tab.id,
                    progress = newProgress,
                    canBack = view?.canGoBack() == true,
                    canForward = view?.canGoForward() == true
                )
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) callbacks.onTitleChanged(tab.id, title)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view != null && callback != null) {
                    callbacks.onShowFullscreenVideo(view, callback)
                }
            }

            override fun onHideCustomView() {
                callbacks.onHideFullscreenVideo()
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val sourceUrl = lastPageUrls[tab.id]
                if (!isUserGesture) {
                    callbacks.onAdBlocked(tab.id)
                    callbacks.onPopupBlockedMessage(tab.id)
                    return false
                }

                // Always route target="_blank" through WebViewTransport so image-wrapped links
                // (<a href="..."><img src="..."></a>) resolve to the real anchor href rather
                // than hitTestResult.extra (which returns the image src for SRC_IMAGE_ANCHOR_TYPE).
                val transportObj = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val handled = java.util.concurrent.atomic.AtomicBoolean(false)
                val transport = VelocityWebView(context)

                fun dispatchTarget(rawTarget: String?) {
                    val target = rawTarget?.trim().orEmpty()
                    if (target.isBlank() || target == "about:blank") return
                    if (!handled.compareAndSet(false, true)) return
                    if (adBlocker.shouldBlockPopup(target, sourceUrl, isUserGesture = true)) {
                        callbacks.onAdBlocked(tab.id)
                        callbacks.onPopupBlockedMessage(tab.id)
                    } else {
                        callbacks.onOpenNewTab(target, tab.isIncognito)
                    }
                    transport.post {
                        runCatching {
                            transport.stopLoading()
                            transport.destroy()
                        }
                    }
                }

                transport.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        v: WebView?,
                        req: WebResourceRequest?
                    ): Boolean {
                        val target = req?.url?.toString().orEmpty()
                        if (target.isBlank() || target == "about:blank") return false
                        dispatchTarget(target)
                        return true
                    }

                    override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                        if (!url.isNullOrBlank() && url != "about:blank") {
                            dispatchTarget(url)
                        }
                    }
                }
                transport.postDelayed({
                    if (handled.compareAndSet(false, true)) {
                        runCatching {
                            transport.stopLoading()
                            transport.destroy()
                        }
                    }
                }, 10_000L)

                transportObj.webView = transport
                resultMsg.sendToTarget()
                return true
            }
        }

        return webView
    }

    /**
     * Resolves the real anchor href for HitTestResult (e.g., long-press/context actions).
     * For SRC_IMAGE_ANCHOR_TYPE, hitTestResult.extra contains the image src rather than the
     * wrapping <a> href, so we query requestFocusNodeHref and read "url".
     */
    fun resolveHitTestLinkUrl(webView: WebView, onResult: (String?) -> Unit) {
        val hit = webView.hitTestResult
        when (hit.type) {
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                val handler = android.os.Handler(android.os.Looper.getMainLooper()) { msg ->
                    val linkUrl = msg.data?.getString("url")?.takeIf { it.isNotBlank() }
                    onResult(linkUrl)
                    true
                }
                val message = handler.obtainMessage()
                webView.requestFocusNodeHref(message)
            }
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> onResult(hit.extra?.takeIf { it.isNotBlank() })
            else -> onResult(null)
        }
    }

    private fun applyDesktopMode(webView: WebView, enabled: Boolean) {
        webView.settings.userAgentString = if (enabled) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
    }

    private fun applyLiteMode(webView: WebView, enabled: Boolean) {
        webView.settings.blockNetworkImage = enabled
        webView.settings.loadsImagesAutomatically = !enabled
        webView.settings.mediaPlaybackRequiresUserGesture = enabled
    }

    private fun applyForceDark(webView: WebView, enabled: Boolean) {
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, enabled)
            } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                @Suppress("DEPRECATION")
                WebSettingsCompat.setForceDark(
                    webView.settings,
                    if (enabled) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF
                )
            }
        }
    }

    private fun applyGhostSettings(webView: WebView, isIncognito: Boolean) {
        val strict = ghostPrivacyEnabled || isIncognito
        runCatching {
            cookieManagerForTab(isIncognito).setAcceptThirdPartyCookies(webView, !strict)
        }
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
                WebSettingsCompat.setSafeBrowsingEnabled(webView.settings, !strict)
            }
        }
        applyRequestedWithHeaderPolicy(webView, strict)
        webView.settings.cacheMode = if (strict) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        @Suppress("DEPRECATION")
        webView.settings.saveFormData = !strict
    }

    @SuppressLint("RestrictedApi")
    private fun applyRequestedWithHeaderPolicy(webView: WebView, stripHeader: Boolean) {
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                // Stop WebView from leaking X-Requested-With: com.velocity.browser to sites
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(
                    webView.settings,
                    if (stripHeader) emptySet() else setOf("*")
                )
            }
        }
    }

    private fun removeScriptHandler(tabId: String) {
        val handler = scriptHandlers.remove(tabId) ?: return
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                handler.remove()
            }
        }
    }

    private fun installDocumentStartShield(tabId: String, webView: WebView) {
        removeScriptHandler(tabId)
        val script = AntiFingerprintShield.buildDocumentStartScript(
            sessionSeed = sessionFingerprintSeed,
            antiFingerprintEnabled = antiFingerprintEnabled,
            webrtcBlockEnabled = webrtcBlockEnabled,
            gpcEnabled = ghostPrivacyEnabled
        ) ?: return
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                val handler = WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
                scriptHandlers[tabId] = handler
            }
        }
    }

    private fun sanitizeIfNeeded(tabId: String, url: String): String {
        if (!stripTrackingParamsEnabled) return url
        val result = UrlSanitizer.sanitize(url)
        if (result.strippedCount > 0) {
            callbacks.onParamsStripped(tabId, result.strippedCount)
        }
        return result.url
    }

    private fun injectMediaSnifferScript(view: WebView?) {
        val js = """
            (function() {
              try {
                var seen = {};
                function report(u) {
                  if (!u || seen[u] || u.indexOf('http') !== 0) return;
                  seen[u] = true;
                  VelocitySniffer.onLinkFound(u, document.location.href);
                }
                var els = document.querySelectorAll('video[src], audio[src], source[src], a[href]');
                var max = Math.min(els.length, 300);
                for (var i = 0; i < max; i++) {
                  var el = els[i];
                  var url = el.currentSrc || el.getAttribute('src') || el.getAttribute('href');
                  if (url) {
                    try { report(new URL(url, document.location.href).href); } catch(e) {}
                  }
                }
              } catch(e) {}
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    private fun normalizeForHttpsOnly(url: String): String {
        if (!httpsOnlyMode) return url
        return if (url.startsWith("http://") && !isLocalHostUrl(url)) {
            "https://" + url.removePrefix("http://")
        } else {
            url
        }
    }

    private fun isLocalHostUrl(url: String): Boolean {
        val host = AdBlocker.extractHost(url) ?: return false
        return host == "localhost" || host == "127.0.0.1" || host.startsWith("192.168.") || host.startsWith("10.")
    }

    private inner class MediaBridge(private val tabId: String) {
        @JavascriptInterface
        fun onLinkFound(url: String?, referer: String?) {
            if (url.isNullOrBlank()) return
            val detected = MediaSniffer.inspectUrl(url, referer = referer, adBlocker = adBlocker)
            if (detected != null) callbacks.onMediaDetected(tabId, detected)
        }
    }

    companion object {
        private const val INCOGNITO_PROFILE_NAME = "VelocityIncognito"
        const val MAX_HOT_TABS = 3
        const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
