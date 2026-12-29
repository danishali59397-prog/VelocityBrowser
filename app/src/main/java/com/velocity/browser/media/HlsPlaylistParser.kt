package com.velocity.browser.media

import androidx.compose.runtime.Immutable
import java.net.URI

@Immutable
data class HlsVariant(
    val url: String,
    val bandwidthBps: Long,
    val width: Int? = null,
    val height: Int? = null,
    val codecs: String? = null
) {
    val label: String
        get() = when {
            height != null && height > 0 -> "${height}p"
            width != null && width > 0 -> "${width}w"
            bandwidthBps > 0 -> "${"%.1f".format(bandwidthBps / 1_000_000.0)} Mbps"
            else -> "Auto"
        }

    val detail: String
        get() = buildString {
            if (width != null && height != null) append("${width}x${height}")
            if (bandwidthBps > 0) {
                if (isNotEmpty()) append(" • ")
                append("${"%.1f".format(bandwidthBps / 1_000_000.0)} Mbps")
            }
        }.ifEmpty { "Default stream" }
}

data class HlsSegment(
    val index: Int,
    val url: String,
    val durationSec: Double
)

sealed class HlsPlaylistResult {
    data class Master(
        val variants: List<HlsVariant>,
        val isEncrypted: Boolean = false
    ) : HlsPlaylistResult()

    data class Media(
        val segments: List<HlsSegment>,
        val totalDurationSec: Double,
        val isEncrypted: Boolean = false,
        val encryptionMethod: String? = null
    ) : HlsPlaylistResult()

    data class Invalid(val reason: String) : HlsPlaylistResult()
}

/**
 * Pure Kotlin parser for HLS (.m3u8) master and media playlists.
 * Resolves relative URIs against the base playlist URL and detects encrypted/DRM streams.
 */
object HlsPlaylistParser {

    private val BANDWIDTH_REGEX = Regex("BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE)
    private val RESOLUTION_REGEX = Regex("RESOLUTION=(\\d+)x(\\d+)", RegexOption.IGNORE_CASE)
    private val CODECS_REGEX = Regex("CODECS=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val KEY_METHOD_REGEX = Regex("METHOD=([^,\\s]+)", RegexOption.IGNORE_CASE)
    private val EXTINF_DURATION_REGEX = Regex("#EXTINF:([0-9]+(?:\\.[0-9]+)?)", RegexOption.IGNORE_CASE)

    fun parse(content: String, baseUrl: String): HlsPlaylistResult {
        val lines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        if (lines.isEmpty() || !lines.first().startsWith("#EXTM3U", ignoreCase = true)) {
            return HlsPlaylistResult.Invalid("Not a valid M3U8 playlist")
        }

        var encryptionMethod: String? = null
        var isEncrypted = false

        val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }

        if (isMaster) {
            val variants = mutableListOf<HlsVariant>()
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.startsWith("#EXT-X-KEY", ignoreCase = true)) {
                    val method = KEY_METHOD_REGEX.find(line)?.groupValues?.get(1)?.uppercase()
                    if (method != null && method != "NONE") {
                        isEncrypted = true
                        encryptionMethod = method
                    }
                }
                if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    val bandwidth = BANDWIDTH_REGEX.find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val resMatch = RESOLUTION_REGEX.find(line)
                    val width = resMatch?.groupValues?.get(1)?.toIntOrNull()
                    val height = resMatch?.groupValues?.get(2)?.toIntOrNull()
                    val codecs = CODECS_REGEX.find(line)?.groupValues?.get(1)
                    // Next non-comment line is the variant playlist URI
                    var nextIdx = i + 1
                    while (nextIdx < lines.size && lines[nextIdx].startsWith("#")) {
                        nextIdx++
                    }
                    if (nextIdx < lines.size) {
                        val resolved = resolveUrl(baseUrl, lines[nextIdx])
                        variants.add(
                            HlsVariant(
                                url = resolved,
                                bandwidthBps = bandwidth,
                                width = width,
                                height = height,
                                codecs = codecs
                            )
                        )
                        i = nextIdx
                    }
                }
                i++
            }
            val sorted = variants
                .distinctBy { it.url }
                .sortedWith(compareByDescending<HlsVariant> { it.height ?: 0 }.thenByDescending { it.bandwidthBps })
            return if (sorted.isEmpty()) {
                HlsPlaylistResult.Invalid("Master playlist contains no playable variants")
            } else {
                HlsPlaylistResult.Master(sorted, isEncrypted)
            }
        }

        // Media playlist
        val segments = mutableListOf<HlsSegment>()
        var totalDuration = 0.0
        var pendingDuration = 0.0
        var segIndex = 0
        for (line in lines) {
            if (line.startsWith("#EXT-X-KEY", ignoreCase = true)) {
                val method = KEY_METHOD_REGEX.find(line)?.groupValues?.get(1)?.uppercase()
                if (method != null && method != "NONE") {
                    isEncrypted = true
                    encryptionMethod = method
                }
            } else if (line.startsWith("#EXTINF", ignoreCase = true)) {
                pendingDuration = EXTINF_DURATION_REGEX.find(line)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            } else if (!line.startsWith("#")) {
                val resolved = resolveUrl(baseUrl, line)
                segments.add(HlsSegment(index = segIndex++, url = resolved, durationSec = pendingDuration))
                totalDuration += pendingDuration
                pendingDuration = 0.0
            }
        }

        if (segments.isEmpty()) {
            return HlsPlaylistResult.Invalid("Media playlist has no segments")
        }

        return HlsPlaylistResult.Media(
            segments = segments,
            totalDurationSec = totalDuration,
            isEncrypted = isEncrypted,
            encryptionMethod = encryptionMethod
        )
    }

    fun resolveUrl(baseUrl: String, target: String): String {
        val trimmed = target.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        return runCatching {
            URI(baseUrl).resolve(trimmed).toString()
        }.getOrElse {
            val baseDir = baseUrl.substringBefore('?').substringBefore('#').substringBeforeLast('/')
            "$baseDir/${trimmed.trimStart('/')}"
        }
    }
}
