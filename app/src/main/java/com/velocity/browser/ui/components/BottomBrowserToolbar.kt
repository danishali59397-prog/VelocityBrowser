package com.velocity.browser.ui.components

import android.view.inputmethod.EditorInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.browser.BrowserTab
import com.velocity.browser.downloader.DownloadUtils
import com.velocity.browser.privacy.GhostTier
import com.velocity.browser.privacy.PrivacyScoreReport
import com.velocity.browser.ui.theme.AuroraViolet
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CrimsonError
import com.velocity.browser.ui.theme.CyanGlow
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.EmeraldGlow
import com.velocity.browser.ui.theme.EmeraldSuccess
import com.velocity.browser.ui.theme.IncognitoPurple
import com.velocity.browser.ui.theme.IncognitoSurface
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.SurfaceElevated
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary
import com.velocity.browser.ui.theme.TextTertiary
import kotlin.math.abs

@Composable
fun BottomBrowserToolbar(
    tab: BrowserTab,
    tabCount: Int,
    activeDownloadCount: Int,
    totalSpeedBytesPerSec: Long,
    isAdBlockSiteAllowed: Boolean,
    isPrivacyProtected: Boolean,
    privacyScore: PrivacyScoreReport,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReloadOrStop: () -> Unit,
    onSubmitUrl: (String) -> Unit,
    onOpenTabs: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenMenu: () -> Unit,
    onOpenPrivacyCenter: () -> Unit,
    onBurnAll: () -> Unit,
    onSwipePreviousTab: () -> Unit = {},
    onSwipeNextTab: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var isEditing by remember { mutableStateOf(false) }
    var textValue by remember { mutableStateOf(tab.url) }

    LaunchedEffect(tab.url, isEditing) {
        if (!isEditing) textValue = tab.url
    }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            textValue = if (tab.isHomePage) "" else tab.url
        }
    }

    val containerBg by animateColorAsState(
        targetValue = if (tab.isIncognito) IncognitoSurface else SurfaceDark,
        animationSpec = tween(200),
        label = "toolbarBg"
    )
    val accent = if (tab.isIncognito) IncognitoPurple else ElectricCyan
    val shieldTint by animateColorAsState(
        targetValue = when {
            isPrivacyProtected || privacyScore.tier == GhostTier.GHOST -> EmeraldSuccess
            isAdBlockSiteAllowed -> TextTertiary
            else -> accent
        },
        animationSpec = tween(200),
        label = "shieldTint"
    )
    val progressAnim by animateFloatAsState(
        targetValue = (tab.progress / 100f).coerceIn(0f, 1f),
        animationSpec = tween(120),
        label = "loadProgress"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(containerBg)
            .pointerInput(isEditing) {
                if (isEditing) return@pointerInput
                var dx = 0f
                var dy = 0f
                detectDragGestures(
                    onDragStart = { dx = 0f; dy = 0f },
                    onDragEnd = {
                        when {
                            dy < -80f && abs(dy) > abs(dx) -> onOpenTabs()
                            dx < -90f && abs(dx) > abs(dy) -> onSwipeNextTab()
                            dx > 90f && abs(dx) > abs(dy) -> onSwipePreviousTab()
                        }
                    },
                    onDrag = { _, dragAmount -> dx += dragAmount.x; dy += dragAmount.y }
                )
            }
    ) {
        // Aurora gradient loading hairline
        if (tab.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(BorderSubtle)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressAnim)
                        .height(2.5.dp)
                        .background(Brush.horizontalGradient(listOf(ElectricCyan, AuroraViolet)))
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(BorderSubtle))
        }

        // Subtle swipe affordance pill
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(28.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(BorderSubtle)
            )
        }

        // URL / Search Omnibar Row (OS-level IME_FLAG_NO_PERSONALIZED_LEARNING)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(SurfaceElevated)
                    .border(
                        width = 1.dp,
                        color = if (isEditing) accent else BorderSubtle,
                        shape = RoundedCornerShape(15.dp)
                    )
                    .clickable(enabled = !isEditing) { isEditing = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    tab.isIncognito && !isEditing -> Icon(Icons.Rounded.VisibilityOff, "Private", tint = IncognitoPurple, modifier = Modifier.size(18.dp))
                    tab.isHomePage || isEditing -> Icon(Icons.Rounded.Search, "Search", tint = accent, modifier = Modifier.size(18.dp))
                    tab.isSecure -> Icon(Icons.Rounded.Lock, "HTTPS", tint = EmeraldSuccess, modifier = Modifier.size(16.dp))
                    else -> Icon(Icons.Rounded.LockOpen, "HTTP", tint = TextTertiary, modifier = Modifier.size(16.dp))
                }

                Spacer(modifier = Modifier.width(8.dp))

                if (isEditing) {
                    PrivateInputField(
                        value = textValue,
                        onValueChange = { textValue = it },
                        hint = "Private search or enter URL…",
                        imeAction = EditorInfo.IME_ACTION_GO,
                        isUrlInput = true,
                        textSizeSp = 14f,
                        cursorColor = accent,
                        autoFocus = true,
                        selectAllOnFocus = true,
                        onSubmit = { submitted ->
                            isEditing = false
                            if (submitted.isNotEmpty()) onSubmitUrl(submitted)
                        },
                        modifier = Modifier.weight(1f).height(40.dp)
                    )
                    IconButton(
                        onClick = { if (textValue.isNotEmpty()) textValue = "" else isEditing = false },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Rounded.Close, "Clear", tint = TextSecondary, modifier = Modifier.size(16.dp))
                    }
                } else {
                    val displayUrl = if (tab.isHomePage) "Private search or URL" else AdBlocker.extractHost(tab.url) ?: tab.url
                    Text(
                        text = displayUrl,
                        color = if (tab.isHomePage) TextTertiary else TextPrimary,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    // Unified Ghost Score + Shield & VPN Privacy Pill
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                when {
                                    isPrivacyProtected || privacyScore.tier == GhostTier.GHOST -> EmeraldGlow
                                    isAdBlockSiteAllowed -> BorderSubtle
                                    else -> CyanGlow
                                }
                            )
                            .clickable { onOpenPrivacyCenter() }
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isPrivacyProtected) {
                            Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(EmeraldSuccess))
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Icon(Icons.Rounded.Shield, "Ghost Privacy Shield", tint = shieldTint, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = if (tab.blockedCount > 0 && !isAdBlockSiteAllowed) {
                                tab.blockedCount.toString()
                            } else {
                                privacyScore.score.toString()
                            },
                            color = shieldTint,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }

                    if (!tab.isHomePage) {
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(onClick = onReloadOrStop, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = if (tab.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                contentDescription = if (tab.isLoading) "Stop" else "Reload",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Bottom One-Handed Navigation Controls (including 1-tap Burn / Nuke)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack, enabled = tab.canGoBack || !tab.isHomePage, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    "Back",
                    tint = if (tab.canGoBack || !tab.isHomePage) TextPrimary else TextTertiary,
                    modifier = Modifier.size(21.dp)
                )
            }

            IconButton(onClick = onForward, enabled = tab.canGoForward, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForward,
                    "Forward",
                    tint = if (tab.canGoForward) TextPrimary else TextTertiary,
                    modifier = Modifier.size(21.dp)
                )
            }

            // Live Download Speed Pill
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (activeDownloadCount > 0) CyanGlow else SurfaceElevated)
                    .border(
                        1.dp,
                        if (activeDownloadCount > 0) ElectricCyan else BorderSubtle,
                        RoundedCornerShape(18.dp)
                    )
                    .clickable { onOpenDownloads() }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (activeDownloadCount > 0) {
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(ElectricCyan))
                    Spacer(modifier = Modifier.width(5.dp))
                } else {
                    Icon(Icons.Rounded.Download, "Downloads", tint = TextSecondary, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                }
                AnimatedContent(
                    targetState = when {
                        activeDownloadCount > 0 && totalSpeedBytesPerSec > 0L -> DownloadUtils.formatSpeed(totalSpeedBytesPerSec)
                        activeDownloadCount > 0 -> "$activeDownloadCount active"
                        else -> "Downloads"
                    },
                    label = "speedPill"
                ) { label ->
                    Text(
                        text = label,
                        color = if (activeDownloadCount > 0) ElectricCyan else TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }

            // 1-Tap Burn / Nuke Button
            IconButton(onClick = onBurnAll, modifier = Modifier.size(38.dp)) {
                Icon(
                    Icons.Rounded.LocalFireDepartment,
                    contentDescription = "Burn all browsing data",
                    tint = CrimsonError,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Tab Counter Badge
            Box(
                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).clickable { onOpenTabs() },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier.size(22.dp).border(1.8.dp, accent, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (tabCount > 99) "∞" else tabCount.toString(),
                        color = accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }

            IconButton(onClick = onOpenMenu, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Rounded.MoreVert, "Menu", tint = TextPrimary, modifier = Modifier.size(21.dp))
            }
        }
    }
}
