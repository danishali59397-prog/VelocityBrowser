package com.velocity.browser.adblock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockerTest {

    @Test
    fun `blocks known ad and tracker domains and their subdomains`() {
        val blocker = AdBlocker()
        assertTrue(blocker.shouldBlockRequest("https://doubleclick.net/pixel.js", "https://example.com"))
        assertTrue(blocker.shouldBlockRequest("https://ad.doubleclick.net/ddm/trackimp", "https://example.com"))
        assertTrue(blocker.shouldBlockRequest("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", "https://news.com"))
        assertTrue(blocker.shouldBlockRequest("https://www.google-analytics.com/analytics.js", "https://blog.org"))
    }

    @Test
    fun `blocks ad URL patterns on non-listed hosts`() {
        val blocker = AdBlocker()
        assertTrue(blocker.shouldBlockRequest("https://cdn.example.net/scripts/prebid.js", "https://example.com"))
        assertTrue(blocker.shouldBlockRequest("https://site.org/adserver/banner.html", "https://site.org"))
        assertTrue(blocker.shouldBlockRequest("https://site.org/assets/popunder.min.js", "https://site.org"))
    }

    @Test
    fun `does not block legitimate website resources`() {
        val blocker = AdBlocker()
        assertFalse(blocker.shouldBlockRequest("https://github.com/assets/main.js", "https://github.com"))
        assertFalse(blocker.shouldBlockRequest("https://upload.wikimedia.org/image.png", "https://en.wikipedia.org"))
        assertFalse(blocker.shouldBlockRequest("https://cdn.videos.org/movie.mp4", "https://videos.org"))
    }

    @Test
    fun `respects per-site allowlist toggle`() {
        val blocker = AdBlocker()
        val adUrl = "https://doubleclick.net/banner.js"
        assertTrue(blocker.shouldBlockRequest(adUrl, "https://www.example.com/article"))

        blocker.setSiteAllowlisted("example.com", true)
        assertFalse(blocker.shouldBlockRequest(adUrl, "https://www.example.com/article"))
        assertTrue(blocker.shouldBlockRequest(adUrl, "https://other-site.com"))

        blocker.setSiteAllowlisted("example.com", false)
        assertTrue(blocker.shouldBlockRequest(adUrl, "https://example.com/article"))
    }

    @Test
    fun `blocks popups from known popup networks and cross-origin redirect patterns`() {
        val blocker = AdBlocker()
        assertTrue(blocker.shouldBlockPopup("https://popads.net/pop?id=1", "https://streaming.example"))
        assertTrue(blocker.shouldBlockPopup("https://suspicious.xyz/pop.php?zoneid=99", "https://streaming.example"))
        assertFalse(blocker.shouldBlockPopup("https://github.com/settings", "https://github.com/explore"))
    }

    @Test
    fun `disabling global blocker allows requests`() {
        val blocker = AdBlocker()
        blocker.globalEnabled = false
        assertFalse(blocker.shouldBlockRequest("https://doubleclick.net/ad.js", "https://example.com"))
    }

    @Test
    fun `blocks unsolicited popups and fake intent or market redirects`() {
        val blocker = AdBlocker()
        assertTrue(blocker.shouldBlockPopup("https://legit.example.com", "https://site.org", isUserGesture = false))
        assertTrue(blocker.shouldBlockRedirect("intent://scan/#Intent;scheme=zxing;end", "https://movies.example"))
        assertTrue(blocker.shouldBlockRedirect("market://details?id=com.spam.app", "https://movies.example"))
        assertTrue(blocker.shouldBlockRedirect("https://promo.xyz/redirect.php?z=123", "https://movies.example"))
        assertFalse(blocker.shouldBlockRedirect("https://movies.example/watch/2", "https://movies.example/watch/1"))
    }

    @Test
    fun `blocks tracker domains at DNS layer and increments DNS counter`() {
        val blocker = AdBlocker()
        assertTrue(blocker.shouldBlockDnsHost("telemetry.doubleclick.net."))
        assertTrue(blocker.shouldBlockDnsHost("POPADS.NET"))
        assertFalse(blocker.shouldBlockDnsHost("github.com"))
        assertTrue(blocker.blockedDnsCount.get() >= 2L)

        blocker.setSiteAllowlisted("doubleclick.net", true)
        assertFalse(blocker.shouldBlockDnsHost("ads.doubleclick.net"))
    }

    @Test
    fun `imports EasyList, hosts-file, path pattern, and cosmetic rules safely`() {
        val blocker = AdBlocker()
        val raw = """
            ! EasyList header comment
            #hosts comment without space
            # hosts comment with space
            [Adblock Plus 2.0]
            @@||allowed.example.com^
            ||new-tracker.example^${'$'}third-party
            0.0.0.0 bad-host.example.org
            127.0.0.1 localhost
            /custom-ad-path/
            ##.promo-overlay
            ##.bad{injection}
            ##.bad"quote
        """.trimIndent()

        val summary = blocker.importFilterRules(raw)
        assertTrue(summary.domainsAdded == 2)
        assertTrue(summary.patternsAdded == 1)
        assertTrue(summary.cosmeticSelectorsAdded == 1)

        assertTrue(blocker.shouldBlockDnsHost("sub.new-tracker.example"))
        assertTrue(blocker.shouldBlockRequest("https://bad-host.example.org/pixel.gif", "https://news.org"))
        assertTrue(blocker.shouldBlockRequest("https://site.org/custom-ad-path/banner.js", "https://site.org"))
        assertFalse(blocker.shouldBlockDnsHost("localhost"))
        assertFalse(blocker.shouldBlockDnsHost("allowed.example.com"))

        val script = blocker.buildCosmeticHideScript("https://news.org")
        assertTrue(script != null && script.contains(".promo-overlay"))
        assertFalse(script!!.contains(".bad{injection}"))
        assertFalse(script.contains(".bad\"quote"))
    }

    @Test
    fun `disables cosmetic hiding script when allowlisted or turned off`() {
        val blocker = AdBlocker()
        assertTrue(blocker.buildCosmeticHideScript("https://example.com") != null)

        blocker.setSiteAllowlisted("example.com", true)
        assertFalse(blocker.buildCosmeticHideScript("https://www.example.com/page") != null)

        blocker.setSiteAllowlisted("example.com", false)
        blocker.cosmeticFilteringEnabled = false
        assertFalse(blocker.buildCosmeticHideScript("https://example.com") != null)
    }
}

