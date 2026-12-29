package com.velocity.browser.privacy

import java.net.URI
import java.util.Locale

data class SanitizeResult(
    val url: String,
    val strippedCount: Int
)

/**
 * High-speed tracking query parameter stripper executed before every page navigation.
 * Removes ad-click IDs and campaign trackers (utm_*, gclid, fbclid, igshid, yclid, si, ref, etc.)
 * while preserving functional parameters (q, query, v, t, page, id, list, signed tokens) and fragments.
 */
object UrlSanitizer {

    private val EXACT_TRACKING_PARAMS: Set<String> = hashSetOf(
        // Google / Ads
        "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "gad_source", "s_kwcid",
        // Meta / Facebook / Instagram
        "fbclid", "fb_action_ids", "fb_action_types", "fb_source", "fb_ref",
        "igshid", "igsh",
        // Microsoft / Bing / Yandex / TikTok / X / LinkedIn / Pinterest / Reddit
        "msclkid", "yclid", "ysclid", "twclid", "ttclid", "li_fat_id", "epik",
        "rdt_cid", "scid", "zanpid", "rb_clickid", "wickedid",
        // Email & marketing attribution
        "mc_cid", "mc_eid", "mkt_tok", "_hsenc", "_hsmi", "hsctatracking",
        "vero_id", "vero_conv", "oly_enc_id", "oly_anon_id",
        "adobe_mc", "adobe_mc_sdid", "cmpid", "ncid", "ocid", "sr_share",
        // Share / referral / analytics tags
        "si", "ref", "ref_src", "ref_url", "spm", "scm", "share_id",
        "guccounter", "guce_referrer", "guce_referrer_sig",
        "cvid", "aff_id", "affiliate_id", "click_id", "clickid",
        "tracking_id", "trk", "feature", "ns_mchannel", "ns_source",
        "ns_campaign", "ns_linkname", "ns_fee"
    )

    private val TRACKING_PARAM_PREFIXES: List<String> = listOf(
        "utm_", "ga_", "pk_", "mtm_", "hsa_", "itm_", "oly_", "mc_",
        "_openstat", "piwik_", "fb_action_"
    )

    fun isTrackingParam(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        if (lower in EXACT_TRACKING_PARAMS) return true
        return TRACKING_PARAM_PREFIXES.any { lower.startsWith(it) }
    }

    /**
     * Strips known tracking parameters from an HTTP(S) URL. Returns the original string
     * untouched if no tracking parameters exist or if the URL is non-HTTP/malformed.
     */
    fun sanitize(rawUrl: String): SanitizeResult {
        if (rawUrl.isBlank()) return SanitizeResult(rawUrl, 0)
        val qIdx = rawUrl.indexOf('?')
        if (qIdx == -1) return SanitizeResult(rawUrl, 0)

        val lowerScheme = rawUrl.take(8).lowercase(Locale.ROOT)
        if (!lowerScheme.startsWith("http://") && !lowerScheme.startsWith("https://")) {
            return SanitizeResult(rawUrl, 0)
        }

        val hashIdx = rawUrl.indexOf('#', startIndex = qIdx)
        val base = rawUrl.substring(0, qIdx)
        val query = if (hashIdx >= 0) rawUrl.substring(qIdx + 1, hashIdx) else rawUrl.substring(qIdx + 1)
        val fragment = if (hashIdx >= 0) rawUrl.substring(hashIdx) else ""

        if (query.isEmpty()) return SanitizeResult(rawUrl, 0)

        val kept = ArrayList<String>(8)
        var stripped = 0
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eqIdx = part.indexOf('=')
            val key = if (eqIdx >= 0) part.substring(0, eqIdx) else part
            if (isTrackingParam(key)) {
                stripped++
            } else {
                kept.add(part)
            }
        }

        if (stripped == 0) return SanitizeResult(rawUrl, 0)
        val rebuilt = if (kept.isEmpty()) {
            base + fragment
        } else {
            "$base?${kept.joinToString("&")}$fragment"
        }
        return SanitizeResult(rebuilt, stripped)
    }

    /**
     * Returns true when two URLs belong to different registrable sites (eTLD+1 heuristic),
     * used to strip cross-origin Referer headers on page navigation.
     */
    fun isCrossOrigin(targetUrl: String, previousUrl: String?): Boolean {
        if (previousUrl.isNullOrBlank()) return false
        val targetHost = extractHost(targetUrl) ?: return false
        val prevHost = extractHost(previousUrl) ?: return false
        return baseDomain(targetHost) != baseDomain(prevHost)
    }

    /**
     * Builds minimal privacy-hardened navigation headers: injects Sec-GPC: 1 and DNT: 1,
     * and suppresses cross-origin Referer leakage.
     */
    fun buildPrivacyHeaders(targetUrl: String, previousUrl: String?, enabled: Boolean): Map<String, String> {
        if (!enabled) return emptyMap()
        val headers = linkedMapOf(
            "Sec-GPC" to "1",
            "DNT" to "1"
        )
        if (!previousUrl.isNullOrBlank() && previousUrl.startsWith("http")) {
            if (isCrossOrigin(targetUrl, previousUrl)) {
                headers["Referer"] = ""
            } else {
                headers["Referer"] = previousUrl
            }
        }
        return headers
    }

    private fun extractHost(url: String): String? {
        return try {
            URI(url.trim()).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
        } catch (_: Exception) {
            url.substringAfter("://", "")
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore(':')
                .lowercase(Locale.ROOT)
                .removePrefix("www.")
                .takeIf { it.isNotBlank() }
        }
    }

    private fun baseDomain(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        return parts.takeLast(2).joinToString(".")
    }
}
