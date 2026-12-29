package com.velocity.browser.downloader

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.velocity.browser.data.DownloadEntity
import com.velocity.browser.media.PlayerLaunchRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class ChecksumUiState(
    val downloadId: Long,
    val fileName: String,
    val isComputing: Boolean = false,
    val actualHash: String? = null,
    val expectedHash: String = "",
    val matches: Boolean? = null,
    val error: String? = null
)

class DownloadViewModel(
    private val coordinator: DownloadCoordinator
) : ViewModel() {

    val downloads: StateFlow<List<DownloadEntity>> = coordinator.allDownloads
    val totalSpeedBytesPerSec: StateFlow<Long> = coordinator.totalSpeedBytesPerSec
    val speedHistory: StateFlow<List<SpeedSample>> = coordinator.speedHistory
    val activeCount: StateFlow<Int> = coordinator.activeCount
    val duplicatePrompt: StateFlow<DuplicateDownloadCandidate?> = coordinator.duplicatePrompt
    val mobileDataPrompt: StateFlow<MobileDataPromptState?> = coordinator.mobileDataPrompt

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _checksumState = MutableStateFlow<ChecksumUiState?>(null)
    val checksumState: StateFlow<ChecksumUiState?> = _checksumState.asStateFlow()

    private val _activePlayerRequest = MutableStateFlow<PlayerLaunchRequest?>(null)
    val activePlayerRequest: StateFlow<PlayerLaunchRequest?> = _activePlayerRequest.asStateFlow()

    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    fun setVaultUnlocked(unlocked: Boolean) {
        _isVaultUnlocked.value = unlocked
    }

    fun enqueueManual(
        url: String,
        threads: Int = DownloadRequest.DEFAULT_THREAD_COUNT,
        wifiOnly: Boolean = false,
        customName: String? = null
    ) {
        val normalized = url.trim()
        if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) {
            _events.tryEmit("Enter a valid HTTP/HTTPS URL")
            return
        }
        val isHls = normalized.substringBefore('?').lowercase().endsWith(".m3u8")
        viewModelScope.launch {
            runCatching {
                coordinator.enqueue(
                    DownloadRequest(
                        url = normalized,
                        suggestedFileName = customName?.takeIf { it.isNotBlank() },
                        threadCount = threads,
                        wifiOnly = wifiOnly,
                        isHls = isHls
                    )
                )
            }.onSuccess { id ->
                if (id != null) {
                    _events.tryEmit(if (isHls) "HLS stream queued ($threads threads)" else "Turbo download queued ($threads threads)")
                }
            }.onFailure { err ->
                _events.tryEmit(err.message ?: "Failed to queue download")
            }
        }
    }

    fun enqueueFromBrowser(request: DownloadRequest) {
        viewModelScope.launch {
            runCatching {
                coordinator.enqueue(request)
            }.onSuccess { id ->
                if (id != null) {
                    _events.tryEmit("Downloading ${request.suggestedFileName ?: "file"}…")
                }
            }.onFailure { err ->
                _events.tryEmit(err.message ?: "Unable to start download")
            }
        }
    }

    fun confirmMobileDataOverride() {
        coordinator.confirmMobileDataOverride()
        _events.tryEmit("Downloading on Mobile Data")
    }

    fun deferMobileDataToWifi() {
        coordinator.deferPromptToWifi()
        _events.tryEmit("Paused — will resume automatically on Wi-Fi")
    }

    fun dismissMobileDataPrompt() = coordinator.dismissMobileDataPrompt()

    fun resolveDuplicateResumeOrOpen(candidate: DuplicateDownloadCandidate) {
        coordinator.dismissDuplicatePrompt()
        val existing = downloads.value.firstOrNull { it.id == candidate.existingId } ?: return
        if (candidate.existingStatus == DownloadStatus.COMPLETED) {
            openFile(existing)
        } else {
            resume(existing.id)
            _events.tryEmit("Resuming ${existing.fileName}")
        }
    }

    fun resolveDuplicateDownloadAgain() {
        coordinator.downloadDuplicateAgain()
        _events.tryEmit("Queued duplicate copy")
    }

    fun dismissDuplicatePrompt() = coordinator.dismissDuplicatePrompt()

    fun refreshExpiredLink(id: Long, newUrl: String, newCookie: String? = null, newReferer: String? = null) {
        val trimmed = newUrl.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            _events.tryEmit("Enter a valid HTTP/HTTPS URL")
            return
        }
        coordinator.refreshExpiredLink(id, trimmed, newCookie, newReferer)
        _events.tryEmit("Link updated — resuming from saved offset")
    }

    fun pause(id: Long) = coordinator.pause(id)
    fun pauseAll() {
        coordinator.pauseAll()
        _events.tryEmit("All active downloads paused")
    }
    fun resume(id: Long) = coordinator.resume(id)
    fun resumeAll() {
        coordinator.resumeAll()
        _events.tryEmit("Resuming paused downloads")
    }
    fun cancel(id: Long) = coordinator.cancel(id, deleteFiles = false)
    fun delete(id: Long, removeFile: Boolean = true) = coordinator.delete(id, removeFile)
    fun updateThreadCount(id: Long, threads: Int) = coordinator.updateThreadCount(id, threads)
    fun updateWifiOnly(id: Long, wifiOnly: Boolean) = coordinator.updateWifiOnly(id, wifiOnly)
    fun scheduleDownload(id: Long, triggerAtMs: Long) {
        coordinator.scheduleDownload(id, triggerAtMs)
        _events.tryEmit(if (triggerAtMs > 0L) "Download scheduled" else "Schedule cleared")
    }
    fun rename(id: Long, newName: String) {
        coordinator.rename(id, newName)
        _events.tryEmit("Renamed to $newName")
    }

    fun moveToVault(entity: DownloadEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            coordinator.moveToVault(entity.id)
                .onSuccess { _events.tryEmit("Encrypted & moved to Private Vault") }
                .onFailure { _events.tryEmit(it.message ?: "Failed to move to Vault") }
        }
    }

    fun exportFromVault(entity: DownloadEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            coordinator.exportFromVault(entity.id)
                .onSuccess { _events.tryEmit("Exported to Downloads/VelocityBrowser/") }
                .onFailure { _events.tryEmit(it.message ?: "Failed to export from Vault") }
        }
    }

    fun playDownloadInBuiltInPlayer(entity: DownloadEntity) {
        if (entity.isInVault) {
            _events.tryEmit("Decrypting from Vault…")
            viewModelScope.launch(Dispatchers.IO) {
                coordinator.vaultManager.decryptForPlayback(entity)
                    .onSuccess { tempFile ->
                        _activePlayerRequest.value = PlayerLaunchRequest(
                            uri = Uri.fromFile(tempFile),
                            title = entity.fileName,
                            isHls = entity.isHls,
                            tempCleanupPath = tempFile.absolutePath
                        )
                    }
                    .onFailure { _events.tryEmit(it.message ?: "Unable to decrypt Vault media") }
            }
        } else {
            val uri = coordinator.exporter.resolveUri(entity)
            if (uri == null) {
                _events.tryEmit("Media file is no longer available")
                return
            }
            _activePlayerRequest.value = PlayerLaunchRequest(
                uri = uri,
                title = entity.fileName,
                isHls = entity.isHls
            )
        }
    }

    fun playStreamUrl(url: String, title: String, headers: Map<String, String> = emptyMap(), isHls: Boolean = false) {
        _activePlayerRequest.value = PlayerLaunchRequest(
            uri = Uri.parse(url),
            title = title,
            headers = headers,
            isHls = isHls
        )
    }

    fun closePlayer() {
        _activePlayerRequest.value = null
    }

    fun openFile(entity: DownloadEntity) {
        if (entity.isInVault) {
            val ext = DownloadUtils.extractFileExtension(entity.fileName)
            if (ext in MEDIA_EXTS || entity.isHls) {
                playDownloadInBuiltInPlayer(entity)
            } else {
                _events.tryEmit("Export from Vault first to open externally")
            }
            return
        }
        val ext = DownloadUtils.extractFileExtension(entity.fileName)
        if (ext in MEDIA_EXTS || entity.isHls) {
            playDownloadInBuiltInPlayer(entity)
            return
        }
        coordinator.exporter.openFile(entity).onFailure {
            _events.tryEmit(it.message ?: "Unable to open file")
        }
    }

    fun shareFile(entity: DownloadEntity) {
        if (entity.isInVault) {
            _events.tryEmit("Export from Vault before sharing")
            return
        }
        coordinator.exporter.shareFile(entity).onFailure {
            _events.tryEmit(it.message ?: "Unable to share file")
        }
    }

    fun openChecksumDialog(entity: DownloadEntity) {
        _checksumState.value = ChecksumUiState(
            downloadId = entity.id,
            fileName = entity.fileName,
            actualHash = entity.sha256Actual,
            expectedHash = entity.sha256Expected.orEmpty(),
            matches = if (!entity.sha256Expected.isNullOrBlank() && !entity.sha256Actual.isNullOrBlank()) {
                entity.sha256Expected.equals(entity.sha256Actual, ignoreCase = true)
            } else null
        )
    }

    fun closeChecksumDialog() {
        _checksumState.value = null
    }

    fun runChecksumVerification(downloadId: Long, expectedHash: String) {
        val current = _checksumState.value ?: return
        _checksumState.value = current.copy(
            isComputing = true,
            expectedHash = expectedHash,
            error = null
        )
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                coordinator.verifySha256(downloadId, expectedHash)
            }.onSuccess { (actual, matches) ->
                _checksumState.value = _checksumState.value?.copy(
                    isComputing = false,
                    actualHash = actual,
                    matches = matches,
                    error = null
                )
            }.onFailure { err ->
                _checksumState.value = _checksumState.value?.copy(
                    isComputing = false,
                    error = err.message ?: "Checksum calculation failed"
                )
            }
        }
    }

    companion object {
        private val MEDIA_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "ts", "m3u8", "mp3", "m4a", "flac", "wav", "ogg")
    }
}
