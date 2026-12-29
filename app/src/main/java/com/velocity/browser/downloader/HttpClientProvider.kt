package com.velocity.browser.downloader

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.util.concurrent.TimeUnit

enum class DohProvider(val id: String, val displayName: String) {
    OFF("off", "System DNS"),
    CLOUDFLARE("cloudflare", "Cloudflare (1.1.1.1)"),
    GOOGLE("google", "Google (8.8.8.8)");

    companion object {
        fun fromId(id: String?): DohProvider =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: OFF
    }
}

/**
 * Shared high-throughput OkHttpClient pool tuned for parallel HTTP/2 & HTTP/1.1 downloads,
 * with toggleable DNS-over-HTTPS (Cloudflare 1.1.1.1 / Google 8.8.8.8).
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
    private var currentProvider: DohProvider = DohProvider.OFF

    @Volatile
    private var _downloadClient: OkHttpClient = buildClient(DohProvider.OFF, readTimeoutSec = 30, connectTimeoutSec = 20)

    @Volatile
    private var _probeClient: OkHttpClient = buildClient(DohProvider.OFF, readTimeoutSec = 15, connectTimeoutSec = 15)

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
        _downloadClient = buildClient(provider, readTimeoutSec = 30, connectTimeoutSec = 20)
        _probeClient = buildClient(provider, readTimeoutSec = 15, connectTimeoutSec = 15)
    }

    private fun buildClient(
        provider: DohProvider,
        readTimeoutSec: Long,
        connectTimeoutSec: Long
    ): OkHttpClient {
        val dns = createDns(provider)
        return OkHttpClient.Builder()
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
            .build()
    }

    private fun createDns(provider: DohProvider): Dns {
        return when (provider) {
            DohProvider.OFF -> Dns.SYSTEM
            DohProvider.CLOUDFLARE -> runCatching {
                DnsOverHttps.Builder()
                    .client(bootstrapClient)
                    .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
                    .bootstrapDnsHosts(
                        InetAddress.getByName("1.1.1.1"),
                        InetAddress.getByName("1.0.0.1")
                    )
                    .includeIPv6(true)
                    .build()
            }.getOrDefault(Dns.SYSTEM)
            DohProvider.GOOGLE -> runCatching {
                DnsOverHttps.Builder()
                    .client(bootstrapClient)
                    .url("https://dns.google/dns-query".toHttpUrl())
                    .bootstrapDnsHosts(
                        InetAddress.getByName("8.8.8.8"),
                        InetAddress.getByName("8.8.4.4")
                    )
                    .includeIPv6(true)
                    .build()
            }.getOrDefault(Dns.SYSTEM)
        }
    }
}
