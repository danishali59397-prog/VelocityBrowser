package com.velocity.browser.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAllDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads")
    suspend fun getAllDownloadsOnce(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'PROBING', 'DOWNLOADING') ORDER BY createdAt DESC")
    fun observeActiveDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getDownloadById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status IN ('PROBING', 'DOWNLOADING')")
    suspend fun getInterruptedDownloads(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' ORDER BY createdAt ASC")
    suspend fun getQueuedDownloads(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownload(entity: DownloadEntity): Long

    @Update
    suspend fun updateDownload(entity: DownloadEntity)

    @Query(
        """
        UPDATE downloads 
        SET status = :status, 
            downloadedBytes = :downloadedBytes, 
            speedBytesPerSec = :speedBytesPerSec,
            errorMessage = :errorMessage,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateProgress(
        id: Long,
        status: String,
        downloadedBytes: Long,
        speedBytesPerSec: Long,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = :status,
            downloadedBytes = :downloadedBytes,
            hlsCompletedSegments = :completedSegments,
            hlsTotalSegments = :totalSegments,
            speedBytesPerSec = :speedBytesPerSec,
            errorMessage = NULL,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateHlsProgress(
        id: Long,
        status: String,
        downloadedBytes: Long,
        completedSegments: Int,
        totalSegments: Int,
        speedBytesPerSec: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = :status,
            errorMessage = :errorMessage,
            needsLinkRefresh = :needsLinkRefresh,
            speedBytesPerSec = 0,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateStatus(
        id: Long,
        status: String,
        errorMessage: String? = null,
        needsLinkRefresh: Boolean = false,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET url = :newUrl,
            finalUrl = :newUrl,
            headersJson = :headersJson,
            needsLinkRefresh = 0,
            status = 'QUEUED',
            errorMessage = NULL,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun refreshDownloadLink(
        id: Long,
        newUrl: String,
        headersJson: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET finalUrl = :finalUrl,
            fileName = :fileName,
            mimeType = :mimeType,
            totalBytes = :totalBytes,
            supportsRanges = :supportsRanges,
            etag = :etag,
            lastModified = :lastModified,
            tempFilePath = :tempFilePath,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateProbeMetadata(
        id: Long,
        finalUrl: String,
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        supportsRanges: Boolean,
        etag: String?,
        lastModified: String?,
        tempFilePath: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = 'COMPLETED',
            downloadedBytes = :finalBytes,
            totalBytes = CASE WHEN totalBytes <= 0 THEN :finalBytes ELSE totalBytes END,
            exportedUri = :exportedUri,
            localExportPath = :localExportPath,
            speedBytesPerSec = 0,
            needsLinkRefresh = 0,
            errorMessage = NULL,
            completedAt = :completedAt,
            updatedAt = :completedAt
        WHERE id = :id
        """
    )
    suspend fun markCompleted(
        id: Long,
        finalBytes: Long,
        exportedUri: String?,
        localExportPath: String?,
        completedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE downloads SET threadCount = :threadCount, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateThreadCount(id: Long, threadCount: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET wifiOnly = :wifiOnly, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateWifiOnly(id: Long, wifiOnly: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query(
        """
        UPDATE downloads
        SET isInVault = :isInVault,
            exportedUri = :exportedUri,
            localExportPath = :localExportPath,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateVaultLocation(
        id: Long,
        isInVault: Boolean,
        exportedUri: String?,
        localExportPath: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE downloads SET scheduledAtMs = :scheduledAtMs, status = :status, errorMessage = :errorMessage, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateSchedule(
        id: Long,
        scheduledAtMs: Long,
        status: String,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("SELECT * FROM downloads WHERE scheduledAtMs > 0 AND scheduledAtMs <= :nowMs AND status != 'COMPLETED'")
    suspend fun getDueScheduledDownloads(nowMs: Long): List<DownloadEntity>

    @Query("UPDATE downloads SET fileName = :fileName, updatedAt = :updatedAt WHERE id = :id")
    suspend fun renameDownload(id: Long, fileName: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET sha256Actual = :actual, sha256Expected = :expected, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateChecksum(id: Long, expected: String?, actual: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteDownload(id: Long)

    @Query("SELECT * FROM download_chunks WHERE downloadId = :downloadId ORDER BY chunkIndex ASC")
    suspend fun getChunksForDownload(downloadId: Long): List<DownloadChunkEntity>

    @Query("DELETE FROM download_chunks WHERE downloadId = :downloadId")
    suspend fun deleteChunksForDownload(downloadId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunks(chunks: List<DownloadChunkEntity>)

    @Transaction
    suspend fun replaceChunks(downloadId: Long, chunks: List<DownloadChunkEntity>) {
        deleteChunksForDownload(downloadId)
        if (chunks.isNotEmpty()) {
            insertChunks(chunks)
        }
    }
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<BookmarkEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE url = :url)")
    suspend fun isBookmarked(url: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT 250")
    fun observeRecent(): Flow<List<HistoryEntity>>

    @Insert
    suspend fun insert(entry: HistoryEntity)

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM history")
    suspend fun clearAll()
}

@Dao
interface TabDao {
    @Query("SELECT * FROM open_tabs ORDER BY orderIndex ASC")
    suspend fun getSavedTabs(): List<TabEntity>

    @Query("DELETE FROM open_tabs")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tabs: List<TabEntity>)

    @Transaction
    suspend fun replaceSession(tabs: List<TabEntity>) {
        clearAll()
        if (tabs.isNotEmpty()) {
            insertAll(tabs)
        }
    }
}

@Dao
interface OfflinePageDao {
    @Query("SELECT * FROM offline_pages ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<OfflinePageEntity>>

    @Query("SELECT * FROM offline_pages WHERE id = :id")
    suspend fun getById(id: Long): OfflinePageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(page: OfflinePageEntity): Long

    @Query("DELETE FROM offline_pages WHERE id = :id")
    suspend fun deleteById(id: Long)
}
