package com.velocity.browser.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun `parses GitHub release JSON with APK asset and versionCode marker`() {
        val json = """
            {
              "tag_name": "latest",
              "name": "Velocity Browser v2.1.4",
              "html_url": "https://github.com/danishali59397-prog/VelocityBrowser/releases/tag/latest",
              "body": "<!-- versionCode:104 -->\nAdded HLS downloader and DoH.",
              "assets": [
                {
                  "name": "app-debug.apk",
                  "browser_download_url": "https://github.com/danishali59397-prog/VelocityBrowser/releases/download/latest/app-debug.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateManager.parseReleaseJson(json)
        assertNotNull(parsed)
        assertEquals("2.1.4", parsed!!.versionName)
        assertEquals(104, parsed.versionCode)
        assertTrue(parsed.apkUrl.endsWith("app-debug.apk"))
        assertFalse(parsed.releaseNotes.contains("versionCode"))
    }

    @Test
    fun `compares versionCode first then falls back to semver`() {
        val newerByCode = UpdateInfo("2.0.0", versionCode = 10, apkUrl = "https://x/a.apk", releaseNotes = "", releasePageUrl = "")
        assertTrue(AppUpdateManager.isNewerVersion(newerByCode, installedVersionCode = 2, installedVersionName = "2.0.0"))
        assertFalse(AppUpdateManager.isNewerVersion(newerByCode, installedVersionCode = 10, installedVersionName = "2.0.0"))

        val newerBySemver = UpdateInfo("2.1.0", versionCode = 0, apkUrl = "https://x/a.apk", releaseNotes = "", releasePageUrl = "")
        assertTrue(AppUpdateManager.isNewerVersion(newerBySemver, installedVersionCode = 2, installedVersionName = "2.0.9"))
        assertFalse(AppUpdateManager.isNewerVersion(newerBySemver, installedVersionCode = 2, installedVersionName = "2.1.0"))
        assertFalse(AppUpdateManager.isNewerVersion(newerBySemver, installedVersionCode = 2, installedVersionName = "3.0.0"))
    }

    @Test
    fun `returns null when release has no APK asset`() {
        val json = """{"tag_name":"latest","name":"v2.0.0","assets":[{"name":"notes.txt","browser_download_url":"https://x/notes.txt"}]}"""
        assertNull(AppUpdateManager.parseReleaseJson(json))
    }

    @Test
    fun `SecurityLockManager verifies salted SHA-256 PIN`() {
        val hash = SecurityLockManager.hashPin("4829")
        assertTrue(SecurityLockManager.verifyPin("4829", hash))
        assertFalse(SecurityLockManager.verifyPin("0000", hash))
    }
}
