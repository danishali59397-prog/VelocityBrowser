package com.velocity.browser.privacy

import androidx.compose.runtime.Immutable

enum class PrivacyServerProfile(
    val id: String,
    val displayName: String,
    val shortName: String,
    val subtitle: String,
    val dohUrl: String,
    val bootstrapIps: List<String>,
    val blocksAdsServerSide: Boolean = false
) {
    CLOUDFLARE(
        id = "cloudflare",
        displayName = "Cloudflare Privacy",
        shortName = "1.1.1.1",
        subtitle = "Fastest Encrypted DNS (DoH)",
        dohUrl = "https://cloudflare-dns.com/dns-query",
        bootstrapIps = listOf("1.1.1.1", "1.0.0.1")
    ),
    ADGUARD(
        id = "adguard",
        displayName = "AdGuard Shield",
        shortName = "AdGuard",
        subtitle = "Server-side Ad & Tracker Blocking",
        dohUrl = "https://dns.adguard-dns.com/dns-query",
        bootstrapIps = listOf("94.140.14.14", "94.140.15.15"),
        blocksAdsServerSide = true
    ),
    QUAD9(
        id = "quad9",
        displayName = "Quad9 Security",
        shortName = "Quad9",
        subtitle = "Malware & Phishing Defense + DNSSEC",
        dohUrl = "https://dns.quad9.net/dns-query",
        bootstrapIps = listOf("9.9.9.9", "149.112.112.112")
    ),
    GOOGLE(
        id = "google",
        displayName = "Google Anycast",
        shortName = "8.8.8.8",
        subtitle = "High-Availability Global DoH",
        dohUrl = "https://dns.google/dns-query",
        bootstrapIps = listOf("8.8.8.8", "8.8.4.4")
    );

    companion object {
        fun fromId(id: String?): PrivacyServerProfile =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: CLOUDFLARE
    }
}

enum class PrivacyMode(val id: String, val label: String) {
    OFF("off", "Direct"),
    DOH_VPN("doh_vpn", "DNS Shield VPN"),
    CUSTOM_PROXY("custom_proxy", "Custom Proxy");

    companion object {
        fun fromId(id: String?): PrivacyMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: OFF
    }
}

enum class ProxyType(val id: String, val label: String) {
    HTTP("http", "HTTP"),
    SOCKS5("socks5", "SOCKS5");

    companion object {
        fun fromId(id: String?): ProxyType =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SOCKS5
    }
}

enum class VpnConnectionState(val label: String) {
    DISCONNECTED("Direct"),
    CONNECTING("Connecting…"),
    CONNECTED("Protected"),
    ERROR("Attention")
}

@Immutable
data class CustomProxyConfig(
    val type: ProxyType = ProxyType.SOCKS5,
    val host: String = "",
    val port: Int = 1080,
    val username: String = "",
    val password: String = "",
    val bypassForDownloads: Boolean = true
) {
    val isValid: Boolean
        get() = host.isNotBlank() && port in 1..65535
}

@Immutable
data class PrivacyTelemetry(
    val state: VpnConnectionState = VpnConnectionState.DISCONNECTED,
    val mode: PrivacyMode = PrivacyMode.OFF,
    val activeProfile: PrivacyServerProfile = PrivacyServerProfile.CLOUDFLARE,
    val dnsQueriesHandled: Long = 0L,
    val dnsAdsBlocked: Long = 0L,
    val latencyMs: Long = -1L,
    val errorMessage: String? = null
)
