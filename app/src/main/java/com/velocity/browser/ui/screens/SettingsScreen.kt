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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.browser.BrowserSettings
import com.velocity.browser.browser.SearchEngine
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
    onBack: () -> Unit,
    onSearchEngineChanged: (SearchEngine) -> Unit,
    onAdBlockChanged: (Boolean) -> Unit,
    onPopupBlockerChanged: (Boolean) -> Unit,
    onHttpsOnlyChanged: (Boolean) -> Unit,
    onForceDarkChanged: (Boolean) -> Unit,
    onDesktopDefaultChanged: (Boolean) -> Unit,
    onDefaultThreadsChanged: (Int) -> Unit,
    onMaxConcurrentChanged: (Int) -> Unit,
    onWifiOnlyChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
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
            Text(
                text = "Settings",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                SectionCard(title = "Download Engine") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Default Parallel Threads", color = TextPrimary, fontSize = 14.sp)
                        Text(
                            "${settings.defaultThreadCount} streams",
                            color = ElectricCyan,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = settings.defaultThreadCount.toFloat(),
                        onValueChange = { onDefaultThreadsChanged(it.toInt()) },
                        valueRange = 1f..16f,
                        steps = 14,
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCyan,
                            activeTrackColor = ElectricCyan,
                            inactiveTrackColor = BorderSubtle
                        )
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Concurrent Downloads Limit", color = TextPrimary, fontSize = 14.sp)
                        Text(
                            "${settings.maxConcurrentDownloads}",
                            color = ElectricCyan,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = settings.maxConcurrentDownloads.toFloat(),
                        onValueChange = { onMaxConcurrentChanged(it.toInt()) },
                        valueRange = 1f..6f,
                        steps = 4,
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCyan,
                            activeTrackColor = ElectricCyan,
                            inactiveTrackColor = BorderSubtle
                        )
                    )

                    SettingToggleRow(
                        title = "Wi-Fi Only Downloads",
                        subtitle = "Pause downloads automatically on mobile data",
                        checked = settings.wifiOnlyDownloads,
                        onCheckedChange = onWifiOnlyChanged
                    )
                }
            }

            item {
                SectionCard(title = "Privacy & Shield") {
                    SettingToggleRow(
                        title = "Ad & Tracker Blocker",
                        subtitle = "Fast HashSet domain & URL pattern filter",
                        checked = settings.adBlockEnabled,
                        onCheckedChange = onAdBlockChanged
                    )
                    SettingToggleRow(
                        title = "Popup Blocker",
                        subtitle = "Block unwanted popunder and redirect tabs",
                        checked = settings.popupBlockerEnabled,
                        onCheckedChange = onPopupBlockerChanged
                    )
                    SettingToggleRow(
                        title = "HTTPS-Only Mode",
                        subtitle = "Upgrade insecure HTTP links to HTTPS automatically",
                        checked = settings.httpsOnlyMode,
                        onCheckedChange = onHttpsOnlyChanged
                    )
                }
            }

            item {
                SectionCard(title = "Browsing & Display") {
                    Text("Default Search Engine", color = TextPrimary, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SearchEngine.entries.forEach { engine ->
                            val selected = settings.searchEngine == engine
                            Text(
                                text = engine.displayName,
                                color = if (selected) ElectricCyan else TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) CyanGlow else SurfaceElevated)
                                    .border(
                                        1.dp,
                                        if (selected) ElectricCyan else BorderSubtle,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSearchEngineChanged(engine) }
                                    .padding(vertical = 10.dp, horizontal = 12.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingToggleRow(
                        title = "Force Dark Web Pages",
                        subtitle = "Apply algorithmic darkening to bright sites",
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Velocity Browser v1.0.0", color = TextSecondary, fontSize = 12.sp)
                    Text("Segmented Multi-Stream Engine • Exports to Downloads/VelocityBrowser/", color = TextSecondary, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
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
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextSecondary, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OledBlack,
                checkedTrackColor = ElectricCyan
            )
        )
    }
}
