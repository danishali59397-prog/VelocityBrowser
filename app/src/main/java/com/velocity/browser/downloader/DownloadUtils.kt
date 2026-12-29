package com.velocity.browser.downloader

import java.io.File
import java.io.FileInputStream
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

object DownloadUtils {

    private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]+")
    private val MULTI_WHITESPACE = Regex("\\s+")
    private val DISPOSITION_EXTENDED = Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE)
    private val DISPOSITION_QUOTED = Regex("filename\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val DISPOSITION_PLAIN = Regex("filename\\s*=\\s*([^;\\r\\n]+)", RegexOption.IGNORE_CASE)
    private val CONTENT_RANGE_TOTAL = Regex("bytes\\s+(?:\\d+-\\d+|\\*)/(\\d+|\\*)", RegexOption.IGNORE_CASE)

    /**
     * Splits [totalBytes] into inclusive byte ranges [startByte, endByte] for parallel download.
     * Avoids over-splitting small files by honoring [minChunkSize].
     */
    fun calculateChunkRanges(
        totalBytes: Long,
        requestedThreads: Int,
        minChunkSize: Long = 256L * 1024L
    ): List<ChunkRange> {
        if (totalBytes <= 0L) return emptyList()
        val clampedThreads = requestedThreads.coerceIn(
            DownloadRequest.MIN_THREAD_COUNT,
            DownloadRequest.MAX_THREAD_COUNT
        )
        if (clampedThreads == 1 || totalBytes <= minChunkSize) {
            return listOf(ChunkRange(index = 0, startByte = 0L, endByte = totalBytes - 1L))
        }

        val maxChunksBySize = (totalBytes / minChunkSize).coerceAtLeast(1L).coerceAtMost(clampedThreads.toLong()).toInt()
        val chunkCount = maxChunksBySize.coerceAtLeast(1)
        val baseSize = totalBytes / chunkCount
        val remainder = totalBytes % chunkCount

        val ranges = ArrayList<ChunkRange>(chunkCount)
        var start = 0L
        for (i in 0 until chunkCount) {
            val extra = if (i < remainder) 1L else 0L
            val length = baseSize + extra
            val end = start + length - 1L
            ranges.add(ChunkRange(index = i, startByte = start, endByte = end))
            start = end + 1L
        }
        return ranges
    }

    /**
     * Adapts persisted chunks to a possibly updated thread count on resume by splitting
     * the largest incomplete chunk when more parallelism is requested.
     */
    fun rebalanceChunksForResume(
        existingChunks: List<ChunkRange>,
        targetThreads: Int,
        minSplitSize: Long = 512L * 1024L
    ): List<ChunkRange> {
        val clampedTarget = targetThreads.coerceIn(
            DownloadRequest.MIN_THREAD_COUNT,
            DownloadRequest.MAX_THREAD_COUNT
        )
        val mutable = existingChunks.map { it.copy(state = if (it.isComplete) ChunkState.COMPLETED else ChunkState.PENDING) }
            .toMutableList()

        while (mutable.count { !it.isComplete } < clampedTarget) {
            val candidateIndex = mutable.indices
                .filter { !mutable[it].isComplete && mutable[it].remainingBytes >= minSplitSize * 2 }
                .maxByOrNull { mutable[it].remainingBytes }
                ?: break

            val candidate = mutable[candidateIndex]
            val current = candidate.currentOffset
            val splitPoint = current + (candidate.remainingBytes / 2L)
            if (splitPoint <= current || splitPoint > candidate.endByte) break

            val shrunk = candidate.copy(endByte = splitPoint - 1L)
            val stolen = ChunkRange(
                index = (mutable.maxOfOrNull { it.index } ?: 0) + 1,
                startByte = splitPoint,
                endByte = candidate.endByte,
                downloadedBytes = 0L,
                state = ChunkState.PENDING
            )
            mutable[candidateIndex] = shrunk
            mutable.add(stolen)
        }
        return mutable.sortedBy { it.startByte }
    }

    /**
     * Pure dynamic work-stealing split helper.
     * Splits [activeChunk] in half at its unfinished tail if remaining bytes >= [minStealBytes] * 2.
     */
    fun calculateWorkStealSplit(
        activeChunk: ChunkRange,
        newChunkIndex: Int,
        minStealBytes: Long = 2L * 1024L * 1024L
    ): Pair<ChunkRange, ChunkRange>? {
        if (activeChunk.isComplete || activeChunk.remainingBytes < minStealBytes * 2L) return null
        val current = activeChunk.currentOffset
        val splitPoint = current + (activeChunk.remainingBytes / 2L)
        if (splitPoint <= current || splitPoint > activeChunk.endByte) return null

        val shrunk = activeChunk.copy(endByte = splitPoint - 1L)
        val stolen = ChunkRange(
            index = newChunkIndex,
            startByte = splitPoint,
            endByte = activeChunk.endByte,
            downloadedBytes = 0L,
            state = ChunkState.ACTIVE
        )
        return shrunk to stolen
    }

    fun hasSufficientStorage(
        availableBytes: Long,
        requiredBytes: Long,
        safetyMarginBytes: Long = 50L * 1024L * 1024L
    ): Boolean {
        if (requiredBytes <= 0L) return true
        return availableBytes >= (requiredBytes + safetyMarginBytes)
    }

    fun parseContentRangeTotal(headerValue: String?): Long? {
        if (headerValue.isNullOrBlank()) return null
        val match = CONTENT_RANGE_TOTAL.find(headerValue.trim()) ?: return null
        val totalToken = match.groupValues[1]
        if (totalToken == "*") return null
        return totalToken.toLongOrNull()?.takeIf { it > 0L }
    }

    fun parseContentDisposition(headerValue: String?): String? {
        if (headerValue.isNullOrBlank()) return null
        DISPOSITION_EXTENDED.find(headerValue)?.let { match ->
            val charset = match.groupValues[1].trim().ifEmpty { "UTF-8" }
            val encoded = match.groupValues[2].trim().trim('"')
            return urlDecode(encoded, charset).takeIf { it.isNotBlank() }
        }
        DISPOSITION_QUOTED.find(headerValue)?.let { match ->
            return match.groupValues[1].trim().takeIf { it.isNotBlank() }
        }
        DISPOSITION_PLAIN.find(headerValue)?.let { match ->
            return match.groupValues[1].trim().trim('"', '\'').takeIf { it.isNotBlank() }
        }
        return null
    }

    fun sanitizeFilename(rawName: String?, fallback: String = "download.bin"): String {
        val decoded = rawName?.let { urlDecode(it) }.orEmpty()
        // Strip any directory traversal components
        val baseOnly = decoded.substringAfterLast('/').substringAfterLast('\\')
        val stripped = baseOnly
            .replace(INVALID_FILENAME_CHARS, "_")
            .replace(MULTI_WHITESPACE, " ")
            .trim()
            .trimStart('.')
            .trimEnd('.', ' ')

        if (stripped.isBlank() || stripped == "." || stripped == "..") {
            return fallback
        }

        // Guard against overly long filenames (keep extension intact)
        val maxLen = 140
        if (stripped.length <= maxLen) return stripped
        val ext = extractFileExtension(stripped)
        return if (ext.isNotEmpty() && ext.length <= 10) {
            val stemMax = (maxLen - ext.length - 1).coerceAtLeast(1)
            stripped.substring(0, stemMax).trimEnd('.', ' ') + "." + ext
        } else {
            stripped.substring(0, maxLen).trimEnd('.', ' ')
        }
    }

    fun resolveFilename(
        url: String,
        contentDisposition: String?,
        suggestedName: String?,
        mimeType: String?
    ): String {
        val fromDisposition = parseContentDisposition(contentDisposition)
        val fromUrl = extractFilenameFromUrl(url)
        val candidate = when {
            !fromDisposition.isNullOrBlank() -> fromDisposition
            !suggestedName.isNullOrBlank() && suggestedName.contains('.') -> suggestedName
            !fromUrl.isNullOrBlank() -> fromUrl
            !suggestedName.isNullOrBlank() -> suggestedName
            else -> "velocity_${System.currentTimeMillis() % 100000}"
        }
        var sanitized = sanitizeFilename(candidate)
        if (!sanitized.contains('.') && !mimeType.isNullOrBlank()) {
            val ext = extensionForMimeType(mimeType)
            if (ext != null) sanitized = "$sanitized.$ext"
        }
        return sanitized
    }

    fun extractFilenameFromUrl(url: String): String? {
        return try {
            val path = URI(url).path.orEmpty()
            val last = path.substringAfterLast('/')
            urlDecode(last).takeIf { it.isNotBlank() && it != "/" }
        } catch (_: Exception) {
            val clean = url.substringBefore('?').substringBefore('#')
            val last = clean.substringAfterLast('/')
            urlDecode(last).takeIf { it.isNotBlank() && !it.contains("://") }
        }
    }

    fun extractFileExtension(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot >= fileName.length - 1) return ""
        return fileName.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun guessMimeType(fileName: String): String = when (extractFileExtension(fileName)) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "ogg", "opus" -> "audio/ogg"
        "aac" -> "audio/aac"
        "apk", "xapk", "apkm" -> "application/vnd.android.package-archive"
        "zip" -> "application/zip"
        "rar" -> "application/vnd.rar"
        "7z" -> "application/x-7z-compressed"
        "tar" -> "application/x-tar"
        "gz" -> "application/gzip"
        "iso" -> "application/x-iso9660-image"
        "pdf" -> "application/pdf"
        "epub" -> "application/epub+zip"
        "txt", "csv" -> "text/plain"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> "application/octet-stream"
    }

    fun extensionForMimeType(mimeType: String?): String? {
        val clean = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) ?: return null
        return when (clean) {
            "video/mp4" -> "mp4"
            "video/x-matroska" -> "mkv"
            "video/webm" -> "webm"
            "audio/mpeg" -> "mp3"
            "audio/mp4" -> "m4a"
            "audio/flac" -> "flac"
            "audio/wav" -> "wav"
            "application/vnd.android.package-archive" -> "apk"
            "application/zip" -> "zip"
            "application/vnd.rar", "application/x-rar-compressed" -> "rar"
            "application/x-7z-compressed" -> "7z"
            "application/pdf" -> "pdf"
            "application/epub+zip" -> "epub"
            else -> null
        }
    }

    fun urlDecode(value: String, charsetName: String = "UTF-8"): String {
        return try {
            URLDecoder.decode(value.replace("+", "%2B"), charsetName)
        } catch (_: Exception) {
            value
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 B/s"
        if (bytesPerSec < 1024L) return "$bytesPerSec B/s"
        val kb = bytesPerSec / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB/s", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB/s", mb)
    }

    fun formatEta(remainingBytes: Long, speedBytesPerSec: Long): String {
        if (remainingBytes <= 0L || speedBytesPerSec <= 0L) return "--"
        val seconds = (remainingBytes / speedBytesPerSec).coerceAtLeast(1L)
        return when {
            seconds < 60 -> "${seconds}s"
            seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
            else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
        }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun computeSha256Bytes(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun encodeHeadersJson(headers: Map<String, String>): String {
        if (headers.isEmpty()) return "{}"
        val sb = StringBuilder("{")
        headers.entries.forEachIndexed { idx, (k, v) ->
            if (idx > 0) sb.append(',')
            sb.append('"').append(escapeJson(k)).append("\":\"").append(escapeJson(v)).append('"')
        }
        sb.append('}')
        return sb.toString()
    }

    fun decodeHeadersJson(json: String?): Map<String, String> {
        if (json.isNullOrBlank() || json.trim() == "{}") return emptyMap()
        val result = linkedMapOf<String, String>()
        val trimmed = json.trim().removePrefix("{").removeSuffix("}")
        var i = 0
        while (i < trimmed.length) {
            while (i < trimmed.length && (trimmed[i].isWhitespace() || trimmed[i] == ',')) i++
            if (i >= trimmed.length) break
            val (key, nextAfterKey) = readJsonString(trimmed, i) ?: break
            i = nextAfterKey
            while (i < trimmed.length && (trimmed[i].isWhitespace() || trimmed[i] == ':')) i++
            val (value, nextAfterValue) = readJsonString(trimmed, i) ?: break
            i = nextAfterValue
            result[key] = value
        }
        return result
    }

    private fun escapeJson(value: String): String = buildString(value.length + 8) {
        for (c in value) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }

    private fun readJsonString(src: String, start: Int): Pair<String, Int>? {
        if (start >= src.length || src[start] != '"') return null
        val sb = StringBuilder()
        var i = start + 1
        while (i < src.length) {
            val c = src[i]
            if (c == '\\' && i + 1 < src.length) {
                val esc = src[i + 1]
                when (esc) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(esc)
                }
                i += 2
            } else if (c == '"') {
                return sb.toString() to (i + 1)
            } else {
                sb.append(c)
                i++
            }
        }
        return null
    }
}
