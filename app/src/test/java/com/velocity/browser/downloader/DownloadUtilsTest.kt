package com.velocity.browser.downloader

import com.velocity.browser.browser.BrowserController
import com.velocity.browser.browser.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadUtilsTest {

    @Test
    fun `calculateChunkRanges splits evenly with exact contiguous coverage`() {
        val total = 10L * 1024L * 1024L // 10 MB
        val chunks = DownloadUtils.calculateChunkRanges(total, requestedThreads = 8)

        assertEquals(8, chunks.size)
        assertEquals(0L, chunks.first().startByte)
        assertEquals(total - 1L, chunks.last().endByte)
        assertEquals(total, chunks.sumOf { it.totalLength })

        for (i in 1 until chunks.size) {
            assertEquals(chunks[i - 1].endByte + 1L, chunks[i].startByte)
        }
    }

    @Test
    fun `calculateChunkRanges handles remainder bytes without gaps or overlaps`() {
        val total = 2L * 1024L * 1024L + 7L
        val chunks = DownloadUtils.calculateChunkRanges(total, requestedThreads = 5)

        assertEquals(5, chunks.size)
        assertEquals(0L, chunks.first().startByte)
        assertEquals(total - 1L, chunks.last().endByte)
        assertEquals(total, chunks.sumOf { it.totalLength })
    }

    @Test
    fun `calculateChunkRanges does not over-split small files`() {
        val smallSize = 100L * 1024L // 100 KB < 256 KB minChunkSize
        val chunks = DownloadUtils.calculateChunkRanges(smallSize, requestedThreads = 16)
        assertEquals(1, chunks.size)
        assertEquals(0L, chunks[0].startByte)
        assertEquals(smallSize - 1L, chunks[0].endByte)
    }

    @Test
    fun `calculateChunkRanges clamps threads to 1-16 range`() {
        val large = 64L * 1024L * 1024L
        assertEquals(1, DownloadUtils.calculateChunkRanges(large, requestedThreads = 0).size)
        assertEquals(16, DownloadUtils.calculateChunkRanges(large, requestedThreads = 99).size)
    }

    @Test
    fun `calculateChunkRanges returns empty for unknown or zero size`() {
        assertTrue(DownloadUtils.calculateChunkRanges(0L, 8).isEmpty())
        assertTrue(DownloadUtils.calculateChunkRanges(-1L, 8).isEmpty())
    }

    @Test
    fun `rebalanceChunksForResume splits largest remaining chunk when increasing threads`() {
        val initial = listOf(
            ChunkRange(index = 0, startByte = 0L, endByte = 4L * 1024L * 1024L - 1L, downloadedBytes = 1024L)
        )
        val rebalanced = DownloadUtils.rebalanceChunksForResume(
            existingChunks = initial,
            targetThreads = 4,
            minSplitSize = 256L * 1024L
        )
        assertTrue(rebalanced.size >= 4)
        assertEquals(4L * 1024L * 1024L, rebalanced.sumOf { it.totalLength })
        assertEquals(1024L, rebalanced.sumOf { it.downloadedBytes })
        assertEquals(0L, rebalanced.first().startByte)
        assertEquals(4L * 1024L * 1024L - 1L, rebalanced.last().endByte)
    }

    @Test
    fun `sanitizeFilename strips path traversal and illegal characters`() {
        val unsafe = "../../evil/dir/Movie: 2026 * <4K>?.mp4"
        val clean = DownloadUtils.sanitizeFilename(unsafe)
        assertFalse(clean.contains('/'))
        assertFalse(clean.contains('\\'))
        assertFalse(clean.contains(':'))
        assertFalse(clean.contains('*'))
        assertFalse(clean.contains('?'))
        assertFalse(clean.contains('<'))
        assertFalse(clean.contains('>'))
        assertTrue(clean.endsWith(".mp4"))
    }

    @Test
    fun `sanitizeFilename falls back on blank or dot names`() {
        assertEquals("download.bin", DownloadUtils.sanitizeFilename("..."))
        assertEquals("fallback.zip", DownloadUtils.sanitizeFilename("   ", "fallback.zip"))
    }

    @Test
    fun `sanitizeFilename caps extreme lengths while keeping extension`() {
        val longName = "a".repeat(220) + ".mkv"
        val clean = DownloadUtils.sanitizeFilename(longName)
        assertTrue(clean.length <= 140)
        assertTrue(clean.endsWith(".mkv"))
    }

    @Test
    fun `parseContentDisposition supports quoted plain and RFC5987 formats`() {
        assertEquals(
            "Ubuntu 24.04.iso",
            DownloadUtils.parseContentDisposition("""attachment; filename="Ubuntu 24.04.iso"""")
        )
        assertEquals(
            "report.pdf",
            DownloadUtils.parseContentDisposition("inline; filename=report.pdf")
        )
        assertEquals(
            "Anime Episode 01.mkv",
            DownloadUtils.parseContentDisposition("attachment; filename*=UTF-8''Anime%20Episode%2001.mkv")
        )
        assertNull(DownloadUtils.parseContentDisposition(null))
    }

    @Test
    fun `parseContentRangeTotal extracts valid byte lengths`() {
        assertEquals(123456L, DownloadUtils.parseContentRangeTotal("bytes 0-0/123456"))
        assertEquals(999L, DownloadUtils.parseContentRangeTotal("bytes */999"))
        assertNull(DownloadUtils.parseContentRangeTotal("bytes 0-0/*"))
        assertNull(DownloadUtils.parseContentRangeTotal("invalid"))
    }

    @Test
    fun `headersJson roundtrip preserves cookies user agent and quotes`() {
        val headers = mapOf(
            "Cookie" to "session=abc123; token=\"xyz\"",
            "User-Agent" to "VelocityBrowser/1.0",
            "Referer" to "https://example.com/page?a=1&b=2"
        )
        val encoded = DownloadUtils.encodeHeadersJson(headers)
        val decoded = DownloadUtils.decodeHeadersJson(encoded)
        assertEquals(headers, decoded)
    }

    @Test
    fun `resolveInputToUrl handles urls hosts and searches`() {
        assertEquals(
            "https://example.com",
            BrowserController.resolveInputToUrl("http://example.com", SearchEngine.GOOGLE, httpsOnly = true)
        )
        assertEquals(
            "http://example.com",
            BrowserController.resolveInputToUrl("http://example.com", SearchEngine.GOOGLE, httpsOnly = false)
        )
        assertEquals(
            "https://github.com/android",
            BrowserController.resolveInputToUrl("github.com/android", SearchEngine.GOOGLE, httpsOnly = true)
        )
        assertEquals(
            "https://duckduckgo.com/?q=velocity+browser",
            BrowserController.resolveInputToUrl("velocity browser", SearchEngine.DUCKDUCKGO, httpsOnly = true)
        )
    }

    @Test
    fun `calculateWorkStealSplit splits large remaining chunk evenly with zero overlap`() {
        val active = ChunkRange(
            index = 0,
            startByte = 0L,
            endByte = 10L * 1024L * 1024L - 1L,
            downloadedBytes = 2L * 1024L * 1024L,
            state = ChunkState.ACTIVE
        )
        val result = DownloadUtils.calculateWorkStealSplit(
            activeChunk = active,
            newChunkIndex = 5,
            minStealBytes = 2L * 1024L * 1024L
        )
        assertTrue(result != null)
        val (shrunk, stolen) = result!!
        assertEquals(0, shrunk.index)
        assertEquals(5, stolen.index)
        assertEquals(shrunk.endByte + 1L, stolen.startByte)
        assertEquals(active.endByte, stolen.endByte)
        assertEquals(active.totalLength, shrunk.totalLength + stolen.totalLength)
        assertEquals(0L, stolen.downloadedBytes)
        assertEquals(active.downloadedBytes, shrunk.downloadedBytes)
    }

    @Test
    fun `calculateWorkStealSplit returns null when remaining slice is too small`() {
        val tinyRemaining = ChunkRange(
            index = 0,
            startByte = 0L,
            endByte = 3L * 1024L * 1024L - 1L,
            downloadedBytes = 1024L,
            state = ChunkState.ACTIVE
        )
        // remaining < 2 * 2MB (4MB)
        assertNull(DownloadUtils.calculateWorkStealSplit(tinyRemaining, 1, minStealBytes = 2L * 1024L * 1024L))
    }

    @Test
    fun `hasSufficientStorage enforces safety margin`() {
        assertTrue(DownloadUtils.hasSufficientStorage(availableBytes = 200_000_000L, requiredBytes = 100_000_000L))
        assertFalse(DownloadUtils.hasSufficientStorage(availableBytes = 120_000_000L, requiredBytes = 100_000_000L))
        assertTrue(DownloadUtils.hasSufficientStorage(availableBytes = 1_000L, requiredBytes = -1L))
    }
}
