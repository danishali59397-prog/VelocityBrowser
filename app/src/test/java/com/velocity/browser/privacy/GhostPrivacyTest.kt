package com.velocity.browser.privacy

import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.browser.BrowserSettings
import com.velocity.browser.browser.SearchEngine
import com.velocity.browser.downloader.DohProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GhostPrivacyTest {

    @Test
    fun `strips tracking query parameters while keeping functional params and fragment`() {
        val raw = "https://example.com/watch?v=abc123&utm_source=twitter&utm_medium=social&gclid=Cj0KC&fbclid=IwAR&igshid=xyz&si=share99&ref=home&t=42s#comments"
        val res = UrlSanitizer.sanitize(raw)

        assertEquals("https://example.com/watch?v=abc123&t=42s#comments", res.url)
        assertEquals(7, res.strippedCount)
    }

    @Test
    fun `returns original URL untouched when no tracking params exist or all are legitimate`() {
        val signedDownload = "https://cdn.example.org/movie.mp4?token=secret&expires=199999&signature=abc"
        val res = UrlSanitizer.sanitize(signedDownload)
        assertEquals(signedDownload, res.url)
        assertEquals(0, res.strippedCount)

        val allTrackers = "https://news.example.com/article?utm_campaign=launch&mc_cid=99#top"
        val res2 = UrlSanitizer.sanitize(allTrackers)
        assertEquals("https://news.example.com/article#top", res2.url)
        assertEquals(2, res2.strippedCount)
    }

    @Test
    fun `strips cross-origin referer while injecting Sec-GPC and DNT headers`() {
        assertTrue(UrlSanitizer.isCrossOrigin("https://tracker.org/page", "https://news.example.com/a"))
        assertFalse(UrlSanitizer.isCrossOrigin("https://sub.example.com/b", "https://www.example.com/a"))

        val crossHeaders = UrlSanitizer.buildPrivacyHeaders(
            targetUrl = "https://other.org/x",
            previousUrl = "https://origin.com/y",
            enabled = true
        )
        assertEquals("1", crossHeaders["Sec-GPC"])
        assertEquals("1", crossHeaders["DNT"])
        assertEquals("", crossHeaders["Referer"])

        val sameHeaders = UrlSanitizer.buildPrivacyHeaders(
            targetUrl = "https://origin.com/z",
            previousUrl = "https://origin.com/y",
            enabled = true
        )
        assertEquals("https://origin.com/y", sameHeaders["Referer"])

        assertTrue(UrlSanitizer.buildPrivacyHeaders("https://a.com", "https://b.com", enabled = false).isEmpty())
    }

    @Test
    fun `generates document-start anti-fingerprint and WebRTC block JS script`() {
        val script = AntiFingerprintShield.buildDocumentStartScript(
            sessionSeed = 4242,
            antiFingerprintEnabled = true,
            webrtcBlockEnabled = true,
            gpcEnabled = true
        )
        assertNotNull(script)
        script!!
        assertTrue(script.contains("globalPrivacyControl"))
        assertTrue(script.contains("RTCPeerConnection"))
        assertTrue(script.contains("getImageData"))
        assertTrue(script.contains("Generic Vendor"))
        assertTrue(script.contains("AudioBuffer"))
        assertTrue(script.contains("sendBeacon"))
        assertTrue(script.contains("vSeed=4242"))

        assertNull(
            AntiFingerprintShield.buildDocumentStartScript(
                sessionSeed = 1,
                antiFingerprintEnabled = false,
                webrtcBlockEnabled = false,
                gpcEnabled = false
            )
        )
    }

    @Test
    fun `privacy-first defaults score GHOST tier and Google stays opt-in`() {
        val defaults = BrowserSettings()
        assertEquals(SearchEngine.DUCKDUCKGO, defaults.searchEngine)
        assertEquals(SearchEngine.DUCKDUCKGO, SearchEngine.fromId(null))
        assertEquals(DohProvider.QUAD9, defaults.dohProvider)
        assertEquals(PrivacyServerProfile.QUAD9, defaults.privacyProfile)
        assertTrue(defaults.ghostPrivacyEnabled)
        assertTrue(defaults.antiFingerprintEnabled)
        assertTrue(defaults.webrtcBlockEnabled)
        assertTrue(defaults.stripTrackingParamsEnabled)
        assertFalse(defaults.screenStealthEnabled)
        assertFalse(defaults.networkSuggestionsEnabled)
        assertTrue(CustomProxyConfig.ORBOT_TOR_PRESET.isValid)
        assertEquals(9050, CustomProxyConfig.ORBOT_TOR_PRESET.port)

        val defaultReport = PrivacyScoreCalculator.evaluate(defaults, isVpnOrProxyConnected = false)
        assertEquals(95, defaultReport.score)
        assertEquals(GhostTier.GHOST, defaultReport.tier)

        val stealthReport = PrivacyScoreCalculator.evaluate(
            defaults.copy(screenStealthEnabled = true),
            isVpnOrProxyConnected = false
        )
        assertEquals(100, stealthReport.score)
        assertEquals(GhostTier.GHOST, stealthReport.tier)

        val degraded = defaults.copy(
            adBlockEnabled = false,
            ghostPrivacyEnabled = false,
            antiFingerprintEnabled = false,
            webrtcBlockEnabled = false,
            stripTrackingParamsEnabled = false,
            screenStealthEnabled = false,
            searchEngine = SearchEngine.GOOGLE,
            dohProvider = DohProvider.GOOGLE
        )
        val lowReport = PrivacyScoreCalculator.evaluate(degraded, isVpnOrProxyConnected = false)
        assertTrue(lowReport.score < 40)
        assertEquals(GhostTier.EXPOSED, lowReport.tier)
    }

    @Test
    fun `expanded blocker catches Google telemetry, Meta pixel, CNAME and fingerprint scripts`() {
        val blocker = AdBlocker()
        assertTrue(blocker.shouldBlockRequest("https://region1.google-analytics.com/g/collect", "https://site.com"))
        assertTrue(blocker.shouldBlockRequest("https://www.googletagmanager.com/gtag/js?id=G-123", "https://site.com"))
        assertTrue(blocker.shouldBlockRequest("https://tr.facebook.com/pixel", "https://shop.com"))
        assertTrue(blocker.shouldBlockRequest("https://fpcdn.io/v3/agent.js", "https://bank.example"))
        assertTrue(blocker.shouldBlockRequest("https://site.com/assets/fp.min.js", "https://site.com"))
        assertTrue(blocker.shouldBlockRequest("https://site.com/cdn-cgi/rum", "https://site.com"))
        assertTrue(blocker.shouldBlockDnsHost("safebrowsing.googleapis.com"))
        assertTrue(blocker.shouldBlockDnsHost("firebaselogging-pa.googleapis.com"))
        // Must not break normal CDN/downloads
        assertFalse(blocker.shouldBlockRequest("https://github.com/releases/download/v1/app.apk", "https://github.com"))
        assertFalse(blocker.shouldBlockRequest("https://cdn.videos.org/clip.mp4?token=123", "https://videos.org"))
    }
}
