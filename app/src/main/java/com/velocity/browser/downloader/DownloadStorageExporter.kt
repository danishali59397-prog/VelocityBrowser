package com.velocity.browser.downloader

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import com.velocity.browser.data.DownloadEntity
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class ExportedFileResult(
    val uriString: String,
    val localPath: String?
)

class DownloadStorageExporter(private val context: Context) {

    fun stagingDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        return File(base, "staging").apply { mkdirs() }
    }

    fun apkCacheDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        return File(base, "packages").apply { mkdirs() }
    }

    fun tempFileFor(downloadId: Long, fileName: String): File {
        val safe = DownloadUtils.sanitizeFilename(fileName)
        return File(stagingDir(), "${downloadId}_${safe}.part")
    }

    @Volatile
    var autoSortEnabled: Boolean = true

    /**
     * Exports a completed temp file to public Downloads/VelocityBrowser/[Subfolder]/ using MediaStore on Android 10+
     * and direct public Downloads folder on Android 8–9.
     */
    fun exportToPublicDownloads(
        tempFile: File,
        fileName: String,
        mimeType: String
    ): ExportedFileResult {
        val cleanName = DownloadUtils.sanitizeFilename(fileName)
        val resolvedMime = mimeType.ifBlank { DownloadUtils.guessMimeType(cleanName) }
        val subfolder = if (autoSortEnabled) resolveSubfolder(cleanName, resolvedMime) else null
        val relativeDir = if (subfolder != null) {
            "${Environment.DIRECTORY_DOWNLOADS}/VelocityBrowser/$subfolder"
        } else {
            "${Environment.DIRECTORY_DOWNLOADS}/VelocityBrowser"
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
                put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Failed to create MediaStore download entry")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(out, bufferSize = 256 * 1024)
                        out.flush()
                    }
                } ?: throw IllegalStateException("Unable to open MediaStore output stream")

                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)

                // Keep a FileProvider copy for APK installs if needed, remove staging .part otherwise
                var keptLocalPath: String? = null
                if (cleanName.lowercase().endsWith(".apk")) {
                    val apkCopy = File(apkCacheDir(), cleanName)
                    tempFile.copyTo(apkCopy, overwrite = true)
                    keptLocalPath = apkCopy.absolutePath
                }
                tempFile.delete()
                ExportedFileResult(uriString = uri.toString(), localPath = keptLocalPath)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val subPath = if (subfolder != null) "VelocityBrowser/$subfolder" else "VelocityBrowser"
            @Suppress("DEPRECATION")
            val downloadsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                subPath
            ).apply { mkdirs() }

            var target = File(downloadsDir, cleanName)
            target = uniqueFile(target)
            FileInputStream(tempFile).use { input ->
                FileOutputStream(target).use { out ->
                    input.copyTo(out, bufferSize = 256 * 1024)
                    out.flush()
                }
            }
            tempFile.delete()
            val fpUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
            ExportedFileResult(uriString = fpUri.toString(), localPath = target.absolutePath)
        }
    }

    fun resolveUri(entity: DownloadEntity): Uri? {
        val local = entity.localExportPath?.let { File(it) }
        if (entity.fileName.lowercase().endsWith(".apk") && local != null && local.exists()) {
            return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", local)
        }
        entity.exportedUri?.takeIf { it.isNotBlank() }?.let { return Uri.parse(it) }
        if (local != null && local.exists()) {
            return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", local)
        }
        return null
    }

    fun openFile(entity: DownloadEntity): Result<Unit> {
        val uri = resolveUri(entity)
            ?: return Result.failure(IllegalStateException("File is no longer available on device"))
        val mime = entity.mimeType.ifBlank { DownloadUtils.guessMimeType(entity.fileName) }
        val isApk = entity.fileName.lowercase().endsWith(".apk") ||
            mime == "application/vnd.android.package-archive"

        if (isApk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return Result.failure(IllegalStateException("Allow 'Install unknown apps' to install APKs"))
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, if (isApk) "application/vnd.android.package-archive" else mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            Result.success(Unit)
        } catch (_: ActivityNotFoundException) {
            Result.failure(IllegalStateException("No app found to open ${entity.fileName}"))
        }
    }

    fun shareFile(entity: DownloadEntity): Result<Unit> {
        val uri = resolveUri(entity)
            ?: return Result.failure(IllegalStateException("File is no longer available to share"))
        val mime = entity.mimeType.ifBlank { DownloadUtils.guessMimeType(entity.fileName) }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, entity.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Share ${entity.fileName}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        return Result.success(Unit)
    }

    fun computeSha256(entity: DownloadEntity): Result<String> {
        return runCatching {
            val local = entity.localExportPath?.let { File(it) }
            if (local != null && local.exists()) {
                return@runCatching DownloadUtils.computeSha256(local)
            }
            val uri = entity.exportedUri?.let { Uri.parse(it) }
                ?: throw IllegalStateException("File not found")
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            } ?: throw IllegalStateException("Cannot read file URI")
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    fun deleteFileArtifacts(entity: DownloadEntity) {
        entity.tempFilePath?.let { path -> runCatching { File(path).delete() } }
        entity.localExportPath?.let { path -> runCatching { File(path).delete() } }
        entity.exportedUri?.takeIf { it.startsWith("content://media/") }?.let { uriStr ->
            runCatching { context.contentResolver.delete(Uri.parse(uriStr), null, null) }
        }
    }

    private fun uniqueFile(target: File): File {
        if (!target.exists()) return target
        val name = target.name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        while (true) {
            val candidate = File(target.parentFile, "$stem ($counter)$ext")
            if (!candidate.exists()) return candidate
            counter++
        }
    }

    companion object {
        fun resolveSubfolder(fileName: String, mimeType: String = ""): String? {
            val ext = DownloadUtils.extractFileExtension(fileName)
            val mime = mimeType.lowercase()
            return when {
                ext in setOf("mp4", "mkv", "webm", "mov", "avi", "ts", "flv", "wmv", "m4v") || mime.startsWith("video/") -> "Videos"
                ext in setOf("apk", "xapk", "apkm") || mime.contains("android.package-archive") -> "APKs"
                ext in setOf("mp3", "m4a", "flac", "wav", "ogg", "aac", "opus") || mime.startsWith("audio/") -> "Audio"
                ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso") -> "Archives"
                ext in setOf("pdf", "epub", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "md") -> "Documents"
                else -> null
            }
        }
    }
}
