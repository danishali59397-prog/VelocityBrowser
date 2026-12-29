package com.velocity.browser.downloader

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class SegmentedDownloadEngineTest {

    private lateinit var server: MockWebServer
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tempDir = kotlin.io.path.createTempDirectory("velocity_test").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    @Test
    fun `multi-chunk download writes exact bytes across parallel streams and passes session headers`() = runBlocking {
        val payload = ByteArray(1024 * 1024 + 321) { i -> ((i * 31) % 251).toByte() }
        val rangeCalls = AtomicInteger(0)
        val seenCookies = CopyOnWriteArrayList<String?>()
        val seenReferers = CopyOnWriteArrayList<String?>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seenCookies.add(request.getHeader("Cookie"))
                seenReferers.add(request.getHeader("Referer"))

                if (request.method == "HEAD") {
                    return MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Length", payload.size.toString())
                        .addHeader("Accept-Ranges", "bytes")
                        .addHeader("Content-Disposition", """attachment; filename="test_movie.mp4"""")
                        .addHeader("Content-Type", "video/mp4")
                        .addHeader("ETag", "\"etag-123\"")
                }
                val range = request.getHeader("Range") ?: return MockResponse().setResponseCode(400)
                rangeCalls.incrementAndGet()
                val (start, end) = parseRange(range, payload.size)
                val slice = payload.copyOfRange(start, end + 1)
                return MockResponse()
                    .setResponseCode(206)
                    .addHeader("Content-Range", "bytes $start-$end/${payload.size}")
                    .addHeader("Content-Length", slice.size.toString())
                    .setBody(Buffer().write(slice))
            }
        }

        val engine = SegmentedDownloadEngine(
            client = OkHttpClient(),
            probeClient = OkHttpClient(),
            bufferSizeBytes = 32 * 1024,
            minChunkSizeBytes = 128 * 1024,
            persistIntervalMs = 50
        )
        val target = File(tempDir, "movie.part")
        val snapshots = CopyOnWriteArrayList<DownloadProgressSnapshot>()

        val result = engine.download(
            url = server.url("/files/video").toString(),
            tempFile = target,
            headers = mapOf(
                "Cookie" to "auth=supersecret",
                "Referer" to "https://site.example/watch",
                "User-Agent" to "VelocityTest/1.0"
            ),
            requestedThreads = 4,
            persistence = object : DownloadPersistence {
                override suspend fun onProbeComplete(probe: ProbeResult, tempFilePath: String) {}
                override suspend fun onProgress(snapshot: DownloadProgressSnapshot) {
                    snapshots.add(snapshot)
                }
            }
        )

        assertTrue(result.usedMultiChunk)
        assertEquals("test_movie.mp4", result.probe.fileName)
        assertEquals(payload.size.toLong(), result.finalBytes)
        assertEquals(4, rangeCalls.get())
        assertTrue(seenCookies.all { it == "auth=supersecret" })
        assertTrue(seenReferers.all { it == "https://site.example/watch" })
        assertArrayEquals(payload, target.readBytes())
        assertTrue(snapshots.any { it.chunks.size == 4 })
    }

    @Test
    fun `falls back to GET Range 0-0 when HEAD is blocked with 403`() = runBlocking {
        val payload = ByteArray(256 * 1024) { (it % 127).toByte() }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "HEAD") {
                    return MockResponse().setResponseCode(403)
                }
                val range = request.getHeader("Range") ?: return MockResponse().setResponseCode(400)
                val (start, end) = parseRange(range, payload.size)
                val slice = payload.copyOfRange(start, end + 1)
                return MockResponse()
                    .setResponseCode(206)
                    .addHeader("Content-Range", "bytes $start-$end/${payload.size}")
                    .addHeader("Content-Disposition", """attachment; filename="protected.apk"""")
                    .addHeader("Content-Type", "application/vnd.android.package-archive")
                    .setBody(Buffer().write(slice))
            }
        }

        val engine = SegmentedDownloadEngine(
            client = OkHttpClient(),
            probeClient = OkHttpClient(),
            minChunkSizeBytes = 64 * 1024
        )
        val probe = engine.probe(server.url("/protected").toString())

        assertTrue(probe.supportsRanges)
        assertEquals(payload.size.toLong(), probe.contentLength)
        assertEquals("protected.apk", probe.fileName)
    }

    @Test
    fun `gracefully falls back to single stream when Accept-Ranges is missing`() = runBlocking {
        val payload = ByteArray(180 * 1024) { ((it * 7) % 256).toByte() }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "HEAD") {
                    return MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Length", payload.size.toString())
                        .addHeader("Content-Type", "application/zip")
                }
                return MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Length", payload.size.toString())
                    .setBody(Buffer().write(payload))
            }
        }

        val engine = SegmentedDownloadEngine(
            client = OkHttpClient(),
            probeClient = OkHttpClient()
        )
        val target = File(tempDir, "archive.part")
        val result = engine.download(
            url = server.url("/archive.zip").toString(),
            tempFile = target,
            requestedThreads = 8
        )

        assertFalse(result.usedMultiChunk)
        assertEquals(payload.size.toLong(), result.finalBytes)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun `resumes from exact persisted chunk offsets without redownloading existing bytes`() = runBlocking {
        val payload = ByteArray(600 * 1024) { ((it * 13) % 251).toByte() }
        val mid = 300 * 1024
        val firstChunkDone = 100 * 1024
        val secondChunkDone = 150 * 1024

        // Pre-populate temp file with already-downloaded prefix of both chunks
        val target = File(tempDir, "resume.part")
        RandomAccessFile(target, "rw").use { raf ->
            raf.setLength(payload.size.toLong())
            raf.seek(0L)
            raf.write(payload, 0, firstChunkDone)
            raf.seek(mid.toLong())
            raf.write(payload, mid, secondChunkDone)
        }

        val requestedRanges = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.getHeader("Range") ?: return MockResponse().setResponseCode(400)
                requestedRanges.add(range)
                val (start, end) = parseRange(range, payload.size)
                val slice = payload.copyOfRange(start, end + 1)
                return MockResponse()
                    .setResponseCode(206)
                    .addHeader("Content-Range", "bytes $start-$end/${payload.size}")
                    .setBody(Buffer().write(slice))
            }
        }

        val existingProbe = ProbeResult(
            finalUrl = server.url("/resume.bin").toString(),
            contentLength = payload.size.toLong(),
            supportsRanges = true,
            fileName = "resume.bin",
            mimeType = "application/octet-stream",
            etag = "\"resume-etag\""
        )
        val existingChunks = listOf(
            ChunkRange(0, 0L, mid - 1L, downloadedBytes = firstChunkDone.toLong(), state = ChunkState.PAUSED),
            ChunkRange(1, mid.toLong(), payload.size - 1L, downloadedBytes = secondChunkDone.toLong(), state = ChunkState.PAUSED)
        )

        val engine = SegmentedDownloadEngine(
            client = OkHttpClient(),
            probeClient = OkHttpClient(),
            minChunkSizeBytes = 64 * 1024,
            minWorkStealBytes = 10 * 1024 * 1024 // keep chunks cleanly 2 for exact range verification
        )
        val result = engine.download(
            url = existingProbe.finalUrl,
            tempFile = target,
            requestedThreads = 2,
            existingProbe = existingProbe,
            existingChunks = existingChunks
        )

        assertTrue(result.usedMultiChunk)
        assertEquals(payload.size.toLong(), result.finalBytes)
        assertTrue(requestedRanges.contains("bytes=$firstChunkDone-${mid - 1}"))
        assertTrue(requestedRanges.contains("bytes=${mid + secondChunkDone}-${payload.size - 1}"))
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun `expired link returns ExpiredLinkException and url swap resumes exact offset`() = runBlocking {
        val payload = ByteArray(512 * 1024) { ((it * 19) % 251).toByte() }
        val target = File(tempDir, "expiring.part")
        val savedPrefix = 200 * 1024
        RandomAccessFile(target, "rw").use { raf ->
            raf.setLength(payload.size.toLong())
            raf.write(payload, 0, savedPrefix)
        }

        val requestedFreshRanges = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/expired-file") {
                    return MockResponse().setResponseCode(403)
                }
                val range = request.getHeader("Range") ?: return MockResponse().setResponseCode(400)
                requestedFreshRanges.add(range)
                val (start, end) = parseRange(range, payload.size)
                val slice = payload.copyOfRange(start, end + 1)
                return MockResponse()
                    .setResponseCode(206)
                    .addHeader("Content-Range", "bytes $start-$end/${payload.size}")
                    .setBody(Buffer().write(slice))
            }
        }

        val engine = SegmentedDownloadEngine(
            client = OkHttpClient(),
            probeClient = OkHttpClient(),
            minChunkSizeBytes = 64 * 1024,
            minWorkStealBytes = 10 * 1024 * 1024
        )
        val savedChunk = listOf(
            ChunkRange(0, 0L, payload.size - 1L, downloadedBytes = savedPrefix.toLong(), state = ChunkState.PAUSED)
        )

        var caughtExpired: ExpiredLinkException? = null
        try {
            engine.download(
                url = server.url("/expired-file").toString(),
                tempFile = target,
                requestedThreads = 1,
                existingProbe = ProbeResult(
                    finalUrl = server.url("/expired-file").toString(),
                    contentLength = payload.size.toLong(),
                    supportsRanges = true,
                    fileName = "expiring.bin",
                    mimeType = "application/octet-stream"
                ),
                existingChunks = savedChunk
            )
        } catch (e: ExpiredLinkException) {
            caughtExpired = e
        }
        assertEquals(403, caughtExpired?.httpCode)

        // Now swap URL to refreshed endpoint and resume from exact saved byte offset
        val resumed = engine.download(
            url = server.url("/fresh-file").toString(),
            tempFile = target,
            requestedThreads = 1,
            existingProbe = ProbeResult(
                finalUrl = server.url("/fresh-file").toString(),
                contentLength = payload.size.toLong(),
                supportsRanges = true,
                fileName = "expiring.bin",
                mimeType = "application/octet-stream"
            ),
            existingChunks = savedChunk
        )
        assertEquals(payload.size.toLong(), resumed.finalBytes)
        assertTrue(requestedFreshRanges.contains("bytes=$savedPrefix-${payload.size - 1}"))
        assertArrayEquals(payload, target.readBytes())
    }

    private fun parseRange(header: String, totalLength: Int): Pair<Int, Int> {
        val spec = header.removePrefix("bytes=").trim()
        val parts = spec.split('-')
        val start = parts[0].toInt()
        val end = parts.getOrNull(1)?.takeIf { it.isNotBlank() }?.toInt() ?: (totalLength - 1)
        return start to end.coerceAtMost(totalLength - 1)
    }
}
