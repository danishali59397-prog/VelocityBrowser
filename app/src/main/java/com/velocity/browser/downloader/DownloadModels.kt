package com.velocity.browser.downloader

enum class DownloadStatus(val wire: String) {
    QUEUED("QUEUED"),
    PROBING("PROBING"),
    DOWNLOADING("DOWNLOADING"),
    PAUSED("PAUSED"),
    WAITING_WIFI("WAITING_WIFI"),
    COMPLETED("COMPLETED"),
    FAILED("FAILED"),
    CANCELLED("CANCELLED");

    val isActive: Boolean
        get() = this == QUEUED || this == PROBING || this == DOWNLOADING

    val isResumable: Boolean
        get() = this == PAUSED || this == FAILED || this == WAITING_WIFI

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

data class ProbeResult(
    val finalUrl: String,
    val contentLength: Long,
    val supportsRanges: Boolean,
    val fileName: String,
    val mimeType: String,
    val etag: String? = null,
    val lastModified: String? = null
)

data class DownloadRequest(
    val url: String,
    val suggestedFileName: String? = null,
    val mimeType: String? = null,
    val contentLengthHint: Long = -1L,
    val headers: Map<String, String> = emptyMap(),
    val threadCount: Int = DEFAULT_THREAD_COUNT,
    val wifiOnly: Boolean = false
) {
    companion object {
        const val MIN_THREAD_COUNT = 1
        const val MAX_THREAD_COUNT = 16
        const val DEFAULT_THREAD_COUNT = 8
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

data class SpeedSample(
    val timestampMs: Long,
    val bytesPerSec: Long
)

interface DownloadPersistence {
    suspend fun onProbeComplete(probe: ProbeResult, tempFilePath: String)
    suspend fun onProgress(snapshot: DownloadProgressSnapshot)
}
