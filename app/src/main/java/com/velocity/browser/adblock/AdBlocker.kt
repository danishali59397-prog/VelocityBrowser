package com.velocity.browser.adblock

import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

data class FilterParseSummary(
    val domainsAdded: Int,
    val patternsAdded: Int,
    val cosmeticSelectorsAdded: Int
)

/**
 * High-speed ad, tracker, telemetry, popup, fake-redirect, and cosmetic element blocker.
 *
 * - Domain lookups walk labels from full host up to eTLD+1 in O(labels) via HashSet.
 * - Supports importing hosts-file (`0.0.0.0 host`) and EasyList (`||host^`, `##.selector`) rules.
 * - Exposes thread-safe telemetry counters for per-tab, per-session, and DNS-layer blocking.
 */
class AdBlocker(
    blockedDomains: Set<String> = DEFAULT_BLOCKED_DOMAINS,
    blockedPatterns: List<String> = DEFAULT_BLOCKED_PATTERNS,
    popupDomains: Set<String> = DEFAULT_POPUP_DOMAINS
) {
    private val domainSet: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply {
        blockedDomains.forEach { add(it.lowercase(Locale.ROOT).removePrefix("www.")) }
    }
    private val popupSet: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply {
        popupDomains.forEach { add(it.lowercase(Locale.ROOT).removePrefix("www.")) }
    }
    private val patternList: CopyOnWriteArrayList<String> = CopyOnWriteArrayList(
        blockedPatterns.map { it.lowercase(Locale.ROOT) }
    )
    private val cosmeticSelectors: CopyOnWriteArrayList<String> = CopyOnWriteArrayList(
        DEFAULT_COSMETIC_SELECTORS
    )
    private val allowlistedSites: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val customBlockedDomains: MutableSet<String> = ConcurrentHashMap.newKeySet()

    val blockedRequestsCount = AtomicLong(0L)
    val blockedPopupsCount = AtomicLong(0L)
    val blockedDnsCount = AtomicLong(0L)

    @Volatile
    var globalEnabled: Boolean = true

    @Volatile
    var popupBlockerEnabled: Boolean = true

    @Volatile
    var cosmeticFilteringEnabled: Boolean = true

    fun totalRuleCount(): Int = domainSet.size + popupSet.size + patternList.size + cosmeticSelectors.size

    fun setAllowlistedSites(sites: Set<String>) {
        allowlistedSites.clear()
        sites.forEach { normalizeHost(it)?.let(allowlistedSites::add) }
    }

    fun getAllowlistedSites(): Set<String> = allowlistedSites.toSet()

    fun setCustomBlockedDomains(domains: Set<String>) {
        customBlockedDomains.forEach { domainSet.remove(it) }
        customBlockedDomains.clear()
        domains.forEach { raw ->
            normalizeHost(raw)?.takeIf { isValidDomain(it) }?.let {
                customBlockedDomains.add(it)
                domainSet.add(it)
            }
        }
    }

    fun getCustomBlockedDomains(): Set<String> = customBlockedDomains.toSet()

    fun setSiteAllowlisted(siteHost: String?, allowlisted: Boolean) {
        val normalized = normalizeHost(siteHost) ?: return
        if (allowlisted) allowlistedSites.add(normalized) else allowlistedSites.remove(normalized)
    }

    fun isSiteAllowlisted(siteHostOrUrl: String?): Boolean {
        val host = extractHost(siteHostOrUrl) ?: return false
        return matchesDomainSet(host, allowlistedSites)
    }

    /**
     * Checks a raw DNS hostname (used by PrivacyVpnService before any TCP handshake starts).
     */
    fun shouldBlockDnsHost(hostname: String): Boolean {
        if (!globalEnabled) return false
        val normalized = normalizeHost(hostname) ?: return false
        if (isSiteAllowlisted(normalized)) return false
        val blocked = matchesDomainSet(normalized, domainSet) || matchesDomainSet(normalized, popupSet)
        if (blocked) blockedDnsCount.incrementAndGet()
        return blocked
    }

    fun shouldBlockRequest(requestUrl: String, pageUrl: String? = null): Boolean {
        if (!globalEnabled) return false
        if (requestUrl.isBlank()) return false
        val lowerUrl = requestUrl.lowercase(Locale.ROOT)
        if (!lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://")) return false
        if (isSiteAllowlisted(pageUrl)) return false

        val requestHost = extractHost(lowerUrl) ?: return false
        if (matchesDomainSet(requestHost, domainSet) || matchesDomainSet(requestHost, popupSet)) {
            blockedRequestsCount.incrementAndGet()
            return true
        }

        for (pattern in patternList) {
            if (lowerUrl.contains(pattern)) {
                blockedRequestsCount.incrementAndGet()
                return true
            }
        }
        return false
    }

    fun shouldBlockPopup(
        targetUrl: String,
        sourcePageUrl: String? = null,
        isUserGesture: Boolean = true
    ): Boolean {
        if (!popupBlockerEnabled) return false
        if (!isUserGesture) {
            blockedPopupsCount.incrementAndGet()
            return true
        }
        if (isSiteAllowlisted(sourcePageUrl)) return false

        val lower = targetUrl.lowercase(Locale.ROOT)
        if (lower.isBlank() || lower == "about:blank") return false
        if (isFakeSchemeOrRedirect(lower)) {
            blockedPopupsCount.incrementAndGet()
            return true
        }

        val targetHost = extractHost(lower) ?: return false
        val sourceHost = extractHost(sourcePageUrl)

        if (matchesDomainSet(targetHost, popupSet) || matchesDomainSet(targetHost, domainSet)) {
            blockedPopupsCount.incrementAndGet()
            return true
        }

        if (sourceHost != null && !isSameBaseDomain(sourceHost, targetHost)) {
            for (pattern in POPUP_REDIRECT_PATTERNS) {
                if (lower.contains(pattern)) {
                    blockedPopupsCount.incrementAndGet()
                    return true
                }
            }
            if (SUSPICIOUS_REDIRECT_TLDS.any { targetHost.endsWith(it) } &&
                (lower.contains("redirect") || lower.contains("click") || lower.contains("offer"))
            ) {
                blockedPopupsCount.incrementAndGet()
                return true
            }
        }
        return false
    }

    fun shouldBlockRedirect(targetUrl: String, sourcePageUrl: String?): Boolean {
        if (!popupBlockerEnabled || isSiteAllowlisted(sourcePageUrl)) return false
        val lower = targetUrl.lowercase(Locale.ROOT)
        if (isFakeSchemeOrRedirect(lower)) {
            blockedPopupsCount.incrementAndGet()
            return true
        }
        val targetHost = extractHost(lower) ?: return false
        val sourceHost = extractHost(sourcePageUrl)
        if (sourceHost != null && isSameBaseDomain(sourceHost, targetHost)) return false
        if (matchesDomainSet(targetHost, popupSet)) {
            blockedPopupsCount.incrementAndGet()
            return true
        }
        val match = POPUP_REDIRECT_PATTERNS.any { lower.contains(it) }
        if (match) blockedPopupsCount.incrementAndGet()
        return match
    }

    fun isAdDomain(hostOrUrl: String?): Boolean {
        val host = extractHost(hostOrUrl) ?: return false
        return matchesDomainSet(host, domainSet) || matchesDomainSet(host, popupSet)
    }

    /**
     * Imports rules from EasyList / AdGuard / hosts-file format without throwing on malformed lines.
     */
    fun importFilterRules(rawText: String, maxRules: Int = 50_000): FilterParseSummary {
        var domainsAdded = 0
        var patternsAdded = 0
        var cosmeticsAdded = 0
        var processed = 0

        val existingPatterns = HashSet(patternList)
        val existingCosmetics = HashSet(cosmeticSelectors)
        val newPatterns = mutableListOf<String>()
        val newCosmetics = mutableListOf<String>()

        for (rawLine in rawText.lineSequence()) {
            if (processed >= maxRules) break
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("!") || (line.startsWith("#") && !line.startsWith("##")) || line.startsWith("[")) continue
            if (line.startsWith("@@")) continue // Ignore whitelist overrides in basic importer

            // Global cosmetic selector rule: ##.ad-banner
            if (line.startsWith("##")) {
                val selector = line.substring(2).trim()
                if (selector.length in 2..120 &&
                    selector.none { it == '"' || it == '\'' || it == '\\' || it == '{' || it == '}' } &&
                    existingCosmetics.add(selector)
                ) {
                    newCosmetics.add(selector)
                    cosmeticsAdded++
                    processed++
                }
                continue
            }

            // EasyList domain rule: ||example.com^ or ||example.com^$third-party
            if (line.startsWith("||")) {
                val withoutPrefix = line.substring(2).substringBefore('$').substringBefore('^').substringBefore('/')
                val host = normalizeHost(withoutPrefix)
                if (host != null && isValidDomain(host) && domainSet.add(host)) {
                    domainsAdded++
                    processed++
                }
                continue
            }

            // Hosts file format: 0.0.0.0 ads.example.com or 127.0.0.1 tracker.net
            if (line.startsWith("0.0.0.0") || line.startsWith("127.0.0.1")) {
                val parts = line.split(Regex("\\s+"))
                val candidate = parts.getOrNull(1)?.substringBefore('#')
                val host = normalizeHost(candidate)
                if (host != null && host != "localhost" && host != "0.0.0.0" && isValidDomain(host)) {
                    if (domainSet.add(host)) {
                        domainsAdded++
                        processed++
                    }
                }
                continue
            }

            // Simple path substring rule
            if (line.startsWith("/") && line.length in 4..80 && !line.contains('*') && !line.contains('$')) {
                val lower = line.lowercase(Locale.ROOT)
                if (existingPatterns.add(lower)) {
                    newPatterns.add(lower)
                    patternsAdded++
                    processed++
                }
            }
        }

        if (newPatterns.isNotEmpty()) patternList.addAll(newPatterns)
        if (newCosmetics.isNotEmpty()) cosmeticSelectors.addAll(newCosmetics.take(250))

        return FilterParseSummary(
            domainsAdded = domainsAdded,
            patternsAdded = patternsAdded,
            cosmeticSelectorsAdded = cosmeticsAdded
        )
    }

    /**
     * Builds the cosmetic element-hiding stylesheet JS snippet injected on page finish.
     */
    fun buildCosmeticHideScript(pageUrl: String?): String? {
        if (!globalEnabled || !cosmeticFilteringEnabled) return null
        if (isSiteAllowlisted(pageUrl)) return null
        val selectors = cosmeticSelectors.joinToString(",")
        if (selectors.isBlank()) return null
        return """
            (function() {
              try {
                if (document.getElementById('velocity-shield-css')) return;
                var style = document.createElement('style');
                style.id = 'velocity-shield-css';
                style.textContent = "$selectors { display: none !important; visibility: hidden !important; height: 0 !important; min-height: 0 !important; pointer-events: none !important; }";
                (document.head || document.documentElement).appendChild(style);
              } catch(e) {}
            })();
        """.trimIndent()
    }

    private fun isValidDomain(host: String): Boolean {
        if (!host.contains('.') || host.contains(' ') || host.contains('*')) return false
        return host.length in 4..253
    }

    private fun isFakeSchemeOrRedirect(lowerUrl: String): Boolean {
        return lowerUrl.startsWith("intent://") ||
            lowerUrl.startsWith("market://") ||
            lowerUrl.startsWith("itms-apps://")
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
        const val DEFAULT_EASYLIST_URL = "https://easylist.to/easylist/easylist.txt"

        fun normalizeHost(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim().lowercase(Locale.ROOT).removePrefix("www.")
            return trimmed.trimEnd('.').takeIf { it.isNotEmpty() }
        }

        fun extractHost(urlOrHost: String?): String? {
            if (urlOrHost.isNullOrBlank()) return null
            val candidate = urlOrHost.trim()
            return try {
                val parsed = if (candidate.contains("://")) URI(candidate).host else URI("https://$candidate").host
                normalizeHost(parsed)
            } catch (_: Exception) {
                val noScheme = candidate.substringAfter("://")
                val hostPort = noScheme.substringBefore('/').substringBefore('?').substringBefore('#')
                normalizeHost(hostPort.substringBefore(':'))
            }
        }

        val DEFAULT_COSMETIC_SELECTORS: List<String> = listOf(
            "ins.adsbygoogle",
            ".adsbygoogle",
            "[id^='google_ads_']",
            "[id^='div-gpt-ad']",
            ".ad-banner",
            ".ad-container",
            ".ad-slot",
            ".ad-wrapper",
            ".adsbox",
            ".advert-container",
            ".taboola-widget",
            ".trc_related_container",
            ".OUTBRAIN",
            "[data-outbrain-container]",
            ".mgid-widget",
            ".sponsored-post",
            ".sticky-ad",
            ".floating-ad",
            "iframe[src*='doubleclick']",
            "iframe[src*='googlesyndication']"
        )

        val DEFAULT_BLOCKED_DOMAINS: Set<String> = hashSetOf(
            // Major Ad Networks & Exchanges
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "googletagservices.com", "googletagmanager.com", "google-analytics.com",
            "analytics.google.com", "pagead2.googlesyndication.com", "adservice.google.com",
            "ads.google.com", "tpc.googlesyndication.com", "adnxs.com", "advertising.com",
            "adsrvr.org", "adroll.com", "adform.net", "adcolony.com", "admob.com",
            "adsafeprotected.com", "amazon-adsystem.com", "aax.amazon-adsystem.com",
            "bidswitch.net", "casalemedia.com", "criteo.com", "criteo.net", "demdex.net",
            "exoclick.com", "exosrv.com", "juicyads.com", "media.net", "moatads.com",
            "mopub.com", "openx.net", "outbrain.com", "pubmatic.com", "quantserve.com",
            "rubiconproject.com", "serving-sys.com", "scorecardresearch.com",
            "smartadserver.com", "spotxchange.com", "taboola.com", "tapjoy.com",
            "teads.tv", "trafficjunky.net", "trafficstars.com", "unityads.unity3d.com",
            "vungle.com", "yieldmo.com", "zedo.com", "2mdn.net", "3lift.com", "adblade.com",
            "adbutter.net", "adcash.com", "adgear.com", "adition.com", "adjust.com",
            "adkernel.com", "admarvel.com", "admixer.net", "adskeeper.co.uk", "adskeeper.com",
            "adsterra.com", "appnexus.com", "appsflyer.com", "bidvertiser.com", "buysellads.com",
            "chartboost.com", "clickadu.com", "connatix.com", "contextweb.com",
            "conversantmedia.com", "crwdcntrl.net", "exponential.com", "fastclick.net",
            "flashtalking.com", "hilltopads.com", "indexww.com", "inmobi.com", "lijit.com",
            "mgid.com", "monetizer101.com", "nativeads.com", "onclickads.net", "revcontent.com",
            "richpush.co", "sharethrough.com", "sovrn.com", "tribalfusion.com", "undertone.com",
            "zemanta.com", "a-ads.com", "coinzilla.com", "bitmedia.io", "plugrush.com",
            "ero-advertising.com", "admaven.com", "bidr.io", "dotomi.com", "kargo.com",
            "triplelift.com", "mediaforge.com", "mediavine.com", "ezoic.net", "ezojs.com",
            "raptive.com", "adthrive.com", "prebid.org", "pbstck.com", "aniview.com",
            // Trackers, Fingerprinters, Google/Meta Telemetry & CNAME-cloaked script beacons
            "connect.facebook.net", "pixel.facebook.com", "an.facebook.com",
            "tr.facebook.com", "graph.facebook.com", "fbevents.com",
            "analytics.tiktok.com", "ads-twitter.com", "analytics.twitter.com",
            "bat.bing.com", "branch.io", "cdn.branch.io", "api2.branch.io", "app.link",
            "bugsnag.com", "clarity.ms", "crazyegg.com",
            "fullstory.com", "edge.fullstory.com", "rs.fullstory.com",
            "hotjar.com", "static.hotjar.com", "script.hotjar.com",
            "inspectlet.com", "krxd.net", "mathtag.com",
            "mixpanel.com", "cdn.mxpnl.com", "api-js.mixpanel.com",
            "mouseflow.com", "cdn.mouseflow.com",
            "newrelic.com", "js-agent.newrelic.com", "bam.nr-data.net", "rum-static.pingdom.net",
            "omtrdc.net", "optimizely.com", "pardot.com",
            "segment.io", "api.segment.io", "segment.com", "cdn.segment.com",
            "amplitude.com", "cdn.amplitude.com", "api2.amplitude.com",
            "statcounter.com", "bluekai.com", "rlcdn.com", "tapad.com", "turn.com", "eyeota.net",
            "ads.yahoo.com", "analytics.yahoo.com", "ads.linkedin.com", "px.ads.linkedin.com",
            "snap.licdn.com", "ads.pinterest.com", "ct.pinterest.com", "tr.snapchat.com", "sc-static.net",
            "mc.yandex.ru", "metrica.yandex.com", "analytics.mobile.yandex.net",
            "heapanalytics.com", "cdn.heapanalytics.com", "kissmetrics.com", "logrocket.com", "luckyorange.com",
            "onesignal.com", "pushnami.com", "subscribers.com", "gravitec.net",
            "sentry.io", "browser.sentry-cdn.com", "o0.ingest.sentry.io",
            "browser-intake-datadoghq.com", "events.data.microsoft.com",
            "telemetry.mozilla.org", "pixel.wp.com", "stats.wp.com", "sb.scorecardresearch.com",
            "b.scorecardresearch.com", "trc.taboola.com", "cdn.taboola.com", "widgets.outbrain.com",
            "ssl.google-analytics.com", "region1.google-analytics.com", "stats.g.doubleclick.net",
            "cm.g.doubleclick.net", "pagead.l.doubleclick.net", "fundingchoicesmessages.google.com",
            "googleoptimize.com", "optimize.google.com", "csp.withgoogle.com",
            "firebaselogging.googleapis.com", "firebaselogging-pa.googleapis.com",
            "crashlyticsreports-pa.googleapis.com", "clientservices.googleapis.com",
            "safebrowsing.googleapis.com", "update.googleapis.com",
            "fpjs.io", "fpcdn.io", "fingerprintjs.com", "openfpcdn.io",
            "plausible.io", "matomo.cloud", "static.cloudflareinsights.com", "cdn.speedcurve.com",
            "trk.klaviyo.com", "static-tracking.klaviyo.com", "cdn.cookielaw.org",
            "consent.cookiebot.com", "metrics.icloud.com", "fls-na.amazon.com",
            "c.amazon-adsystem.com", "s.amazon-adsystem.com", "d31qbv1cthcecs.cloudfront.net",
            "d2oh4tlt9mrke9.cloudfront.net",
            // Cryptominers
            "coinhive.com", "coin-hive.com", "jsecoin.com", "crypto-loot.com", "minr.pw",
            "webminepool.com", "authedmine.com"
        )

        val DEFAULT_POPUP_DOMAINS: Set<String> = hashSetOf(
            "popads.net", "popcash.net", "propellerads.com", "popmyads.com",
            "popundertotal.com", "popunder.net", "pushwoosh.com", "pushcrew.com",
            "adf.ly", "shorte.st", "ouo.io", "bc.vc", "linkvertise.com",
            "onclickalgo.com", "onclickmax.com", "onclickperformance.com", "onclickbright.com",
            "realsrv.com", "syndication.exdynsrv.com", "a.exdynsrv.com", "go.oclasrv.com",
            "deloplen.com", "dolohen.com", "chaturbate.com", "highcpmgate.com",
            "highperformanceformat.com", "toprevenuegate.com", "effectivegatecpm.com",
            "betteradsystem.com", "monetag.com", "alwingulla.com", "upgulpinon.com",
            "dismasor.com", "d3b5m9d7.com", "d2q08v1s.com", "exoclick.net",
            "syndication.realsrv.com", "adxpansion.com", "adtng.com", "juicyads.net",
            "trafficfactory.biz", "stripchat.com", "livejasmin.com", "acscdn.com",
            "tsyndicate.com", "galaksion.com", "pushhouse.net", "notix.io"
        )

        val DEFAULT_BLOCKED_PATTERNS: List<String> = listOf(
            "/pagead/", "/adserver/", "/adsystem/", "/doubleclick/", "/googlesyndication/",
            "/popunder", "/popup.js", "/ads.js", "/adframe", "/bannerads/", "/ad_banner",
            "/sponsor/ad", "/tracking/pixel", "/collect?v=1&", "prebid.js", "prebid.",
            "vast.xml", "ima3.js", "amazon-adsystem", "adsbygoogle", "/gpt.js",
            "/openx/", "/revive/www/delivery", "/adunit/", "/analytics.js",
            "/fbevents.js", "/gtm.js", "/gtag/js", "/track.js",
            "/fingerprint.js", "/fingerprintjs", "/fp.js", "/fp.min.js",
            "/beacon.js", "/beacon.min.js", "/rum.js", "/cdn-cgi/rum",
            "/analytics/collect", "/analytics/events", "/pixel.gif", "/pixel.png",
            "/tr?id=", "/log_event", "/client_metrics", "/telemetry"
        )

        private val POPUP_REDIRECT_PATTERNS: List<String> = listOf(
            "/popunder", "/pop.php", "zoneid=", "clickid=", "pop_id=",
            "afu.php", "redirect.php?z=", "banner_id=", "/click.php?key=",
            "subid=", "ad_type=pop", "target=popup"
        )

        private val SUSPICIOUS_REDIRECT_TLDS: List<String> = listOf(
            ".xyz", ".top", ".click", ".cfd", ".icu", ".buzz", ".shop", ".monster", ".rest"
        )
    }
}
