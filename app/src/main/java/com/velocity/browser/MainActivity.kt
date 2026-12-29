package com.velocity.browser

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.velocity.browser.browser.AppScreen
import com.velocity.browser.browser.BrowserController
import com.velocity.browser.downloader.DownloadViewModel
import com.velocity.browser.ui.VelocityApp
import com.velocity.browser.ui.theme.VelocityTheme

class MainActivity : ComponentActivity() {

    private lateinit var browserController: BrowserController
    private lateinit var downloadViewModel: DownloadViewModel

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Gracefully continue regardless of choice */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val app = application as VelocityApplication
        browserController = BrowserController(
            context = this,
            preferences = app.preferences,
            repository = app.browserRepository,
            adBlocker = app.adBlocker,
            downloadCoordinator = app.downloadCoordinator
        )
        downloadViewModel = DownloadViewModel(app.downloadCoordinator)

        requestNotificationPermissionIfNeeded()
        handleIncomingIntent(intent)

        setContent {
            VelocityTheme {
                BackHandler(enabled = true) {
                    if (!browserController.goBack()) {
                        moveTaskToBack(true)
                    }
                }
                VelocityApp(
                    browserController = browserController,
                    downloadViewModel = downloadViewModel
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) {
            browserController.navigateTo(AppScreen.DOWNLOADS)
            return
        }
        val dataUrl = intent.dataString
        if (intent.action == Intent.ACTION_VIEW && !dataUrl.isNullOrBlank() &&
            (dataUrl.startsWith("http://") || dataUrl.startsWith("https://"))
        ) {
            browserController.openNewTab(dataUrl)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_DOWNLOADS = "extra_open_downloads"
    }
}
