package com.velocity.browser.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "downloads",
    indices = [
        Index(value = ["status"]),
        Index(value = ["createdAt"])
    ]
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val url: String,
    val finalUrl: String? = null,
    val fileName: String,
    val mimeType: String = "application/octet-stream",
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val status: String = "QUEUED",
    val supportsRanges: Boolean = false,
    val threadCount: Int = 8,
    val etag: String? = null,
    val lastModified: String? = null,
    val headersJson: String = "{}",
    val tempFilePath: String? = null,
    val exportedUri: String? = null,
    val localExportPath: String? = null,
    val errorMessage: String? = null,
    val wifiOnly: Boolean = false,
    val sha256Expected: String? = null,
    val sha256Actual: String? = null,
    val speedBytesPerSec: Long = 0L,
    val isHls: Boolean = false,
    val hlsTotalSegments: Int = 0,
    val hlsCompletedSegments: Int = 0,
    val needsLinkRefresh: Boolean = false,
    val isInVault: Boolean = false,
    val scheduledAtMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(
    tableName = "download_chunks",
    foreignKeys = [
        ForeignKey(
            entity = DownloadEntity::class,
            parentColumns = ["id"],
            childColumns = ["downloadId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["downloadId"])
    ]
)
data class DownloadChunkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val downloadId: Long,
    val chunkIndex: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long = 0L,
    val state: String = "PENDING"
)

@Entity(
    tableName = "bookmarks",
    indices = [Index(value = ["url"], unique = true)]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val url: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "history",
    indices = [
        Index(value = ["visitedAt"]),
        Index(value = ["url"])
    ]
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "open_tabs",
    indices = [Index(value = ["orderIndex"])]
)
data class TabEntity(
    @PrimaryKey
    val id: String,
    val url: String,
    val title: String,
    val scrollY: Int = 0,
    val isDesktopMode: Boolean = false,
    val isActive: Boolean = false,
    val orderIndex: Int = 0,
    val lastActiveAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "offline_pages",
    indices = [Index(value = ["savedAt"])]
)
data class OfflinePageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val url: String,
    val filePath: String,
    val mimeType: String = "multipart/related",
    val sizeBytes: Long = 0L,
    val savedAt: Long = System.currentTimeMillis()
)
