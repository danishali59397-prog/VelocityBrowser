package com.velocity.browser.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.adblock.AdBlocker
import com.velocity.browser.browser.BrowserSettings
import com.velocity.browser.privacy.CustomProxyConfig
import com.velocity.browser.privacy.GhostTier
import com.velocity.browser.privacy.PrivacyMode
import com.velocity.browser.privacy.PrivacyScoreReport
import com.velocity.browser.privacy.PrivacyServerProfile
import com.velocity.browser.privacy.PrivacyTelemetry
import com.velocity.browser.privacy.ProxyType
import com.velocity.browser.privacy.VpnConnectionState
import com.velocity.browser.ui.theme.AmberWarning
import com.velocity.browser.ui.theme.AuroraViolet
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CrimsonError
import com.velocity.browser.ui.theme.CyanGlow
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.EmeraldGlow
import com.velocity.browser.ui.theme.EmeraldSuccess
import com.velocity.browser.ui.theme.OledBlack
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.SurfaceElevated
import com.velocity.browser.ui.theme.SurfaceHighlight
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary
import com.velocity.browser.ui.theme.TextTertiary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyCenterSheet(
    settings: BrowserSettings,
    telemetry: PrivacyTelemetry,
    privacyScore: PrivacyScoreReport,
    currentPageUrl: String,
    tabBlockedCount: Int,
    totalBlockedCount: Long,
    totalRuleCount: Int,
    isSiteAllowlisted: Boolean,
    isTestingLatency: Boolean,
    isUpdatingFilters: Boolean,
    onDismiss: () -> Unit,
    onTogglePrivacyPower: () -> Unit,
    onSelectProfile: (PrivacyServerProfile) -> Unit,
    onApplyCustomProxy: (CustomProxyConfig) -> Unit,
    onDisconnectPrivacy: () -> Unit,
    onTestLatency: () -> Unit,
    onToggleGlobalAdBlock: (Boolean) -> Unit,
    onToggleCosmeticFilter: (Boolean) -> Unit,
    onTogglePopupBlocker: (Boolean) -> Unit,
    onToggleGhostPrivacy: (Boolean) -> Unit,
    onToggleAntiFingerprint: (Boolean) -> Unit,
    onToggleWebrtcBlock: (Boolean) -> Unit,
    onToggleStripParams: (Boolean) -> Unit,
    onToggleScreenStealth: (Boolean) -> Unit,
    onToggleAutoWipe: (Boolean) -> Unit,
    onToggleNetworkSuggestions: (Boolean) -> Unit,
    onBurnAll: () -> Unit,
    onToggleSiteShield: () -> Unit,
    onUpdateFilterList: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isConnected = telemetry.state == VpnConnectionState.CONNECTED
    val isConnecting = telemetry.state == VpnConnectionState.CONNECTING
    val accent by animateColorAsState(
        targetValue = when {
            isConnected -> EmeraldSuccess
            isConnecting -> ElectricCyan
            telemetry.state == VpnConnectionState.ERROR -> CrimsonError
            else -> ElectricCyan
        },
        animationSpec = tween(250),
        label = "privacyAccent"
    )
    val scoreColor = when (privacyScore.tier) {
        GhostTier.GHOST -> EmeraldSuccess
        GhostTier.STEALTH -> ElectricCyan
        GhostTier.HARDENED -> AuroraViolet
        GhostTier.STANDARD -> AmberWarning
        GhostTier.EXPOSED -> CrimsonError
    }

    val pulseTransition = rememberInfiniteTransition(label = "orbPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isConnected) 1.07f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbPulseScale"
    )

    var showProxySection by remember { mutableStateOf(settings.privacyMode == PrivacyMode.CUSTOM_PROXY) }
    var showScoreChecks by remember { mutableStateOf(false) }
    var proxyType by remember(settings.customProxy.type) { mutableStateOf(settings.customProxy.type) }
    var proxyHost by remember(settings.customProxy.host) { mutableStateOf(settings.customProxy.host) }
    var proxyPort by remember(settings.customProxy.port) { mutableStateOf(settings.customProxy.port.toString()) }
    var proxyUser by remember(settings.customProxy.username) { mutableStateOf(settings.customProxy.username) }
    var proxyPass by remember(settings.customProxy.password) { mutableStateOf(settings.customProxy.password) }
    var bypassDownloads by remember(settings.customProxy.bypassForDownloads) { mutableStateOf(settings.customProxy.bypassForDownloads) }
    var filterUrl by remember(settings.filterListUrl) { mutableStateOf(settings.filterListUrl) }

    val activeHost = remember(currentPageUrl) { AdBlocker.extractHost(currentPageUrl) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Security, null, tint = accent, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ghost Privacy Hub", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(
                        text = when {
                            isConnected && telemetry.mode == PrivacyMode.CUSTOM_PROXY ->
                                "Active: ${settings.customProxy.type.label} Proxy • Downloads Direct"
                            isConnected ->
                                "Active: ${telemetry.activeProfile.displayName} • Full Download Speed"
                            isConnecting -> "Establishing encrypted DNS tunnel…"
                            else -> "Zero-Google • Anti-Fingerprint • Encrypted DNS"
                        },
                        fontSize = 11.sp,
                        color = if (isConnected) EmeraldSuccess else TextSecondary
                    )
                }
            }

            // Live Ghost Privacy Score Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, scoreColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .clickable { showScoreChecks = !showScoreChecks }
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "GHOST PRIVACY SCORE",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = privacyScore.tier.label,
                            color = scoreColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.2.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${privacyScore.score}/100",
                            color = scoreColor,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            if (showScoreChecks) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = TextSecondary
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { privacyScore.score / 100f },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                    color = scoreColor,
                    trackColor = BorderSubtle
                )
                AnimatedVisibility(visible = showScoreChecks) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                        privacyScore.checks.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = (if (item.active) "✓ " else "○ ") + item.label,
                                    color = if (item.active) TextPrimary else TextTertiary,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = if (item.active) "+${item.points}" else "0/${item.points}",
                                    color = if (item.active) EmeraldSuccess else TextTertiary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    style = TextStyle(fontFeatureSettings = "tnum")
                                )
                            }
                        }
                    }
                }
            }

            // 1-Tap Shield Power Orb
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                if (isConnected) Color(0xFF0A261E) else Color(0xFF0C1C2E),
                                SurfaceElevated
                            )
                        )
                    )
                    .border(1.dp, accent.copy(alpha = if (isConnected) 0.55f else 0.25f), RoundedCornerShape(20.dp))
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(86.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = if (isConnected) 0.20f else 0.12f))
                            .border(2.dp, accent.copy(alpha = 0.7f), CircleShape)
                            .clickable { onTogglePrivacyPower() },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(accent, accent.copy(alpha = 0.75f))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = "Toggle Privacy Shield",
                                tint = OledBlack,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = when {
                            isConnected -> "PROTECTED"
                            isConnecting -> "CONNECTING…"
                            else -> "TAP FOR DNS SHIELD VPN"
                        },
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.4.sp
                    )
                    telemetry.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(err, color = CrimsonError, fontSize = 11.sp, textAlign = TextAlign.Center)
                    }
                }
            }

            // Telemetry Quad
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatTile("Blocked", totalBlockedCount.toString(), ElectricCyan, Modifier.weight(1f))
                StatTile("Params Cut", telemetry.trackersStrippedCount.toString(), AuroraViolet, Modifier.weight(1f))
                StatTile("DNS", telemetry.dnsQueriesHandled.toString(), if (isConnected) EmeraldSuccess else TextPrimary, Modifier.weight(1f))
                StatTile(
                    "Ping",
                    if (telemetry.latencyMs > 0) "${telemetry.latencyMs}ms" else "--",
                    EmeraldSuccess,
                    Modifier.weight(1f),
                    onClick = onTestLatency
                )
            }

            // DNS Server Profile Picker
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Dns, null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ENCRYPTED DNS PROFILE (DOH)", color = ElectricCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                    }
                    Text(
                        text = if (isTestingLatency) "Testing…" else "Test Ping",
                        color = ElectricCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(CyanGlow)
                            .clickable(enabled = !isTestingLatency) { onTestLatency() }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }

                val profileRows = PrivacyServerProfile.entries.chunked(2)
                profileRows.forEach { rowProfiles ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowProfiles.forEach { profile ->
                            val selected = settings.privacyProfile == profile && telemetry.mode != PrivacyMode.CUSTOM_PROXY
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) EmeraldGlow else SurfaceElevated)
                                    .border(
                                        1.dp,
                                        if (selected) EmeraldSuccess.copy(alpha = 0.7f) else BorderSubtle,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable { onSelectProfile(profile) }
                                    .padding(11.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        profile.shortName,
                                        color = if (selected) EmeraldSuccess else TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (selected) {
                                        Icon(Icons.Rounded.CheckCircle, null, tint = EmeraldSuccess, modifier = Modifier.size(15.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    profile.subtitle,
                                    color = TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Custom SOCKS5 / HTTP Proxy (Real IP-masking tunnel for users with their own proxy/VPS/Tor)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showProxySection = !showProxySection },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.VpnKey, null, tint = AuroraViolet, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Custom SOCKS5 / HTTP Proxy", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Route browser via your VPS, Tor (127.0.0.1:9050), or Clash", color = TextSecondary, fontSize = 10.sp)
                    }
                    Icon(
                        if (showProxySection) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = TextSecondary
                    )
                }

                AnimatedVisibility(visible = showProxySection) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Orbot / Tor Preset (127.0.0.1:9050)",
                                color = AuroraViolet,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(AuroraViolet.copy(alpha = 0.14f))
                                    .border(1.dp, AuroraViolet.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .clickable {
                                        val tor = CustomProxyConfig.ORBOT_TOR_PRESET
                                        proxyType = tor.type
                                        proxyHost = tor.host
                                        proxyPort = tor.port.toString()
                                        bypassDownloads = tor.bypassForDownloads
                                        onApplyCustomProxy(tor)
                                    }
                                    .padding(vertical = 8.dp)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ProxyType.entries.forEach { pt ->
                                val selected = proxyType == pt
                                Text(
                                    text = pt.label,
                                    color = if (selected) ElectricCyan else TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) CyanGlow else SurfaceHighlight)
                                        .border(1.dp, if (selected) ElectricCyan else BorderSubtle, RoundedCornerShape(10.dp))
                                        .clickable { proxyType = pt }
                                        .padding(vertical = 8.dp)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = proxyHost,
                                onValueChange = { proxyHost = it },
                                label = { Text("Host / IP") },
                                singleLine = true,
                                colors = proxyFieldColors(),
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                                value = proxyPort,
                                onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) proxyPort = it },
                                label = { Text("Port") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = proxyFieldColors(),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (proxyType == ProxyType.HTTP) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = proxyUser,
                                    onValueChange = { proxyUser = it },
                                    label = { Text("Username (opt)") },
                                    singleLine = true,
                                    colors = proxyFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = proxyPass,
                                    onValueChange = { proxyPass = it },
                                    label = { Text("Password (opt)") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    colors = proxyFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Keep downloads direct", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Text("Bypass proxy for max download speed", color = TextSecondary, fontSize = 10.sp)
                            }
                            Switch(
                                checked = bypassDownloads,
                                onCheckedChange = { bypassDownloads = it },
                                colors = SwitchDefaults.colors(checkedThumbColor = OledBlack, checkedTrackColor = EmeraldSuccess)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (telemetry.mode == PrivacyMode.CUSTOM_PROXY) {
                                Button(
                                    onClick = onDisconnectPrivacy,
                                    colors = ButtonDefaults.buttonColors(containerColor = SurfaceHighlight, contentColor = CrimsonError),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) { Text("Disable", fontWeight = FontWeight.Bold) }
                            }
                            Button(
                                onClick = {
                                    onApplyCustomProxy(
                                        CustomProxyConfig(
                                            type = proxyType,
                                            host = proxyHost.trim(),
                                            port = proxyPort.toIntOrNull() ?: 1080,
                                            username = proxyUser,
                                            password = proxyPass,
                                            bypassForDownloads = bypassDownloads
                                        )
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = OledBlack),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("Connect Proxy", fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }

            // Ghost Zero-Tracking Hardening Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, EmeraldSuccess.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("GHOST ZERO-TRACKING SHIELD", color = EmeraldSuccess, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                SheetToggle("Zero-Google Ghost Mode (SafeBrowsing Off)", settings.ghostPrivacyEnabled, onToggleGhostPrivacy)
                SheetToggle("Anti-Fingerprint (Canvas/WebGL/Audio)", settings.antiFingerprintEnabled, onToggleAntiFingerprint)
                SheetToggle("Block WebRTC IP Leaks", settings.webrtcBlockEnabled, onToggleWebrtcBlock)
                SheetToggle("Strip Tracking Params (utm, gclid, fbclid)", settings.stripTrackingParamsEnabled, onToggleStripParams)
                SheetToggle("Screen Stealth (FLAG_SECURE)", settings.screenStealthEnabled, onToggleScreenStealth)
                SheetToggle("Auto-Wipe Session on Exit", settings.autoWipeOnExit, onToggleAutoWipe)
                SheetToggle("Network Search Suggestions", settings.networkSuggestionsEnabled, onToggleNetworkSuggestions)
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = { onBurnAll(); onDismiss() },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonError.copy(alpha = 0.18f), contentColor = CrimsonError),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, CrimsonError.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                ) {
                    Icon(Icons.Rounded.LocalFireDepartment, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Burn / Nuke Session Now", fontWeight = FontWeight.Bold)
                }
            }

            // Built-in Ad & Tracker Blocker Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Shield, null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Ad & Tracker Shield", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(
                        text = "$totalRuleCount rules",
                        color = ElectricCyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(CyanGlow)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                if (!activeHost.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceHighlight)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(activeHost, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (isSiteAllowlisted) "Shield paused on this site" else "Blocked $tabBlockedCount item${if (tabBlockedCount == 1) "" else "s"} on this tab",
                                color = if (isSiteAllowlisted) TextTertiary else EmeraldSuccess,
                                fontSize = 10.sp
                            )
                        }
                        Switch(
                            checked = !isSiteAllowlisted,
                            onCheckedChange = { onToggleSiteShield() },
                            colors = SwitchDefaults.colors(checkedThumbColor = OledBlack, checkedTrackColor = EmeraldSuccess)
                        )
                    }
                }

                SheetToggle("Global Ad & Tracker Blocking", settings.adBlockEnabled, onToggleGlobalAdBlock)
                SheetToggle("Cosmetic Element Hiding (CSS)", settings.cosmeticFilteringEnabled, onToggleCosmeticFilter)
                SheetToggle("Popunder & Fake-Redirect Shield", settings.popupBlockerEnabled, onTogglePopupBlocker)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = filterUrl,
                        onValueChange = { filterUrl = it },
                        label = { Text("EasyList / Hosts URL") },
                        singleLine = true,
                        colors = proxyFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onUpdateFilterList(filterUrl) },
                        enabled = !isUpdatingFilters,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = OledBlack),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            color = accent,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(label, color = TextSecondary, fontSize = 10.sp)
    }
}

@Composable
private fun SheetToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(end = 10.dp)
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = OledBlack, checkedTrackColor = ElectricCyan)
        )
    }
}

@Composable
private fun proxyFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = ElectricCyan,
    unfocusedBorderColor = BorderSubtle,
    focusedLabelColor = ElectricCyan,
    unfocusedLabelColor = TextSecondary,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    cursorColor = ElectricCyan
)
