package com.velocity.browser.media

import com.velocity.browser.downloader.ExpiredLinkException
import com.velocity.browser.downloader.HttpClientProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class HlsDownloadResult(
    val outputFile: File,
    val totalBytes: Long,
    val segmentCount: Int
)

/**
 * Pure-Kotlin concurrent HLS (.m3u8) downloader.
 * Downloads non-DRM .ts media segments in parallel with retry & resume, then concatenates
 * them sequentially into a single playable MPEG-TS video file (zero native FFmpeg binaries).
 */
class HlsDownloader(
    private val clientProvider: () -> OkHttpClient = { HttpClientProvider.downloadClient },
    private val maxRetriesPerSegment: Int = 4
) {

    suspend fun fetchPlaylist(url: String, headers: Map<String, String> = emptyMap()): HlsPlaylistResult =
        withContext(Dispatchers.IO) {
            val req = buildRequest(url, headers).get().build()
            clientProvider().newCall(req).execute().use { response ->
                if (response.code == 403 || response.code == 410) {
                    throw ExpiredLinkException(response.code, "Playlist link expired (HTTP ${response.code})")
                }
                if (!response.isSuccessful) {
                    throw IOException("Failed to load playlist (HTTP ${response.code})")
                }
                val body = response.body?.string().orEmpty()
                HlsPlaylistParser.parse(body, response.request.url.toString())
            }
        }

    suspend fun download(
        playlistUrl: String,
        outputFile: File,
        segmentsDir: File,
        headers: Map<String, String>,
        threadCount: Int,
        onProgress: suspend (downloadedBytes: Long, completedSegments: Int, totalSegments: Int, speedBytesPerSec: Long) -> Unit
    ): HlsDownloadResult = withContext(Dispatchers.IO) {
        val parsed = fetchPlaylist(playlistUrl, headers)
        val mediaPlaylist = when (parsed) {
            is HlsPlaylistResult.Media -> parsed
            is HlsPlaylistResult.Master -> {
                if (parsed.isEncrypted) {
                    throw IOException("Encrypted/DRM HLS streams are not supported")
                }
                val best = parsed.variants.firstOrNull()
                    ?: throw IOException("No stream variants found in master playlist")
                val child = fetchPlaylist(best.url, headers)
                if (child !is HlsPlaylistResult.Media) {
                    throw IOException("Selected HLS variant did not resolve to a media playlist")
                }
                child
            }
            is HlsPlaylistResult.Invalid -> throw IOException(parsed.reason)
        }

        if (mediaPlaylist.isEncrypted) {
            throw IOException("Encrypted/DRM HLS stream (${mediaPlaylist.encryptionMethod ?: "DRM"}) is not supported")
        }

        val segments = mediaPlaylist.segments
        segmentsDir.mkdirs()

        val doneIndices = ConcurrentHashMap.newKeySet<Int>()
        val completedCount = AtomicInteger(0)
        val totalBytes = AtomicLong(0L)

        // Reuse already-downloaded valid segments for seamless resume
        for (seg in segments) {
            val segFile = segmentFile(segmentsDir, seg.index)
            if (segFile.exists() && segFile.length() > 0L) {
                doneIndices.add(seg.index)
                completedCount.incrementAndGet()
                totalBytes.addAndGet(segFile.length())
            }
        }

        val pendingQueue = ArrayDeque(segments.filter { !doneIndices.contains(it.index) })
        val queueMutex = Mutex()
        val workerCount = threadCount.coerceIn(1, 16)
        val fatalFlag = AtomicBoolean(false)
        var firstError: Throwable? = null

        val lastTickTime = AtomicLong(System.currentTimeMillis())
        val lastTickBytes = AtomicLong(totalBytes.get())

        coroutineScope {
            val reporter = launch {
                while (isActive && !fatalFlag.get()) {
                    delay(750L)
                    val now = System.currentTimeMillis()
                    val dl = totalBytes.get()
                    val dt = (now - lastTickTime.get()).coerceAtLeast(1L)
                    val db = (dl - lastTickBytes.get()).coerceAtLeast(0L)
                    val speed = ((db * 1000.0) / dt).toLong()
                    lastTickTime.set(now)
                    lastTickBytes.set(dl)
                    onProgress(dl, completedCount.get(), segments.size, speed)
                }
            }

            try {
                val jobs = (0 until workerCount).map {
                    launch {
                        while (isActive && !fatalFlag.get()) {
                            val nextSeg = queueMutex.withLock {
                                if (pendingQueue.isEmpty()) null else pendingQueue.removeFirst()
                            } ?: break

                            try {
                                val bytes = downloadSegmentWithRetry(nextSeg, segmentsDir, headers) {
                                    fatalFlag.get()
                                }
                                doneIndices.add(nextSeg.index)
                                completedCount.incrementAndGet()
                                totalBytes.addAndGet(bytes)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                if (firstError == null) firstError = e
                                fatalFlag.set(true)
                                break
                            }
                        }
                    }
                }
                jobs.joinAll()
            } finally {
                reporter.cancel()
                withContext(NonCancellable) {
                    onProgress(totalBytes.get(), completedCount.get(), segments.size, 0L)
                }
            }
        }

        firstError?.let { throw it }

        if (completedCount.get() < segments.size) {
            throw IOException("HLS incomplete: ${completedCount.get()}/${segments.size} segments downloaded")
        }

        // Concatenate .ts segments sequentially in exact order
        outputFile.parentFile?.mkdirs()
        var mergedBytes = 0L
        FileOutputStream(outputFile, false).use { out ->
            val buf = ByteArray(256 * 1024)
            for (seg in segments) {
                val segFile = segmentFile(segmentsDir, seg.index)
                FileInputStream(segFile).use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        mergedBytes += read
                    }
                }
            }
            out.flush()
        }

        segmentsDir.deleteRecursively()

        HlsDownloadResult(
            outputFile = outputFile,
            totalBytes = mergedBytes,
            segmentCount = segments.size
        )
    }

    private suspend fun downloadSegmentWithRetry(
        segment: HlsSegment,
        segmentsDir: File,
        headers: Map<String, String>,
        isAborted: () -> Boolean
    ): Long {
        val target = segmentFile(segmentsDir, segment.index)
        val tmp = File(segmentsDir, "seg_${segment.index}.tmp")
        var attempt = 0
        while (!isAborted()) {
            try {
                val req = buildRequest(segment.url, headers).get().build()
                clientProvider().newCall(req).execute().use { response ->
                    if (response.code == 403 || response.code == 410) {
                        throw ExpiredLinkException(response.code, "Stream segment expired (HTTP ${response.code})")
                    }
                    if (!response.isSuccessful) {
                        throw IOException("Segment ${segment.index} HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Empty segment body")
                    var written = 0L
                    FileOutputStream(tmp, false).use { out ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val r = input.read(buf)
                                if (r == -1) break
                                if (r > 0) {
                                    out.write(buf, 0, r)
                                    written += r
                                }
                            }
                            out.flush()
                        }
                    }
                    if (written <= 0L) throw IOException("Segment ${segment.index} empty")
                    tmp.renameTo(target)
                    return written
                }
            } catch (e: CancellationException) {
                tmp.delete()
                throw e
            } catch (e: ExpiredLinkException) {
                tmp.delete()
                throw e
            } catch (e: IOException) {
                tmp.delete()
                attempt++
                if (attempt > maxRetriesPerSegment || isAborted()) throw e
                delay((500L shl (attempt - 1).coerceAtMost(3)).coerceAtMost(4_000L))
            }
        }
        throw CancellationException("Aborted")
    }

    private fun segmentFile(dir: File, index: Int): File =
        File(dir, "seg_%05d.ts".format(index))

    private fun buildRequest(url: String, headers: Map<String, String>): Request.Builder {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank() && !k.equals("Host", ignoreCase = true)) {
                builder.header(k, v)
            }
        }
        return builder
    }
}
