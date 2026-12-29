package com.velocity.browser.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.browser.BrowserTab
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CrimsonError
import com.velocity.browser.ui.theme.CyanGlow
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.EmeraldGlow
import com.velocity.browser.ui.theme.EmeraldSuccess
import com.velocity.browser.ui.theme.IncognitoPurple
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.SurfaceElevated
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickMenuSheet(
    tab: BrowserTab,
    isBookmarked: Boolean,
    forceDarkEnabled: Boolean,
    liteModeEnabled: Boolean,
    backgroundAudioEnabled: Boolean,
    isPrivacyProtected: Boolean,
    screenStealthEnabled: Boolean,
    isSiteShieldPaused: Boolean,
    toolbarAtBottom: Boolean = true,
    onDismiss: () -> Unit,
    onNewTab: () -> Unit,
    onNewPrivateTab: () -> Unit,
    onGoHome: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenBookmarksHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenFindInPage: () -> Unit,
    onOpenReaderMode: () -> Unit = {},
    onOpenBatchGrabber: () -> Unit = {},
    onSaveOffline: () -> Unit = {},
    onToggleToolbarPosition: () -> Unit = {},
    onToggleDesktop: () -> Unit,
    onToggleForceDark: () -> Unit,
    onToggleLiteMode: () -> Unit,
    onToggleBgAudio: () -> Unit,
    onOpenPrivacyCenter: () -> Unit,
    onToggleScreenStealth: () -> Unit,
    onBurnAll: () -> Unit,
    onToggleSiteShield: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Quick Actions",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MenuTile(Icons.Rounded.Add, "New Tab", Modifier.weight(1f)) { onNewTab(); onDismiss() }
                MenuTile(Icons.Rounded.VisibilityOff, "Private", Modifier.weight(1f), tint = IncognitoPurple) { onNewPrivateTab(); onDismiss() }
                MenuTile(Icons.Rounded.Home, "Home", Modifier.weight(1f)) { onGoHome(); onDismiss() }
                MenuTile(Icons.Rounded.Download, "Downloads", Modifier.weight(1f), highlighted = true) { onOpenDownloads(); onDismiss() }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MenuTile(Icons.Rounded.MenuBook, "Reader", Modifier.weight(1f), highlighted = true) { onOpenReaderMode(); onDismiss() }
                MenuTile(Icons.Rounded.Link, "Batch Grab", Modifier.weight(1f)) { onOpenBatchGrabber(); onDismiss() }
                MenuTile(Icons.Rounded.DownloadDone, "Save Page", Modifier.weight(1f)) { onSaveOffline(); onDismiss() }
                MenuTile(Icons.Rounded.SwapVert, if (toolbarAtBottom) "Bar: Bot" else "Bar: Top", Modifier.weight(1f)) { onToggleToolbarPosition(); onDismiss() }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MenuTile(
                    icon = if (isBookmarked) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                    label = if (isBookmarked) "Saved" else "Bookmark",
                    modifier = Modifier.weight(1f),
                    highlighted = isBookmarked
                ) { onToggleBookmark(); onDismiss() }
                MenuTile(Icons.Rounded.Bookmarks, "Library", Modifier.weight(1f)) { onOpenBookmarksHistory(); onDismiss() }
                MenuTile(Icons.Rounded.FindInPage, "Find", Modifier.weight(1f)) { onOpenFindInPage(); onDismiss() }
                MenuTile(Icons.Rounded.DesktopWindows, if (tab.isDesktopMode) "Site: PC" else "Site: Mob", Modifier.weight(1f), highlighted = tab.isDesktopMode) { onToggleDesktop(); onDismiss() }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MenuTile(Icons.Rounded.DarkMode, if (forceDarkEnabled) "Site Dark" else "Site Light", Modifier.weight(1f), highlighted = forceDarkEnabled) { onToggleForceDark(); onDismiss() }
                MenuTile(Icons.Rounded.DataSaverOn, if (liteModeEnabled) "Lite On" else "Lite Mode", Modifier.weight(1f), highlighted = liteModeEnabled) { onToggleLiteMode(); onDismiss() }
                MenuTile(Icons.Rounded.Headphones, if (backgroundAudioEnabled) "Audio On" else "Bg Audio", Modifier.weight(1f), highlighted = backgroundAudioEnabled) { onToggleBgAudio(); onDismiss() }
                MenuTile(
                    icon = Icons.Rounded.Security,
                    label = if (isPrivacyProtected) "VPN On" else "Ghost Hub",
                    modifier = Modifier.weight(1f),
                    highlighted = isPrivacyProtected,
                    accentColor = EmeraldSuccess
                ) { onOpenPrivacyCenter(); onDismiss() }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MenuTile(Icons.Rounded.Shield, if (isSiteShieldPaused) "Shield Off" else "Shield ${tab.blockedCount}", Modifier.weight(1f), highlighted = !isSiteShieldPaused) { onToggleSiteShield(); onDismiss() }
                MenuTile(
                    icon = Icons.Rounded.PhonelinkLock,
                    label = if (screenStealthEnabled) "Stealth On" else "Stealth",
                    modifier = Modifier.weight(1f),
                    highlighted = screenStealthEnabled,
                    accentColor = EmeraldSuccess
                ) { onToggleScreenStealth(); onDismiss() }
                MenuTile(
                    icon = Icons.Rounded.LocalFireDepartment,
                    label = "Burn All",
                    modifier = Modifier.weight(1f),
                    highlighted = true,
                    accentColor = CrimsonError
                ) { onBurnAll(); onDismiss() }
                MenuTile(Icons.Rounded.Settings, "Settings", Modifier.weight(1f)) { onOpenSettings(); onDismiss() }
            }
        }
    }
}

@Composable
private fun MenuTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    accentColor: Color = ElectricCyan,
    tint: Color = if (highlighted) accentColor else TextPrimary,
    onClick: () -> Unit
) {
    val glow = when (accentColor) {
        EmeraldSuccess -> EmeraldGlow
        CrimsonError -> CrimsonError.copy(alpha = 0.16f)
        else -> CyanGlow
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (highlighted) glow else SurfaceElevated)
            .border(
                width = 1.dp,
                color = if (highlighted) accentColor.copy(alpha = 0.55f) else BorderSubtle,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            color = if (highlighted) accentColor else TextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
