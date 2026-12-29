package com.velocity.browser.ui

import android.content.Intent
import android.view.ViewGroup
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import com.velocity.browser.browser.AppScreen
import com.velocity.browser.browser.BrowserController
import com.velocity.browser.browser.SearchEngine
import com.velocity.browser.browser.SecurityLockManager
import com.velocity.browser.downloader.DownloadStatus
import com.velocity.browser.downloader.DownloadViewModel
import com.velocity.browser.media.FullscreenVideoOverlay
import com.velocity.browser.privacy.VpnConnectionState
import com.velocity.browser.ui.components.BottomBrowserToolbar
import com.velocity.browser.ui.components.FindInPageBar
import com.velocity.browser.ui.components.MediaSnifferSheet
import com.velocity.browser.ui.components.PrivacyCenterSheet
import com.velocity.browser.ui.components.QuickMenuSheet
import com.velocity.browser.ui.screens.DownloadsScreen
import com.velocity.browser.ui.screens.HistoryBookmarksScreen
import com.velocity.browser.ui.screens.HomeSpeedDialScreen
import com.velocity.browser.ui.screens.SettingsScreen
import com.velocity.browser.ui.screens.TabSwitcherScreen
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CrimsonError
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.OledBlack
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.SurfaceElevated
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary
import kotlinx.coroutines.flow.merge

