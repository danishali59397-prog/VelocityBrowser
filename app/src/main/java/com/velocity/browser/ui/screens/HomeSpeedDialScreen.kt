package com.velocity.browser.ui.screens

import android.view.inputmethod.EditorInfo
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.browser.SearchEngine
import com.velocity.browser.browser.SpeedDialItem
import com.velocity.browser.data.DownloadEntity
import com.velocity.browser.downloader.DownloadStatus
import com.velocity.browser.downloader.DownloadUtils
import com.velocity.browser.privacy.GhostTier
import com.velocity.browser.privacy.PrivacyMode
import com.velocity.browser.privacy.PrivacyScoreReport
import com.velocity.browser.privacy.PrivacyTelemetry
import com.velocity.browser.privacy.VpnConnectionState
import com.velocity.browser.ui.components.PrivateInputField
import com.velocity.browser.ui.theme.AuroraViolet
import com.velocity.browser.ui.theme.AuroraVioletGlow
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CyanGlow
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.EmeraldGlow
import com.velocity.browser.ui.theme.EmeraldSuccess
import com.velocity.browser.ui.theme.IncognitoPurple
import com.velocity.browser.ui.theme.IncognitoSurface
import com.velocity.browser.ui.theme.OledBlack
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.SurfaceElevated
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary
import com.velocity.browser.ui.theme.TextTertiary

