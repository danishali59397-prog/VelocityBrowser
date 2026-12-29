package com.velocity.browser.downloader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * High-throughput segmented download engine backed by OkHttp, Coroutines, and RandomAccessFile/FileChannel.
 *
 * - Runs HEAD pre-flight probe with automatic GET Range: bytes=0-0 fallback.
 * - Splits range-capable downloads across 1..16 parallel byte-range workers writing directly
 *   at exact offsets (zero post-download merging).
 * - Supports dynamic work-stealing and stalled-chunk recovery.
 * - Persists exact per-chunk offsets for zero-loss pause/resume across restarts and network changes.
 * - Falls back gracefully to a 256KB buffered single-stream transfer when ranges are unsupported.
 */
class SegmentedDownloadEngine(
    private val clientProvider: () -> OkHttpClient = { HttpClientProvider.downloadClient },
    private val probeClientProvider: () -> OkHttpClient = { HttpClientProvider.probeClient },
    private val bufferSizeBytes: Int = DEFAULT_BUFFER_SIZE,
    private val minChunkSizeBytes: Long = DEFAULT_MIN_CHUNK_SIZE,
    private val minWorkStealBytes: Long = DEFAULT_MIN_STEAL_SIZE,
    private val maxRetriesPerChunk: Int = 5,
    private val stallTimeoutMs: Long = 12_000L,
    private val persistIntervalMs: Long = 750L,
    private val speedLimiter: SpeedLimiter? = null
) {
    constructor(
        client: OkHttpClient,
        probeClient: OkHttpClient,
        bufferSizeBytes: Int = DEFAULT_BUFFER_SIZE,
        minChunkSizeBytes: Long = DEFAULT_MIN_CHUNK_SIZE,
        minWorkStealBytes: Long = DEFAULT_MIN_STEAL_SIZE,
        maxRetriesPerChunk: Int = 5,
        stallTimeoutMs: Long = 12_000L,
        persistIntervalMs: Long = 750L,
        speedLimiter: SpeedLimiter? = null
    ) : this(
        clientProvider = { client },
        probeClientProvider = { probeClient },
        bufferSizeBytes = bufferSizeBytes,
        minChunkSizeBytes = minChunkSizeBytes,
        minWorkStealBytes = minWorkStealBytes,
        maxRetriesPerChunk = maxRetriesPerChunk,
        stallTimeoutMs = stallTimeoutMs,
        persistIntervalMs = persistIntervalMs,
        speedLimiter = speedLimiter
    )

    /**
     * Pre-flight HEAD probe with automatic fallback to GET Range: bytes=0-0 if HEAD is blocked or incomplete.
     */
    suspend fun probe(
        url: String,
        headers: Map<String, String> = emptyMap(),
        suggestedFileName: String? = null,
        mimeTypeHint: String? = null
    ): ProbeResult = withContext(Dispatchers.IO) {
        val headResult = runCatching { executeHeadProbe(url, headers, suggestedFileName, mimeTypeHint) }.getOrNull()
        if (headResult != null && headResult.contentLength > 0L && headResult.supportsRanges) {
            return@withContext headResult
        }

        val rangeProbe = runCatching { executeRangeZeroProbe(url, headers, suggestedFileName, mimeTypeHint) }.getOrNull()
        if (rangeProbe != null) {
            // Prefer HEAD metadata if rangeProbe had unknown length
            return@withContext if (rangeProbe.contentLength <= 0L && headResult != null && headResult.contentLength > 0L) {
                rangeProbe.copy(
                    contentLength = headResult.contentLength,
                    fileName = headResult.fileName.ifBlank { rangeProbe.fileName },
                    mimeType = headResult.mimeType.ifBlank { rangeProbe.mimeType },
                    etag = rangeProbe.etag ?: headResult.etag,
                    lastModified = rangeProbe.lastModified ?: headResult.lastModified
                )
            } else {
                rangeProbe
            }
        }

        headResult ?: ProbeResult(
            finalUrl = url,
            contentLength = -1L,
            supportsRanges = false,
            fileName = DownloadUtils.resolveFilename(url, null, suggestedFileName, mimeTypeHint),
            mimeType = mimeTypeHint?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() }
                ?: DownloadUtils.guessMimeType(DownloadUtils.resolveFilename(url, null, suggestedFileName, mimeTypeHint))
        )
    }

    private fun executeHeadProbe(
        url: String,
        headers: Map<String, String>,
        suggestedFileName: String?,
        mimeTypeHint: String?
    ): ProbeResult? {
        val request = buildRequest(url, headers).head().build()
        probeClientProvider().newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val finalUrl = response.request.url.toString()
            val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = response.header("Accept-Ranges")?.lowercase()
            val supportsRanges = acceptRanges?.contains("bytes") == true && contentLength > 0L
            val disposition = response.header("Content-Disposition")
            val contentType = response.header("Content-Type")?.substringBefore(';')?.trim()
                ?: mimeTypeHint
            val fileName = DownloadUtils.resolveFilename(finalUrl, disposition, suggestedFileName, contentType)
            val resolvedMime = contentType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: DownloadUtils.guessMimeType(fileName)
            return ProbeResult(
                finalUrl = finalUrl,
                contentLength = contentLength,
                supportsRanges = supportsRanges,
                fileName = fileName,
                mimeType = resolvedMime,
                etag = response.header("ETag"),
                lastModified = response.header("Last-Modified")
            )
        }
    }

    private fun executeRangeZeroProbe(
        url: String,
        headers: Map<String, String>,
        suggestedFileName: String?,
        mimeTypeHint: String?
    ): ProbeResult? {
        val request = buildRequest(url, headers)
            .header("Range", "bytes=0-0")
            .get()
            .build()
        probeClientProvider().newCall(request).execute().use { response ->
            if (response.code != 206 && !response.isSuccessful) return null
            val finalUrl = response.request.url.toString()
            val contentRangeTotal = DownloadUtils.parseContentRangeTotal(response.header("Content-Range"))
            val contentLength = contentRangeTotal
                ?: if (response.code == 200) {
                    response.header("Content-Length")?.toLongOrNull() ?: -1L
                } else {
                    -1L
                }
            val acceptRanges = response.header("Accept-Ranges")?.lowercase()
            val supportsRanges = response.code == 206 && contentRangeTotal != null &&
                acceptRanges != "none"
            val disposition = response.header("Content-Disposition")
            val contentType = response.header("Content-Type")?.substringBefore(';')?.trim()
                ?: mimeTypeHint
            val fileName = DownloadUtils.resolveFilename(finalUrl, disposition, suggestedFileName, contentType)
            val resolvedMime = contentType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: DownloadUtils.guessMimeType(fileName)
            return ProbeResult(
                finalUrl = finalUrl,
                contentLength = contentLength,
                supportsRanges = supportsRanges,
                fileName = fileName,
                mimeType = resolvedMime,
                etag = response.header("ETag"),
                lastModified = response.header("Last-Modified")
            )
        }
    }

    /**
     * Executes or resumes a download into [tempFile].
     * Reuses [existingChunks] when resuming a range-capable download so zero bytes are lost.
     */
    suspend fun download(
        url: String,
        tempFile: File,
        headers: Map<String, String> = emptyMap(),
        requestedThreads: Int = DownloadRequest.DEFAULT_THREAD_COUNT,
        suggestedFileName: String? = null,
        mimeTypeHint: String? = null,
        existingProbe: ProbeResult? = null,
        existingChunks: List<ChunkRange> = emptyList(),
        persistence: DownloadPersistence? = null
    ): EngineDownloadResult = withContext(Dispatchers.IO) {
        tempFile.parentFile?.mkdirs()

        val probe = if (existingProbe != null && existingProbe.finalUrl.isNotBlank()) {
            existingProbe
        } else {
            probe(url, headers, suggestedFileName, mimeTypeHint)
        }

        persistence?.onProbeComplete(probe, tempFile.absolutePath)

        val clampedThreads = requestedThreads.coerceIn(
            DownloadRequest.MIN_THREAD_COUNT,
            DownloadRequest.MAX_THREAD_COUNT
        )

        val useMultiChunk = probe.supportsRanges && probe.contentLength > 0L
        if (!useMultiChunk) {
            val bytes = downloadSingleStream(
                probe = probe,
                tempFile = tempFile,
                headers = headers,
                persistence = persistence
            )
            return@withContext EngineDownloadResult(
                finalBytes = bytes,
                totalBytes = if (probe.contentLength > 0L) probe.contentLength else bytes,
                probe = probe,
                usedMultiChunk = false
            )
        }

        val initialChunks = if (existingChunks.isNotEmpty() && tempFile.exists() && tempFile.length() == probe.contentLength) {
            DownloadUtils.rebalanceChunksForResume(
                existingChunks = existingChunks,
                targetThreads = clampedThreads,
                minSplitSize = minWorkStealBytes / 2L
            )
        } else {
            preallocateFile(tempFile, probe.contentLength)
            DownloadUtils.calculateChunkRanges(
                totalBytes = probe.contentLength,
                requestedThreads = clampedThreads,
                minChunkSize = minChunkSizeBytes
            )
        }

        val fallbackNeeded = AtomicBoolean(false)
        val completed = runMultiChunkCoordinator(
            probe = probe,
            tempFile = tempFile,
            headers = headers,
            initialChunks = initialChunks,
            maxWorkers = clampedThreads,
            persistence = persistence,
            onForceSingleStream = { fallbackNeeded.set(true) }
        )

        if (fallbackNeeded.get()) {
            val updatedProbe = probe.copy(supportsRanges = false)
            persistence?.onProbeComplete(updatedProbe, tempFile.absolutePath)
            val bytes = downloadSingleStream(
                probe = updatedProbe,
                tempFile = tempFile,
                headers = headers,
                persistence = persistence
            )
            return@withContext EngineDownloadResult(
                finalBytes = bytes,
                totalBytes = if (probe.contentLength > 0L) probe.contentLength else bytes,
                probe = updatedProbe,
                usedMultiChunk = false
            )
        }

        EngineDownloadResult(
            finalBytes = completed,
            totalBytes = probe.contentLength,
            probe = probe,
            usedMultiChunk = true
        )
    }

    private fun preallocateFile(file: File, totalBytes: Long) {
        RandomAccessFile(file, "rw").use { raf ->
            if (raf.length() != totalBytes) {
                raf.setLength(totalBytes)
            }
        }
    }

    private suspend fun runMultiChunkCoordinator(
        probe: ProbeResult,
        tempFile: File,
        headers: Map<String, String>,
        initialChunks: List<ChunkRange>,
        maxWorkers: Int,
        persistence: DownloadPersistence?,
        onForceSingleStream: () -> Unit
    ): Long = coroutineScope {
        val lock = Any()
        val chunks = initialChunks.map { MutableChunk(it) }.toMutableList()
        val totalDownloaded = AtomicLong(chunks.sumOf { it.downloadedBytes })
        val activeCalls = ConcurrentHashMap<Int, Call>()
        val lastProgressByChunk = ConcurrentHashMap<Int, Long>()
        val nextChunkIndex = mutableListOf(chunks.maxOfOrNull { it.index }?.plus(1) ?: 0)
        val failedFatal = AtomicBoolean(false)
        var firstError: Throwable? = null
        val forceFallback = AtomicBoolean(false)

        val workerCount = maxWorkers.coerceIn(1, DownloadRequest.MAX_THREAD_COUNT)
        val speedTracker = SpeedTracker()
        val startDownloaded = totalDownloaded.get()
        speedTracker.reset(startDownloaded)

        fun snapshotChunks(): List<ChunkRange> = synchronized(lock) {
            chunks.sortedBy { it.startByte }.map { it.toImmutable() }
        }

        fun acquireNextChunk(workerId: Int): MutableChunk? = synchronized(lock) {
            if (failedFatal.get() || forceFallback.get()) return null

            // 1) Pick any pending incomplete chunk first
            val pending = chunks.firstOrNull { !it.isComplete && !it.inUse && it.state != ChunkState.COMPLETED }
            if (pending != null) {
                pending.inUse = true
                pending.state = ChunkState.ACTIVE
                pending.workerId = workerId
                lastProgressByChunk[pending.index] = System.currentTimeMillis()
                return pending
            }

            // 2) Work-stealing: split the largest remaining active chunk if it's worth stealing
            val now = System.currentTimeMillis()
            val stealCandidate = chunks
                .filter { !it.isComplete && it.inUse }
                .filter {
                    val lastTick = lastProgressByChunk[it.index] ?: now
                    val isStalled = (now - lastTick) >= stallTimeoutMs / 2L
                    val threshold = if (isStalled) minWorkStealBytes / 4L else minWorkStealBytes
                    it.remainingBytes >= threshold * 2L
                }
                .maxByOrNull { it.remainingBytes }
                ?: return null

            val current = stealCandidate.currentOffset
            val split = current + (stealCandidate.remainingBytes / 2L)
            if (split <= current || split > stealCandidate.endByte) return null

            val oldEnd = stealCandidate.endByte
            stealCandidate.endByte = split - 1L

            val newIdx = nextChunkIndex[0]
            nextChunkIndex[0] = newIdx + 1
            val stolen = MutableChunk(
                ChunkRange(
                    index = newIdx,
                    startByte = split,
                    endByte = oldEnd,
                    downloadedBytes = 0L,
                    state = ChunkState.ACTIVE
                )
            ).apply {
                inUse = true
                this.workerId = workerId
            }
            chunks.add(stolen)
            lastProgressByChunk[stolen.index] = now
            return stolen
        }

        val reporterJob = launch {
            while (isActive && !failedFatal.get() && !forceFallback.get()) {
                delay(persistIntervalMs)
                val snap = snapshotChunks()
                val dl = totalDownloaded.get()
                val speed = speedTracker.sample(dl)
                val activeCount = snap.count { it.state == ChunkState.ACTIVE }
                persistence?.onProgress(
                    DownloadProgressSnapshot(
                        downloadedBytes = dl,
                        totalBytes = probe.contentLength,
                        speedBytesPerSec = speed,
                        activeThreads = activeCount,
                        chunks = snap
                    )
                )
            }
        }

        val watchdogJob = launch {
            while (isActive && !failedFatal.get() && !forceFallback.get()) {
                delay(2_000L)
                val now = System.currentTimeMillis()
                for ((chunkIdx, call) in activeCalls) {
                    val lastTick = lastProgressByChunk[chunkIdx] ?: continue
                    if (now - lastTick > stallTimeoutMs) {
                        // Cancel stalled socket call so the chunk retries cleanly or gets stolen
                        call.cancel()
                        lastProgressByChunk[chunkIdx] = now
                    }
                }
            }
        }

        try {
            val workerJobs = (0 until workerCount).map { workerId ->
                launch {
                    while (isActive && !failedFatal.get() && !forceFallback.get()) {
                        val chunk = acquireNextChunk(workerId) ?: break
                        try {
                            downloadChunkWithRetry(
                                probe = probe,
                                tempFile = tempFile,
                                headers = headers,
                                chunk = chunk,
                                lock = lock,
                                totalDownloaded = totalDownloaded,
                                activeCalls = activeCalls,
                                lastProgressByChunk = lastProgressByChunk,
                                isAborted = { failedFatal.get() || forceFallback.get() },
                                onServerIgnoredRange = {
                                    if (forceFallback.compareAndSet(false, true)) {
                                        activeCalls.values.forEach { it.cancel() }
                                        onForceSingleStream()
                                    }
                                }
                            )
                        } catch (e: CancellationException) {
                            synchronized(lock) {
                                chunk.inUse = false
                                if (!chunk.isComplete) chunk.state = ChunkState.PAUSED
                            }
                            throw e
                        } catch (e: Throwable) {
                            if (forceFallback.get() || failedFatal.get()) {
                                break
                            }
                            synchronized(lock) {
                                chunk.inUse = false
                                if (!chunk.isComplete) chunk.state = ChunkState.FAILED
                                if (firstError == null) firstError = e
                            }
                            failedFatal.set(true)
                            activeCalls.values.forEach { it.cancel() }
                            break
                        } finally {
                            activeCalls.remove(chunk.index)
                            lastProgressByChunk.remove(chunk.index)
                            synchronized(lock) {
                                chunk.inUse = false
                                if (chunk.isComplete) {
                                    chunk.state = ChunkState.COMPLETED
                                } else if (chunk.state == ChunkState.ACTIVE) {
                                    chunk.state = ChunkState.PENDING
                                }
                            }
                        }
                    }
                }
            }
            workerJobs.joinAll()
        } finally {
            reporterJob.cancel()
            watchdogJob.cancel()
            activeCalls.values.forEach { it.cancel() }

            withContext(NonCancellable) {
                val snap = snapshotChunks()
                persistence?.onProgress(
                    DownloadProgressSnapshot(
                        downloadedBytes = totalDownloaded.get(),
                        totalBytes = probe.contentLength,
                        speedBytesPerSec = 0L,
                        activeThreads = 0,
                        chunks = snap
                    )
                )
            }
        }

        if (forceFallback.get()) {
            return@coroutineScope 0L
        }

        firstError?.let { throw it }

        val finalBytes = totalDownloaded.get()
        if (finalBytes < probe.contentLength) {
            val incomplete = snapshotChunks().count { !it.isComplete }
            if (incomplete > 0) {
                throw IOException("Download incomplete: $finalBytes / ${probe.contentLength} bytes")
            }
        }
        finalBytes
    }

    private suspend fun downloadChunkWithRetry(
        probe: ProbeResult,
        tempFile: File,
        headers: Map<String, String>,
        chunk: MutableChunk,
        lock: Any,
        totalDownloaded: AtomicLong,
        activeCalls: ConcurrentHashMap<Int, Call>,
        lastProgressByChunk: ConcurrentHashMap<Int, Long>,
        isAborted: () -> Boolean,
        onServerIgnoredRange: () -> Unit
    ) {
        var attempt = 0
        while (!isAborted()) {
            val (rangeStart, rangeEnd) = synchronized(lock) {
                if (chunk.isComplete) return
                chunk.currentOffset to chunk.endByte
            }

            try {
                streamChunkRange(
                    probe = probe,
                    tempFile = tempFile,
                    headers = headers,
                    chunk = chunk,
                    rangeStart = rangeStart,
                    rangeEnd = rangeEnd,
                    lock = lock,
                    totalDownloaded = totalDownloaded,
                    activeCalls = activeCalls,
                    lastProgressByChunk = lastProgressByChunk,
                    onServerIgnoredRange = onServerIgnoredRange
                )
                if (isAborted()) return
                val done = synchronized(lock) { chunk.isComplete }
                if (done) return
                // If chunk shrank via work-stealing or server ended early while still having bytes
                val stillLeft = synchronized(lock) { chunk.remainingBytes }
                if (stillLeft <= 0L) return
                attempt++
                if (attempt > maxRetriesPerChunk) {
                    throw IOException("Chunk ${chunk.index} ended early with $stillLeft bytes remaining")
                }
                delay(backoffMs(attempt))
            } catch (e: CancellationException) {
                throw e
            } catch (e: NonRetryableDownloadException) {
                throw e
            } catch (e: IOException) {
                if (isAborted()) return
                val done = synchronized(lock) { chunk.isComplete }
                if (done) return
                attempt++
                if (attempt > maxRetriesPerChunk) {
                    throw e
                }
                delay(backoffMs(attempt))
            }
        }
    }

    private fun streamChunkRange(
        probe: ProbeResult,
        tempFile: File,
        headers: Map<String, String>,
        chunk: MutableChunk,
        rangeStart: Long,
        rangeEnd: Long,
        lock: Any,
        totalDownloaded: AtomicLong,
        activeCalls: ConcurrentHashMap<Int, Call>,
        lastProgressByChunk: ConcurrentHashMap<Int, Long>,
        onServerIgnoredRange: () -> Unit
    ) {
        val reqBuilder = buildRequest(probe.finalUrl, headers)
            .header("Range", "bytes=$rangeStart-$rangeEnd")
        if (!probe.etag.isNullOrBlank()) {
            reqBuilder.header("If-Range", probe.etag)
        }
        val call = clientProvider().newCall(reqBuilder.get().build())
        activeCalls[chunk.index] = call
        lastProgressByChunk[chunk.index] = System.currentTimeMillis()

        call.execute().use { response ->
            if (response.code == 200) {
                // Server ignored Range header — trigger graceful single-stream fallback
                onServerIgnoredRange()
                throw NonRetryableDownloadException("Server returned 200 OK instead of 206 Partial Content")
            }
            if (response.code == 416) {
                // Check if chunk already completed
                val done = synchronized(lock) { chunk.isComplete }
                if (done) return
                throw NonRetryableDownloadException("Range not satisfiable (HTTP 416) for bytes=$rangeStart-$rangeEnd")
            }
            if (response.code != 206) {
                if (response.code == 403 || response.code == 410) {
                    throw ExpiredLinkException(
                        response.code,
                        "Link expired (HTTP ${response.code}) — tap Refresh Link to resume"
                    )
                }
                if (response.code in listOf(401, 404, 412)) {
                    throw NonRetryableDownloadException("HTTP ${response.code} ${response.message}")
                }
                throw IOException("HTTP ${response.code} ${response.message}")
            }

            val body = response.body ?: throw IOException("Empty response body for chunk ${chunk.index}")
            body.byteStream().use { input ->
                RandomAccessFile(tempFile, "rw").use { raf ->
                    val channel = raf.channel
                    val buffer = ByteArray(bufferSizeBytes)
                    var writePos = rangeStart

                    while (true) {
                        val remainingAllowedBeforeRead = synchronized(lock) {
                            chunk.remainingBytes
                        }
                        if (remainingAllowedBeforeRead <= 0L) break

                        val maxRead = min(buffer.size.toLong(), remainingAllowedBeforeRead).toInt()
                        val read = input.read(buffer, 0, maxRead)
                        if (read == -1) break
                        if (read == 0) continue

                        // Re-check boundary under lock in case work-stealing reduced endByte during read()
                        val toWrite: Int
                        val targetOffset: Long
                        synchronized(lock) {
                            val allowedNow = chunk.remainingBytes
                            if (allowedNow <= 0L) {
                                toWrite = 0
                                targetOffset = writePos
                            } else {
                                toWrite = min(read.toLong(), allowedNow).toInt()
                                targetOffset = chunk.currentOffset
                            }
                        }
                        if (toWrite <= 0) break

                        val byteBuf = ByteBuffer.wrap(buffer, 0, toWrite)
                        var offset = targetOffset
                        while (byteBuf.hasRemaining()) {
                            offset += channel.write(byteBuf, offset)
                        }

                        synchronized(lock) {
                            chunk.downloadedBytes += toWrite
                        }
                        writePos = offset
                        totalDownloaded.addAndGet(toWrite.toLong())
                        lastProgressByChunk[chunk.index] = System.currentTimeMillis()
                        speedLimiter?.throttleBlocking(toWrite)
                    }
                    channel.force(false)
                }
            }
        }
    }

    private suspend fun downloadSingleStream(
        probe: ProbeResult,
        tempFile: File,
        headers: Map<String, String>,
        persistence: DownloadPersistence?
    ): Long = coroutineScope {
        val totalDownloaded = AtomicLong(0L)
        val speedTracker = SpeedTracker()
        speedTracker.reset(0L)
        val currentCall = arrayOfNulls<Call>(1)

        val reporterJob = launch {
            while (isActive) {
                delay(persistIntervalMs)
                val dl = totalDownloaded.get()
                val singleChunk = if (probe.contentLength > 0L) {
                    listOf(
                        ChunkRange(
                            index = 0,
                            startByte = 0L,
                            endByte = probe.contentLength - 1L,
                            downloadedBytes = dl.coerceAtMost(probe.contentLength),
                            state = ChunkState.ACTIVE
                        )
                    )
                } else emptyList()
                persistence?.onProgress(
                    DownloadProgressSnapshot(
                        downloadedBytes = dl,
                        totalBytes = probe.contentLength,
                        speedBytesPerSec = speedTracker.sample(dl),
                        activeThreads = 1,
                        chunks = singleChunk
                    )
                )
            }
        }

        try {
            var attempt = 0
            while (true) {
                try {
                    val request = buildRequest(probe.finalUrl, headers).get().build()
                    val call = clientProvider().newCall(request)
                    currentCall[0] = call
                    call.execute().use { response: Response ->
                        if (!response.isSuccessful) {
                            if (response.code == 401 || response.code == 403 || response.code == 410) {
                                throw ExpiredLinkException(
                                    response.code,
                                    "Link expired (HTTP ${response.code}) — tap Refresh Link"
                                )
                            }
                            if (response.code == 404) {
                                throw NonRetryableDownloadException("HTTP ${response.code} ${response.message}")
                            }
                            throw IOException("HTTP ${response.code} ${response.message}")
                        }
                        val body = response.body ?: throw IOException("Empty response body")
                        totalDownloaded.set(0L)
                        FileOutputStream(tempFile, false).use { out ->
                            body.byteStream().use { input ->
                                val buffer = ByteArray(bufferSizeBytes)
                                while (true) {
                                    if (!isActive) throw CancellationException("Download cancelled")
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    if (read > 0) {
                                        out.write(buffer, 0, read)
                                        totalDownloaded.addAndGet(read.toLong())
                                        speedLimiter?.throttleBlocking(read)
                                    }
                                }
                                out.flush()
                            }
                        }
                    }
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NonRetryableDownloadException) {
                    throw e
                } catch (e: IOException) {
                    attempt++
                    if (attempt > maxRetriesPerChunk) throw e
                    delay(backoffMs(attempt))
                }
            }
        } finally {
            reporterJob.cancel()
            currentCall[0]?.cancel()
            withContext(NonCancellable) {
                val finalBytes = totalDownloaded.get()
                val singleChunk = if (probe.contentLength > 0L) {
                    listOf(
                        ChunkRange(
                            index = 0,
                            startByte = 0L,
                            endByte = probe.contentLength - 1L,
                            downloadedBytes = finalBytes.coerceAtMost(probe.contentLength),
                            state = if (finalBytes >= probe.contentLength) ChunkState.COMPLETED else ChunkState.PAUSED
                        )
                    )
                } else emptyList()
                persistence?.onProgress(
                    DownloadProgressSnapshot(
                        downloadedBytes = finalBytes,
                        totalBytes = if (probe.contentLength > 0L) probe.contentLength else finalBytes,
                        speedBytesPerSec = 0L,
                        activeThreads = 0,
                        chunks = singleChunk
                    )
                )
            }
        }

        totalDownloaded.get()
    }

    private fun buildRequest(url: String, headers: Map<String, String>): Request.Builder {
        val builder = Request.Builder().url(url)
        headers.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank() &&
                !key.equals("Range", ignoreCase = true) &&
                !key.equals("Host", ignoreCase = true) &&
                !key.equals("Content-Length", ignoreCase = true)
            ) {
                builder.header(key, value)
            }
        }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            builder.header("User-Agent", DEFAULT_USER_AGENT)
        }
        return builder
    }

    private fun backoffMs(attempt: Int): Long {
        val base = 500L shl (attempt - 1).coerceIn(0, 4)
        return base.coerceAtMost(8_000L)
    }

    private class MutableChunk(initial: ChunkRange) {
        val index: Int = initial.index
        val startByte: Long = initial.startByte
        var endByte: Long = initial.endByte
        var downloadedBytes: Long = initial.downloadedBytes
        var state: ChunkState = initial.state
        var inUse: Boolean = false
        var workerId: Int = -1

        val totalLength: Long
            get() = (endByte - startByte + 1L).coerceAtLeast(0L)

        val currentOffset: Long
            get() = startByte + downloadedBytes

        val remainingBytes: Long
            get() = (totalLength - downloadedBytes).coerceAtLeast(0L)

        val isComplete: Boolean
            get() = downloadedBytes >= totalLength && totalLength > 0L

        fun toImmutable(): ChunkRange = ChunkRange(
            index = index,
            startByte = startByte,
            endByte = endByte,
            downloadedBytes = downloadedBytes,
            state = state
        )
    }

    private class SpeedTracker {
        private var lastTimeMs: Long = System.currentTimeMillis()
        private var lastBytes: Long = 0L
        private var emaSpeed: Double = 0.0

        fun reset(bytes: Long) {
            lastTimeMs = System.currentTimeMillis()
            lastBytes = bytes
            emaSpeed = 0.0
        }

        fun sample(currentBytes: Long): Long {
            val now = System.currentTimeMillis()
            val dtMs = (now - lastTimeMs).coerceAtLeast(1L)
            val deltaBytes = (currentBytes - lastBytes).coerceAtLeast(0L)
            val instant = (deltaBytes * 1000.0) / dtMs
            emaSpeed = if (emaSpeed == 0.0) instant else (emaSpeed * 0.55 + instant * 0.45)
            lastTimeMs = now
            lastBytes = currentBytes
            return emaSpeed.toLong().coerceAtLeast(0L)
        }
    }

    private class NonRetryableDownloadException(message: String) : IOException(message)

    companion object {
        const val DEFAULT_BUFFER_SIZE = 256 * 1024 // 256 KB
        const val DEFAULT_MIN_CHUNK_SIZE = 256L * 1024L // 256 KB
        const val DEFAULT_MIN_STEAL_SIZE = 2L * 1024L * 1024L // 2 MB
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 VelocityBrowser/1.0"
    }
}
