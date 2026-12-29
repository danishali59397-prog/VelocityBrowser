package com.velocity.browser.downloader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.velocity.browser.data.DownloadEntity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _checksumState = MutableStateFlow<ChecksumUiState?>(null)
    val checksumState: StateFlow<ChecksumUiState?> = _checksumState.asStateFlow()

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
        viewModelScope.launch {
            coordinator.enqueue(
                DownloadRequest(
                    url = normalized,
                    suggestedFileName = customName?.takeIf { it.isNotBlank() },
                    threadCount = threads,
                    wifiOnly = wifiOnly
                )
            )
            _events.tryEmit("Turbo download queued ($threads threads)")
        }
    }

    fun enqueueFromBrowser(request: DownloadRequest) {
        viewModelScope.launch {
            coordinator.enqueue(request)
            _events.tryEmit("Downloading ${request.suggestedFileName ?: "file"}…")
        }
    }

    fun pause(id: Long) = coordinator.pause(id)
    fun resume(id: Long) = coordinator.resume(id)
    fun cancel(id: Long) = coordinator.cancel(id, deleteFiles = false)
    fun delete(id: Long, removeFile: Boolean = true) = coordinator.delete(id, removeFile)
    fun updateThreadCount(id: Long, threads: Int) = coordinator.updateThreadCount(id, threads)
    fun updateWifiOnly(id: Long, wifiOnly: Boolean) = coordinator.updateWifiOnly(id, wifiOnly)
    fun rename(id: Long, newName: String) {
        coordinator.rename(id, newName)
        _events.tryEmit("Renamed to $newName")
    }

    fun openFile(entity: DownloadEntity) {
        coordinator.exporter.openFile(entity).onFailure {
            _events.tryEmit(it.message ?: "Unable to open file")
        }
    }

    fun shareFile(entity: DownloadEntity) {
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
            coordinator.verifySha256(downloadId, expectedHash)
                .onSuccess { (actual, matches) ->
                    _checksumState.value = _checksumState.value?.copy(
                        isComputing = false,
                        actualHash = actual,
                        matches = matches,
                        error = null
                    )
                }
                .onFailure { err ->
                    _checksumState.value = _checksumState.value?.copy(
                        isComputing = false,
                        error = err.message ?: "Checksum calculation failed"
                    )
                }
        }
    }
}
