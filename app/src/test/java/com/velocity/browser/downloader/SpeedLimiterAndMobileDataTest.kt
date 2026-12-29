package com.velocity.browser.downloader

import com.velocity.browser.browser.BrowserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedLimiterAndMobileDataTest {

    @Test
    fun speedLimiterReturnsZeroWhenUnlimitedOrNonPositive() {
        val limiter = SpeedLimiter { 0L }
        assertEquals(0L, limiter.reserveSleepMillis(bytesRead = 65536, capBytesPerSec = 0L))
        assertEquals(0L, limiter.reserveSleepMillis(bytesRead = 0, capBytesPerSec = 1024L))
        assertEquals(0L, limiter.reserveSleepMillis(bytesRead = -10, capBytesPerSec = 1024L))
    }

    @Test
    fun speedLimiterPacesSequentialChunksCorrectly() {
        val limiter = SpeedLimiter { 1_000_000L } // 1 MB/s
        limiter.reset()
        // First chunk reserves immediately (0ms wait)
        val firstWait = limiter.reserveSleepMillis(bytesRead = 500_000, capBytesPerSec = 1_000_000L)
        assertEquals(0L, firstWait)
        // Second chunk immediately after must wait ~450-500ms
        val secondWait = limiter.reserveSleepMillis(bytesRead = 100_000, capBytesPerSec = 1_000_000L)
        assertTrue("Expected pacing wait > 300ms, got ${secondWait}ms", secondWait > 300L)
    }

    @Test
    fun speedLimitPresetsIncludeExpectedCaps() {
        val labels = SpeedLimitPreset.entries.map { it.label }
        assertTrue(labels.contains("Unlimited"))
        assertTrue(labels.contains("500 KB/s"))
        assertTrue(labels.contains("1 MB/s"))
        assertTrue(labels.contains("2 MB/s"))
        assertTrue(labels.contains("5 MB/s"))
    }

    @Test
    fun wifiOnlyAutoPauseEnabledByDefault() {
        val defaults = BrowserSettings()
        assertTrue("Auto-Pause on Mobile Data (Wi-Fi Only) should default to true", defaults.wifiOnlyDownloads)
        assertEquals(0L, defaults.downloadSpeedLimitBps)
        assertTrue(defaults.clipboardCatcherEnabled)
        assertTrue(defaults.toolbarAtBottom)
    }
}
