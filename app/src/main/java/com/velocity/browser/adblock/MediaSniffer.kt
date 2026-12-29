package com.velocity.browser.adblock

import androidx.compose.runtime.Immutable
import com.velocity.browser.downloader.DownloadUtils
import java.net.URI
import java.util.Locale

enum class MediaCategory(val label: String) {
    VIDEO("Video"),
    HLS_STREAM("HLS Stream"),
    AUDIO("Audio"),
    APK("APK"),
    ARCHIVE("Archive"),
    DOCUMENT("Document"),
    OTHER("File")
}

@Immutable
data class DetectedMedia(
    val url: String,
    val fileName: String,
    val extension: String,
    val category: MediaCategory,
    val mimeType: String,
    val contentLength: Long = -1L,
    val referer: String? = null,
    val isHls: Boolean = false,
    val resolutionHint: String? = null,
    val detectedAt: Long = System.currentTimeMillis()
)

/**
 * Passively inspects network requests, MIME headers, and DOM links for direct downloadable media/files
 * and non-DRM HLS (.m3u8) playlists.
 */
object MediaSniffer {

    val SUPPORTED_EXTENSIONS: Set<String> = hashSetOf(
        // Video & HLS
        "mp4", "mkv", "webm", "mov", "avi", "flv", "m4v", "3gp", "wmv", "mpg", "mpeg", "m3u8",
        // Audio
        "mp3", "m4a", "flac", "wav", "ogg", "aac", "opus", "wma",
        // Android packages
        "apk", "xapk", "apkm", "apks",
        // Archives & disk images
        "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso",
        // Documents & books
        "pdf", "epub", "mobi", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "txt"
    )

    private val IGNORED_EXTENSIONS: Set<String> = hashSetOf(
        "js", "mjs", "css", "html", "htm", "php", "asp", "aspx", "jsp",
        "json", "xml", "svg", "png", "jpg", "jpeg", "gif", "webp", "ico",
        "woff", "woff2", "ttf", "otf", "eot", "map", "wasm"
    )

    private val DIRECT_MIME_PREFIXES: List<String> = listOf(
        "video/",
        "audio/",
        "application/vnd.apple.mpegurl",
        "application/x-mpegurl",
        "application/vnd.android.package-archive",
        "application/zip",
        "application/x-rar-compressed",
        "application/vnd.rar",
        "application/x-7z-compressed",
        "application/x-tar",
        "application/gzip",
        "application/pdf",
        "application/epub+zip",
        "application/x-iso9660-image"
    )

    private val DOWNLOAD_QUERY_KEYS = setOf("filename", "file", "download", "name", "response-content-disposition")

    fun inspectUrl(
        url: String,
        referer: String? = null,
        mimeTypeHint: String? = null,
        contentLengthHint: Long = -1L,
        adBlocker: AdBlocker? = null
    ): DetectedMedia? {
        val trimmed = url.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null

        if (adBlocker != null && adBlocker.isAdDomain(trimmed)) return null
        if (lower.contains("pixel") && contentLengthHint in 0..4096) return null
        if (lower.contains("favicon") || lower.contains("sprite")) return null

        // Exclude individual .ts segment spam and DASH manifests
        val pathExt = extractExtensionFromUrl(trimmed)
        if (pathExt in IGNORED_EXTENSIONS) return null
        if (pathExt == "mpd" || pathExt == "ts") return null

        val queryFileName = extractFilenameFromQuery(trimmed)
        val queryExt = queryFileName?.let { DownloadUtils.extractFileExtension(it) }?.lowercase(Locale.ROOT)

        val cleanMime = mimeTypeHint?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        val isHlsMime = cleanMime == "application/vnd.apple.mpegurl" || cleanMime == "application/x-mpegurl"
        val mimeMatches = cleanMime != null && DIRECT_MIME_PREFIXES.any { cleanMime.startsWith(it) }

        val effectiveExt = when {
            pathExt != null && pathExt in SUPPORTED_EXTENSIONS -> pathExt
            queryExt != null && queryExt in SUPPORTED_EXTENSIONS -> queryExt
            isHlsMime -> "m3u8"
            mimeMatches -> extensionForMime(cleanMime!!)
            else -> return null
        }

        val isHls = effectiveExt == "m3u8" || isHlsMime
        val rawName = when {
            !queryFileName.isNullOrBlank() -> queryFileName
            else -> extractFileNameFromPath(trimmed, effectiveExt)
        }
        val safeName = DownloadUtils.sanitizeFilename(rawName, "download.$effectiveExt")
        val resolvedMime = when {
            isHls -> "application/vnd.apple.mpegurl"
            cleanMime != null && cleanMime.isNotBlank() && cleanMime != "application/octet-stream" -> cleanMime
            else -> DownloadUtils.guessMimeType(safeName)
        }

        return DetectedMedia(
            url = trimmed,
            fileName = safeName,
            extension = effectiveExt,
            category = if (isHls) MediaCategory.HLS_STREAM else categorize(effectiveExt, resolvedMime),
            mimeType = resolvedMime,
            contentLength = contentLengthHint,
            referer = referer,
            isHls = isHls,
            resolutionHint = extractResolutionHint(trimmed)
        )
    }

