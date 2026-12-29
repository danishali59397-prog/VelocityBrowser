package com.velocity.browser.downloader

import com.velocity.browser.privacy.CustomProxyConfig
import com.velocity.browser.privacy.PrivacyServerProfile
import com.velocity.browser.privacy.ProxyType
import okhttp3.Authenticator
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

enum class DohProvider(val id: String, val displayName: String) {
    QUAD9("quad9", "Quad9 (No-Log)"),
    ADGUARD("adguard", "AdGuard Shield"),
    CLOUDFLARE("cloudflare", "Cloudflare (1.1.1.1)"),
    GOOGLE("google", "Google (Opt-In)"),
    OFF("off", "System DNS");

    companion object {
        fun fromId(id: String?): DohProvider =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: QUAD9

        fun fromProfile(profile: PrivacyServerProfile): DohProvider = when (profile) {
            PrivacyServerProfile.QUAD9 -> QUAD9
            PrivacyServerProfile.ADGUARD -> ADGUARD
            PrivacyServerProfile.CLOUDFLARE -> CLOUDFLARE
            PrivacyServerProfile.GOOGLE -> GOOGLE
        }
    }
}

/**
 * Shared high-throughput OkHttpClient pool tuned for parallel HTTP/2 & HTTP/1.1 downloads,
 * defaulting to zero-log non-Google Quad9 DNS-over-HTTPS with AdGuard/Cloudflare options
 * and optional custom HTTP/SOCKS5/Orbot proxy (bypassed by default on downloads).
 */
object HttpClientProvider {
    private val sharedPool = ConnectionPool(
        maxIdleConnections = 32,
        keepAliveDuration = 5,
        timeUnit = TimeUnit.MINUTES
    )

    private val sharedDispatcher = Dispatcher().apply {
        maxRequests = 128
        maxRequestsPerHost = 32
    }

    private val bootstrapClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(sharedPool)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var currentProvider: DohProvider = DohProvider.QUAD9

    @Volatile
    private var currentProxy: CustomProxyConfig? = null

    @Volatile
    private var _downloadClient: OkHttpClient = buildClient(DohProvider.QUAD9, null, 30, 20)

    @Volatile
    private var _probeClient: OkHttpClient = buildClient(DohProvider.QUAD9, null, 15, 15)

    val downloadClient: OkHttpClient
        get() = _downloadClient

    val probeClient: OkHttpClient
        get() = _probeClient

    val activeDohProvider: DohProvider
        get() = currentProvider

    @Synchronized
    fun setDohProvider(provider: DohProvider) {
        if (currentProvider == provider) return
        currentProvider = provider
        rebuildClients()
    }

    @Synchronized
    fun setCustomProxy(proxy: CustomProxyConfig?) {
        val activeProxy = proxy?.takeIf { it.isValid }
        if (currentProxy == activeProxy) return
        currentProxy = activeProxy
        rebuildClients()
    }

    private fun rebuildClients() {
        val downloadProxy = currentProxy?.takeUnless { it.bypassForDownloads }
        _downloadClient = buildClient(currentProvider, downloadProxy, readTimeoutSec = 30, connectTimeoutSec = 20)
        _probeClient = buildClient(currentProvider, currentProxy, readTimeoutSec = 15, connectTimeoutSec = 15)
    }

    private fun buildClient(
        provider: DohProvider,
        proxyConfig: CustomProxyConfig?,
        readTimeoutSec: Long,
        connectTimeoutSec: Long
    ): OkHttpClient {
        val dns = createDns(provider)
        val builder = OkHttpClient.Builder()
            .connectionPool(sharedPool)
            .dispatcher(sharedDispatcher)
            .dns(dns)
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)

        if (proxyConfig != null && proxyConfig.isValid) {
            val javaType = when (proxyConfig.type) {
                ProxyType.HTTP -> Proxy.Type.HTTP
                ProxyType.SOCKS5 -> Proxy.Type.SOCKS
            }
            builder.proxy(Proxy(javaType, InetSocketAddress.createUnresolved(proxyConfig.host, proxyConfig.port)))
            if (proxyConfig.username.isNotBlank() && proxyConfig.type == ProxyType.HTTP) {
                val credential = Credentials.basic(proxyConfig.username, proxyConfig.password)
                builder.proxyAuthenticator(Authenticator { _, response ->
                    response.request.newBuilder()
                        .header("Proxy-Authorization", credential)
                        .build()
                })
            }
        }
        return builder.build()
    }

    private fun createDns(provider: DohProvider): Dns {
        val profile = when (provider) {
            DohProvider.OFF -> return Dns.SYSTEM
            DohProvider.CLOUDFLARE -> PrivacyServerProfile.CLOUDFLARE
            DohProvider.ADGUARD -> PrivacyServerProfile.ADGUARD
            DohProvider.QUAD9 -> PrivacyServerProfile.QUAD9
            DohProvider.GOOGLE -> PrivacyServerProfile.GOOGLE
        }
        return runCatching {
            val ips = profile.bootstrapIps.map { InetAddress.getByName(it) }
            DnsOverHttps.Builder()
                .client(bootstrapClient)
                .url(profile.dohUrl.toHttpUrl())
                .bootstrapDnsHosts(ips)
                .includeIPv6(true)
                .build()
        }.getOrDefault(Dns.SYSTEM)
    }
}
