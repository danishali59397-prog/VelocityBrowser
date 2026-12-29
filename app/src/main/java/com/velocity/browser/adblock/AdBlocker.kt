package com.velocity.browser.adblock

import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Fast in-memory domain and URL pattern blocker for ads, trackers, and popups.
 * Lookups walk domain labels from full host up to the eTLD+1 in O(labels) using a HashSet.
 */
class AdBlocker(
    blockedDomains: Set<String> = DEFAULT_BLOCKED_DOMAINS,
    blockedPatterns: List<String> = DEFAULT_BLOCKED_PATTERNS,
    popupDomains: Set<String> = DEFAULT_POPUP_DOMAINS
) {
    private val domainSet: HashSet<String> = HashSet<String>(blockedDomains.size * 2).apply {
        blockedDomains.forEach { add(it.lowercase(Locale.ROOT).removePrefix("www.")) }
    }
    private val popupSet: HashSet<String> = HashSet<String>(popupDomains.size * 2).apply {
        popupDomains.forEach { add(it.lowercase(Locale.ROOT).removePrefix("www.")) }
    }
    private val patternList: List<String> = blockedPatterns.map { it.lowercase(Locale.ROOT) }
    private val allowlistedSites: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    var globalEnabled: Boolean = true

    @Volatile
    var popupBlockerEnabled: Boolean = true

    fun setSiteAllowlisted(siteHost: String?, allowlisted: Boolean) {
        val normalized = normalizeHost(siteHost) ?: return
        if (allowlisted) {
            allowlistedSites.add(normalized)
        } else {
            allowlistedSites.remove(normalized)
        }
    }

    fun isSiteAllowlisted(siteHostOrUrl: String?): Boolean {
        val host = extractHost(siteHostOrUrl) ?: return false
        return matchesDomainSet(host, allowlistedSites)
    }

    fun shouldBlockRequest(requestUrl: String, pageUrl: String? = null): Boolean {
        if (!globalEnabled) return false
        if (requestUrl.isBlank()) return false
        val lowerUrl = requestUrl.lowercase(Locale.ROOT)
        if (!lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://")) return false

        if (isSiteAllowlisted(pageUrl)) return false

        val requestHost = extractHost(lowerUrl) ?: return false
        if (matchesDomainSet(requestHost, domainSet)) return true
        if (matchesDomainSet(requestHost, popupSet)) return true

        for (pattern in patternList) {
            if (lowerUrl.contains(pattern)) return true
        }
        return false
    }

    fun shouldBlockPopup(targetUrl: String, sourcePageUrl: String? = null): Boolean {
        if (!popupBlockerEnabled) return false
        if (isSiteAllowlisted(sourcePageUrl)) return false
        val lower = targetUrl.lowercase(Locale.ROOT)
        if (lower.isBlank() || lower == "about:blank") return false

        val targetHost = extractHost(lower) ?: return false
        val sourceHost = extractHost(sourcePageUrl)

        if (matchesDomainSet(targetHost, popupSet) || matchesDomainSet(targetHost, domainSet)) {
            return true
        }

        // Block suspicious cross-origin popup redirect patterns
        if (sourceHost != null && !isSameBaseDomain(sourceHost, targetHost)) {
            for (pattern in POPUP_REDIRECT_PATTERNS) {
                if (lower.contains(pattern)) return true
            }
        }
        return false
    }

    fun isAdDomain(hostOrUrl: String?): Boolean {
        val host = extractHost(hostOrUrl) ?: return false
        return matchesDomainSet(host, domainSet) || matchesDomainSet(host, popupSet)
    }

    private fun matchesDomainSet(host: String, set: Set<String>): Boolean {
        var current = host
        while (true) {
            if (set.contains(current)) return true
            val dot = current.indexOf('.')
            if (dot <= 0 || dot >= current.length - 1) return false
            current = current.substring(dot + 1)
        }
    }

    private fun isSameBaseDomain(a: String, b: String): Boolean {
        if (a == b) return true
        val partsA = a.split('.')
        val partsB = b.split('.')
        if (partsA.size < 2 || partsB.size < 2) return false
        return partsA.takeLast(2) == partsB.takeLast(2)
    }

    companion object {
        fun normalizeHost(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim().lowercase(Locale.ROOT).removePrefix("www.")
            return trimmed.trimEnd('.').takeIf { it.isNotEmpty() }
        }

        fun extractHost(urlOrHost: String?): String? {
            if (urlOrHost.isNullOrBlank()) return null
            val candidate = urlOrHost.trim()
            return try {
                val parsed = if (candidate.contains("://")) {
                    URI(candidate).host
                } else {
                    URI("https://$candidate").host
                }
                normalizeHost(parsed)
            } catch (_: Exception) {
                val noScheme = candidate.substringAfter("://")
                val hostPort = noScheme.substringBefore('/').substringBefore('?').substringBefore('#')
                val host = hostPort.substringBefore(':')
                normalizeHost(host)
            }
        }

        val DEFAULT_BLOCKED_DOMAINS: Set<String> = hashSetOf(
            // Ad networks & exchanges
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "googletagservices.com",
            "googletagmanager.com",
            "google-analytics.com",
            "analytics.google.com",
            "pagead2.googlesyndication.com",
            "adservice.google.com",
            "ads.google.com",
            "adnxs.com",
            "advertising.com",
            "adsrvr.org",
            "adroll.com",
            "adform.net",
            "adcolony.com",
            "admob.com",
            "adsafeprotected.com",
            "amazon-adsystem.com",
            "aax.amazon-adsystem.com",
            "bidswitch.net",
            "casalemedia.com",
            "criteo.com",
            "criteo.net",
            "demdex.net",
            "exoclick.com",
            "exosrv.com",
            "juicyads.com",
            "media.net",
            "moatads.com",
            "mopub.com",
            "openx.net",
            "outbrain.com",
            "pubmatic.com",
            "quantserve.com",
            "rubiconproject.com",
            "serving-sys.com",
            "scorecardresearch.com",
            "smartadserver.com",
            "spotxchange.com",
            "taboola.com",
            "tapjoy.com",
            "teads.tv",
            "trafficjunky.net",
            "unityads.unity3d.com",
            "vungle.com",
            "yieldmo.com",
            "zedo.com",
            "2mdn.net",
            "3lift.com",
            "adblade.com",
            "adbutter.net",
            "adcash.com",
            "adgear.com",
            "adition.com",
            "adjust.com",
            "adkernel.com",
            "admarvel.com",
            "admixer.net",
            "adskeeper.co.uk",
            "adsterra.com",
            "appnexus.com",
            "appsflyer.com",
            "bidvertiser.com",
            "buysellads.com",
            "chartboost.com",
            "clickadu.com",
            "connatix.com",
            "contextweb.com",
            "conversantmedia.com",
            "crwdcntrl.net",
            "exponential.com",
            "fastclick.net",
            "flashtalking.com",
            "hilltopads.com",
            "indexww.com",
            "inmobi.com",
            "lijit.com",
            "mgid.com",
            "monetizer101.com",
            "nativeads.com",
            "onclickads.net",
            "revcontent.com",
            "richpush.co",
            "sharethrough.com",
            "sovrn.com",
            "tribalfusion.com",
            "undertone.com",
            "zemanta.com",
            // Trackers & analytics
            "connect.facebook.net",
            "pixel.facebook.com",
            "an.facebook.com",
            "analytics.tiktok.com",
            "ads-twitter.com",
            "analytics.twitter.com",
            "bat.bing.com",
            "branch.io",
            "bugsnag.com",
            "clarity.ms",
            "crazyegg.com",
            "fullstory.com",
            "hotjar.com",
            "inspectlet.com",
            "krxd.net",
            "mathtag.com",
            "mixpanel.com",
            "mouseflow.com",
            "newrelic.com",
            "omtrdc.net",
            "optimizely.com",
            "pardot.com",
            "segment.io",
            "segment.com",
            "amplitude.com",
            "statcounter.com",
            "bluekai.com",
            "rlcdn.com",
            "tapad.com",
            "turn.com",
            "eyeota.net",
            "ads.yahoo.com",
            "analytics.yahoo.com",
            "ads.linkedin.com",
            "px.ads.linkedin.com"
        )

        val DEFAULT_POPUP_DOMAINS: Set<String> = hashSetOf(
            "popads.net",
            "popcash.net",
            "propellerads.com",
            "popmyads.com",
            "popundertotal.com",
            "popunder.net",
            "pushwoosh.com",
            "pushcrew.com",
            "adf.ly",
            "shorte.st",
            "ouo.io",
            "bc.vc",
            "linkvertise.com",
            "onclickalgo.com",
            "onclickmax.com",
            "onclickperformance.com",
            "realsrv.com",
            "syndication.exdynsrv.com",
            "a.exdynsrv.com",
            "go.oclasrv.com",
            "deloplen.com",
            "dolohen.com",
            "chaturbate.com",
            "highcpmgate.com",
            "highperformanceformat.com",
            "toprevenuegate.com",
            "effectivegatecpm.com"
        )

        val DEFAULT_BLOCKED_PATTERNS: List<String> = listOf(
            "/pagead/",
            "/adserver/",
            "/adsystem/",
            "/doubleclick/",
            "/googlesyndication/",
            "/popunder",
            "/popup.js",
            "/ads.js",
            "/adframe",
            "/bannerads/",
            "/sponsor/ad",
            "/tracking/pixel",
            "/collect?v=1&",
            "prebid.js",
            "vast.xml",
            "ima3.js",
            "amazon-adsystem"
        )

        private val POPUP_REDIRECT_PATTERNS: List<String> = listOf(
            "/popunder",
            "/pop.php",
            "zoneid=",
            "clickid=",
            "pop_id="
        )
    }
}
