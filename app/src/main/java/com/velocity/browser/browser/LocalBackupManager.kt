package com.velocity.browser.browser

import androidx.compose.runtime.Immutable
import com.velocity.browser.data.BookmarkEntity
import com.velocity.browser.downloader.DohProvider
import com.velocity.browser.privacy.PrivacyMode
import com.velocity.browser.privacy.PrivacyServerProfile
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class PerSitePreference(
    val desktopMode: Boolean? = null,
    val forceDarkMode: Boolean? = null
)

data class BackupPayload(
    val bookmarks: List<Pair<String, String>>,
    val speedDialPins: List<SpeedDialItem>,
    val allowlistedSites: Set<String>,
    val customBlockedDomains: Set<String>,
    val sitePrefs: Map<String, PerSitePreference>,
    val settingsJson: JSONObject?
)

/**
 * Pure-Kotlin, zero-bloat offline JSON Backup / Restore serializer using org.json (no Gson/Moshi).
 * Covers bookmarks, speed-dial pins, custom ad-block allow/block lists, per-site prefs, and settings.
 */
object LocalBackupManager {

    const val BACKUP_SCHEMA_VERSION = 1

    fun serializeSitePrefs(prefs: Map<String, PerSitePreference>): String {
        val root = JSONObject()
        prefs.forEach { (host, p) ->
            val obj = JSONObject()
            p.desktopMode?.let { obj.put("desktop", it) }
            p.forceDarkMode?.let { obj.put("dark", it) }
            if (obj.length() > 0) root.put(host, obj)
        }
        return root.toString()
    }