@Composable
fun HomeSpeedDialScreen(
    isIncognito: Boolean,
    searchEngine: SearchEngine,
    privacyTelemetry: PrivacyTelemetry,
    privacyScore: PrivacyScoreReport,
    totalAdsBlocked: Long,
    recentDownloads: List<DownloadEntity>,
    totalSpeedBytesPerSec: Long,
    onSearchSubmit: (String) -> Unit,
    onShortcutClick: (String) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenDownloadFile: (DownloadEntity) -> Unit,
    onSwitchSearchEngine: () -> Unit,
    onOpenPrivacyCenter: () -> Unit,
    speedDialPins: List<SpeedDialItem> = SpeedDialItem.DEFAULT_ITEMS,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    val clipUrl = remember {
        clipboard.getText()?.text?.trim()?.takeIf {
            it.startsWith("http://") || it.startsWith("https://")
        }
    }

    val isProtected = privacyTelemetry.state == VpnConnectionState.CONNECTED
    val accent = if (isIncognito) IncognitoPurple else ElectricCyan
    val bgTop = if (isIncognito) IncognitoSurface else Color(0xFF0C1526)
    val privacyColor by animateColorAsState(
        targetValue = if (isProtected || privacyScore.tier == GhostTier.GHOST) EmeraldSuccess else ElectricCyan,
        animationSpec = tween(220),
        label = "homePrivacyColor"
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(bgTop, OledBlack, OledBlack)
                )
            ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Hero Branding with ambient Aurora halo
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    (if (isIncognito) IncognitoPurple else AuroraViolet).copy(alpha = 0.24f),
                                    accent.copy(alpha = 0.14f),
                                    Color.Transparent
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(SurfaceDark)
                            .border(
                                width = 1.4.dp,
                                brush = Brush.linearGradient(
                                    listOf(accent, if (isIncognito) IncognitoPurple else AuroraViolet)
                                ),
                                shape = RoundedCornerShape(20.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isIncognito) Icons.Rounded.VisibilityOff else Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (isIncognito) "PRIVATE SESSION" else "VELOCITY",
                    color = TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isIncognito) {
                        "Isolated profile • Zero traces on close"
                    } else {
                        "Ghost Privacy • Multi-Stream Downloads"
                    },
                    color = TextSecondary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Live Ghost Score, Privacy Shield & Blocked Telemetry Strip
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (privacyScore.tier == GhostTier.GHOST) EmeraldGlow else CyanGlow)
                            .border(
                                1.dp,
                                privacyColor.copy(alpha = 0.55f),
                                RoundedCornerShape(20.dp)
                            )
                            .clickable { onOpenPrivacyCenter() }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(privacyColor))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "${privacyScore.tier.label} ${privacyScore.score}",
                            color = privacyColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (isProtected) EmeraldGlow else SurfaceDark)
                            .border(
                                1.dp,
                                if (isProtected) EmeraldSuccess.copy(alpha = 0.6f) else BorderSubtle,
                                RoundedCornerShape(20.dp)
                            )
                            .clickable { onOpenPrivacyCenter() }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Security, null, tint = if (isProtected) EmeraldSuccess else TextSecondary, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = when {
                                isProtected && privacyTelemetry.mode == PrivacyMode.CUSTOM_PROXY -> "Proxy"
                                isProtected && privacyTelemetry.latencyMs > 0 -> "${privacyTelemetry.activeProfile.shortName} ${privacyTelemetry.latencyMs}ms"
                                isProtected -> privacyTelemetry.activeProfile.shortName
                                else -> "VPN Off"
                            },
                            color = if (isProtected) EmeraldSuccess else TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (totalAdsBlocked > 0) CyanGlow else SurfaceDark)
                            .border(
                                1.dp,
                                if (totalAdsBlocked > 0) ElectricCyan.copy(alpha = 0.45f) else BorderSubtle,
                                RoundedCornerShape(20.dp)
                            )
                            .clickable { onOpenPrivacyCenter() }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Shield, null, tint = ElectricCyan, modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${totalAdsBlocked + privacyTelemetry.trackersStrippedCount} cut",
                            color = ElectricCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }
            }
        }

        // Home Search Omnibar (OS-level no personalized learning) + Clipboard quick paste chip
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(SurfaceDark)
                        .border(
                            1.dp,
                            Brush.linearGradient(listOf(accent.copy(alpha = 0.45f), BorderSubtle)),
                            RoundedCornerShape(18.dp)
                        )
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, "Search", tint = accent, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    PrivateInputField(
                        value = query,
                        onValueChange = { query = it },
                        hint = "Search ${searchEngine.displayName} privately…",
                        imeAction = EditorInfo.IME_ACTION_SEARCH,
                        isUrlInput = false,
                        textSizeSp = 15f,
                        cursorColor = accent,
                        onSubmit = { submitted ->
                            if (submitted.isNotBlank()) {
                                query = ""
                                onSearchSubmit(submitted)
                            }
                        },
                        modifier = Modifier.weight(1f).height(44.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = searchEngine.shortBadge,
                        color = if (searchEngine.isPrivate) EmeraldSuccess else accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background((if (searchEngine.isPrivate) EmeraldSuccess else accent).copy(alpha = 0.14f))
                            .clickable { onSwitchSearchEngine() }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }

                if (!clipUrl.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AuroraVioletGlow)
                            .border(1.dp, AuroraViolet.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .clickable { onSearchSubmit(clipUrl) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.ContentPaste, null, tint = IncognitoPurple, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Open copied link: $clipUrl",
                            color = TextPrimary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Speed Dial Shortcuts Grid (4x2)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "SPEED DIAL",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp
                )
                val rows = speedDialPins.ifEmpty { SpeedDialItem.DEFAULT_ITEMS }.chunked(4)
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowItems.forEach { item ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(SurfaceDark)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
                                    .clickable { onShortcutClick(item.url) }
                                    .padding(vertical = 14.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(item.accentHex).copy(alpha = 0.14f))
                                        .border(1.dp, Color(item.accentHex).copy(alpha = 0.30f), RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = item.shortCode,
                                        color = Color(item.accentHex),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                                Spacer(modifier = Modifier.height(7.dp))
                                Text(
                                    text = item.title,
                                    color = TextPrimary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Recent Downloads Widget
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(SurfaceDark)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Download, null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Recent Downloads", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        if (totalSpeedBytesPerSec > 0L) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = DownloadUtils.formatSpeed(totalSpeedBytesPerSec),
                                color = ElectricCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(CyanGlow)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "View all",
                        color = ElectricCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { onOpenDownloads() }
                    )
                }

                if (recentDownloads.isEmpty()) {
                    Text(
                        text = "No downloads yet. Browse any site or tap Downloads → + for multi-stream downloads.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                } else {
                    recentDownloads.take(3).forEach { entity ->
                        val status = DownloadStatus.fromWire(entity.status)
                        val pct = if (entity.totalBytes > 0L) {
                            (entity.downloadedBytes.toFloat() / entity.totalBytes.toFloat()).coerceIn(0f, 1f)
                        } else 0f

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(SurfaceElevated)
                                .clickable {
                                    if (status == DownloadStatus.COMPLETED) onOpenDownloadFile(entity) else onOpenDownloads()
                                }
                                .padding(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (status == DownloadStatus.COMPLETED) Icons.Rounded.CheckCircle else Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = if (status == DownloadStatus.COMPLETED) EmeraldSuccess else ElectricCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = entity.fileName,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (status == DownloadStatus.COMPLETED) DownloadUtils.formatBytes(entity.downloadedBytes) else "${(pct * 100).toInt()}%",
                                    color = TextSecondary,
                                    fontSize = 11.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum")
                                )
                            }
                            if (status != DownloadStatus.COMPLETED && entity.totalBytes > 0L) {
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { pct },
                                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                    color = ElectricCyan,
                                    trackColor = BorderSubtle
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
