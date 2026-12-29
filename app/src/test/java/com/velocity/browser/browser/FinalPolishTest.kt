package com.velocity.browser.browser

import com.velocity.browser.downloader.DownloadStorageExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinalPolishTest {

    @Test
    fun screenStealthDefaultsToFalseSoScreenshotsWork() {
        val defaults = BrowserSettings()
        assertFalse("FLAG_SECURE (screenStealthEnabled) must be OFF by default", defaults.screenStealthEnabled)
        assertTrue(defaults.autoSortDownloads)
        assertEquals(15, defaults.tabSuspensionMinutes)
    }

    @Test
    fun autoSortResolvesExpectedSubfolders() {
        assertEquals("Videos", DownloadStorageExporter.resolveSubfolder("movie.mp4"))
        assertEquals("Videos", DownloadStorageExporter.resolveSubfolder("clip", "video/webm"))
        assertEquals("APKs", DownloadStorageExporter.resolveSubfolder("velocity.apk"))
        assertEquals("Audio", DownloadStorageExporter.resolveSubfolder("track.mp3"))
        assertEquals("Archives", DownloadStorageExporter.resolveSubfolder("backup.zip"))
        assertEquals("Documents", DownloadStorageExporter.resolveSubfolder("manual.pdf"))
        assertNull(DownloadStorageExporter.resolveSubfolder("mystery.bin"))
    }

    @Test
    fun userScriptManagerMatchesDomainsAndRoundTripsJson() {
        val scripts = listOf(
            UserScriptItem(id = "1", name = "Skip Timer", domainPattern = "mirror.example", jsCode = "window.skip=1;", enabled = true),
            UserScriptItem(id = "2", name = "Disabled", domainPattern = "*", jsCode = "alert(1);", enabled = false),
            UserScriptItem(id = "3", name = "Global", domainPattern = "*", jsCode = "console.log('ok');", enabled = true)
        )

        val matchedMirror = UserScriptManager.matchingScriptsForUrl("https://sub.mirror.example/file", scripts)
        assertEquals(listOf("1", "3"), matchedMirror.map { it.id })

        val matchedOther = UserScriptManager.matchingScriptsForUrl("https://other.org/", scripts)
        assertEquals(listOf("3"), matchedOther.map { it.id })

        val wrapped = UserScriptManager.wrapScriptForInjection(scripts.first())
        assertTrue(wrapped.contains("try{"))
        assertTrue(wrapped.contains("window.skip=1;"))

        val roundTripped = UserScriptManager.parse(UserScriptManager.serialize(scripts))
        assertEquals(3, roundTripped.size)
        assertEquals("Skip Timer", roundTripped[0].name)
        assertFalse(roundTripped[1].enabled)
    }
}
