package com.velocity.browser.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.data.DownloadEntity
import com.velocity.browser.downloader.ChecksumUiState
import com.velocity.browser.downloader.DownloadStatus
import com.velocity.browser.downloader.DownloadUtils
import com.velocity.browser.downloader.SpeedSample
import com.velocity.browser.ui.components.AddDownloadDialog
import com.velocity.browser.ui.components.SpeedGraphCanvas
import com.velocity.browser.ui.theme.AmberWarning
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CrimsonError
import com.velocity.browser.ui.theme.CyanGlow
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.EmeraldSuccess
import com.velocity.browser.ui.theme.OledBlack
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.SurfaceElevated
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary

@Composable
fun DownloadsScreen(
    downloads: List<DownloadEntity>,
    speedHistory: List<SpeedSample>,
    totalSpeedBytesPerSec: Long,
    activeCount: Int,
    defaultThreads: Int,
    defaultWifiOnly: Boolean,
    checksumState: ChecksumUiState?,
    onBack: () -> Unit,
    onAddManualDownload: (url: String, customName: String, threads: Int, wifiOnly: Boolean) -> Unit,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onThreadCountChanged: (Long, Int) -> Unit,
    onWifiOnlyChanged: (Long, Boolean) -> Unit,
    onRename: (Long, String) -> Unit,
    onOpenFile: (DownloadEntity) -> Unit,
    onShareFile: (DownloadEntity) -> Unit,
    onOpenChecksum: (DownloadEntity) -> Unit,
    onCloseChecksum: () -> Unit,
    onRunChecksum: (Long, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DownloadEntity?>(null) }

    val activeItems = remember(downloads) {
        downloads.filter {
            val s = DownloadStatus.fromWire(it.status)
            s == DownloadStatus.QUEUED || s == DownloadStatus.PROBING || s == DownloadStatus.DOWNLOADING
        }
    }
    val pausedItems = remember(downloads) {
        downloads.filter {
            val s = DownloadStatus.fromWire(it.status)
            s == DownloadStatus.PAUSED || s == DownloadStatus.WAITING_WIFI ||
                s == DownloadStatus.FAILED || s == DownloadStatus.CANCELLED
        }
    }
    val completedItems = remember(downloads) {
        downloads.filter { DownloadStatus.fromWire(it.status) == DownloadStatus.COMPLETED }
    }

    val shownItems = when (selectedTab) {
        0 -> activeItems
        1 -> pausedItems
        else -> completedItems
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = OledBlack,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = ElectricCyan,
                contentColor = OledBlack,
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add Download URL")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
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
                    text = "Turbo Downloads",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }

            SpeedGraphCanvas(
                samples = speedHistory,
                currentSpeedBytesPerSec = totalSpeedBytesPerSec,
                activeCount = activeCount,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
            )

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = SurfaceDark,
                contentColor = ElectricCyan,
                indicator = { positions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(positions[selectedTab]),
                        color = ElectricCyan
                    )
                }
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Active (${activeItems.size})", fontSize = 12.sp) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Paused (${pausedItems.size})", fontSize = 12.sp) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Done (${completedItems.size})", fontSize = 12.sp) }
                )
            }

            if (shownItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = when (selectedTab) {
                                0 -> "No active downloads"
                                1 -> "No paused or failed downloads"
                                else -> "No completed files yet"
                            },
                            color = TextSecondary,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tap + to paste a direct link",
                            color = ElectricCyan,
                            fontSize = 12.sp
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 12.dp,
                        bottom = 88.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(shownItems, key = { it.id }) { entity ->
                        DownloadCard(
                            entity = entity,
                            onPause = { onPause(entity.id) },
                            onResume = { onResume(entity.id) },
                            onCancel = { onCancel(entity.id) },
                            onDelete = { onDelete(entity.id) },
                            onThreadCountChanged = { onThreadCountChanged(entity.id, it) },
                            onWifiOnlyChanged = { onWifiOnlyChanged(entity.id, it) },
                            onRenameClick = { renameTarget = entity },
                            onOpen = { onOpenFile(entity) },
                            onShare = { onShareFile(entity) },
                            onVerifySha256 = { onOpenChecksum(entity) }
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddDownloadDialog(
            defaultThreads = defaultThreads,
            defaultWifiOnly = defaultWifiOnly,
            onDismiss = { showAddDialog = false },
            onConfirm = onAddManualDownload
        )
    }

    renameTarget?.let { target ->
        RenameDownloadDialog(
            initialName = target.fileName,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                onRename(target.id, newName)
                renameTarget = null
            }
        )
    }

    checksumState?.let { state ->
        ChecksumVerifierDialog(
            state = state,
            onDismiss = onCloseChecksum,
            onVerify = { expected -> onRunChecksum(state.downloadId, expected) }
        )
    }
}

