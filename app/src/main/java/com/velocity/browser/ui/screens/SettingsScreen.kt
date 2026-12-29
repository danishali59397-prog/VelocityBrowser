package com.velocity.browser.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.BuildConfig
import com.velocity.browser.browser.BrowserSettings
import com.velocity.browser.browser.SearchEngine
import com.velocity.browser.downloader.DohProvider
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CyanGlow
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.OledBlack
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.SurfaceElevated
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    settings: BrowserSettings,
    isCheckingUpdate: Boolean,
    onBack: () -> Unit,
    onSearchEngineChanged: (SearchEngine) -> Unit,
    onDohProviderChanged: (DohProvider) -> Unit,
    onAdBlockChanged: (Boolean) -> Unit,
    onCosmeticFilteringChanged: (Boolean) -> Unit,
    onPopupBlockerChanged: (Boolean) -> Unit,
    onHttpsOnlyChanged: (Boolean) -> Unit,
    onGhostPrivacyChanged: (Boolean) -> Unit,
    onAntiFingerprintChanged: (Boolean) -> Unit,
    onWebrtcBlockChanged: (Boolean) -> Unit,
    onStripParamsChanged: (Boolean) -> Unit,
    onScreenStealthChanged: (Boolean) -> Unit,
    onAutoWipeChanged: (Boolean) -> Unit,
    onNetworkSuggestionsChanged: (Boolean) -> Unit,
    onOpenPrivacyCenter: () -> Unit,
    onForceDarkChanged: (Boolean) -> Unit,
    onDesktopDefaultChanged: (Boolean) -> Unit,
    onLiteModeChanged: (Boolean) -> Unit,
    onBackgroundAudioChanged: (Boolean) -> Unit,
    onDefaultThreadsChanged: (Int) -> Unit,
    onMaxConcurrentChanged: (Int) -> Unit,
    onWifiOnlyChanged: (Boolean) -> Unit,
    onSpeedLimitChanged: (Long) -> Unit = {},
    onClipboardCatcherChanged: (Boolean) -> Unit = {},
    onToolbarAtBottomChanged: (Boolean) -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onUpdateApiUrlChanged: (String) -> Unit,
    onCheckForUpdate: () -> Unit,
    onSetAppLock: (enabled: Boolean, newPin: String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var showPinDialog by remember { mutableStateOf(false) }
    var apiUrlDraft by remember(settings.updateApiUrl) { mutableStateOf(settings.updateApiUrl) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OledBlack)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceDark)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Text("Settings", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }

        LazyColumn(
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                SectionCard(title = "Download Engine & DNS") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Default Parallel Threads", color = TextPrimary, fontSize = 14.sp)
                        Text(
                            "${settings.defaultThreadCount} streams",
                            color = ElectricCyan,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                    Slider(
                        value = settings.defaultThreadCount.toFloat(),
                        onValueChange = { onDefaultThreadsChanged(it.toInt()) },
                        valueRange = 1f..16f,
                        steps = 14,
                        colors = SliderDefaults.colors(thumbColor = ElectricCyan, activeTrackColor = ElectricCyan, inactiveTrackColor = BorderSubtle)
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Concurrent Downloads Limit", color = TextPrimary, fontSize = 14.sp)
                        Text(
                            "${settings.maxConcurrentDownloads}",
                            color = ElectricCyan,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                    Slider(
                        value = settings.maxConcurrentDownloads.toFloat(),
                        onValueChange = { onMaxConcurrentChanged(it.toInt()) },
                        valueRange = 1f..6f,
                        steps = 4,
                        colors = SliderDefaults.colors(thumbColor = ElectricCyan, activeTrackColor = ElectricCyan, inactiveTrackColor = BorderSubtle)
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                    Text("DNS-over-HTTPS (DoH) — Zero-Log Default", color = TextPrimary, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        "Quad9 (Swiss no-log) is default — Mullvad discontinued public DoH on Nov 2, 2026 and recommends Quad9.",
                        color = TextSecondary,
                        fontSize = 10.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DohProvider.entries.chunked(3).forEach { rowProviders ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowProviders.forEach { provider ->
                                    val selected = settings.dohProvider == provider
                                    Text(
                                        text = when (provider) {
                                            DohProvider.QUAD9 -> "Quad9"
                                            DohProvider.ADGUARD -> "AdGuard"
                                            DohProvider.CLOUDFLARE -> "1.1.1.1"
                                            DohProvider.GOOGLE -> "8.8.8.8*"
                                            DohProvider.OFF -> "System"
                                        },
                                        color = if (selected) ElectricCyan else TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) CyanGlow else SurfaceElevated)
                                            .border(1.dp, if (selected) ElectricCyan else BorderSubtle, RoundedCornerShape(10.dp))
                                            .clickable { onDohProviderChanged(provider) }
                                            .padding(vertical = 9.dp)
                                    )
                                }
                                repeat(3 - rowProviders.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Download Speed Limiter", color = TextPrimary, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        com.velocity.browser.downloader.SpeedLimitPreset.entries.forEach { preset ->
                            val selected = settings.downloadSpeedLimitBps == preset.bytesPerSec
                            Text(
                                text = preset.label.replace("Unlimited", "Max"),
                                color = if (selected) ElectricCyan else TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) CyanGlow else SurfaceElevated)
                                    .border(1.dp, if (selected) ElectricCyan else BorderSubtle, RoundedCornerShape(9.dp))
                                    .clickable { onSpeedLimitChanged(preset.bytesPerSec) }
                                    .padding(vertical = 8.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Auto-Pause on Mobile Data (Wi-Fi Only)",
                        subtitle = "Instantly pauses active downloads on cellular; tap Resume for a per-file override",
                        checked = settings.wifiOnlyDownloads,
                        onCheckedChange = onWifiOnlyChanged
                    )
                    SettingToggleRow(
                        title = "Smart Clipboard Catcher",
                        subtitle = "Shows a subtle pill when returning with a media/file link copied",
                        checked = settings.clipboardCatcherEnabled,
                        onCheckedChange = onClipboardCatcherChanged
                    )
                }
            }

            item {
                SectionCard(title = "Ghost Zero-Tracking & Screen Privacy") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .clickable { onOpenPrivacyCenter() }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Ghost Privacy Hub & Orbot/Tor Proxy", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Privacy score, DoH VPN, SOCKS5/Tor proxy & EasyList rules", color = TextSecondary, fontSize = 11.sp)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open", color = ElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    SettingToggleRow(
                        title = "Zero-Google Ghost Mode",
                        subtitle = "Disables Safe Browsing, 3P cookies, X-Requested-With & sends GPC/DNT",
                        checked = settings.ghostPrivacyEnabled,
                        onCheckedChange = onGhostPrivacyChanged
                    )
                    SettingToggleRow(
                        title = "Anti-Fingerprint JS Shield",
                        subtitle = "Randomizes Canvas/WebGL/Audio & normalizes CPU/RAM entropy",
                        checked = settings.antiFingerprintEnabled,
                        onCheckedChange = onAntiFingerprintChanged
                    )
                    SettingToggleRow(
                        title = "Block WebRTC IP Leaks",
                        subtitle = "Neutralizes RTCPeerConnection & STUN/TURN local IP exposure",
                        checked = settings.webrtcBlockEnabled,
                        onCheckedChange = onWebrtcBlockChanged
                    )
                    SettingToggleRow(
                        title = "Strip Tracking URL Parameters",
                        subtitle = "Removes utm_*, gclid, fbclid, igshid, yclid, si, ref before load",
                        checked = settings.stripTrackingParamsEnabled,
                        onCheckedChange = onStripParamsChanged
                    )
                    SettingToggleRow(
                        title = "Screen Stealth (FLAG_SECURE)",
                        subtitle = "Blacks out Recents preview & blocks screenshots/capture",
                        checked = settings.screenStealthEnabled,
                        onCheckedChange = onScreenStealthChanged
                    )
                    SettingToggleRow(
                        title = "Auto-Wipe Session on Exit",
                        subtitle = "Destroys cookies, cache, storage, tabs & history when closing app",
                        checked = settings.autoWipeOnExit,
                        onCheckedChange = onAutoWipeChanged
                    )
                    SettingToggleRow(
                        title = "Network Search Suggestions",
                        subtitle = "Off by default so keystrokes never leave your phone",
                        checked = settings.networkSuggestionsEnabled,
                        onCheckedChange = onNetworkSuggestionsChanged
                    )
                    SettingToggleRow(
                        title = "Ad & Tracker Blocker",
                        subtitle = "Fast HashSet domain, DNS & URL pattern filter",
                        checked = settings.adBlockEnabled,
                        onCheckedChange = onAdBlockChanged
                    )
                    SettingToggleRow(
                        title = "Cosmetic Element Hiding (CSS)",
                        subtitle = "Collapses empty ad slots and sponsored widgets",
                        checked = settings.cosmeticFilteringEnabled,
                        onCheckedChange = onCosmeticFilteringChanged
                    )
                    SettingToggleRow(
                        title = "Anti-Popunder & Redirect Shield",
                        subtitle = "Blocks unsolicited popups & fake intent redirects",
                        checked = settings.popupBlockerEnabled,
                        onCheckedChange = onPopupBlockerChanged
                    )
                    SettingToggleRow(
                        title = "HTTPS-Only Mode",
                        subtitle = "Upgrade insecure HTTP links to HTTPS automatically",
                        checked = settings.httpsOnlyMode,
                        onCheckedChange = onHttpsOnlyChanged
                    )
                    SettingToggleRow(
                        title = "Lock Incognito & Downloads",
                        subtitle = if (settings.appLockEnabled) "Protected with Biometric / PIN" else "Require Biometric or 4-digit PIN",
                        checked = settings.appLockEnabled,
                        onCheckedChange = { enable ->
                            if (enable) showPinDialog = true else onSetAppLock(false, null)
                        }
                    )
                    if (settings.appLockEnabled) {
                        TextButton(onClick = { showPinDialog = true }) {
                            Text("Change PIN", color = ElectricCyan, fontSize = 12.sp)
                        }
                    }
                }
            }

            item {
                SectionCard(title = "Performance, Media & Display") {
                    Text("Default Search Engine (Private First)", color = TextPrimary, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchEngine.entries.chunked(2).forEach { rowEngines ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowEngines.forEach { engine ->
                                    val selected = settings.searchEngine == engine
                                    Text(
                                        text = engine.displayName,
                                        color = if (selected) ElectricCyan else TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (selected) CyanGlow else SurfaceElevated)
                                            .border(1.dp, if (selected) ElectricCyan else BorderSubtle, RoundedCornerShape(12.dp))
                                            .clickable { onSearchEngineChanged(engine) }
                                            .padding(vertical = 10.dp, horizontal = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingToggleRow(
                        title = "Lite / Data Saver Mode",
                        subtitle = "Blocks heavy images, web fonts & autoplay",
                        checked = settings.liteModeEnabled,
                        onCheckedChange = onLiteModeChanged
                    )
                    SettingToggleRow(
                        title = "Background Audio Play",
                        subtitle = "Keep web videos playing audio with screen off",
                        checked = settings.backgroundAudioEnabled,
                        onCheckedChange = onBackgroundAudioChanged
                    )
                    SettingToggleRow(
                        title = "Bottom Address Bar",
                        subtitle = "Keep navigation & URL bar at the bottom for one-handed reach",
                        checked = settings.toolbarAtBottom,
                        onCheckedChange = onToolbarAtBottomChanged
                    )
                    SettingToggleRow(
                        title = "Smart Force OLED Dark",
                        subtitle = "Lightweight CSS dark theme without inverting images or videos",
                        checked = settings.forceDarkWebPages,
                        onCheckedChange = onForceDarkChanged
                    )
                    SettingToggleRow(
                        title = "Desktop Mode by Default",
                        subtitle = "Request desktop pages in new tabs",
                        checked = settings.desktopModeDefault,
                        onCheckedChange = onDesktopDefaultChanged
                    )
                }
            }

            item {
                SectionCard(title = "Local Offline Backup (JSON)") {
                    Text(
                        text = "Export or restore bookmarks, speed-dial pins, custom ad-block allow/block lists, per-site preferences, and settings to a single offline JSON file.",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onExportBackup,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = OledBlack),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("Export JSON", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        Button(
                            onClick = onImportBackup,
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated, contentColor = TextPrimary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("Import JSON", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }

            item {
                SectionCard(title = "In-App Auto-Updater") {
                    Text(
                        text = "Installed: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = apiUrlDraft,
                        onValueChange = { apiUrlDraft = it },
                        label = { Text("GitHub Releases API URL") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = BorderSubtle,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onUpdateApiUrlChanged(apiUrlDraft) },
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated, contentColor = TextPrimary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("Save URL", fontSize = 12.sp) }
                        Button(
                            onClick = onCheckForUpdate,
                            enabled = !isCheckingUpdate,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = OledBlack),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text(if (isCheckingUpdate) "Checking…" else "Check Updates", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Velocity Browser v${BuildConfig.VERSION_NAME}", color = TextSecondary, fontSize = 12.sp)
                    Text("Zero-Reinstall Signing • DNS Shield VPN • Segmented + HLS Engine", color = TextSecondary, fontSize = 10.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }

    if (showPinDialog) {
        var pin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Set 4-Digit Security PIN", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                    label = { Text("PIN (4–6 digits)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = BorderSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("Cancel", color = TextSecondary) } },
            confirmButton = {
                Button(
                    onClick = {
                        if (pin.length >= 4) {
                            onSetAppLock(true, pin)
                            showPinDialog = false
                        }
                    },
                    enabled = pin.length >= 4,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = OledBlack)
                ) { Text("Enable Lock", fontWeight = FontWeight.Bold) }
            }
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceDark)
            .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Text(
            text = title.uppercase(),
            color = ElectricCyan,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )
        Spacer(modifier = Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextSecondary, fontSize = 11.sp)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = OledBlack, checkedTrackColor = ElectricCyan)
        )
    }
}
