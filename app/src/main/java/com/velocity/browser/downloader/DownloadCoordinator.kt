package com.velocity.browser.downloader

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.velocity.browser.browser.BrowserPreferences
import com.velocity.browser.data.DownloadChunkEntity
import com.velocity.browser.data.DownloadDao
import com.velocity.browser.data.DownloadEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates the persistent download queue, concurrency limit, Wi-Fi-only gating,
 * live aggregate speed sampling, Room persistence, and ForegroundService lifecycle.
 */
class DownloadCoordinator(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val preferences: BrowserPreferences,
    val exporter: DownloadStorageExporter,
    private val engine: SegmentedDownloadEngine = SegmentedDownloadEngine()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val liveSpeeds = ConcurrentHashMap<Long, Long>()

    val allDownloads: StateFlow<List<DownloadEntity>> = downloadDao.observeAllDownloads()
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _totalSpeedBytesPerSec = MutableStateFlow(0L)
    val totalSpeedBytesPerSec: StateFlow<Long> = _totalSpeedBytesPerSec.asStateFlow()

    private val _speedHistory = MutableStateFlow<List<SpeedSample>>(emptyList())
    val speedHistory: StateFlow<List<SpeedSample>> = _speedHistory.asStateFlow()

    private val _activeCount = MutableStateFlow(0)
    val activeCount: StateFlow<Int> = _activeCount.asStateFlow()

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scope.launch { dispatchQueuedDownloads() }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                scope.launch { dispatchQueuedDownloads() }
            }
        }
    }

    init {
        recoverInterruptedDownloads()
        registerNetworkWatcher()
        startSpeedSampler()
    }

    private fun recoverInterruptedDownloads() {
        scope.launch {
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

    private fun registerNetworkWatcher() {
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(req, networkCallback)
        }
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
                    val updated = (_speedHistory.value + sample).takeLast(MAX_SPEED_SAMPLES)
                    _speedHistory.value = updated
                }
            }
        }
    }

    suspend fun enqueue(request: DownloadRequest): Long {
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
        )
        val resolvedMime = request.mimeType?.takeIf { it.isNotBlank() }
            ?: DownloadUtils.guessMimeType(initialFileName)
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
            wifiOnly = wifiOnly
        )
        val id = downloadDao.insertDownload(entity)
        dispatchQueuedDownloads()
        return id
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
            downloadDao.updateStatus(id, status, errorMessage = null)
            dispatchQueuedDownloads()
        }
    }

    fun resumeAll() {
        scope.launch {
            allDownloads.value
                .filter {
                    val s = DownloadStatus.fromWire(it.status)
                    s.isResumable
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

            // Re-promote waiting_wifi items when Wi-Fi connects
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
                        val currentEntity = downloadDao.getDownloadById(entity.id)
                        val currentStatus = currentEntity?.status
                        val writeStatus = if (currentStatus == DownloadStatus.PAUSED.wire ||
                            currentStatus == DownloadStatus.CANCELLED.wire ||
                            currentStatus == DownloadStatus.WAITING_WIFI.wire ||
                            currentStatus == DownloadStatus.COMPLETED.wire
                        ) {
                            currentStatus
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
            } catch (_: CancellationException) {
                // Keep exact status set by pause()/cancel()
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

    private fun refreshServiceState() {
        val hasActive = activeJobs.isNotEmpty()
        if (hasActive) {
            DownloadForegroundService.startOrUpdate(context)
        }
    }

    fun isOnWifi(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun activeDownloadIds(): Set<Long> = activeJobs.keys.toSet()

    companion object {
        private const val MAX_SPEED_SAMPLES = 60
    }
}
