package com.velocity.browser

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.velocity.browser.browser.AppScreen
import com.velocity.browser.browser.BrowserController
import com.velocity.browser.downloader.DownloadViewModel
import com.velocity.browser.ui.VelocityApp
import com.velocity.browser.ui.theme.VelocityTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private lateinit var browserController: BrowserController
    private lateinit var downloadViewModel: DownloadViewModel

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Gracefully continue */ }

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && ::browserController.isInitialized) {
            browserController.onVpnPermissionGranted()
        } else if (::browserController.isInitialized) {
            browserController.onVpnPermissionDenied()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Enable Screen Stealth (FLAG_SECURE) immediately before first frame; cleared dynamically only if opted out
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        runCatching {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
            )
        }

        val app = application as VelocityApplication
        browserController = BrowserController(
            context = this,
            preferences = app.preferences,
            repository = app.browserRepository,
            adBlocker = app.adBlocker,
            downloadCoordinator = app.downloadCoordinator
        )
        downloadViewModel = DownloadViewModel(app.downloadCoordinator)

        lifecycleScope.launch {
            browserController.settings.collect { s ->
                applyScreenStealth(s.screenStealthEnabled)
            }
        }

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
                    downloadViewModel = downloadViewModel,
                    onEnterPip = { enterVideoPipMode() },
                    onRequestVpnConsent = { vpnIntent ->
                        runCatching { vpnConsentLauncher.launch(vpnIntent) }
                    }
                )
            }
        }

        window.decorView.post {
            requestNotificationPermissionIfNeeded()
        }
    }

    private fun applyScreenStealth(enabled: Boolean) {
        if (enabled) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::browserController.isInitialized && browserController.settings.value.clipboardCatcherEnabled) {
            window.decorView.post {
                runCatching {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
                    browserController.checkClipboardForMedia(text)
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val hasWebVideo = ::browserController.isInitialized && browserController.fullscreenVideo.value != null
        val hasMedia3Player = ::downloadViewModel.isInitialized && downloadViewModel.activePlayerRequest.value != null
        if (hasWebVideo || hasMedia3Player) {
            enterVideoPipMode()
        }
    }

    override fun onStop() {
        super.onStop()
        if (::browserController.isInitialized &&
            !isInPictureInPictureMode &&
            !browserController.settings.value.backgroundAudioEnabled
        ) {
            browserController.relockOnBackground()
        }
    }

    override fun onDestroy() {
        if (isFinishing && ::browserController.isInitialized && browserController.settings.value.autoWipeOnExit) {
            browserController.burnAllData(silent = true)
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::browserController.isInitialized) {
            handleIncomingIntent(intent)
        }
    }

    fun enterVideoPipMode() {
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            runCatching { enterPictureInPictureMode(params) }
        }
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
            runCatching {
                val granted = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted && !isFinishing && !isDestroyed) {
                    notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_DOWNLOADS = "extra_open_downloads"
    }
}
