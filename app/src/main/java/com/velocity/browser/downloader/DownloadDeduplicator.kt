package com.velocity.browser.downloader

import java.net.URI
import java.util.Locale

data class ExistingDownloadRef(
    val id: Long,
    val url: String,
    val finalUrl: String?,
    val fileName: String,
    val status: DownloadStatus
)

/**
 * Pure Kotlin deduplication guard preventing duplicate downloads caused by WebView
 * redirects, double-taps, or repeated link submissions.
 */
object DownloadDeduplicator {

    private val GENERIC_NAMES = setOf(
        "download", "download.bin", "file", "file.bin", "index", "index.html",
        "video.mp4", "stream.mp4", "stream.ts", "media.mp4", "playlist.m3u8"
    )

    fun normalizeUrl(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val trimmed = raw.trim()
        return try {
            val uri = URI(trimmed)
            val scheme = (uri.scheme ?: "https").lowercase(Locale.ROOT)
            val host = (uri.host ?: "").lowercase(Locale.ROOT)
            val port = if (uri.port == -1 || (scheme == "https" && uri.port == 443) || (scheme == "http" && uri.port == 80)) {
                ""
            } else ":${uri.port}"
            val path = (uri.rawPath ?: "").trimEnd('/')
            val query = uri.rawQuery?.takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
            "$scheme://$host$port$path$query"
        } catch (_: Exception) {
            trimmed.substringBefore('#').trimEnd('/').lowercase(Locale.ROOT)
        }
    }

    fun findDuplicate(
        request: DownloadRequest,
        existing: List<ExistingDownloadRef>
    ): ExistingDownloadRef? {
        val normReqUrl = normalizeUrl(request.url)
        val reqFile = request.suggestedFileName
            ?.let { DownloadUtils.sanitizeFilename(it, "") }
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it !in GENERIC_NAMES }

        // Ignore cancelled entries when checking for duplicates
        val relevant = existing.filter { it.status != DownloadStatus.CANCELLED }

        // 1) Exact URL match (original or resolved final redirect URL)
        val urlMatch = relevant.firstOrNull { ref ->
            normalizeUrl(ref.url) == normReqUrl ||
                (!ref.finalUrl.isNullOrBlank() && normalizeUrl(ref.finalUrl) == normReqUrl)
        }
        if (urlMatch != null) return urlMatch

        // 2) Sanitized non-generic filename match against active or completed downloads
        if (reqFile != null) {
            val fileMatch = relevant.firstOrNull { ref ->
                val refName = DownloadUtils.sanitizeFilename(ref.fileName, "").lowercase(Locale.ROOT)
                refName == reqFile && (ref.status.isActive || ref.status == DownloadStatus.COMPLETED || ref.status.isResumable)
            }
            if (fileMatch != null) return fileMatch
        }
        return null
    }
}
