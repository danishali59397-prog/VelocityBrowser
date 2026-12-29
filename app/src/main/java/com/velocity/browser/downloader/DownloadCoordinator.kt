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
    val vaultManager: PrivateVaultManager = PrivateVaultManager(context),
    private val speedLimiter: SpeedLimiter = SpeedLimiter(),
    private val engine: SegmentedDownloadEngine = SegmentedDownloadEngine(speedLimiter = speedLimiter),
    private val hlsDownloader: HlsDownloader = HlsDownloader()
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> /* Guard background IO coroutines from crashing process */ }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val liveSpeeds = ConcurrentHashMap<Long, Long>()
    private val mobileDataOverrides = ConcurrentHashMap.newKeySet<Long>()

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

    private val _mobileDataPrompt = MutableStateFlow<MobileDataPromptState?>(null)
    val mobileDataPrompt: StateFlow<MobileDataPromptState?> = _mobileDataPrompt.asStateFlow()

    @Volatile
    private var currentSpeedLimitBps: Long = 0L

    @Volatile
    private var lastTransportType: Int = TRANSPORT_NONE

    private val connectivityManager: ConnectivityManager? = runCatching {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }.getOrNull()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scope.launch {
                val newTransport = currentTransportType()
                handleTransportTransition(newTransport)
            }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            scope.launch {
                val newTransport = transportFromCapabilities(capabilities)
                handleTransportTransition(newTransport)
            }
        }

        override fun onLost(network: Network) {
            scope.launch {
                val remaining = currentTransportType()
                if (remaining == TRANSPORT_NONE) {
                    lastTransportType = TRANSPORT_NONE
                } else if (remaining == TRANSPORT_CELLULAR) {
                    handleTransportTransition(TRANSPORT_CELLULAR)
                }
            }
        }
    }

    init {
        speedLimiter.setLimitProvider { currentSpeedLimitBps }
        lastTransportType = currentTransportType()
        recoverInterruptedDownloads()
        registerNetworkWatcher()
        startSpeedSampler()
        scope.launch {
            preferences.settingsFlow.collect { s ->
                currentSpeedLimitBps = s.downloadSpeedLimitBps.coerceAtLeast(0L)
            }
        }
        // Resume any previously queued items on launch (crash-proof session recovery)
        scope.launch {
            delay(600L)
            dispatchQueuedDownloads()
        }
    }

    private suspend fun handleTransportTransition(newTransport: Int) {
        val switchedToCellular = newTransport == TRANSPORT_CELLULAR && lastTransportType != TRANSPORT_CELLULAR
        val switchedToWifi = newTransport == TRANSPORT_WIFI && lastTransportType != TRANSPORT_WIFI
        if (switchedToCellular) {
            pauseActiveForMobileData()
        } else if (lastTransportType != TRANSPORT_NONE && lastTransportType != newTransport && activeJobs.isNotEmpty()) {
            restartActiveForNetworkSwitch()
        } else if (switchedToWifi || newTransport == TRANSPORT_WIFI) {
            dispatchQueuedDownloads()
        }
        lastTransportType = newTransport
    }

    private suspend fun pauseActiveForMobileData() {
        val settings = preferences.settingsFlow.first()
        val ids = activeJobs.keys.toList()
        var pausedAny = false
        for (id in ids) {
            val entity = downloadDao.getDownloadById(id) ?: continue
            val protectedByWifiOnly = (settings.wifiOnlyDownloads || entity.wifiOnly) &&
                !mobileDataOverrides.contains(id)
            if (protectedByWifiOnly) {
                activeJobs.remove(id)?.cancel()
                liveSpeeds.remove(id)
                downloadDao.updateStatus(
                    id = id,
                    status = DownloadStatus.WAITING_WIFI.wire,
                    errorMessage = PAUSED_MOBILE_DATA_MSG
                )
                pausedAny = true
            }
        }
        if (pausedAny) {
            refreshServiceState()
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
        val settings = preferences.settingsFlow.first()
        val onWifi = isOnWifi()
        val ids = activeJobs.keys.toList()
        ids.forEach { id ->
            val entity = downloadDao.getDownloadById(id) ?: return@forEach
            activeJobs.remove(id)?.cancel()
            liveSpeeds.remove(id)
            val mustWaitWifi = (entity.wifiOnly || settings.wifiOnlyDownloads) &&
                !onWifi && !mobileDataOverrides.contains(id)
            if (mustWaitWifi) {
                downloadDao.updateStatus(id, DownloadStatus.WAITING_WIFI.wire, errorMessage = PAUSED_MOBILE_DATA_MSG)
            } else {
                downloadDao.updateStatus(id, DownloadStatus.QUEUED.wire, errorMessage = null)
            }
        }
        delay(350L)
        dispatchQueuedDownloads()
    }

    private fun startSpeedSampler() {
        scope.launch {
            var tick = 0
            while (isActive) {
                delay(1000L)
                tick++
                val sum = liveSpeeds.values.sum()
                _totalSpeedBytesPerSec.value = sum
                _activeCount.value = activeJobs.size
                if (sum > 0L || _speedHistory.value.isNotEmpty()) {
                    val sample = SpeedSample(System.currentTimeMillis(), sum)
                    _speedHistory.value = (_speedHistory.value + sample).takeLast(MAX_SPEED_SAMPLES)
                }
                if (tick % 5 == 0) {
                    checkDueScheduledDownloads()
                }
            }
        }
    }

    private suspend fun checkDueScheduledDownloads() {
        runCatching {
            val due = downloadDao.getDueScheduledDownloads(System.currentTimeMillis())
            if (due.isNotEmpty()) {
                due.forEach { entity ->
                    downloadDao.updateSchedule(
                        id = entity.id,
                        scheduledAtMs = 0L,
                        status = DownloadStatus.QUEUED.wire,
                        errorMessage = null
                    )
                }
                dispatchQueuedDownloads()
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
     * Checks deduplication guard and Smart Mobile Data Auto-Pause prompt unless overridden.
     * Returns inserted download ID, or `null` if awaiting user dialog choice.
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
        val onMobileData = isOnCellular()

        // Smart Mobile Data prompt: let user override per download without turning off global Wi-Fi Only protection
        if (wifiOnly && onMobileData && !request.allowMobileDataOverride) {
            _mobileDataPrompt.value = MobileDataPromptState.NewDownload(request, initialFileName)
            return null
        }

        val shouldWaitWifi = wifiOnly && !isOnWifi() && !request.allowMobileDataOverride
        val entity = DownloadEntity(
            url = request.url.trim(),
            fileName = initialFileName,
            mimeType = resolvedMime,
            totalBytes = request.contentLengthHint,
            downloadedBytes = 0L,
            status = if (shouldWaitWifi) DownloadStatus.WAITING_WIFI.wire else DownloadStatus.QUEUED.wire,
            errorMessage = if (shouldWaitWifi) PAUSED_MOBILE_DATA_MSG else null,
            threadCount = effectiveThreads,
            headersJson = DownloadUtils.encodeHeadersJson(request.headers),
            wifiOnly = wifiOnly && !request.allowMobileDataOverride,
            isHls = request.isHls
        )
        val id = downloadDao.insertDownload(entity)
        if (request.allowMobileDataOverride) {
            mobileDataOverrides.add(id)
        }
        dispatchQueuedDownloads()
        return id
    }

    fun dismissMobileDataPrompt() {
        _mobileDataPrompt.value = null
    }

    fun confirmMobileDataOverride() {
        val prompt = _mobileDataPrompt.value ?: return
        _mobileDataPrompt.value = null
        scope.launch {
            when (prompt) {
                is MobileDataPromptState.ResumeExisting -> {
                    mobileDataOverrides.add(prompt.downloadId)
                    downloadDao.updateStatus(prompt.downloadId, DownloadStatus.QUEUED.wire, errorMessage = null, needsLinkRefresh = false)
                    dispatchQueuedDownloads()
                }
                is MobileDataPromptState.NewDownload -> {
                    runCatching {
                        enqueue(prompt.request.copy(allowMobileDataOverride = true), forceDuplicate = true)
                    }
                }
            }
        }
    }

    fun deferPromptToWifi() {
        val prompt = _mobileDataPrompt.value ?: return
        _mobileDataPrompt.value = null
        scope.launch {
            when (prompt) {
                is MobileDataPromptState.ResumeExisting -> {
                    mobileDataOverrides.remove(prompt.downloadId)
                    downloadDao.updateStatus(prompt.downloadId, DownloadStatus.WAITING_WIFI.wire, errorMessage = PAUSED_MOBILE_DATA_MSG)
                }
                is MobileDataPromptState.NewDownload -> {
                    val req = prompt.request
                    val fileName = prompt.fileName
                    val entity = DownloadEntity(
                        url = req.url.trim(),
                        fileName = fileName,
                        mimeType = req.mimeType?.takeIf { it.isNotBlank() } ?: DownloadUtils.guessMimeType(fileName),
                        totalBytes = req.contentLengthHint,
                        downloadedBytes = 0L,
                        status = DownloadStatus.WAITING_WIFI.wire,
                        errorMessage = PAUSED_MOBILE_DATA_MSG,
                        threadCount = req.threadCount.coerceIn(1, 16),
                        headersJson = DownloadUtils.encodeHeadersJson(req.headers),
                        wifiOnly = true,
                        isHls = req.isHls
                    )
                    downloadDao.insertDownload(entity)
                }
            }
        }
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

    fun resume(id: Long, allowMobileDataOverride: Boolean = false) {
        scope.launch {
            val entity = downloadDao.getDownloadById(id) ?: return@launch
            if (entity.status == DownloadStatus.COMPLETED.wire) return@launch
            val settings = preferences.settingsFlow.first()
            val protectedByWifiOnly = entity.wifiOnly || settings.wifiOnlyDownloads
            val overridden = allowMobileDataOverride || mobileDataOverrides.contains(id)

            if (protectedByWifiOnly && isOnCellular() && !overridden) {
                _mobileDataPrompt.value = MobileDataPromptState.ResumeExisting(id, entity.fileName)
                return@launch
            }
            if (allowMobileDataOverride) mobileDataOverrides.add(id)

            val shouldWait = protectedByWifiOnly && !isOnWifi() && !overridden
            downloadDao.updateSchedule(
                id = id,
                scheduledAtMs = 0L,
                status = if (shouldWait) DownloadStatus.WAITING_WIFI.wire else DownloadStatus.QUEUED.wire,
                errorMessage = if (shouldWait) PAUSED_MOBILE_DATA_MSG else null
            )
            dispatchQueuedDownloads()
        }
    }

    fun resumeAll() {
        scope.launch {
            val settings = preferences.settingsFlow.first()
            val onWifi = isOnWifi()
            allDownloads.value
                .filter {
                    val s = DownloadStatus.fromWire(it.status)
                    s.isResumable && s != DownloadStatus.LINK_EXPIRED
                }
                .forEach { entity ->
                    val shouldWait = (entity.wifiOnly || settings.wifiOnlyDownloads) &&
                        !onWifi && !mobileDataOverrides.contains(entity.id)
                    downloadDao.updateStatus(
                        entity.id,
                        if (shouldWait) DownloadStatus.WAITING_WIFI.wire else DownloadStatus.QUEUED.wire,
                        errorMessage = if (shouldWait) PAUSED_MOBILE_DATA_MSG else null
                    )
                }
            dispatchQueuedDownloads()
        }
    }

    fun scheduleDownload(id: Long, triggerAtMs: Long) {
        scope.launch {
            if (triggerAtMs <= 0L) {
                downloadDao.updateSchedule(id, 0L, DownloadStatus.PAUSED.wire, errorMessage = null)
            } else {
                activeJobs.remove(id)?.cancel()
                liveSpeeds.remove(id)
                downloadDao.updateSchedule(id, triggerAtMs, DownloadStatus.PAUSED.wire, errorMessage = "Scheduled")
            }
            refreshServiceState()
        }
    }

    suspend fun moveToVault(id: Long): Result<Unit> {
        val entity = downloadDao.getDownloadById(id)
            ?: return Result.failure(IllegalArgumentException("Download not found"))
        if (entity.status != DownloadStatus.COMPLETED.wire) {
            return Result.failure(IllegalStateException("Only completed files can move to Vault"))
        }
        return vaultManager.moveToVault(entity, exporter).map { vaultPath ->
            downloadDao.updateVaultLocation(
                id = id,
                isInVault = true,
                exportedUri = null,
                localExportPath = vaultPath
            )
        }
    }

    suspend fun exportFromVault(id: Long): Result<Unit> {
        val entity = downloadDao.getDownloadById(id)
            ?: return Result.failure(IllegalArgumentException("Download not found"))
        if (!entity.isInVault) return Result.success(Unit)
        return vaultManager.exportFromVaultToDownloads(entity, exporter).map { exported ->
            downloadDao.updateVaultLocation(
                id = id,
                isInVault = false,
                exportedUri = exported.uriString,
                localExportPath = exported.localPath
            )
        }
    }

    fun cancel(id: Long, deleteFiles: Boolean = false) {
        scope.launch {
            activeJobs.remove(id)?.cancel()
            liveSpeeds.remove(id)
            mobileDataOverrides.remove(id)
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
            mobileDataOverrides.remove(id)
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
            if (wifiOnly) mobileDataOverrides.remove(id) else mobileDataOverrides.add(id)
            if (wifiOnly && !isOnWifi() && activeJobs.containsKey(id)) {
                activeJobs.remove(id)?.cancel()
                liveSpeeds.remove(id)
                downloadDao.updateStatus(id, DownloadStatus.WAITING_WIFI.wire, errorMessage = PAUSED_MOBILE_DATA_MSG)
                refreshServiceState()
            } else if (!wifiOnly) {
                val entity = downloadDao.getDownloadById(id)
                if (entity?.status == DownloadStatus.WAITING_WIFI.wire) {
                    downloadDao.updateStatus(id, DownloadStatus.QUEUED.wire, errorMessage = null)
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
                    .forEach { downloadDao.updateStatus(it.id, DownloadStatus.QUEUED.wire, errorMessage = null) }
            }

            val queued = downloadDao.getQueuedDownloads()
            for (entity in queued) {
                if (activeJobs.size >= maxConcurrent) break
                if (activeJobs.containsKey(entity.id)) continue
                val overridden = mobileDataOverrides.contains(entity.id)
                if ((entity.wifiOnly || settings.wifiOnlyDownloads) && !onWifi && !overridden) {
                    downloadDao.updateStatus(entity.id, DownloadStatus.WAITING_WIFI.wire, errorMessage = PAUSED_MOBILE_DATA_MSG)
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

    fun isOnCellular(): Boolean = currentTransportType() == TRANSPORT_CELLULAR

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
        const val PAUSED_MOBILE_DATA_MSG = "Paused — Mobile Data"
        private const val MAX_SPEED_SAMPLES = 60
        private const val TRANSPORT_NONE = 0
        private const val TRANSPORT_WIFI = 1
        private const val TRANSPORT_CELLULAR = 2
        private const val TRANSPORT_OTHER = 3
    }
}