    fun isDownloadableUrl(url: String, mimeTypeHint: String? = null): Boolean {
        return inspectUrl(url, mimeTypeHint = mimeTypeHint) != null
    }

    fun extractExtensionFromUrl(url: String): String? {
        return try {
            val path = URI(url).path ?: return null
            val segment = path.substringAfterLast('/')
            if (!segment.contains('.')) return null
            segment.substringAfterLast('.').lowercase(Locale.ROOT).takeIf { it.length in 1..6 }
        } catch (_: Exception) {
            val clean = url.substringBefore('?').substringBefore('#')
            val segment = clean.substringAfterLast('/')
            if (!segment.contains('.')) return null
            segment.substringAfterLast('.').lowercase(Locale.ROOT).takeIf { it.length in 1..6 }
        }
    }

    private fun extractResolutionHint(url: String): String? {
        val match = Regex("(?<!\\d)(2160|1440|1080|720|480|360)p?(?!\\d)", RegexOption.IGNORE_CASE).find(url)
        return match?.groupValues?.get(1)?.let { "${it}p" }
    }

    private fun extractFilenameFromQuery(url: String): String? {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        for (pair in query.split('&')) {
            val key = pair.substringBefore('=').lowercase(Locale.ROOT)
            val value = pair.substringAfter('=', "")
            if (value.isBlank()) continue
            if (key in DOWNLOAD_QUERY_KEYS) {
                val decoded = DownloadUtils.urlDecode(value)
                if (key == "response-content-disposition") {
                    val parsed = DownloadUtils.parseContentDisposition(decoded)
                    if (!parsed.isNullOrBlank()) return parsed
                } else if (decoded.contains('.')) {
                    return decoded
                }
            }
        }
        return null
    }

    private fun extractFileNameFromPath(url: String, fallbackExt: String): String {
        val path = try {
            URI(url).path.orEmpty()
        } catch (_: Exception) {
            url.substringBefore('?').substringBefore('#')
        }
        val decoded = DownloadUtils.urlDecode(path.substringAfterLast('/'))
        return if (decoded.isBlank() || decoded == "/") {
            "media_${System.currentTimeMillis() % 100000}.$fallbackExt"
        } else if (!decoded.contains('.')) {
            "$decoded.$fallbackExt"
        } else {
            decoded
        }
    }

    private fun extensionForMime(mime: String): String = when {
        mime.startsWith("video/mp4") -> "mp4"
        mime.startsWith("video/webm") -> "webm"
        mime.startsWith("video/x-matroska") -> "mkv"
        mime.startsWith("video/quicktime") -> "mov"
        mime.startsWith("video/") -> "mp4"
        mime.startsWith("audio/mpeg") -> "mp3"
        mime.startsWith("audio/mp4") -> "m4a"
        mime.startsWith("audio/flac") -> "flac"
        mime.startsWith("audio/wav") -> "wav"
        mime.startsWith("audio/ogg") -> "ogg"
        mime.startsWith("audio/") -> "mp3"
        mime == "application/vnd.android.package-archive" -> "apk"
        mime == "application/zip" -> "zip"
        mime.contains("rar") -> "rar"
        mime.contains("7z") -> "7z"
        mime.contains("gzip") -> "gz"
        mime.contains("tar") -> "tar"
        mime == "application/pdf" -> "pdf"
        mime == "application/epub+zip" -> "epub"
        mime.contains("iso9660") -> "iso"
        else -> "bin"
    }

    private fun categorize(ext: String, mime: String): MediaCategory = when {
        ext == "m3u8" -> MediaCategory.HLS_STREAM
        ext in setOf("mp4", "mkv", "webm", "mov", "avi", "flv", "m4v", "3gp", "wmv", "mpg", "mpeg") ||
            mime.startsWith("video/") -> MediaCategory.VIDEO
        ext in setOf("mp3", "m4a", "flac", "wav", "ogg", "aac", "opus", "wma") ||
            mime.startsWith("audio/") -> MediaCategory.AUDIO
        ext in setOf("apk", "xapk", "apkm", "apks") ||
            mime == "application/vnd.android.package-archive" -> MediaCategory.APK
        ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso") -> MediaCategory.ARCHIVE
        ext in setOf("pdf", "epub", "mobi", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "txt") ->
            MediaCategory.DOCUMENT
        else -> MediaCategory.OTHER
    }
}
