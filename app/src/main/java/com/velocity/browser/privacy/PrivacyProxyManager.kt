package com.velocity.browser.privacy

import android.content.Context
import android.net.VpnService
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.adblock.FilterParseSummary
import com.velocity.browser.downloader.DohProvider
import com.velocity.browser.downloader.HttpClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executor

/**
 * Coordinates WebView ProxyController overrides, OkHttp DoH/Proxy routing, real latency probes,
 * and remote EasyList / hosts blocklist updates.
 */
object PrivacyProxyManager {

    private val DNS_WIRE_PROBE = byteArrayOf(
        0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(),
        'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
        0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
        0x00, 0x00, 0x01, 0x00, 0x01
    )

    private val mainExecutor = Executor { it.run() }
    private val DNS_MEDIA_TYPE = "application/dns-message".toMediaType()

    fun applyWebViewProxy(proxyConfig: CustomProxyConfig?) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
        runCatching {
            val controller = ProxyController.getInstance()
            if (proxyConfig == null || !proxyConfig.isValid) {
                controller.clearProxyOverride(mainExecutor) {}
            } else {
                val scheme = when (proxyConfig.type) {
                    ProxyType.HTTP -> "http"
                    ProxyType.SOCKS5 -> "socks5"
                }
                val rule = "$scheme://${proxyConfig.host.trim()}:${proxyConfig.port}"
                val config = ProxyConfig.Builder()
                    .addProxyRule(rule)
                    .addBypassRule("<local>")
                    .build()
                controller.setProxyOverride(config, mainExecutor) {}
            }
        }
    }

    fun syncNetworkRouting(
        mode: PrivacyMode,
        profile: PrivacyServerProfile,
        customProxy: CustomProxyConfig,
        fallbackDoh: DohProvider = DohProvider.OFF
    ) {
        when (mode) {
            PrivacyMode.OFF -> {
                HttpClientProvider.setCustomProxy(null)
                HttpClientProvider.setDohProvider(fallbackDoh)
                applyWebViewProxy(null)
            }
            PrivacyMode.DOH_VPN -> {
                HttpClientProvider.setCustomProxy(null)
                HttpClientProvider.setDohProvider(DohProvider.fromProfile(profile))
                applyWebViewProxy(null)
            }
            PrivacyMode.CUSTOM_PROXY -> {
                val valid = customProxy.takeIf { it.isValid }
                HttpClientProvider.setDohProvider(DohProvider.fromProfile(profile))
                HttpClientProvider.setCustomProxy(valid)
                applyWebViewProxy(valid)
            }
        }
    }

    fun needsVpnConsent(context: Context) = VpnService.prepare(context)

    suspend fun measureDohLatencyMs(
        client: OkHttpClient = HttpClientProvider.probeClient,
        profile: PrivacyServerProfile
    ): Long = withContext(Dispatchers.IO) {
        val start = System.nanoTime()
        runCatching {
            val req = Request.Builder()
                .url(profile.dohUrl)
                .header("Accept", "application/dns-message")
                .post(DNS_WIRE_PROBE.toRequestBody(DNS_MEDIA_TYPE))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext -1L
                resp.body?.bytes()
            }
            ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
        }.getOrDefault(-1L)
    }

    suspend fun measureProxyLatencyMs(config: CustomProxyConfig): Long = withContext(Dispatchers.IO) {
        if (!config.isValid) return@withContext -1L
        val start = System.nanoTime()
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(config.host.trim(), config.port), 4_000)
            }
            ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
        }.getOrDefault(-1L)
    }

    suspend fun fetchAndImportFilterList(
        context: Context,
        url: String,
        adBlocker: AdBlocker
    ): Result<FilterParseSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url.trim()).get().build()
            val body = HttpClientProvider.probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} downloading rules")
                resp.body?.string().orEmpty()
            }
            if (body.isBlank()) throw IllegalStateException("Empty filter list")
            val summary = adBlocker.importFilterRules(body)
            val truncated = if (body.length > 1_500_000) {
                body.take(1_500_000).substringBeforeLast('\n')
            } else {
                body
            }
            File(context.filesDir, "custom_filters.txt").writeText(truncated)
            summary
        }
    }

    fun loadCachedFilterList(context: Context, adBlocker: AdBlocker) {
        runCatching {
            val file = File(context.filesDir, "custom_filters.txt")
            if (file.exists()) {
                adBlocker.importFilterRules(file.readText())
            }
        }
    }
}
