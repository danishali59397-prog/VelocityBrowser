package com.velocity.browser.privacy

import androidx.compose.runtime.Immutable
import com.velocity.browser.browser.BrowserSettings
import com.velocity.browser.browser.SearchEngine
import com.velocity.browser.downloader.DohProvider

enum class GhostTier(val label: String) {
    GHOST("GHOST"),
    STEALTH("STEALTH"),
    HARDENED("HARDENED"),
    STANDARD("STANDARD"),
    EXPOSED("EXPOSED")
}

@Immutable
data class PrivacyCheckItem(
    val label: String,
    val points: Int,
    val active: Boolean
)

@Immutable
data class PrivacyScoreReport(
    val score: Int,
    val tier: GhostTier,
    val checks: List<PrivacyCheckItem>
)

/**
 * Computes a deterministic 0..100 Ghost Privacy Score reflecting the active protection layers.
 */
object PrivacyScoreCalculator {

    fun evaluate(
        settings: BrowserSettings,
        isVpnOrProxyConnected: Boolean
    ): PrivacyScoreReport {
        val isPrivateSearch = settings.searchEngine != SearchEngine.GOOGLE
        val isPrivateDoh = settings.dohProvider != DohProvider.OFF && settings.dohProvider != DohProvider.GOOGLE
        val hasNetworkShield = isVpnOrProxyConnected || isPrivateDoh
        val hasAntiFpAndRtc = settings.antiFingerprintEnabled && settings.webrtcBlockEnabled
        val hasOsPrivacy = settings.screenStealthEnabled || settings.autoWipeOnExit

        val checks = listOf(
            PrivacyCheckItem("Ad & Tracker Blocker", 15, settings.adBlockEnabled),
            PrivacyCheckItem("Cosmetic Element Hiding", 5, settings.cosmeticFilteringEnabled),
            PrivacyCheckItem("Popunder & Redirect Shield", 10, settings.popupBlockerEnabled),
            PrivacyCheckItem("HTTPS-Only Enforcement", 10, settings.httpsOnlyMode),
            PrivacyCheckItem("Zero-Google Safe Browsing Off", 10, settings.ghostPrivacyEnabled),
            PrivacyCheckItem(
                "Anti-Fingerprint & WebRTC Block",
                15,
                hasAntiFpAndRtc
            ),
            PrivacyCheckItem(
                "URL Stripper + GPC / DNT",
                10,
                settings.stripTrackingParamsEnabled && settings.ghostPrivacyEnabled
            ),
            PrivacyCheckItem("Private Search Engine", 10, isPrivateSearch),
            PrivacyCheckItem("Non-Google DoH / VPN / Proxy", 10, hasNetworkShield),
            PrivacyCheckItem("Screen Stealth / Auto-Wipe", 5, hasOsPrivacy)
        )

        val partialFp = if (!hasAntiFpAndRtc && (settings.antiFingerprintEnabled || settings.webrtcBlockEnabled)) 8 else 0
        val partialGpc = if (!(settings.stripTrackingParamsEnabled && settings.ghostPrivacyEnabled) &&
            (settings.stripTrackingParamsEnabled || settings.ghostPrivacyEnabled)
        ) 5 else 0

        val score = (checks.filter { it.active }.sumOf { it.points } + partialFp + partialGpc).coerceIn(0, 100)
        val tier = when {
            score >= 90 -> GhostTier.GHOST
            score >= 75 -> GhostTier.STEALTH
            score >= 60 -> GhostTier.HARDENED
            score >= 40 -> GhostTier.STANDARD
            else -> GhostTier.EXPOSED
        }
        return PrivacyScoreReport(score = score, tier = tier, checks = checks)
    }
}
