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
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.browser.BrowserTab
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CyanGlow
import com.velocity.browser.ui.theme.ElectricCyan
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
    isSiteShieldPaused: Boolean,
    onDismiss: () -> Unit,
    onNewTab: () -> Unit,
    onNewPrivateTab: () -> Unit,
    onGoHome: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenBookmarksHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenFindInPage: () -> Unit,
    onToggleDesktop: () -> Unit,
    onToggleForceDark: () -> Unit,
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
                MenuTile(
                    icon = Icons.Rounded.Add,
                    label = "New Tab",
                    modifier = Modifier.weight(1f),
                    onClick = { onNewTab(); onDismiss() }
                )
                MenuTile(
                    icon = Icons.Rounded.VisibilityOff,
                    label = "Private",
                    tint = IncognitoPurple,
                    modifier = Modifier.weight(1f),
                    onClick = { onNewPrivateTab(); onDismiss() }
                )
                MenuTile(
                    icon = Icons.Rounded.Home,
                    label = "Home",
                    modifier = Modifier.weight(1f),
                    onClick = { onGoHome(); onDismiss() }
                )
                MenuTile(
                    icon = Icons.Rounded.Download,
                    label = "Downloads",
                    highlighted = true,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenDownloads(); onDismiss() }
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MenuTile(
                    icon = if (isBookmarked) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                    label = if (isBookmarked) "Saved" else "Bookmark",
                    highlighted = isBookmarked,
                    modifier = Modifier.weight(1f),
                    onClick = { onToggleBookmark(); onDismiss() }
                )
                MenuTile(
                    icon = Icons.Rounded.Bookmarks,
                    label = "Library",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenBookmarksHistory(); onDismiss() }
                )
                MenuTile(
                    icon = Icons.Rounded.FindInPage,
                    label = "Find",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenFindInPage(); onDismiss() }
                )
                MenuTile(
                    icon = Icons.Rounded.DesktopWindows,
                    label = if (tab.isDesktopMode) "Desktop On" else "Desktop",
                    highlighted = tab.isDesktopMode,
                    modifier = Modifier.weight(1f),
                    onClick = { onToggleDesktop(); onDismiss() }
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MenuTile(
                    icon = Icons.Rounded.DarkMode,
                    label = if (forceDarkEnabled) "Dark On" else "Force Dark",
                    highlighted = forceDarkEnabled,
                    modifier = Modifier.weight(1f),
                    onClick = { onToggleForceDark(); onDismiss() }
                )
                MenuTile(
                    icon = Icons.Rounded.Shield,
                    label = if (isSiteShieldPaused) "Shield Off" else "Shield (${tab.blockedCount})",
                    highlighted = !isSiteShieldPaused,
                    modifier = Modifier.weight(1f),
                    onClick = { onToggleSiteShield(); onDismiss() }
                )
                MenuTile(
                    icon = Icons.Rounded.Settings,
                    label = "Settings",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSettings(); onDismiss() }
                )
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
    tint: androidx.compose.ui.graphics.Color = if (highlighted) ElectricCyan else TextPrimary,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (highlighted) CyanGlow else SurfaceElevated)
            .border(
                width = 1.dp,
                color = if (highlighted) ElectricCyan.copy(alpha = 0.5f) else BorderSubtle,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = if (highlighted) ElectricCyan else TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
