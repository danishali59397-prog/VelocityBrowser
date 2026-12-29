package com.velocity.browser.browser

import com.velocity.browser.data.BookmarkDao
import com.velocity.browser.data.BookmarkEntity
import com.velocity.browser.data.HistoryDao
import com.velocity.browser.data.HistoryEntity
import kotlinx.coroutines.flow.Flow

class BrowserRepository(
    private val bookmarkDao: BookmarkDao,
    private val historyDao: HistoryDao
) {
    val bookmarks: Flow<List<BookmarkEntity>> = bookmarkDao.observeAll()
    val history: Flow<List<HistoryEntity>> = historyDao.observeRecent()

    suspend fun toggleBookmark(title: String, url: String): Boolean {
        if (url.isBlank() || url == BrowserTab.HOME_URL) return false
        return if (bookmarkDao.isBookmarked(url)) {
            bookmarkDao.deleteByUrl(url)
            false
        } else {
            bookmarkDao.insert(
                BookmarkEntity(
                    title = title.ifBlank { url },
                    url = url
                )
            )
            true
        }
    }

    suspend fun isBookmarked(url: String): Boolean {
        if (url.isBlank() || url == BrowserTab.HOME_URL) return false
        return bookmarkDao.isBookmarked(url)
    }

    suspend fun deleteBookmark(id: Long) = bookmarkDao.deleteById(id)

    suspend fun recordHistory(title: String, url: String) {
        if (url.isBlank() || url == BrowserTab.HOME_URL || url == "about:blank") return
        historyDao.insert(
            HistoryEntity(
                title = title.ifBlank { url },
                url = url
            )
        )
    }

    suspend fun deleteHistoryItem(id: Long) = historyDao.deleteById(id)

    suspend fun clearHistory() = historyDao.clearAll()
}
