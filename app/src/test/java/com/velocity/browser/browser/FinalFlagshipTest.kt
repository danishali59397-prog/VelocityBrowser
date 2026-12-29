package com.velocity.browser.browser

import com.velocity.browser.data.BookmarkEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinalFlagshipTest {

    @Test
    fun localBackupRoundTripPreservesAllData() {
        val bookmarks = listOf(
            BookmarkEntity(id = 1L, title = "Example", url = "https://example.com", createdAt = 1000L),
            BookmarkEntity(id = 2L, title = "Kotlin", url = "https://kotlinlang.org", createdAt = 2000L)
        )
        val pins = listOf(
            SpeedDialItem("Docs", "https://developer.android.com", "DA", 0xFF00E5FF)
        )
        val allowlisted = setOf("trusted.example")
        val customBlocked = setOf("ads.bad.example", "tracker.evil.example")
        val sitePrefs = mapOf(
            "news.example" to PerSitePreference(desktopMode = true, forceDarkMode = false)
        )
        val settings = BrowserSettings(
            defaultThreadCount = 12,
            wifiOnlyDownloads = true,
            downloadSpeedLimitBps = 2L * 1024L * 1024L,
            clipboardCatcherEnabled = false,
            toolbarAtBottom = false
        )

        val json = LocalBackupManager.exportJson(
            bookmarks = bookmarks,
            speedDialPins = pins,
            allowlistedSites = allowlisted,
            customBlockedDomains = customBlocked,
            sitePrefs = sitePrefs,
            settings = settings
        )

        val restored = LocalBackupManager.importJson(json).getOrThrow()
        assertEquals(2, restored.bookmarks.size)
        assertEquals("https://example.com", restored.bookmarks[0].second)
        assertEquals(1, restored.speedDialPins.size)
        assertEquals("Docs", restored.speedDialPins[0].title)
        assertEquals(allowlisted, restored.allowlistedSites)
        assertEquals(customBlocked, restored.customBlockedDomains)
        assertEquals(true, restored.sitePrefs["news.example"]?.desktopMode)
        assertEquals(false, restored.sitePrefs["news.example"]?.forceDarkMode)
        assertNotNull(restored.settingsJson)
        assertEquals(12, restored.settingsJson?.getInt("defaultThreadCount"))
        assertEquals(false, restored.settingsJson?.getBoolean("toolbarAtBottom"))
        assertEquals(false, restored.settingsJson?.getBoolean("clipboardCatcherEnabled"))
    }

    @Test
    fun localBackupRejectsMalformedJson() {
        val result = LocalBackupManager.importJson("{not valid json")
        assertTrue(result.isFailure)
    }

    @Test
    fun perSitePreferencesSerializeAndParse() {
        val original = mapOf(
            "a.com" to PerSitePreference(desktopMode = true, forceDarkMode = null),
            "b.com" to PerSitePreference(desktopMode = false, forceDarkMode = true)
        )
        val raw = LocalBackupManager.serializeSitePrefs(original)
        val parsed = LocalBackupManager.parseSitePrefs(raw)
        assertEquals(true, parsed["a.com"]?.desktopMode)
        assertNull(parsed["a.com"]?.forceDarkMode)
        assertEquals(false, parsed["b.com"]?.desktopMode)
        assertEquals(true, parsed["b.com"]?.forceDarkMode)
    }

    @Test
    fun speedDialPinsSerializeAndParseWithFallback() {
        val pins = listOf(SpeedDialItem("Wiki", "https://wikipedia.org", "WI", 0xFF38BDF8))
        val parsed = LocalBackupManager.parseSpeedDial(LocalBackupManager.serializeSpeedDial(pins))
        assertEquals(1, parsed.size)
        assertEquals("Wiki", parsed[0].title)

        val fallback = LocalBackupManager.parseSpeedDial("invalid-json")
        assertEquals(SpeedDialItem.DEFAULT_ITEMS.size, fallback.size)
    }

    @Test
    fun readerModeParsesQuotedJsResultAndEscapesHtml() {
        val innerJson = JSONObject()
            .put("title", "Hello <World> & \"Friends\"")
            .put("url", "https://example.com/post")
            .put("byline", "Jane Doe")
            .put("blocks", org.json.JSONArray().put("Paragraph <script>alert(1)</script> text."))
            .toString()
        val quoted = JSONObject.quote(innerJson)

        val article = ReaderModeExtractor.parseEvaluateJsResult(quoted)
        assertNotNull(article)
        assertEquals("Hello <World> & \"Friends\"", article!!.title)
        assertEquals(1, article.blocks.size)

        val html = ReaderModeExtractor.buildStandaloneHtml(article)
        assertTrue(html.contains("&lt;World&gt; &amp; &quot;Friends&quot;"))
        assertTrue(!html.contains("<script>"))
        assertTrue(html.contains("&lt;script&gt;"))
    }

    @Test
    fun smartOledDarkCssPreservesMediaElementsAndRemovesCleanly() {
        val inject = SmartOledDarkCss.buildInjectScript(enabled = true)
        assertTrue(inject.contains("velocity-oled-dark"))
        assertTrue(inject.contains("img, video, picture, canvas, svg"))
        assertTrue(inject.contains("filter: none !important"))

        val remove = SmartOledDarkCss.buildInjectScript(enabled = false)
        assertTrue(remove.contains("el.remove()"))
    }
}
