package com.velocity.browser.downloader

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.velocity.browser.data.DownloadEntity
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Private Encrypted Download Vault backed by app-private internal storage with `.nomedia`
 * so vaulted files never appear in Android Gallery or third-party file managers.
 *
 * Files are encrypted at rest with AES-256-CTR (random 16-byte IV per file, key wrapped by
 * AndroidKeyStore AES-256-GCM master key) so even multi-GB videos encrypt/decrypt at full speed
 * and support clean ephemeral playback inside the built-in Media3 player.
 */
class PrivateVaultManager(private val context: Context) {

    fun vaultDir(): File {
        val dir = File(context.filesDir, VAULT_DIR_NAME).apply { mkdirs() }
        ensureNoMedia(dir)
        return dir
    }

    fun playbackCacheDir(): File {
        val dir = File(context.cacheDir, PLAYBACK_CACHE_NAME).apply { mkdirs() }
        ensureNoMedia(dir)
        return dir
    }

    fun clearPlaybackCache() {
        runCatching {
            playbackCacheDir().listFiles()?.forEach { child ->
                if (child.name != ".nomedia") child.deleteRecursively()
            }
        }
    }

    private fun ensureNoMedia(dir: File) {
        runCatching {
            val nm = File(dir, ".nomedia")
            if (!nm.exists()) nm.createNewFile()
        }
    }

    /**
     * Encrypts an existing completed download into the app-private vault and removes the public copy.
     */
    fun moveToVault(entity: DownloadEntity, exporter: DownloadStorageExporter): Result<String> {
        return runCatching {
            if (entity.isInVault && !entity.localExportPath.isNullOrBlank() && File(entity.localExportPath).exists()) {
                return@runCatching entity.localExportPath
            }
            val safeName = DownloadUtils.sanitizeFilename(entity.fileName)
            val target = File(vaultDir(), "${entity.id}_${safeName}.vvault")
            val sourceUri = exporter.resolveUri(entity)
                ?: throw IllegalStateException("Source file is no longer accessible")

            val inputStream = entity.localExportPath?.let { File(it) }?.takeIf { it.exists() }?.let {
                FileInputStream(it)
            } ?: context.contentResolver.openInputStream(sourceUri)
                ?: throw IllegalStateException("Unable to read download file")

            val fileKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val ctrIv = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val wrappedKey = wrapFileKey(fileKey)

            inputStream.use { input ->
                FileOutputStream(target).use { rawOut ->
                    // Header: MAGIC(4) + ver(1) + wrappedLen(2) + wrappedKey + ctrIv(16)
                    rawOut.write(MAGIC)
                    rawOut.write(FORMAT_VERSION)
                    rawOut.write((wrappedKey.size ushr 8) and 0xFF)
                    rawOut.write(wrappedKey.size and 0xFF)
                    rawOut.write(wrappedKey)
                    rawOut.write(ctrIv)

                    val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
                        init(Cipher.ENCRYPT_MODE, SecretKeySpec(fileKey, "AES"), IvParameterSpec(ctrIv))
                    }
                    CipherOutputStream(rawOut, cipher).use { encOut ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            encOut.write(buf, 0, read)
                        }
                        encOut.flush()
                    }
                }
            }

            // Remove public MediaStore / external copy so file is completely hidden from Gallery/other apps
            entity.localExportPath?.let { runCatching { File(it).delete() } }
            entity.exportedUri?.takeIf { it.startsWith("content://media/") }?.let { uriStr ->
                runCatching { context.contentResolver.delete(Uri.parse(uriStr), null, null) }
            }
            target.absolutePath
        }
    }

    /**
     * Decrypts a vaulted file into a temporary file (in `.nomedia` cache dir) for playback or export.
     */
    fun decryptToFile(vaultPath: String, destination: File): Result<File> {
        return runCatching {
            val src = File(vaultPath)
            if (!src.exists()) throw IllegalStateException("Vault file not found")
            destination.parentFile?.mkdirs()

            FileInputStream(src).use { rawIn ->
                val magic = ByteArray(4)
                if (rawIn.read(magic) != 4 || !magic.contentEquals(MAGIC)) {
                    throw IllegalStateException("Corrupted vault header")
                }
                val version = rawIn.read()
                if (version != FORMAT_VERSION) {
                    throw IllegalStateException("Unsupported vault format version: $version")
                }
                val lenHi = rawIn.read()
                val lenLo = rawIn.read()
                val wrappedLen = (lenHi shl 8) or lenLo
                val wrappedKey = ByteArray(wrappedLen)
                readFully(rawIn, wrappedKey)
                val ctrIv = ByteArray(16)
                readFully(rawIn, ctrIv)

                val fileKey = unwrapFileKey(wrappedKey)
                val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, SecretKeySpec(fileKey, "AES"), IvParameterSpec(ctrIv))
                }
                CipherInputStream(rawIn, cipher).use { decIn ->
                    FileOutputStream(destination).use { out ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            val read = decIn.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                        }
                        out.flush()
                    }
                }
            }
            destination
        }
    }

    fun decryptForPlayback(entity: DownloadEntity): Result<File> {
        val path = entity.localExportPath ?: return Result.failure(IllegalStateException("Vault path missing"))
        val safeName = DownloadUtils.sanitizeFilename(entity.fileName)
        val out = File(playbackCacheDir(), "${entity.id}_$safeName")
        return decryptToFile(path, out)
    }

    fun exportFromVaultToDownloads(
        entity: DownloadEntity,
        exporter: DownloadStorageExporter
    ): Result<ExportedFileResult> {
        val vaultPath = entity.localExportPath ?: return Result.failure(IllegalStateException("Vault path missing"))
        val tempDecrypted = File(exporter.stagingDir(), "export_${entity.id}_${DownloadUtils.sanitizeFilename(entity.fileName)}")
        return decryptToFile(vaultPath, tempDecrypted).mapCatching { plainFile ->
            val exported = exporter.exportToPublicDownloads(
                tempFile = plainFile,
                fileName = entity.fileName,
                mimeType = entity.mimeType
            )
            runCatching { File(vaultPath).delete() }
            exported
        }.onFailure {
            runCatching { tempDecrypted.delete() }
        }
    }

    private fun readFully(input: FileInputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read <= 0) throw IllegalStateException("Unexpected EOF in vault file")
            offset += read
        }
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun wrapFileKey(fileKey: ByteArray): ByteArray {
        val master = getOrCreateMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, master)
        val iv = cipher.iv
        val enc = cipher.doFinal(fileKey)
        return byteArrayOf(iv.size.toByte()) + iv + enc
    }

    private fun unwrapFileKey(wrapped: ByteArray): ByteArray {
        val ivLen = wrapped[0].toInt() and 0xFF
        val iv = wrapped.copyOfRange(1, 1 + ivLen)
        val enc = wrapped.copyOfRange(1 + ivLen, wrapped.size)
        val master = getOrCreateMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(128, iv))
        return cipher.doFinal(enc)
    }

    companion object {
        private const val VAULT_DIR_NAME = "velocity_vault"
        private const val PLAYBACK_CACHE_NAME = "vault_stream"
        private const val KEYSTORE_ALIAS = "velocity_vault_master_key_v1"
        private const val FORMAT_VERSION = 1
        private val MAGIC = byteArrayOf('V'.code.toByte(), 'E'.code.toByte(), 'L'.code.toByte(), 'V'.code.toByte())
    }
}