    fun parseSitePrefs(raw: String?): Map<String, PerSitePreference> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val map = linkedMapOf<String, PerSitePreference>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val host = keys.next()
                val obj = root.optJSONObject(host) ?: continue
                map[host] = PerSitePreference(
                    desktopMode = if (obj.has("desktop")) obj.getBoolean("desktop") else null,
                    forceDarkMode = if (obj.has("dark")) obj.getBoolean("dark") else null
                )
            }
            map
        }.getOrDefault(emptyMap())
    }

    fun serializeSpeedDial(items: List<SpeedDialItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("title", item.title)
                    .put("url", item.url)
                    .put("shortCode", item.shortCode)
                    .put("accentHex", item.accentHex)
            )
        }
        return arr.toString()
    }

    fun parseSpeedDial(raw: String?): List<SpeedDialItem> {
        if (raw.isNullOrBlank()) return SpeedDialItem.DEFAULT_ITEMS
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<SpeedDialItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url").trim()
                val title = o.optString("title").trim()
                if (url.isNotEmpty() && title.isNotEmpty()) {
                    list.add(
                        SpeedDialItem(
                            title = title,
                            url = url,
                            shortCode = o.optString("shortCode", title.take(2).uppercase()),
                            accentHex = o.optLong("accentHex", 0xFF00E5FF)
                        )
                    )
                }
            }
            list.ifEmpty { SpeedDialItem.DEFAULT_ITEMS }
        }.getOrDefault(SpeedDialItem.DEFAULT_ITEMS)
    }

    fun exportJson(
        bookmarks: List<BookmarkEntity>,
        speedDialPins: List<SpeedDialItem>,
        allowlistedSites: Set<String>,
        customBlockedDomains: Set<String>,
        sitePrefs: Map<String, PerSitePreference>,
        settings: BrowserSettings
    ): String {
        val root = JSONObject()
        root.put("schemaVersion", BACKUP_SCHEMA_VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        val bmArr = JSONArray()
        bookmarks.forEach { bm ->
            bmArr.put(JSONObject().put("title", bm.title).put("url", bm.url))
        }
        root.put("bookmarks", bmArr)

        val sdArr = JSONArray()
        speedDialPins.forEach { sd ->
            sdArr.put(
                JSONObject()
                    .put("title", sd.title)
                    .put("url", sd.url)
                    .put("shortCode", sd.shortCode)
                    .put("accentHex", sd.accentHex)
            )
        }
        root.put("speedDialPins", sdArr)

        root.put("allowlistedSites", JSONArray(allowlistedSites.toList()))
        root.put("customBlockedDomains", JSONArray(customBlockedDomains.toList()))
        root.put("sitePrefs", JSONObject(serializeSitePrefs(sitePrefs)))

        val sObj = JSONObject()
            .put("defaultThreadCount", settings.defaultThreadCount)
            .put("maxConcurrentDownloads", settings.maxConcurrentDownloads)
            .put("wifiOnlyDownloads", settings.wifiOnlyDownloads)
            .put("downloadSpeedLimitBps", settings.downloadSpeedLimitBps)
            .put("clipboardCatcherEnabled", settings.clipboardCatcherEnabled)
            .put("toolbarAtBottom", settings.toolbarAtBottom)
            .put("adBlockEnabled", settings.adBlockEnabled)
            .put("popupBlockerEnabled", settings.popupBlockerEnabled)
            .put("cosmeticFilteringEnabled", settings.cosmeticFilteringEnabled)
            .put("filterListUrl", settings.filterListUrl)
            .put("httpsOnlyMode", settings.httpsOnlyMode)
            .put("ghostPrivacyEnabled", settings.ghostPrivacyEnabled)
            .put("antiFingerprintEnabled", settings.antiFingerprintEnabled)
            .put("webrtcBlockEnabled", settings.webrtcBlockEnabled)
            .put("stripTrackingParamsEnabled", settings.stripTrackingParamsEnabled)
            .put("screenStealthEnabled", settings.screenStealthEnabled)
            .put("autoWipeOnExit", settings.autoWipeOnExit)
            .put("networkSuggestionsEnabled", settings.networkSuggestionsEnabled)
            .put("forceDarkWebPages", settings.forceDarkWebPages)
            .put("desktopModeDefault", settings.desktopModeDefault)
            .put("liteModeEnabled", settings.liteModeEnabled)
            .put("backgroundAudioEnabled", settings.backgroundAudioEnabled)
            .put("dohProvider", settings.dohProvider.id)
            .put("privacyMode", settings.privacyMode.id)
            .put("privacyProfile", settings.privacyProfile.id)
            .put("searchEngine", settings.searchEngine.id)
            .put("updateApiUrl", settings.updateApiUrl)
        root.put("settings", sObj)
        return root.toString(2)
    }

    fun importJson(rawJson: String): Result<BackupPayload> {
        return runCatching {
            val root = JSONObject(rawJson)
            val bookmarks = mutableListOf<Pair<String, String>>()
            val bmArr = root.optJSONArray("bookmarks")
            if (bmArr != null) {
                for (i in 0 until bmArr.length()) {
                    val o = bmArr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    val url = o.optString("url").trim()
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        bookmarks.add(title.ifBlank { url } to url)
                    }
                }
            }

            val sdRaw = root.optJSONArray("speedDialPins")?.toString()
            val pins = parseSpeedDial(sdRaw)

            val allowSet = mutableSetOf<String>()
            root.optJSONArray("allowlistedSites")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) allowSet.add(s)
                }
            }

            val blockSet = mutableSetOf<String>()
            root.optJSONArray("customBlockedDomains")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) blockSet.add(s)
                }
            }

            val sitePrefs = parseSitePrefs(root.optJSONObject("sitePrefs")?.toString())

            BackupPayload(
                bookmarks = bookmarks,
                speedDialPins = pins,
                allowlistedSites = allowSet,
                customBlockedDomains = blockSet,
                sitePrefs = sitePrefs,
                settingsJson = root.optJSONObject("settings")
            )
        }
    }

    fun applySettingsJson(current: BrowserSettings, sObj: JSONObject): BrowserSettings {
        return current.copy(
            defaultThreadCount = sObj.optInt("defaultThreadCount", current.defaultThreadCount).coerceIn(1, 16),
            maxConcurrentDownloads = sObj.optInt("maxConcurrentDownloads", current.maxConcurrentDownloads).coerceIn(1, 6),
            wifiOnlyDownloads = sObj.optBoolean("wifiOnlyDownloads", current.wifiOnlyDownloads),
            downloadSpeedLimitBps = sObj.optLong("downloadSpeedLimitBps", current.downloadSpeedLimitBps).coerceAtLeast(0L),
            clipboardCatcherEnabled = sObj.optBoolean("clipboardCatcherEnabled", current.clipboardCatcherEnabled),
            toolbarAtBottom = sObj.optBoolean("toolbarAtBottom", current.toolbarAtBottom),
            adBlockEnabled = sObj.optBoolean("adBlockEnabled", current.adBlockEnabled),
            popupBlockerEnabled = sObj.optBoolean("popupBlockerEnabled", current.popupBlockerEnabled),
            cosmeticFilteringEnabled = sObj.optBoolean("cosmeticFilteringEnabled", current.cosmeticFilteringEnabled),
            filterListUrl = sObj.optString("filterListUrl", current.filterListUrl).ifBlank { current.filterListUrl },
            httpsOnlyMode = sObj.optBoolean("httpsOnlyMode", current.httpsOnlyMode),
            ghostPrivacyEnabled = sObj.optBoolean("ghostPrivacyEnabled", current.ghostPrivacyEnabled),
            antiFingerprintEnabled = sObj.optBoolean("antiFingerprintEnabled", current.antiFingerprintEnabled),
            webrtcBlockEnabled = sObj.optBoolean("webrtcBlockEnabled", current.webrtcBlockEnabled),
            stripTrackingParamsEnabled = sObj.optBoolean("stripTrackingParamsEnabled", current.stripTrackingParamsEnabled),
            screenStealthEnabled = sObj.optBoolean("screenStealthEnabled", current.screenStealthEnabled),
            autoWipeOnExit = sObj.optBoolean("autoWipeOnExit", current.autoWipeOnExit),
            networkSuggestionsEnabled = sObj.optBoolean("networkSuggestionsEnabled", current.networkSuggestionsEnabled),
            forceDarkWebPages = sObj.optBoolean("forceDarkWebPages", current.forceDarkWebPages),
            desktopModeDefault = sObj.optBoolean("desktopModeDefault", current.desktopModeDefault),
            liteModeEnabled = sObj.optBoolean("liteModeEnabled", current.liteModeEnabled),
            backgroundAudioEnabled = sObj.optBoolean("backgroundAudioEnabled", current.backgroundAudioEnabled),
            dohProvider = DohProvider.fromId(sObj.optString("dohProvider", current.dohProvider.id)),
            privacyMode = PrivacyMode.fromId(sObj.optString("privacyMode", current.privacyMode.id)),
            privacyProfile = PrivacyServerProfile.fromId(sObj.optString("privacyProfile", current.privacyProfile.id)),
            searchEngine = SearchEngine.fromId(sObj.optString("searchEngine", current.searchEngine.id)),
            updateApiUrl = sObj.optString("updateApiUrl", current.updateApiUrl).ifBlank { current.updateApiUrl }
        )
    }
}
