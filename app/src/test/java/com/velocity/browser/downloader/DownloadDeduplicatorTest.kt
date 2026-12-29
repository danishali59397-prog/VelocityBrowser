package com.velocity.browser.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadDeduplicatorTest {

    @Test
    fun `detects duplicate by normalized URL ignoring fragment trailing slash and default port`() {
        val existing = listOf(
            ExistingDownloadRef(
                id = 10L,
                url = "https://cdn.example.com:443/files/app.apk/#top",
                finalUrl = null,
                fileName = "app.apk",
                status = DownloadStatus.COMPLETED
            )
        )
        val req = DownloadRequest(url = "https://CDN.example.com/files/app.apk")
        val dup = DownloadDeduplicator.findDuplicate(req, existing)
        assertNotNull(dup)
        assertEquals(10L, dup!!.id)
    }

    @Test
    fun `detects duplicate by non-generic sanitized filename`() {
        val existing = listOf(
            ExistingDownloadRef(
                id = 20L,
                url = "https://mirror1.example.com/ubuntu.iso",
                finalUrl = null,
                fileName = "ubuntu-24.04-desktop.iso",
                status = DownloadStatus.PAUSED
            )
        )
        val req = DownloadRequest(
            url = "https://mirror2.example.com/ubuntu.iso",
            suggestedFileName = "ubuntu-24.04-desktop.iso"
        )
        val dup = DownloadDeduplicator.findDuplicate(req, existing)
        assertNotNull(dup)
        assertEquals(20L, dup!!.id)
    }

    @Test
    fun `ignores cancelled entries and generic filenames when URLs differ`() {
        val existing = listOf(
            ExistingDownloadRef(1L, "https://a.example.com/1", null, "video.mp4", DownloadStatus.COMPLETED),
            ExistingDownloadRef(2L, "https://b.example.com/2", null, "unique_movie.mkv", DownloadStatus.CANCELLED)
        )
        assertNull(
            DownloadDeduplicator.findDuplicate(
                DownloadRequest(url = "https://c.example.com/3", suggestedFileName = "video.mp4"),
                existing
            )
        )
        assertNull(
            DownloadDeduplicator.findDuplicate(
                DownloadRequest(url = "https://d.example.com/4", suggestedFileName = "unique_movie.mkv"),
                existing
            )
        )
    }
}
