package com.velocity.browser.ui.components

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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.browser.BrowserTab
import com.velocity.browser.downloader.DownloadUtils
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CyanGlow
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.EmeraldSuccess
import com.velocity.browser.ui.theme.IncognitoPurple
import com.velocity.browser.ui.theme.IncognitoSurface
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.SurfaceElevated
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary
import com.velocity.browser.ui.theme.TextTertiary

@Composable
fun BottomBrowserToolbar(
    tab: BrowserTab,
    tabCount: Int,
    activeDownloadCount: Int,
    totalSpeedBytesPerSec: Long,
    isAdBlockSiteAllowed: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReloadOrStop: () -> Unit,
    onSubmitUrl: (String) -> Unit,
    onOpenTabs: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenMenu: () -> Unit,
    onToggleSiteShield: () -> Unit,
    onSwipePreviousTab: () -> Unit = {},
    onSwipeNextTab: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var isEditing by remember { mutableStateOf(false) }
    var textValue by remember { mutableStateOf(TextFieldValue(tab.url)) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(tab.url, isEditing) {
        if (!isEditing) {
            textValue = TextFieldValue(tab.url)
        }
    }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            val initial = if (tab.isHomePage) "" else tab.url
            textValue = TextFieldValue(initial, TextRange(0, initial.length))
            runCatching { focusRequester.requestFocus() }
        }
    }

    val containerBg by animateColorAsState(
        targetValue = if (tab.isIncognito) IncognitoSurface else SurfaceDark,
        animationSpec = tween(200),
        label = "toolbarBg"
    )
    val accent = if (tab.isIncognito) IncognitoPurple else ElectricCyan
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
                    onDragStart = {
                        dx = 0f
                        dy = 0f
                    },
                    onDragEnd = {
                        when {
                            dy < -80f && abs(dy) > abs(dx) -> onOpenTabs()
                            dx < -90f && abs(dx) > abs(dy) -> onSwipeNextTab()
                            dx > 90f && abs(dx) > abs(dy) -> onSwipePreviousTab()
                        }
                    },
                    onDrag = { _, dragAmount ->
                        dx += dragAmount.x
                        dy += dragAmount.y
                    }
                )
            }
    ) {
        if (tab.isLoading) {
            LinearProgressIndicator(
                progress = { progressAnim },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = accent,
                trackColor = BorderSubtle
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(BorderSubtle)
            )
        }

        // URL / Search Bar row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceElevated)
                    .border(
                        width = 1.dp,
                        color = if (isEditing) accent else BorderSubtle,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable(enabled = !isEditing) { isEditing = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    tab.isIncognito && !isEditing -> Icon(
                        imageVector = Icons.Rounded.VisibilityOff,
                        contentDescription = "Private",
                        tint = IncognitoPurple,
                        modifier = Modifier.size(18.dp)
                    )
                    tab.isHomePage || isEditing -> Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search",
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    tab.isSecure -> Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "HTTPS",
                        tint = EmeraldSuccess,
                        modifier = Modifier.size(16.dp)
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.LockOpen,
                        contentDescription = "HTTP",
                        tint = TextTertiary,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                if (isEditing) {
                    BasicTextField(
                        value = textValue,
                        onValueChange = { textValue = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = TextPrimary,
                            fontSize = 14.sp
                        ),
                        cursorBrush = SolidColor(accent),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                val submitted = textValue.text.trim()
                                isEditing = false
                                if (submitted.isNotEmpty()) onSubmitUrl(submitted)
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester),
                        decorationBox = { innerTextField ->
                            if (textValue.text.isEmpty()) {
                                Text(
                                    text = "Search or enter URL…",
                                    color = TextTertiary,
                                    fontSize = 14.sp
                                )
                            }
                            innerTextField()
                        }
                    )
                    IconButton(
                        onClick = {
                            if (textValue.text.isNotEmpty()) {
                                textValue = TextFieldValue("")
                            } else {
                                isEditing = false
                            }
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear",
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else {
                    val displayUrl = if (tab.isHomePage) {
                        "Search or enter URL"
                    } else {
                        AdBlocker.extractHost(tab.url) ?: tab.url
                    }
                    Text(
                        text = displayUrl,
                        color = if (tab.isHomePage) TextTertiary else TextPrimary,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (!tab.isHomePage) {
                        // Adblock counter badge
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isAdBlockSiteAllowed) BorderSubtle else CyanGlow
                                )
                                .clickable { onToggleSiteShield() }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = "AdBlocker",
                                tint = if (isAdBlockSiteAllowed) TextTertiary else accent,
                                modifier = Modifier.size(13.dp)
                            )
                            if (tab.blockedCount > 0 && !isAdBlockSiteAllowed) {
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = tab.blockedCount.toString(),
                                    color = accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(
                            onClick = onReloadOrStop,
                            modifier = Modifier.size(28.dp)
                        ) {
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

        // Bottom One-Handed Navigation Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onBack,
                enabled = tab.canGoBack || !tab.isHomePage
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = if (tab.canGoBack || !tab.isHomePage) TextPrimary else TextTertiary
                )
            }

            IconButton(
                onClick = onForward,
                enabled = tab.canGoForward
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Forward",
                    tint = if (tab.canGoForward) TextPrimary else TextTertiary
                )
            }

            // Live Download Speed / Progress Pill
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (activeDownloadCount > 0) CyanGlow else SurfaceElevated)
                    .border(
                        width = 1.dp,
                        color = if (activeDownloadCount > 0) ElectricCyan else BorderSubtle,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .clickable { onOpenDownloads() }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (activeDownloadCount > 0) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(ElectricCyan)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Downloads",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                }
                AnimatedContent(
                    targetState = if (activeDownloadCount > 0 && totalSpeedBytesPerSec > 0L) {
                        DownloadUtils.formatSpeed(totalSpeedBytesPerSec)
                    } else if (activeDownloadCount > 0) {
                        "$activeDownloadCount active"
                    } else {
                        "Downloads"
                    },
                    label = "speedPill"
                ) { label ->
                    Text(
                        text = label,
                        color = if (activeDownloadCount > 0) ElectricCyan else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            // Tab Counter Badge
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onOpenTabs() },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(23.dp)
                        .border(
                            width = 1.8.dp,
                            color = accent,
                            shape = RoundedCornerShape(6.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (tabCount > 99) "∞" else tabCount.toString(),
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            IconButton(onClick = onOpenMenu) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Menu",
                    tint = TextPrimary
                )
            }
        }
    }
}
