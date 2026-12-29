package com.velocity.browser.browser

import com.velocity.browser.data.BookmarkDao
import com.velocity.browser.data.BookmarkEntity
import com.velocity.browser.data.HistoryDao
import com.velocity.browser.data.HistoryEntity
import com.velocity.browser.data.OfflinePageDao
import com.velocity.browser.data.OfflinePageEntity
import com.velocity.browser.data.TabDao
import com.velocity.browser.data.TabEntity
import kotlinx.coroutines.flow.Flow
import java.io.File

class BrowserRepository(
    private val bookmarkDao: BookmarkDao,
    private val historyDao: HistoryDao,
    private val tabDao: TabDao,
    private val offlinePageDao: OfflinePageDao
) {
    val bookmarks: Flow<List<BookmarkEntity>> = bookmarkDao.observeAll()
    val history: Flow<List<HistoryEntity>> = historyDao.observeRecent()
    val offlinePages: Flow<List<OfflinePageEntity>> = offlinePageDao.observeAll()

    suspend fun getAllBookmarksOnce(): List<BookmarkEntity> = bookmarkDao.getAllOnce()

    suspend fun insertBookmark(title: String, url: String) {
        if (url.isBlank() || url == BrowserTab.HOME_URL) return
        if (!bookmarkDao.isBookmarked(url)) {
            bookmarkDao.insert(BookmarkEntity(title = title.ifBlank { url }, url = url))
        }
    }

    suspend fun toggleBookmark(title: String, url: String): Boolean {
        if (url.isBlank() || url == BrowserTab.HOME_URL) return false
        return if (bookmarkDao.isBookmarked(url)) {
            bookmarkDao.deleteByUrl(url)
            false
        } else {
            bookmarkDao.insert(BookmarkEntity(title = title.ifBlank { url }, url = url))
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
        historyDao.insert(HistoryEntity(title = title.ifBlank { url }, url = url))
    }

    suspend fun deleteHistoryItem(id: Long) = historyDao.deleteById(id)
    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun saveOfflinePage(page: OfflinePageEntity): Long = offlinePageDao.insert(page)

    suspend fun deleteOfflinePage(id: Long) {
        offlinePageDao.getById(id)?.let { page ->
            runCatching { File(page.filePath).delete() }
        }
        offlinePageDao.deleteById(id)
    }

    suspend fun saveSessionTabs(tabs: List<BrowserTab>, activeTabId: String) {
        val nonIncognito = tabs.filter { !it.isIncognito }
        val entities = nonIncognito.mapIndexed { idx, tab ->
            TabEntity(
                id = tab.id,
                url = tab.url,
                title = tab.title,
                scrollY = tab.scrollY,
                isDesktopMode = tab.isDesktopMode,
                isActive = tab.id == activeTabId,
                orderIndex = idx,
                lastActiveAt = tab.lastActiveAt
            )
        }
        tabDao.replaceSession(entities)
    }

    suspend fun loadSavedTabs(): List<TabEntity> = tabDao.getSavedTabs()
}
