package com.velocity.browser

import android.app.Application
import android.content.Intent
import android.os.Process
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.browser.BrowserPreferences
import com.velocity.browser.browser.BrowserRepository
import com.velocity.browser.data.VelocityDatabase
import com.velocity.browser.downloader.DownloadCoordinator
import com.velocity.browser.downloader.DownloadForegroundService
import com.velocity.browser.downloader.DownloadStorageExporter
import java.io.File
import kotlin.system.exitProcess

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
        installCrashHandler()

        runCatching { DownloadForegroundService.ensureNotificationChannels(this) }
        database = VelocityDatabase.getInstance(this)
        preferences = BrowserPreferences(this)
        adBlocker = AdBlocker()
        browserRepository = BrowserRepository(
            bookmarkDao = database.bookmarkDao(),
            historyDao = database.historyDao(),
            tabDao = database.tabDao(),
            offlinePageDao = database.offlinePageDao()
        )
        downloadCoordinator = DownloadCoordinator(
            context = this,
            downloadDao = database.downloadDao(),
            preferences = preferences,
            exporter = DownloadStorageExporter(this)
        )
        Thread {
            com.velocity.browser.privacy.PrivacyProxyManager.loadCachedFilterList(this, adBlocker)
        }.start()
    }

    private fun installCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            // Prevent infinite crash loop inside the isolated :crash process
            val procName = runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    getProcessName()
                } else {
                    ""
                }
            }.getOrDefault("")
            if (procName.endsWith(":crash")) {
                defaultHandler?.uncaughtException(thread, throwable)
                return@setDefaultUncaughtExceptionHandler
            }

            runCatching {
                val report = CrashActivity.buildReport(thread, throwable)
                File(filesDir, CrashActivity.CRASH_LOG_FILENAME).writeText(report)
                val crashIntent = Intent(this, CrashActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION
                    )
                    putExtra(CrashActivity.EXTRA_STACK_TRACE, report.take(16_000))
                }
                startActivity(crashIntent)
            }
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
    }
}
