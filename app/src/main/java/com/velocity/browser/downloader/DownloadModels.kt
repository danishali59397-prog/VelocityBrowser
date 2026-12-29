package com.velocity.browser.downloader

import androidx.compose.runtime.Immutable
import java.io.IOException

enum class DownloadStatus(val wire: String) {
    QUEUED("QUEUED"),
    PROBING("PROBING"),
    DOWNLOADING("DOWNLOADING"),
    PAUSED("PAUSED"),
    WAITING_WIFI("WAITING_WIFI"),
    LINK_EXPIRED("LINK_EXPIRED"),
    COMPLETED("COMPLETED"),
    FAILED("FAILED"),
    CANCELLED("CANCELLED");

    val isActive: Boolean
        get() = this == QUEUED || this == PROBING || this == DOWNLOADING

    val isResumable: Boolean
        get() = this == PAUSED || this == FAILED || this == WAITING_WIFI || this == LINK_EXPIRED

    companion object {
        fun fromWire(value: String): DownloadStatus =
            entries.firstOrNull { it.wire == value } ?: QUEUED
    }
}

enum class ChunkState(val wire: String) {
    PENDING("PENDING"),
    ACTIVE("ACTIVE"),
    PAUSED("PAUSED"),
    COMPLETED("COMPLETED"),
    FAILED("FAILED");

    companion object {
        fun fromWire(value: String): ChunkState =
            entries.firstOrNull { it.wire == value } ?: PENDING
    }
}

@Immutable
data class ChunkRange(
    val index: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long = 0L,
    val state: ChunkState = ChunkState.PENDING
) {
    val totalLength: Long
        get() = (endByte - startByte + 1L).coerceAtLeast(0L)

    val currentOffset: Long
        get() = startByte + downloadedBytes

    val remainingBytes: Long
        get() = (totalLength - downloadedBytes).coerceAtLeast(0L)

    val isComplete: Boolean
        get() = downloadedBytes >= totalLength && totalLength > 0L
}

@Immutable
data class ProbeResult(
    val finalUrl: String,
    val contentLength: Long,
    val supportsRanges: Boolean,
    val fileName: String,
    val mimeType: String,
    val etag: String? = null,
    val lastModified: String? = null
)

@Immutable
data class DownloadRequest(
    val url: String,
    val suggestedFileName: String? = null,
    val mimeType: String? = null,
    val contentLengthHint: Long = -1L,
    val headers: Map<String, String> = emptyMap(),
    val threadCount: Int = DEFAULT_THREAD_COUNT,
    val wifiOnly: Boolean = false,
    val isHls: Boolean = false,
    val allowMobileDataOverride: Boolean = false
) {
    companion object {
        const val MIN_THREAD_COUNT = 1
        const val MAX_THREAD_COUNT = 16
        const val DEFAULT_THREAD_COUNT = 8
    }
}

sealed interface MobileDataPromptState {
    data class ResumeExisting(val downloadId: Long, val fileName: String) : MobileDataPromptState
    data class NewDownload(val request: DownloadRequest, val fileName: String) : MobileDataPromptState
}

enum class SpeedLimitPreset(val bytesPerSec: Long, val label: String) {
    UNLIMITED(0L, "Unlimited"),
    KB_500(500L * 1024L, "500 KB/s"),
    MB_1(1024L * 1024L, "1 MB/s"),
    MB_2(2L * 1024L * 1024L, "2 MB/s"),
    MB_5(5L * 1024L * 1024L, "5 MB/s");

    companion object {
        fun fromBytesPerSec(bps: Long): SpeedLimitPreset =
            entries.firstOrNull { it.bytesPerSec == bps } ?: UNLIMITED
    }
}

data class DownloadProgressSnapshot(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val activeThreads: Int,
    val chunks: List<ChunkRange>
)

data class EngineDownloadResult(
    val finalBytes: Long,
    val totalBytes: Long,
    val probe: ProbeResult,
    val usedMultiChunk: Boolean
)

@Immutable
data class SpeedSample(
    val timestampMs: Long,
    val bytesPerSec: Long
)

@Immutable
data class DuplicateDownloadCandidate(
    val existingId: Long,
    val existingFileName: String,
    val existingStatus: DownloadStatus,
    val existingUrl: String,
    val request: DownloadRequest
)

class ExpiredLinkException(val httpCode: Int, message: String) : IOException(message)

class InsufficientStorageException(
    val requiredBytes: Long,
    val availableBytes: Long
) : IOException(
    "Insufficient storage: need ${DownloadUtils.formatBytes(requiredBytes)}, " +
        "${DownloadUtils.formatBytes(availableBytes)} available"
)

interface DownloadPersistence {
    suspend fun onProbeComplete(probe: ProbeResult, tempFilePath: String)
    suspend fun onProgress(snapshot: DownloadProgressSnapshot)
}
