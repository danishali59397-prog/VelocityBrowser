package com.velocity.browser.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Message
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
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.ProfileStore
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.adblock.DetectedMedia
import com.velocity.browser.adblock.MediaSniffer
import com.velocity.browser.downloader.DownloadRequest
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap

interface WebViewCallbacks {
    fun onPageStarted(tabId: String, url: String)
    fun onPageFinished(tabId: String, url: String, title: String, canBack: Boolean, canForward: Boolean)
    fun onProgressChanged(tabId: String, progress: Int, canBack: Boolean, canForward: Boolean)
    fun onTitleChanged(tabId: String, title: String)
    fun onAdBlocked(tabId: String)
    fun onMediaDetected(tabId: String, media: DetectedMedia)
    fun onDownloadRequested(tabId: String, request: DownloadRequest)
    fun onOpenNewTab(url: String, incognito: Boolean)
    fun onFindMatches(tabId: String, activeOrdinal: Int, count: Int)
    fun onPopupBlockedMessage(tabId: String)
}

/**
 * Manages live pooled WebView + SwipeRefreshLayout instances per tab ID so switching between tabs,
 * downloads, or settings keeps page state and scrolling warm at 120fps.
 */
class WebViewManager(
    private val context: Context,
    private val adBlocker: AdBlocker,
    private val callbacks: WebViewCallbacks
) {
    private val webViews = ConcurrentHashMap<String, WebView>()
    private val containers = ConcurrentHashMap<String, SwipeRefreshLayout>()
    private val incognitoTabIds = ConcurrentHashMap.newKeySet<String>()
    private val lastPageUrls = ConcurrentHashMap<String, String>()

    @Volatile
    var httpsOnlyMode: Boolean = true

    @Volatile
    var forceDarkEnabled: Boolean = true

    @Volatile
    var defaultThreadCount: Int = DownloadRequest.DEFAULT_THREAD_COUNT

    private val supportsMultiProfile: Boolean by lazy {
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    }

    fun getOrCreateContainer(tab: BrowserTab): SwipeRefreshLayout {
        containers[tab.id]?.let { existing ->
            webViews[tab.id]?.let { wv ->
                applyForceDark(wv, forceDarkEnabled)
                applyDesktopMode(wv, tab.isDesktopMode)
            }
            return existing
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
            lastPageUrls[tab.id] = tab.url
            webView.loadUrl(normalizeForHttpsOnly(tab.url))
        }
        return swipeLayout
    }

    fun getWebView(tabId: String): WebView? = webViews[tabId]

    fun getCookiesForTab(tabId: String, url: String): String? {
        val isIncognito = incognitoTabIds.contains(tabId)
        return runCatching { cookieManagerForTab(isIncognito).getCookie(url) }.getOrNull()
    }

    fun getUserAgentForTab(tabId: String): String? {
        return runCatching { webViews[tabId]?.settings?.userAgentString }.getOrNull()
    }

    fun loadUrl(tabId: String, url: String) {
        val wv = webViews[tabId] ?: return
        val normalized = normalizeForHttpsOnly(url)
        lastPageUrls[tabId] = normalized
        wv.loadUrl(normalized)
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
        if (reload && !wv.url.isNullOrBlank()) {
            wv.reload()
        }
    }

    fun updateForceDarkAll(enabled: Boolean) {
        forceDarkEnabled = enabled
        webViews.values.forEach { applyForceDark(it, enabled) }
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
        val isIncognito = incognitoTabIds.remove(tabId)
        lastPageUrls.remove(tabId)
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

    fun destroyAll() {
        val ids = webViews.keys.toList()
        ids.forEach { destroyTab(it) }
    }

    private fun clearIncognitoSession() {
        runCatching {
            if (supportsMultiProfile) {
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
        if (isIncognito && supportsMultiProfile) {
            runCatching {
                val profile = ProfileStore.getInstance().getOrCreateProfile(INCOGNITO_PROFILE_NAME)
                return profile.cookieManager
            }
        }
        return CookieManager.getInstance()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(tab: BrowserTab): WebView {
        val webView = WebView(context)
        if (tab.isIncognito && supportsMultiProfile) {
            runCatching {
                WebViewCompat.setProfile(webView, INCOGNITO_PROFILE_NAME)
            }
        }

        webView.setBackgroundColor(Color.parseColor("#0A0D14"))
        webView.isVerticalScrollBarEnabled = true
        webView.isHorizontalScrollBarEnabled = false

        val cm = cookieManagerForTab(tab.isIncognito)
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, !tab.isIncognito)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = !tab.isIncognito
            databaseEnabled = !tab.isIncognito
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = if (tab.isIncognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
            @Suppress("DEPRECATION")
            saveFormData = !tab.isIncognito
            userAgentString = if (tab.isDesktopMode) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
        }

        applyForceDark(webView, forceDarkEnabled)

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

        // WebView session passthrough: Cookies + User-Agent + Referer -> OkHttp SegmentedDownloadEngine
        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            val referer = lastPageUrls[tab.id] ?: webView.url
            val activeCookies = runCatching { cookieManagerForTab(tab.isIncognito).getCookie(url) }.getOrNull()
            val headers = linkedMapOf<String, String>()
            if (!activeCookies.isNullOrBlank()) headers["Cookie"] = activeCookies
            val resolvedUa = userAgent?.takeIf { it.isNotBlank() } ?: webView.settings.userAgentString
            if (!resolvedUa.isNullOrBlank()) headers["User-Agent"] = resolvedUa
            if (!referer.isNullOrBlank() && referer.startsWith("http")) headers["Referer"] = referer

            val suggested = URLUtil.guessFileName(url, contentDisposition, mimetype)
            callbacks.onDownloadRequested(
                tab.id,
                DownloadRequest(
                    url = url,
                    suggestedFileName = suggested,
                    mimeType = mimetype,
                    contentLengthHint = contentLength,
                    headers = headers,
                    threadCount = defaultThreadCount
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

                // Fast HashSet Ad/Tracker blocking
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

                // Passive media & file sniffer
                val detected = MediaSniffer.inspectUrl(
                    url = reqUrl,
                    referer = pageUrl,
                    mimeTypeHint = request.requestHeaders?.get("Accept")?.takeIf {
                        it.startsWith("video/") || it.startsWith("audio/")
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
                if (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://")) {
                    return true
                }
                if (httpsOnlyMode && rawUrl.startsWith("http://") && !isLocalHostUrl(rawUrl)) {
                    val upgraded = "https://" + rawUrl.removePrefix("http://")
                    lastPageUrls[tab.id] = upgraded
                    view?.loadUrl(upgraded)
                    return true
                }
                lastPageUrls[tab.id] = rawUrl
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val safeUrl = url.orEmpty()
                if (safeUrl.isNotBlank() && safeUrl != "about:blank") {
                    lastPageUrls[tab.id] = safeUrl
                }
                callbacks.onPageStarted(tab.id, safeUrl)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                containers[tab.id]?.isRefreshing = false
                val safeUrl = url.orEmpty()
                if (safeUrl.isNotBlank() && safeUrl != "about:blank") {
                    lastPageUrls[tab.id] = safeUrl
                }
                callbacks.onPageFinished(
                    tabId = tab.id,
                    url = safeUrl,
                    title = view?.title.orEmpty().ifBlank { safeUrl },
                    canBack = view?.canGoBack() == true,
                    canForward = view?.canGoForward() == true
                )
                injectMediaSnifferScript(view)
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
                if (!title.isNullOrBlank()) {
                    callbacks.onTitleChanged(tab.id, title)
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val sourceUrl = lastPageUrls[tab.id]
                val hitUrl = view?.hitTestResult?.extra
                if (!isUserGesture) {
                    callbacks.onAdBlocked(tab.id)
                    callbacks.onPopupBlockedMessage(tab.id)
                    return false
                }
                if (!hitUrl.isNullOrBlank()) {
                    if (adBlocker.shouldBlockPopup(hitUrl, sourceUrl)) {
                        callbacks.onAdBlocked(tab.id)
                        callbacks.onPopupBlockedMessage(tab.id)
                        return false
                    }
                    callbacks.onOpenNewTab(hitUrl, tab.isIncognito)
                    return false
                }

                // Fallback transport WebView to inspect dynamic window.open URL
                val transport = WebView(context)
                transport.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        v: WebView?,
                        req: WebResourceRequest?
                    ): Boolean {
                        val target = req?.url?.toString().orEmpty()
                        if (target.isNotBlank()) {
                            if (adBlocker.shouldBlockPopup(target, sourceUrl)) {
                                callbacks.onAdBlocked(tab.id)
                                callbacks.onPopupBlockedMessage(tab.id)
                            } else {
                                callbacks.onOpenNewTab(target, tab.isIncognito)
                            }
                        }
                        transport.destroy()
                        return true
                    }
                }
                val obj = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                obj.webView = transport
                resultMsg.sendToTarget()
                return true
            }
        }

        return webView
    }

    private fun applyDesktopMode(webView: WebView, enabled: Boolean) {
        webView.settings.userAgentString = if (enabled) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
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
            if (detected != null) {
                callbacks.onMediaDetected(tabId, detected)
            }
        }
    }

    companion object {
        private const val INCOGNITO_PROFILE_NAME = "VelocityIncognito"
        const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
