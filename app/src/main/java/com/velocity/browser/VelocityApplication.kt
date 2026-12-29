package com.velocity.browser

import android.app.Application
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.browser.BrowserPreferences
import com.velocity.browser.browser.BrowserRepository
import com.velocity.browser.data.VelocityDatabase
import com.velocity.browser.downloader.DownloadCoordinator
import com.velocity.browser.downloader.DownloadForegroundService
import com.velocity.browser.downloader.DownloadStorageExporter

class VelocityApplication : Application() {

    lateinit var database: VelocityDatabase
        private set

    lateinit var preferences: BrowserPreferences
        private set

    lateinit var adBlocker: AdBlocker
        private set

    lateinit var browserRepository: BrowserRepository
        private set

    lateinit var downloadCoordinator: DownloadCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        DownloadForegroundService.ensureNotificationChannels(this)
        database = VelocityDatabase.getInstance(this)
        preferences = BrowserPreferences(this)
        adBlocker = AdBlocker()
        browserRepository = BrowserRepository(
            bookmarkDao = database.bookmarkDao(),
            historyDao = database.historyDao(),
            tabDao = database.tabDao()
        )
        downloadCoordinator = DownloadCoordinator(
            context = this,
            downloadDao = database.downloadDao(),
            preferences = preferences,
            exporter = DownloadStorageExporter(this)
        )
    }
}