@Composable
fun VelocityApp(
    browserController: BrowserController,
    downloadViewModel: DownloadViewModel,
    onEnterPip: () -> Unit = {},
    onRequestVpnConsent: (Intent) -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    val tabs by browserController.tabs.collectAsState()
    val activeTabId by browserController.activeTabId.collectAsState()
    val currentScreen by browserController.currentScreen.collectAsState()
    val settings by browserController.settings.collectAsState()
    val bookmarks by browserController.bookmarks.collectAsState()
    val history by browserController.history.collectAsState()
    val isFindVisible by browserController.isFindBarVisible.collectAsState()
    val isBookmarked by browserController.isCurrentBookmarked.collectAsState()
    val fullscreenVideo by browserController.fullscreenVideo.collectAsState()
    val hlsPicker by browserController.hlsPicker.collectAsState()
    val availableUpdate by browserController.availableUpdate.collectAsState()
    val isCheckingUpdate by browserController.isCheckingUpdate.collectAsState()
    val pendingScreen by browserController.pendingProtectedScreen.collectAsState()
    val pendingIncognito by browserController.pendingProtectedIncognito.collectAsState()
    val privacyTelemetry by browserController.privacyTelemetry.collectAsState()
    val privacyScore by browserController.privacyScore.collectAsState()
    val totalAdsBlocked by browserController.totalAdsBlocked.collectAsState()
    val isTestingLatency by browserController.isTestingLatency.collectAsState()
    val isUpdatingFilters by browserController.isUpdatingFilters.collectAsState()

    val downloads by downloadViewModel.downloads.collectAsState()
    val speedHistory by downloadViewModel.speedHistory.collectAsState()
    val totalSpeed by downloadViewModel.totalSpeedBytesPerSec.collectAsState()
    val activeDownloadCount by downloadViewModel.activeCount.collectAsState()
    val checksumState by downloadViewModel.checksumState.collectAsState()
    val duplicatePrompt by downloadViewModel.duplicatePrompt.collectAsState()

    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    val isPrivacyProtected = privacyTelemetry.state == VpnConnectionState.CONNECTED

    var showMenuSheet by remember { mutableStateOf(false) }
    var showMediaSheet by remember { mutableStateOf(false) }
    var showPrivacySheet by remember { mutableStateOf(false) }
    var showPinPrompt by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        merge(browserController.messages, downloadViewModel.events).collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(pendingScreen, pendingIncognito) {
        if (pendingScreen != null || pendingIncognito) {
            if (activity != null && SecurityLockManager.canUseBiometric(activity)) {
                SecurityLockManager.promptBiometric(
                    activity = activity,
                    onSuccess = { browserController.markSessionUnlocked() },
                    onFallbackToPin = { showPinPrompt = true }
                )
            } else {
                showPinPrompt = true
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        AnimatedContent(
            targetState = currentScreen,
            transitionSpec = {
                (fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 28 }) togetherWith fadeOut(tween(140))
            },
            label = "screenTransition",
            modifier = Modifier.fillMaxSize()
        ) { screen ->
            when (screen) {
                AppScreen.BROWSER -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        AnimatedVisibility(visible = availableUpdate != null) {
                            availableUpdate?.let { update ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(SurfaceDark)
                                        .border(1.dp, ElectricCyan.copy(alpha = 0.5f))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.SystemUpdate, null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Update v${update.versionName} available", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        Text("Tap to download & install over existing app", color = TextSecondary, fontSize = 10.sp)
                                    }
                                    Button(
                                        onClick = { browserController.downloadUpdateApk(update) },
                                        colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = OledBlack),
                                        shape = RoundedCornerShape(8.dp)
                                    ) { Text("Update", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                    IconButton(onClick = { browserController.dismissUpdateBanner() }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Close, "Dismiss", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                        Box(modifier = Modifier.fillMaxSize().weight(1f)) {
                            if (activeTab.isHomePage) {
                                HomeSpeedDialScreen(
                                    isIncognito = activeTab.isIncognito,
                                    searchEngine = settings.searchEngine,
                                    privacyTelemetry = privacyTelemetry,
                                    privacyScore = privacyScore,
                                    totalAdsBlocked = totalAdsBlocked,
                                    recentDownloads = downloads,
                                    totalSpeedBytesPerSec = totalSpeed,
                                    onSearchSubmit = { browserController.openUrlOrSearch(it) },
                                    onShortcutClick = { browserController.openUrlOrSearch(it) },
                                    onOpenDownloads = { browserController.navigateTo(AppScreen.DOWNLOADS) },
                                    onOpenDownloadFile = { downloadViewModel.openFile(it) },
                                    onSwitchSearchEngine = {
                                        val entries = SearchEngine.entries
                                        val nextIdx = (entries.indexOf(settings.searchEngine) + 1) % entries.size
                                        browserController.setSearchEngine(entries[nextIdx])
                                    },
                                    onOpenPrivacyCenter = { showPrivacySheet = true }
                                )
                            } else {
                                key(activeTab.id) {
                                    AndroidView(
                                        factory = {
                                            val view = browserController.webViewManager.getOrCreateContainer(activeTab)
                                            (view.parent as? ViewGroup)?.removeView(view)
                                            view
                                        },
                                        update = { container -> container.isEnabled = true },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = !activeTab.isHomePage && activeTab.detectedMedia.isNotEmpty(),
                                enter = fadeIn() + scaleIn(),
                                exit = fadeOut() + scaleOut(),
                                modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(ElectricCyan)
                                        .clickable { showMediaSheet = true }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Bolt, "Detected media", tint = OledBlack, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("${activeTab.detectedMedia.size}", color = OledBlack, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }

                        AnimatedVisibility(visible = isFindVisible && !activeTab.isHomePage) {
                            FindInPageBar(
                                activeIndex = activeTab.findActiveIndex,
                                totalMatches = activeTab.findTotalMatches,
                                onQueryChanged = { browserController.searchInPage(it) },
                                onFindPrev = { browserController.findNextMatch(false) },
                                onFindNext = { browserController.findNextMatch(true) },
                                onClose = { browserController.closeFindInPage() }
                            )
                        }

                        BottomBrowserToolbar(
                            tab = activeTab,
                            tabCount = tabs.size,
                            activeDownloadCount = activeDownloadCount,
                            totalSpeedBytesPerSec = totalSpeed,
                            isAdBlockSiteAllowed = browserController.isCurrentSiteAdBlockAllowed(),
                            isPrivacyProtected = isPrivacyProtected,
                            privacyScore = privacyScore,
                            onBack = { browserController.goBack() },
                            onForward = { browserController.goForward() },
                            onReloadOrStop = { browserController.reloadOrStop() },
                            onSubmitUrl = { browserController.openUrlOrSearch(it) },
                            onOpenTabs = { browserController.navigateTo(AppScreen.TABS) },
                            onOpenDownloads = { browserController.navigateTo(AppScreen.DOWNLOADS) },
                            onOpenMenu = { showMenuSheet = true },
                            onOpenPrivacyCenter = { showPrivacySheet = true },
                            onBurnAll = { browserController.burnAllData() },
                            onSwipePreviousTab = { browserController.switchTabRelative(-1) },
                            onSwipeNextTab = { browserController.switchTabRelative(+1) }
                        )
                    }
                }

                AppScreen.TABS -> TabSwitcherScreen(
                    tabs = tabs,
                    activeTabId = activeTab.id,
                    onSelectTab = { browserController.selectTab(it) },
                    onCloseTab = { browserController.closeTab(it) },
                    onNewTab = { browserController.openNewTab(incognito = false) },
                    onNewIncognitoTab = { browserController.openNewTab(incognito = true) },
                    onClearIncognito = { browserController.closeAllIncognitoTabs() },
                    onBack = { browserController.navigateTo(AppScreen.BROWSER) }
                )

                AppScreen.DOWNLOADS -> DownloadsScreen(
                    downloads = downloads,
                    speedHistory = speedHistory,
                    totalSpeedBytesPerSec = totalSpeed,
                    activeCount = activeDownloadCount,
                    defaultThreads = settings.defaultThreadCount,
                    defaultWifiOnly = settings.wifiOnlyDownloads,
                    checksumState = checksumState,
                    onBack = { browserController.navigateTo(AppScreen.BROWSER) },
                    onAddManualDownload = { url, name, threads, wifiOnly ->
                        downloadViewModel.enqueueManual(url, threads, wifiOnly, name)
                    },
                    onPause = { downloadViewModel.pause(it) },
                    onPauseAll = { downloadViewModel.pauseAll() },
                    onResume = { downloadViewModel.resume(it) },
                    onResumeAll = { downloadViewModel.resumeAll() },
                    onCancel = { downloadViewModel.cancel(it) },
                    onDelete = { downloadViewModel.delete(it) },
                    onThreadCountChanged = { id, threads -> downloadViewModel.updateThreadCount(id, threads) },
                    onWifiOnlyChanged = { id, wifi -> downloadViewModel.updateWifiOnly(id, wifi) },
                    onRename = { id, name -> downloadViewModel.rename(id, name) },
                    onRefreshLink = { id, url, cookie, referer -> downloadViewModel.refreshExpiredLink(id, url, cookie, referer) },
                    onOpenFile = { downloadViewModel.openFile(it) },
                    onShareFile = { downloadViewModel.shareFile(it) },
                    onOpenChecksum = { downloadViewModel.openChecksumDialog(it) },
                    onCloseChecksum = { downloadViewModel.closeChecksumDialog() },
                    onRunChecksum = { id, expected -> downloadViewModel.runChecksumVerification(id, expected) }
                )

                AppScreen.HISTORY_BOOKMARKS -> HistoryBookmarksScreen(
                    bookmarks = bookmarks,
                    history = history,
                    onBack = { browserController.navigateTo(AppScreen.BROWSER) },
                    onOpenUrl = { url -> browserController.openUrlOrSearch(url) },
                    onDeleteBookmark = { browserController.deleteBookmark(it) },
                    onDeleteHistory = { browserController.deleteHistoryItem(it) },
                    onClearHistory = { browserController.clearHistory() }
                )

                AppScreen.SETTINGS -> SettingsScreen(
                    settings = settings,
                    isCheckingUpdate = isCheckingUpdate,
                    onBack = { browserController.navigateTo(AppScreen.BROWSER) },
                    onSearchEngineChanged = { browserController.setSearchEngine(it) },
                    onDohProviderChanged = { browserController.setDohProvider(it) },
                    onAdBlockChanged = { browserController.setAdBlockEnabled(it) },
                    onCosmeticFilteringChanged = { browserController.setCosmeticFilteringEnabled(it) },
                    onPopupBlockerChanged = { browserController.setPopupBlockerEnabled(it) },
                    onHttpsOnlyChanged = { browserController.setHttpsOnlyMode(it) },
                    onGhostPrivacyChanged = { browserController.setGhostPrivacyEnabled(it) },
                    onAntiFingerprintChanged = { browserController.setAntiFingerprintEnabled(it) },
                    onWebrtcBlockChanged = { browserController.setWebrtcBlockEnabled(it) },
                    onStripParamsChanged = { browserController.setStripTrackingParamsEnabled(it) },
                    onScreenStealthChanged = { browserController.setScreenStealthEnabled(it) },
                    onAutoWipeChanged = { browserController.setAutoWipeOnExit(it) },
                    onNetworkSuggestionsChanged = { browserController.setNetworkSuggestionsEnabled(it) },
                    onOpenPrivacyCenter = { showPrivacySheet = true },
                    onForceDarkChanged = { browserController.setForceDarkWebPages(it) },
                    onDesktopDefaultChanged = { browserController.setDesktopModeDefault(it) },
                    onLiteModeChanged = { browserController.setLiteModeEnabled(it) },
                    onBackgroundAudioChanged = { browserController.setBackgroundAudioEnabled(it) },
                    onDefaultThreadsChanged = { browserController.setDefaultThreadCount(it) },
                    onMaxConcurrentChanged = { browserController.setMaxConcurrentDownloads(it) },
                    onWifiOnlyChanged = { browserController.setWifiOnlyDownloads(it) },
                    onUpdateApiUrlChanged = { browserController.setUpdateApiUrl(it) },
                    onCheckForUpdate = { browserController.checkForUpdates(silentIfUpToDate = false) },
                    onSetAppLock = { enabled, pin -> browserController.setAppLock(enabled, pin) }
                )
            }
        }

        fullscreenVideo?.let { fs ->
            FullscreenVideoOverlay(
                customView = fs.view,
                backgroundAudioEnabled = settings.backgroundAudioEnabled,
                onToggleBackgroundAudio = { browserController.setBackgroundAudioEnabled(!settings.backgroundAudioEnabled) },
                onEnterPip = onEnterPip,
                onSeekBySeconds = { browserController.seekFullscreenVideo(it) },
                onSetPlaybackSpeed = { browserController.setFullscreenVideoSpeed(it) },
                onExit = { browserController.exitFullscreenVideo() }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (currentScreen == AppScreen.BROWSER) 118.dp else 16.dp, start = 16.dp, end = 16.dp)
        ) { data ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceDark)
                    .border(1.dp, ElectricCyan.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(text = data.visuals.message, color = TextPrimary, fontSize = 13.sp)
            }
        }
    }

    if (showPrivacySheet) {
        PrivacyCenterSheet(
            settings = settings,
            telemetry = privacyTelemetry,
            privacyScore = privacyScore,
            currentPageUrl = activeTab.url,
            tabBlockedCount = activeTab.blockedCount,
            totalBlockedCount = totalAdsBlocked,
            totalRuleCount = browserController.adBlocker.totalRuleCount(),
            isSiteAllowlisted = browserController.isCurrentSiteAdBlockAllowed(),
            isTestingLatency = isTestingLatency,
            isUpdatingFilters = isUpdatingFilters,
            onDismiss = { showPrivacySheet = false },
            onTogglePrivacyPower = { browserController.togglePrivacyShield(onRequestVpnConsent) },
            onSelectProfile = { browserController.selectPrivacyProfile(it) },
            onApplyCustomProxy = { browserController.applyAndEnableCustomProxy(it) },
            onDisconnectPrivacy = { browserController.disconnectPrivacy() },
            onTestLatency = { browserController.testPrivacyLatency() },
            onToggleGlobalAdBlock = { browserController.setAdBlockEnabled(it) },
            onToggleCosmeticFilter = { browserController.setCosmeticFilteringEnabled(it) },
            onTogglePopupBlocker = { browserController.setPopupBlockerEnabled(it) },
            onToggleGhostPrivacy = { browserController.setGhostPrivacyEnabled(it) },
            onToggleAntiFingerprint = { browserController.setAntiFingerprintEnabled(it) },
            onToggleWebrtcBlock = { browserController.setWebrtcBlockEnabled(it) },
            onToggleStripParams = { browserController.setStripTrackingParamsEnabled(it) },
            onToggleScreenStealth = { browserController.setScreenStealthEnabled(it) },
            onToggleAutoWipe = { browserController.setAutoWipeOnExit(it) },
            onToggleNetworkSuggestions = { browserController.setNetworkSuggestionsEnabled(it) },
            onBurnAll = { browserController.burnAllData() },
            onToggleSiteShield = { browserController.toggleSiteAdBlock() },
            onUpdateFilterList = { browserController.updateFilterList(it) }
        )
    }

    if (showMenuSheet) {
        QuickMenuSheet(
            tab = activeTab,
            isBookmarked = isBookmarked,
            forceDarkEnabled = settings.forceDarkWebPages,
            liteModeEnabled = settings.liteModeEnabled,
            backgroundAudioEnabled = settings.backgroundAudioEnabled,
            isPrivacyProtected = isPrivacyProtected,
            screenStealthEnabled = settings.screenStealthEnabled,
            isSiteShieldPaused = browserController.isCurrentSiteAdBlockAllowed(),
            onDismiss = { showMenuSheet = false },
            onNewTab = { browserController.openNewTab(incognito = false) },
            onNewPrivateTab = { browserController.openNewTab(incognito = true) },
            onGoHome = { browserController.goHome() },
            onToggleBookmark = { browserController.toggleBookmarkCurrent() },
            onOpenBookmarksHistory = { browserController.navigateTo(AppScreen.HISTORY_BOOKMARKS) },
            onOpenDownloads = { browserController.navigateTo(AppScreen.DOWNLOADS) },
            onOpenFindInPage = { browserController.openFindInPage() },
            onToggleDesktop = { browserController.toggleDesktopModeForActiveTab() },
            onToggleForceDark = { browserController.setForceDarkWebPages(!settings.forceDarkWebPages) },
            onToggleLiteMode = { browserController.setLiteModeEnabled(!settings.liteModeEnabled) },
            onToggleBgAudio = { browserController.setBackgroundAudioEnabled(!settings.backgroundAudioEnabled) },
            onOpenPrivacyCenter = { showPrivacySheet = true },
            onToggleScreenStealth = { browserController.setScreenStealthEnabled(!settings.screenStealthEnabled) },
            onBurnAll = { browserController.burnAllData() },
            onToggleSiteShield = { browserController.toggleSiteAdBlock() },
            onOpenSettings = { browserController.navigateTo(AppScreen.SETTINGS) }
        )
    }

    if (showMediaSheet) {
        MediaSnifferSheet(
            mediaList = activeTab.detectedMedia,
            threadCount = settings.defaultThreadCount,
            onDismiss = { showMediaSheet = false },
            onTurboDownload = { media -> browserController.downloadDetectedMedia(media) }
        )
    }

    duplicatePrompt?.let { dup ->
        AlertDialog(
            onDismissRequest = { downloadViewModel.dismissDuplicatePrompt() },
            containerColor = SurfaceDark,
            title = { Text("Duplicate Download Detected", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "'${dup.existingFileName}' already exists (${dup.existingStatus.name.lowercase().replace('_', ' ')}). Choose an action:",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            dismissButton = {
                TextButton(onClick = { downloadViewModel.resolveDuplicateDownloadAgain() }) {
                    Text("Download Again", color = TextSecondary)
                }
            },
            confirmButton = {
                Button(
                    onClick = { downloadViewModel.resolveDuplicateResumeOrOpen(dup) },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = OledBlack)
                ) {
                    Text(
                        if (dup.existingStatus == DownloadStatus.COMPLETED) "Open Existing" else "Resume",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }

    hlsPicker?.let { state ->
        AlertDialog(
            onDismissRequest = { browserController.dismissHlsPicker() },
            containerColor = SurfaceDark,
            title = { Text("Select HLS Video Quality", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.isLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ElectricCyan, trackColor = BorderSubtle)
                        Text("Parsing .m3u8 playlist…", color = TextSecondary, fontSize = 12.sp)
                    } else if (state.error != null) {
                        Text(state.error, color = CrimsonError, fontSize = 13.sp)
                    } else {
                        state.variants.forEach { variant ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SurfaceElevated)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                                    .clickable {
                                        browserController.queueHlsVariant(state.sourceMedia, variant.url, variant.label)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(variant.label, color = ElectricCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(variant.detail, color = TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { browserController.dismissHlsPicker() }) {
                    Text("Close", color = TextSecondary)
                }
            }
        )
    }

    if (showPinPrompt && (pendingScreen != null || pendingIncognito)) {
        var entered by remember { mutableStateOf("") }
        var wrong by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = {
                showPinPrompt = false
                browserController.clearPendingUnlock()
            },
            containerColor = SurfaceDark,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lock, null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Enter Security PIN", color = TextPrimary, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = entered,
                        onValueChange = { entered = it; wrong = false },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        isError = wrong,
                        label = { Text("PIN") },
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = BorderSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (wrong) Text("Incorrect PIN", color = CrimsonError, fontSize = 12.sp)
                    if (activity != null && SecurityLockManager.canUseBiometric(activity)) {
                        TextButton(onClick = {
                            SecurityLockManager.promptBiometric(
                                activity = activity,
                                onSuccess = {
                                    showPinPrompt = false
                                    browserController.markSessionUnlocked()
                                },
                                onFallbackToPin = {}
                            )
                        }) {
                            Icon(Icons.Rounded.Fingerprint, null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Use Biometric", color = ElectricCyan, fontSize = 12.sp)
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPinPrompt = false
                    browserController.clearPendingUnlock()
                }) { Text("Cancel", color = TextSecondary) }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (SecurityLockManager.verifyPin(entered, settings.appLockPinHash)) {
                            showPinPrompt = false
                            browserController.markSessionUnlocked()
                        } else {
                            wrong = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = OledBlack)
                ) { Text("Unlock", fontWeight = FontWeight.Bold) }
            }
        )
    }
}
