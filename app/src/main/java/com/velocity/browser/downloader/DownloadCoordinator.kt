package com.velocity.browser.downloader

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.StatFs
import com.velocity.browser.browser.BrowserPreferences
import com.velocity.browser.data.DownloadChunkEntity
import com.velocity.browser.data.DownloadDao
import com.velocity.browser.data.DownloadEntity
import com.velocity.browser.media.HlsDownloader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates the persistent download queue, deduplication guard, StatFs storage guard,
 * concurrency limit, Wi-Fi-only gating, seamless network-switch recovery, HLS streams,
 * expired-link refresh, live speed sampling, Room persistence, and ForegroundService lifecycle.
 */
class DownloadCoordinator(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val preferences: BrowserPreferences,
    val exporter: DownloadStorageExporter,
    private val engine: SegmentedDownloadEngine = SegmentedDownloadEngine(),
    private val hlsDownloader: HlsDownloader = HlsDownloader()
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> /* Guard background IO coroutines from crashing process */ }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val liveSpeeds = ConcurrentHashMap<Long, Long>()

    val allDownloads: StateFlow<List<DownloadEntity>> = downloadDao.observeAllDownloads()
        .catch { emit(emptyList()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _totalSpeedBytesPerSec = MutableStateFlow(0L)
    val totalSpeedBytesPerSec: StateFlow<Long> = _totalSpeedBytesPerSec.asStateFlow()

    private val _speedHistory = MutableStateFlow<List<SpeedSample>>(emptyList())
    val speedHistory: StateFlow<List<SpeedSample>> = _speedHistory.asStateFlow()

    private val _activeCount = MutableStateFlow(0)
    val activeCount: StateFlow<Int> = _activeCount.asStateFlow()

    private val _duplicatePrompt = MutableStateFlow<DuplicateDownloadCandidate?>(null)
    val duplicatePrompt: StateFlow<DuplicateDownloadCandidate?> = _duplicatePrompt.asStateFlow()

    @Volatile
    private var lastTransportType: Int = TRANSPORT_NONE

    private val connectivityManager: ConnectivityManager? = runCatching {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }.getOrNull()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scope.launch {
                val newTransport = currentTransportType()
                if (lastTransportType != TRANSPORT_NONE && lastTransportType != newTransport && activeJobs.isNotEmpty()) {
                    // Network switched (e.g., Wi-Fi <-> Mobile): gracefully recycle active sockets so chunks resume cleanly
                    restartActiveForNetworkSwitch()
                } else {
                    dispatchQueuedDownloads()
                }
                lastTransportType = newTransport
            }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            scope.launch {
                val newTransport = transportFromCapabilities(capabilities)
                if (lastTransportType != TRANSPORT_NONE && lastTransportType != newTransport && activeJobs.isNotEmpty()) {
                    restartActiveForNetworkSwitch()
                } else if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    dispatchQueuedDownloads()
                }
                lastTransportType = newTransport
            }
        }

        override fun onLost(network: Network) {
            scope.launch {
                if (currentTransportType() == TRANSPORT_NONE) {
                    lastTransportType = TRANSPORT_NONE
                }
            }
        }
    }

    init {
        lastTransportType = currentTransportType()
        recoverInterruptedDownloads()
        registerNetworkWatcher()
        startSpeedSampler()
        // Resume any previously queued items on launch (crash-proof session recovery)
        scope.launch {
            delay(600L)
            dispatchQueuedDownloads()
        }
    }

    private fun recoverInterruptedDownloads() {
        scope.launch {
            runCatching {
                val interrupted = downloadDao.getInterruptedDownloads()
                interrupted.forEach { entity ->
                    downloadDao.updateStatus(
                        id = entity.id,
                        status = DownloadStatus.PAUSED.wire,
                        errorMessage = "Paused when app closed — tap Resume to continue"
                    )
                }
            }
        }
    }

    private fun registerNetworkWatcher() {
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager?.registerNetworkCallback(req, networkCallback)
        }
    }

    private suspend fun restartActiveForNetworkSwitch() {
        val onWifi = isOnWifi()
        val ids = activeJobs.keys.toList()
        ids.forEach { id ->
            val entity = downloadDao.getDownloadById(id) ?: return@forEach
            activeJobs.remove(id)?.cancel()
            liveSpeeds.remove(id)
            if (entity.wifiOnly && !onWifi) {
                downloadDao.updateStatus(id, DownloadStatus.WAITING_WIFI.wire, errorMessage = "Switched to mobile data — waiting for Wi-Fi")
            } else {
                downloadDao.updateStatus(id, DownloadStatus.QUEUED.wire, errorMessage = null)
            }
        }
        delay(350L)
        dispatchQueuedDownloads()
    }

    private fun startSpeedSampler() {
        scope.launch {
            while (isActive) {
                delay(1000L)
                val sum = liveSpeeds.values.sum()
                _totalSpeedBytesPerSec.value = sum
                _activeCount.value = activeJobs.size
                if (sum > 0L || _speedHistory.value.isNotEmpty()) {
                    val sample = SpeedSample(System.currentTimeMillis(), sum)
                    _speedHistory.value = (_speedHistory.value + sample).takeLast(MAX_SPEED_SAMPLES)
                }
            }
        }
    }

    suspend fun findDuplicate(request: DownloadRequest): ExistingDownloadRef? {
        val existing = downloadDao.getAllDownloadsOnce().map {
            ExistingDownloadRef(
                id = it.id,
                url = it.url,
                finalUrl = it.finalUrl,
                fileName = it.fileName,
                status = DownloadStatus.fromWire(it.status)
            )
        }
        return DownloadDeduplicator.findDuplicate(request, existing)
    }

    /**
     * Checks deduplication guard first unless [forceDuplicate] is true.
     * Returns inserted download ID, or `null` if blocked awaiting user dialog choice.
     */
    suspend fun enqueue(request: DownloadRequest, forceDuplicate: Boolean = false): Long? {
        if (!forceDuplicate) {
            val dup = findDuplicate(request)
            if (dup != null) {
                _duplicatePrompt.value = DuplicateDownloadCandidate(
                    existingId = dup.id,
                    existingFileName = dup.fileName,
                    existingStatus = dup.status,
                    existingUrl = dup.url,
                    request = request
                )
                return null
            }
        }

        // Early StatFs check when Content-Length is already known
        if (request.contentLengthHint > 0L) {
            val available = availableStorageBytes()
            if (!DownloadUtils.hasSufficientStorage(available, request.contentLengthHint)) {
                throw InsufficientStorageException(request.contentLengthHint, available)
            }
        }

        val settings = preferences.settingsFlow.first()
        val effectiveThreads = request.threadCount.coerceIn(
            DownloadRequest.MIN_THREAD_COUNT,
            DownloadRequest.MAX_THREAD_COUNT
        )
        val initialFileName = DownloadUtils.resolveFilename(
            url = request.url,
            contentDisposition = null,
            suggestedName = request.suggestedFileName,
            mimeType = request.mimeType
        ).let { name ->
            if (request.isHls && !name.lowercase().endsWith(".ts") && !name.lowercase().endsWith(".mp4")) {
                name.substringBeforeLast('.') + ".ts"
            } else {
                name
            }
        }
        val resolvedMime = when {
            request.isHls -> "video/mp2t"
            !request.mimeType.isNullOrBlank() -> request.mimeType
            else -> DownloadUtils.guessMimeType(initialFileName)
        }
        val wifiOnly = request.wifiOnly || settings.wifiOnlyDownloads

        val entity = DownloadEntity(
            url = request.url.trim(),
            fileName = initialFileName,
            mimeType = resolvedMime,
            totalBytes = request.contentLengthHint,
            downloadedBytes = 0L,
            status = if (wifiOnly && !isOnWifi()) {
                DownloadStatus.WAITING_WIFI.wire
            } else {
                DownloadStatus.QUEUED.wire
            },
            threadCount = effectiveThreads,
            headersJson = DownloadUtils.encodeHeadersJson(request.headers),
            wifiOnly = wifiOnly,
            isHls = request.isHls
        )
        val id = downloadDao.insertDownload(entity)
        dispatchQueuedDownloads()
        return id
    }

    fun dismissDuplicatePrompt() {
        _duplicatePrompt.value = null
    }

    fun downloadDuplicateAgain() {
        val candidate = _duplicatePrompt.value ?: return
        _duplicatePrompt.value = null
        scope.launch {
            runCatching { enqueue(candidate.request, forceDuplicate = true) }
        }
    }

    fun availableStorageBytes(): Long {
        return runCatching {
            val dir = exporter.stagingDir()
            val stat = StatFs(dir.absolutePath)
            stat.availableBytes
        }.getOrDefault(Long.MAX_VALUE)
    }

    fun refreshExpiredLink(id: Long, newUrl: String, newCookie: String? = null, newReferer: String? = null) {
        scope.launch {
            val entity = downloadDao.getDownloadById(id) ?: return@launch
            val headers = DownloadUtils.decodeHeadersJson(entity.headersJson).toMutableMap()
            if (!newCookie.isNullOrBlank()) headers["Cookie"] = newCookie.trim()
            if (!newReferer.isNullOrBlank()) headers["Referer"] = newReferer.trim()
            downloadDao.refreshDownloadLink(
                id = id,
                newUrl = newUrl.trim(),
                headersJson = DownloadUtils.encodeHeadersJson(headers)
            )
            dispatchQueuedDownloads()
        }
    }

    fun pause(id: Long) {
        scope.launch {
            val job = activeJobs.remove(id)
            liveSpeeds.remove(id)
            job?.cancel()
            downloadDao.updateStatus(id, DownloadStatus.PAUSED.wire)
            refreshServiceState()
            dispatchQueuedDownloads()
        }
    }

    fun pauseAll() {
        scope.launch {
            val ids = activeJobs.keys.toList()
            ids.forEach { id ->
                activeJobs.remove(id)?.cancel()
                liveSpeeds.remove(id)
                downloadDao.updateStatus(id, DownloadStatus.PAUSED.wire)
            }
            refreshServiceState()
        }
    }

    fun resume(id: Long) {
        scope.launch {
            val entity = downloadDao.getDownloadById(id) ?: return@launch
            if (entity.status == DownloadStatus.COMPLETED.wire) return@launch
            val status = if (entity.wifiOnly && !isOnWifi()) {
                DownloadStatus.WAITING_WIFI.wire
            } else {
                DownloadStatus.QUEUED.wire
            }
            downloadDao.updateStatus(id, status, errorMessage = null, needsLinkRefresh = false)
            dispatchQueuedDownloads()
        }
    }

    fun resumeAll() {
        scope.launch {
            allDownloads.value
                .filter {
                    val s = DownloadStatus.fromWire(it.status)
                    s.isResumable && s != DownloadStatus.LINK_EXPIRED
                }
                .forEach { entity ->
                    val status = if (entity.wifiOnly && !isOnWifi()) {
                        DownloadStatus.WAITING_WIFI.wire
                    } else {
                        DownloadStatus.QUEUED.wire
                    }
                    downloadDao.updateStatus(entity.id, status, errorMessage = null)
                }
            dispatchQueuedDownloads()
        }
    }

    fun cancel(id: Long, deleteFiles: Boolean = false) {
        scope.launch {
            activeJobs.remove(id)?.cancel()
            liveSpeeds.remove(id)
            val entity = downloadDao.getDownloadById(id)
            downloadDao.updateStatus(id, DownloadStatus.CANCELLED.wire)
            if (deleteFiles && entity != null) {
                exporter.deleteFileArtifacts(entity)
                File(exporter.stagingDir(), "hls_${id}").deleteRecursively()
                downloadDao.deleteDownload(id)
            }
            refreshServiceState()
            dispatchQueuedDownloads()
        }
    }

    fun cancelAll() {
        scope.launch {
            val ids = activeJobs.keys.toList()
            ids.forEach { id ->
                activeJobs.remove(id)?.cancel()
                liveSpeeds.remove(id)
                downloadDao.updateStatus(id, DownloadStatus.CANCELLED.wire)
            }
            refreshServiceState()
        }
    }

    fun delete(id: Long, removeFile: Boolean = true) {
        scope.launch {
            activeJobs.remove(id)?.cancel()
            liveSpeeds.remove(id)
            val entity = downloadDao.getDownloadById(id)
            if (removeFile && entity != null) {
                exporter.deleteFileArtifacts(entity)
                File(exporter.stagingDir(), "hls_${id}").deleteRecursively()
            }
            downloadDao.deleteDownload(id)
            refreshServiceState()
            dispatchQueuedDownloads()
        }
    }

    fun updateThreadCount(id: Long, threads: Int) {
        val clamped = threads.coerceIn(
            DownloadRequest.MIN_THREAD_COUNT,
            DownloadRequest.MAX_THREAD_COUNT
        )
        scope.launch {
            downloadDao.updateThreadCount(id, clamped)
        }
    }

    fun updateWifiOnly(id: Long, wifiOnly: Boolean) {
        scope.launch {
            downloadDao.updateWifiOnly(id, wifiOnly)
            if (wifiOnly && !isOnWifi() && activeJobs.containsKey(id)) {
                activeJobs.remove(id)?.cancel()
                liveSpeeds.remove(id)
                downloadDao.updateStatus(id, DownloadStatus.WAITING_WIFI.wire)
                refreshServiceState()
            } else if (!wifiOnly) {
                val entity = downloadDao.getDownloadById(id)
                if (entity?.status == DownloadStatus.WAITING_WIFI.wire) {
                    downloadDao.updateStatus(id, DownloadStatus.QUEUED.wire)
                    dispatchQueuedDownloads()
                }
            }
        }
    }

    fun rename(id: Long, newName: String) {
        val clean = DownloadUtils.sanitizeFilename(newName)
        scope.launch {
            downloadDao.renameDownload(id, clean)
        }
    }

    suspend fun verifySha256(id: Long, expectedHex: String?): Result<Pair<String, Boolean?>> {
        val entity = downloadDao.getDownloadById(id)
            ?: return Result.failure(IllegalArgumentException("Download not found"))
        val actualResult = exporter.computeSha256(entity)
        return actualResult.map { actual ->
            val trimmedExpected = expectedHex?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            downloadDao.updateChecksum(id, trimmedExpected, actual)
            val matches = trimmedExpected?.let { it == actual.lowercase() }
            actual to matches
        }
    }

    fun dispatchQueuedDownloads() {
        scope.launch {
            val settings = preferences.settingsFlow.first()
            val maxConcurrent = settings.maxConcurrentDownloads.coerceIn(1, 6)
            val onWifi = isOnWifi()

            if (onWifi) {
                allDownloads.value
                    .filter { it.status == DownloadStatus.WAITING_WIFI.wire }
                    .forEach { downloadDao.updateStatus(it.id, DownloadStatus.QUEUED.wire) }
            }

            val queued = downloadDao.getQueuedDownloads()
            for (entity in queued) {
                if (activeJobs.size >= maxConcurrent) break
                if (activeJobs.containsKey(entity.id)) continue
                if (entity.wifiOnly && !onWifi) {
                    downloadDao.updateStatus(entity.id, DownloadStatus.WAITING_WIFI.wire)
                    continue
                }
                startDownloadJob(entity)
            }
            refreshServiceState()
        }
    }

    private fun startDownloadJob(entity: DownloadEntity) {
        val job = scope.launch {
            try {
                downloadDao.updateStatus(entity.id, DownloadStatus.PROBING.wire)
                refreshServiceState()

                val headers = DownloadUtils.decodeHeadersJson(entity.headersJson)
                val existingTemp = entity.tempFilePath?.let { File(it) }
                val tempFile = existingTemp ?: exporter.tempFileFor(entity.id, entity.fileName)

                if (entity.isHls) {
                    runHlsJob(entity, tempFile, headers)
                } else {
                    runStandardJob(entity, tempFile, headers)
                }
            } catch (_: CancellationException) {
                // Keep exact status set by pause()/cancel()/network-switch
            } catch (expired: ExpiredLinkException) {
                val msg = expired.message ?: "Link expired — tap Refresh Link to resume"
                downloadDao.updateStatus(
                    id = entity.id,
                    status = DownloadStatus.LINK_EXPIRED.wire,
                    errorMessage = msg,
                    needsLinkRefresh = true
                )
                DownloadForegroundService.postCompletionNotification(context, entity.id, entity.fileName, success = false, error = msg)
            } catch (storage: InsufficientStorageException) {
                val msg = storage.message ?: "Insufficient device storage"
                downloadDao.updateStatus(entity.id, DownloadStatus.FAILED.wire, errorMessage = msg)
                DownloadForegroundService.postCompletionNotification(context, entity.id, entity.fileName, success = false, error = msg)
            } catch (e: Throwable) {
                val msg = e.message?.take(180) ?: "Download failed"
                downloadDao.updateStatus(entity.id, DownloadStatus.FAILED.wire, errorMessage = msg)
                DownloadForegroundService.postCompletionNotification(context, entity.id, entity.fileName, success = false, error = msg)
            } finally {
                activeJobs.remove(entity.id)
                liveSpeeds.remove(entity.id)
                _activeCount.value = activeJobs.size
                refreshServiceState()
                dispatchQueuedDownloads()
            }
        }
        activeJobs[entity.id] = job
        _activeCount.value = activeJobs.size
        refreshServiceState()
    }

    private suspend fun runHlsJob(
        entity: DownloadEntity,
        tempFile: File,
        headers: Map<String, String>
    ) {
        downloadDao.updateStatus(entity.id, DownloadStatus.DOWNLOADING.wire)
        val segDir = File(exporter.stagingDir(), "hls_${entity.id}")
        val result = hlsDownloader.download(
            playlistUrl = entity.url,
            outputFile = tempFile,
            segmentsDir = segDir,
            headers = headers,
            threadCount = entity.threadCount
        ) { bytes, completedSegs, totalSegs, speed ->
            liveSpeeds[entity.id] = speed
            val current = downloadDao.getDownloadById(entity.id)?.status
            val writeStatus = if (current in setOf(
                    DownloadStatus.PAUSED.wire,
                    DownloadStatus.CANCELLED.wire,
                    DownloadStatus.WAITING_WIFI.wire,
                    DownloadStatus.COMPLETED.wire
                )
            ) current!! else DownloadStatus.DOWNLOADING.wire
            downloadDao.updateHlsProgress(
                id = entity.id,
                status = writeStatus,
                downloadedBytes = bytes,
                completedSegments = completedSegs,
                totalSegments = totalSegs,
                speedBytesPerSec = speed
            )
        }

        val latestName = downloadDao.getDownloadById(entity.id)?.fileName ?: entity.fileName
        val exported = exporter.exportToPublicDownloads(
            tempFile = result.outputFile,
            fileName = latestName,
            mimeType = "video/mp2t"
        )
        downloadDao.markCompleted(
            id = entity.id,
            finalBytes = result.totalBytes,
            exportedUri = exported.uriString,
            localExportPath = exported.localPath
        )
        DownloadForegroundService.postCompletionNotification(context, entity.id, latestName, success = true)
    }

    private suspend fun runStandardJob(
        entity: DownloadEntity,
        tempFile: File,
        headers: Map<String, String>
    ) {
        val savedChunks = downloadDao.getChunksForDownload(entity.id).map {
            ChunkRange(
                index = it.chunkIndex,
                startByte = it.startByte,
                endByte = it.endByte,
                downloadedBytes = it.downloadedBytes,
                state = ChunkState.fromWire(it.state)
            )
        }

        val existingProbe = if (!entity.finalUrl.isNullOrBlank() && entity.totalBytes > 0L) {
            ProbeResult(
                finalUrl = entity.finalUrl,
                contentLength = entity.totalBytes,
                supportsRanges = entity.supportsRanges,
                fileName = entity.fileName,
                mimeType = entity.mimeType,
                etag = entity.etag,
                lastModified = entity.lastModified
            )
        } else null

        val persistence = object : DownloadPersistence {
            override suspend fun onProbeComplete(probe: ProbeResult, tempFilePath: String) {
                if (probe.contentLength > 0L && savedChunks.isEmpty()) {
                    val available = availableStorageBytes()
                    if (!DownloadUtils.hasSufficientStorage(available, probe.contentLength)) {
                        throw InsufficientStorageException(probe.contentLength, available)
                    }
                }
                downloadDao.updateProbeMetadata(
                    id = entity.id,
                    finalUrl = probe.finalUrl,
                    fileName = probe.fileName,
                    mimeType = probe.mimeType,
                    totalBytes = probe.contentLength,
                    supportsRanges = probe.supportsRanges,
                    etag = probe.etag,
                    lastModified = probe.lastModified,
                    tempFilePath = tempFilePath
                )
                downloadDao.updateStatus(entity.id, DownloadStatus.DOWNLOADING.wire)
            }

            override suspend fun onProgress(snapshot: DownloadProgressSnapshot) {
                liveSpeeds[entity.id] = snapshot.speedBytesPerSec
                val currentStatus = downloadDao.getDownloadById(entity.id)?.status
                val writeStatus = if (currentStatus in setOf(
                        DownloadStatus.PAUSED.wire,
                        DownloadStatus.CANCELLED.wire,
                        DownloadStatus.WAITING_WIFI.wire,
                        DownloadStatus.LINK_EXPIRED.wire,
                        DownloadStatus.COMPLETED.wire
                    )
                ) {
                    currentStatus!!
                } else {
                    DownloadStatus.DOWNLOADING.wire
                }
                downloadDao.updateProgress(
                    id = entity.id,
                    status = writeStatus,
                    downloadedBytes = snapshot.downloadedBytes,
                    speedBytesPerSec = snapshot.speedBytesPerSec
                )
                if (snapshot.chunks.isNotEmpty()) {
                    downloadDao.replaceChunks(
                        downloadId = entity.id,
                        chunks = snapshot.chunks.map { chunk ->
                            DownloadChunkEntity(
                                downloadId = entity.id,
                                chunkIndex = chunk.index,
                                startByte = chunk.startByte,
                                endByte = chunk.endByte,
                                downloadedBytes = chunk.downloadedBytes,
                                state = chunk.state.wire
                            )
                        }
                    )
                }
            }
        }

        val result = engine.download(
            url = entity.url,
            tempFile = tempFile,
            headers = headers,
            requestedThreads = entity.threadCount,
            suggestedFileName = entity.fileName,
            mimeTypeHint = entity.mimeType,
            existingProbe = existingProbe,
            existingChunks = savedChunks,
            persistence = persistence
        )

        val latestName = downloadDao.getDownloadById(entity.id)?.fileName ?: result.probe.fileName
        val exported = exporter.exportToPublicDownloads(
            tempFile = tempFile,
            fileName = latestName,
            mimeType = result.probe.mimeType
        )
        downloadDao.markCompleted(
            id = entity.id,
            finalBytes = result.finalBytes,
            exportedUri = exported.uriString,
            localExportPath = exported.localPath
        )
        downloadDao.deleteChunksForDownload(entity.id)
        DownloadForegroundService.postCompletionNotification(context, entity.id, latestName, success = true)
    }

    private fun refreshServiceState() {
        if (activeJobs.isNotEmpty()) {
            DownloadForegroundService.startOrUpdate(context)
        }
    }

    fun isOnWifi(): Boolean = currentTransportType() == TRANSPORT_WIFI

    private fun currentTransportType(): Int = runCatching {
        val cm = connectivityManager ?: return TRANSPORT_NONE
        val activeNetwork = cm.activeNetwork ?: return TRANSPORT_NONE
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return TRANSPORT_NONE
        transportFromCapabilities(caps)
    }.getOrDefault(TRANSPORT_NONE)

    private fun transportFromCapabilities(caps: NetworkCapabilities): Int = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> TRANSPORT_WIFI
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> TRANSPORT_CELLULAR
        else -> TRANSPORT_OTHER
    }

    fun activeDownloadIds(): Set<Long> = activeJobs.keys.toSet()

    companion object {
        private const val MAX_SPEED_SAMPLES = 60
        private const val TRANSPORT_NONE = 0
        private const val TRANSPORT_WIFI = 1
        private const val TRANSPORT_CELLULAR = 2
        private const val TRANSPORT_OTHER = 3
    }
}