@Composable
private fun DownloadCard(
    entity: DownloadEntity,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onThreadCountChanged: (Int) -> Unit,
    onWifiOnlyChanged: (Boolean) -> Unit,
    onRenameClick: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onVerifySha256: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var sliderThreads by remember(entity.threadCount) { mutableFloatStateOf(entity.threadCount.toFloat()) }

    val status = DownloadStatus.fromWire(entity.status)
    val progress = if (entity.totalBytes > 0L) {
        (entity.downloadedBytes.toFloat() / entity.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val pct = (progress * 100f).toInt()
    val remaining = (entity.totalBytes - entity.downloadedBytes).coerceAtLeast(0L)
    val eta = if (status == DownloadStatus.DOWNLOADING) {
        DownloadUtils.formatEta(remaining, entity.speedBytesPerSec)
    } else "--"

    val statusColor = when (status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.PROBING, DownloadStatus.QUEUED -> ElectricCyan
        DownloadStatus.COMPLETED -> EmeraldSuccess
        DownloadStatus.WAITING_WIFI, DownloadStatus.PAUSED -> AmberWarning
        DownloadStatus.FAILED, DownloadStatus.CANCELLED -> CrimsonError
    }

    val ext = DownloadUtils.extractFileExtension(entity.fileName)
    val fileIcon = when (ext) {
        "mp4", "mkv", "webm", "mov", "avi" -> Icons.Rounded.VideoLibrary
        "mp3", "m4a", "flac", "wav", "ogg" -> Icons.Rounded.MusicNote
        "apk", "xapk", "apkm" -> Icons.Rounded.Android
        "zip", "rar", "7z", "tar", "gz", "iso" -> Icons.Rounded.FolderZip
        "pdf", "epub", "doc", "docx" -> Icons.Rounded.Description
        else -> Icons.Rounded.InsertDriveFile
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceDark)
            .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(statusColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(fileIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(21.dp))
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entity.fileName,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${entity.threadCount}T",
                        color = ElectricCyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(CyanGlow)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                    if (entity.wifiOnly) {
                        Icon(Icons.Rounded.Wifi, "Wi-Fi only", tint = AmberWarning, modifier = Modifier.size(12.dp))
                    }
                    Text(
                        text = when (status) {
                            DownloadStatus.DOWNLOADING -> "${DownloadUtils.formatSpeed(entity.speedBytesPerSec)} • ETA $eta"
                            DownloadStatus.PROBING -> "Probing server…"
                            DownloadStatus.QUEUED -> "Queued"
                            DownloadStatus.WAITING_WIFI -> "Waiting for Wi-Fi"
                            DownloadStatus.PAUSED -> "Paused ($pct%)"
                            DownloadStatus.COMPLETED -> "Completed • ${DownloadUtils.formatBytes(entity.downloadedBytes)}"
                            DownloadStatus.FAILED -> "Failed"
                            DownloadStatus.CANCELLED -> "Cancelled"
                        },
                        color = statusColor,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Details",
                    tint = TextSecondary
                )
            }
        }

        if (status != DownloadStatus.COMPLETED) {
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = statusColor,
                trackColor = BorderSubtle
            )
            Spacer(modifier = Modifier.height(5.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${DownloadUtils.formatBytes(entity.downloadedBytes)} / ${DownloadUtils.formatBytes(entity.totalBytes)}",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                Text(
                    text = if (entity.supportsRanges) "Multi-Range • $pct%" else "Single-Stream • $pct%",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
        }

        entity.errorMessage?.takeIf { it.isNotBlank() && status != DownloadStatus.COMPLETED }?.let { err ->
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = err, color = CrimsonError, fontSize = 11.sp, maxLines = 2)
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (status) {
                DownloadStatus.DOWNLOADING, DownloadStatus.PROBING, DownloadStatus.QUEUED -> {
                    ActionChip("Pause", Icons.Rounded.Pause, ElectricCyan, onPause)
                    Spacer(modifier = Modifier.width(6.dp))
                    ActionChip("Cancel", Icons.Rounded.Close, CrimsonError, onCancel)
                }
                DownloadStatus.PAUSED, DownloadStatus.WAITING_WIFI, DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                    ActionChip("Resume", Icons.Rounded.PlayArrow, ElectricCyan, onResume)
                    Spacer(modifier = Modifier.width(6.dp))
                    ActionChip("Delete", Icons.Rounded.Delete, CrimsonError, onDelete)
                }
                DownloadStatus.COMPLETED -> {
                    val isApk = entity.fileName.lowercase().endsWith(".apk")
                    ActionChip(if (isApk) "Install" else "Open", Icons.AutoMirrored.Rounded.OpenInNew, ElectricCyan, onOpen)
                    Spacer(modifier = Modifier.width(6.dp))
                    ActionChip("Share", Icons.Rounded.Share, TextPrimary, onShare)
                    Spacer(modifier = Modifier.width(6.dp))
                    ActionChip("SHA-256", Icons.Rounded.VerifiedUser, EmeraldSuccess, onVerifySha256)
                }
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceElevated)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (status != DownloadStatus.COMPLETED) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Threads (applied on resume)", color = TextSecondary, fontSize = 11.sp)
                        Text(
                            "${sliderThreads.toInt()}",
                            color = ElectricCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = sliderThreads,
                        onValueChange = { sliderThreads = it },
                        onValueChangeFinished = { onThreadCountChanged(sliderThreads.toInt()) },
                        valueRange = 1f..16f,
                        steps = 14,
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCyan,
                            activeTrackColor = ElectricCyan,
                            inactiveTrackColor = BorderSubtle
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Wi-Fi only", color = TextPrimary, fontSize = 12.sp)
                        Switch(
                            checked = entity.wifiOnly,
                            onCheckedChange = onWifiOnlyChanged,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = OledBlack,
                                checkedTrackColor = ElectricCyan
                            )
                        )
                    }
                }
                Text(
                    text = entity.url,
                    color = TextSecondary,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionChip("Rename", Icons.Rounded.Edit, TextPrimary, onRenameClick)
                    if (status == DownloadStatus.COMPLETED) {
                        ActionChip("Delete", Icons.Rounded.Delete, CrimsonError, onDelete)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderSubtle, RoundedCornerShape(9.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RenameDownloadDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("Rename File", color = TextPrimary) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ElectricCyan,
                    unfocusedBorderColor = BorderSubtle,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
        },
        confirmButton = {
            Button(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = OledBlack)
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun ChecksumVerifierDialog(
    state: ChecksumUiState,
    onDismiss: () -> Unit,
    onVerify: (String) -> Unit
) {
    var expected by remember(state.downloadId) { mutableStateOf(state.expectedHash) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("SHA-256 Verifier", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(state.fileName, color = TextSecondary, fontSize = 12.sp, maxLines = 1)
                OutlinedTextField(
                    value = expected,
                    onValueChange = { expected = it },
                    label = { Text("Expected SHA-256 (optional)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (state.isComputing) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = ElectricCyan,
                        trackColor = BorderSubtle
                    )
                }
                state.actualHash?.let { actual ->
                    Text(
                        text = actual,
                        color = when (state.matches) {
                            true -> EmeraldSuccess
                            false -> CrimsonError
                            null -> ElectricCyan
                        },
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    state.matches?.let { matched ->
                        Text(
                            text = if (matched) "Checksum MATCHES" else "Checksum MISMATCH!",
                            color = if (matched) EmeraldSuccess else CrimsonError,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                state.error?.let {
                    Text(it, color = CrimsonError, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = TextSecondary) }
        },
        confirmButton = {
            Button(
                onClick = { onVerify(expected) },
                enabled = !state.isComputing,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = OledBlack)
            ) {
                Text("Verify", fontWeight = FontWeight.Bold)
            }
        }
    )
}
