package com.velocity.browser.ui

import android.view.ViewGroup
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.velocity.browser.browser.AppScreen
import com.velocity.browser.browser.BrowserController
import com.velocity.browser.browser.SearchEngine
import com.velocity.browser.downloader.DownloadViewModel
import com.velocity.browser.ui.components.BottomBrowserToolbar
import com.velocity.browser.ui.components.FindInPageBar
import com.velocity.browser.ui.components.MediaSnifferSheet
import com.velocity.browser.ui.components.QuickMenuSheet
import com.velocity.browser.ui.screens.DownloadsScreen
import com.velocity.browser.ui.screens.HistoryBookmarksScreen
import com.velocity.browser.ui.screens.HomeSpeedDialScreen
import com.velocity.browser.ui.screens.SettingsScreen
import com.velocity.browser.ui.screens.TabSwitcherScreen
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.OledBlack
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.TextPrimary
import kotlinx.coroutines.flow.merge

@Composable
fun VelocityApp(
    browserController: BrowserController,
    downloadViewModel: DownloadViewModel
) {
    val tabs by browserController.tabs.collectAsState()
    val activeTabId by browserController.activeTabId.collectAsState()
    val currentScreen by browserController.currentScreen.collectAsState()
    val settings by browserController.settings.collectAsState()
    val bookmarks by browserController.bookmarks.collectAsState()
    val history by browserController.history.collectAsState()
    val isFindVisible by browserController.isFindBarVisible.collectAsState()
    val isBookmarked by browserController.isCurrentBookmarked.collectAsState()

    val downloads by downloadViewModel.downloads.collectAsState()
    val speedHistory by downloadViewModel.speedHistory.collectAsState()
    val totalSpeed by downloadViewModel.totalSpeedBytesPerSec.collectAsState()
    val activeDownloadCount by downloadViewModel.activeCount.collectAsState()
    val checksumState by downloadViewModel.checksumState.collectAsState()

    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    var showMenuSheet by remember { mutableStateOf(false) }
    var showMediaSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        merge(browserController.messages, downloadViewModel.events).collect { message ->
            snackbarHostState.showSnackbar(message)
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
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "screenTransition",
            modifier = Modifier.fillMaxSize()
        ) { screen ->
            when (screen) {
                AppScreen.BROWSER -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .weight(1f)
                        ) {
                            if (activeTab.isHomePage) {
                                HomeSpeedDialScreen(
                                    isIncognito = activeTab.isIncognito,
                                    searchEngine = settings.searchEngine,
                                    recentDownloads = downloads,
                                    totalSpeedBytesPerSec = totalSpeed,
                                    onSearchSubmit = { browserController.openUrlOrSearch(it) },
                                    onShortcutClick = { browserController.openUrlOrSearch(it) },
                                    onOpenDownloads = { browserController.navigateTo(AppScreen.DOWNLOADS) },
                                    onOpenDownloadFile = { downloadViewModel.openFile(it) },
                                    onSwitchSearchEngine = {
                                        val next = if (settings.searchEngine == SearchEngine.GOOGLE) {
                                            SearchEngine.DUCKDUCKGO
                                        } else {
                                            SearchEngine.GOOGLE
                                        }
                                        browserController.setSearchEngine(next)
                                    }
                                )
                            } else {
                                key(activeTab.id) {
                                    AndroidView(
                                        factory = {
                                            val view = browserController.webViewManager.getOrCreateContainer(activeTab)
                                            (view.parent as? ViewGroup)?.removeView(view)
                                            view
                                        },
                                        update = { container ->
                                            container.isEnabled = true
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }

                            // Floating cyan Media Sniffer badge
                            androidx.compose.animation.AnimatedVisibility(
                                visible = !activeTab.isHomePage && activeTab.detectedMedia.isNotEmpty(),
                                enter = fadeIn() + scaleIn(),
                                exit = fadeOut() + scaleOut(),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(ElectricCyan)
                                        .clickable { showMediaSheet = true }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = "Detected media",
                                        tint = OledBlack,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = "${activeTab.detectedMedia.size}",
                                        color = OledBlack,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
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
                            onBack = { browserController.goBack() },
                            onForward = { browserController.goForward() },
                            onReloadOrStop = { browserController.reloadOrStop() },
                            onSubmitUrl = { browserController.openUrlOrSearch(it) },
                            onOpenTabs = { browserController.navigateTo(AppScreen.TABS) },
                            onOpenDownloads = { browserController.navigateTo(AppScreen.DOWNLOADS) },
                            onOpenMenu = { showMenuSheet = true },
                            onToggleSiteShield = { browserController.toggleSiteAdBlock() }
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
                    onResume = { downloadViewModel.resume(it) },
                    onCancel = { downloadViewModel.cancel(it) },
                    onDelete = { downloadViewModel.delete(it) },
                    onThreadCountChanged = { id, threads -> downloadViewModel.updateThreadCount(id, threads) },
                    onWifiOnlyChanged = { id, wifi -> downloadViewModel.updateWifiOnly(id, wifi) },
                    onRename = { id, name -> downloadViewModel.rename(id, name) },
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
                    onBack = { browserController.navigateTo(AppScreen.BROWSER) },
                    onSearchEngineChanged = { browserController.setSearchEngine(it) },
                    onAdBlockChanged = { browserController.setAdBlockEnabled(it) },
                    onPopupBlockerChanged = { browserController.setPopupBlockerEnabled(it) },
                    onHttpsOnlyChanged = { browserController.setHttpsOnlyMode(it) },
                    onForceDarkChanged = { browserController.setForceDarkWebPages(it) },
                    onDesktopDefaultChanged = { browserController.setDesktopModeDefault(it) },
                    onDefaultThreadsChanged = { browserController.setDefaultThreadCount(it) },
                    onMaxConcurrentChanged = { browserController.setMaxConcurrentDownloads(it) },
                    onWifiOnlyChanged = { browserController.setWifiOnlyDownloads(it) }
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (currentScreen == AppScreen.BROWSER) 114.dp else 16.dp, start = 16.dp, end = 16.dp)
        ) { data ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceDark)
                    .border(1.dp, ElectricCyan.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(text = data.visuals.message, color = TextPrimary, fontSize = 13.sp)
            }
        }
    }

    if (showMenuSheet) {
        QuickMenuSheet(
            tab = activeTab,
            isBookmarked = isBookmarked,
            forceDarkEnabled = settings.forceDarkWebPages,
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
}
