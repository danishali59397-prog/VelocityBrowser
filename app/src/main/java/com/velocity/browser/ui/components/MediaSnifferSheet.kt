package com.velocity.browser.ui.components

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stream
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.adblock.DetectedMedia
import com.velocity.browser.adblock.MediaCategory
import com.velocity.browser.downloader.DownloadUtils
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CyanGlow
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.EmeraldSuccess
import com.velocity.browser.ui.theme.OledBlack
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.SurfaceElevated
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaSnifferSheet(
    mediaList: List<DetectedMedia>,
    threadCount: Int,
    onDismiss: () -> Unit,
    onTurboDownload: (DetectedMedia) -> Unit,
    onBatchDownload: (List<DetectedMedia>) -> Unit = { list -> list.forEach(onTurboDownload) },
    onPlayStream: ((DetectedMedia) -> Unit)? = null,
    onRescanPage: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val selectedUrls = remember(mediaList.size) { mutableStateListOf<String>() }
    val allSelected = mediaList.isNotEmpty() && selectedUrls.size == mediaList.size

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
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Bolt, null, tint = ElectricCyan, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Batch Link Grabber (${mediaList.size})",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (onRescanPage != null) {
                    IconButton(onClick = onRescanPage, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Refresh, "Rescan Page", tint = ElectricCyan, modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "${threadCount}T",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = ElectricCyan,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(CyanGlow)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            if (mediaList.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(
                        onClick = {
                            if (allSelected) {
                                selectedUrls.clear()
                            } else {
                                selectedUrls.clear()
                                selectedUrls.addAll(mediaList.map { it.url })
                            }
                        }
                    ) {
                        Text(
                            text = if (allSelected) "Clear Selection" else "Select All (${mediaList.size})",
                            color = ElectricCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (selectedUrls.isNotEmpty()) {
                        Button(
                            onClick = {
                                val batch = mediaList.filter { it.url in selectedUrls }
                                onBatchDownload(batch)
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricCyan,
                                contentColor = OledBlack
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "Download (${selectedUrls.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (mediaList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "No downloadable links detected yet.",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                        if (onRescanPage != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(onClick = onRescanPage) {
                                Text("Scan Active Page", color = ElectricCyan, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    items(mediaList, key = { it.url }) { media ->
                        val isSelected = media.url in selectedUrls
                        val isPlayable = media.category == MediaCategory.VIDEO ||
                            media.category == MediaCategory.AUDIO ||
                            media.category == MediaCategory.HLS_STREAM
                        val icon = when (media.category) {
                            MediaCategory.VIDEO -> Icons.Rounded.VideoLibrary
                            MediaCategory.HLS_STREAM -> Icons.Rounded.Stream
                            MediaCategory.AUDIO -> Icons.Rounded.MusicNote
                            MediaCategory.APK -> Icons.Rounded.Android
                            MediaCategory.ARCHIVE -> Icons.Rounded.FolderZip
                            MediaCategory.DOCUMENT -> Icons.Rounded.Description
                            MediaCategory.OTHER -> Icons.AutoMirrored.Rounded.InsertDriveFile
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isSelected) CyanGlow else SurfaceElevated)
                                .border(
                                    1.dp,
                                    if (isSelected) ElectricCyan.copy(alpha = 0.6f) else BorderSubtle,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    if (isSelected) selectedUrls.remove(media.url) else selectedUrls.add(media.url)
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        if (!isSelected) selectedUrls.add(media.url)
                                    } else {
                                        selectedUrls.remove(media.url)
                                    }
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = ElectricCyan,
                                    checkmarkColor = OledBlack,
                                    uncheckedColor = TextSecondary
                                ),
                                modifier = Modifier.size(30.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CyanGlow),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(icon, contentDescription = media.category.label, tint = ElectricCyan, modifier = Modifier.size(19.dp))
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = media.fileName,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = buildString {
                                        append(if (media.isHls) "HLS" else media.extension.uppercase())
                                        if (!media.resolutionHint.isNullOrBlank()) {
                                            append(" • ")
                                            append(media.resolutionHint)
                                        }
                                        append(" • ")
                                        append(media.category.label)
                                        if (media.contentLength > 0L) {
                                            append(" • ")
                                            append(DownloadUtils.formatBytes(media.contentLength))
                                        }
                                    },
                                    color = TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                            if (isPlayable && onPlayStream != null) {
                                IconButton(
                                    onClick = {
                                        onPlayStream(media)
                                        onDismiss()
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, "Play Stream", tint = EmeraldSuccess, modifier = Modifier.size(22.dp))
                                }
                            }
                            Spacer(modifier = Modifier.width(2.dp))
                            Button(
                                onClick = {
                                    onTurboDownload(media)
                                    onDismiss()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricCyan,
                                    contentColor = OledBlack
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text(
                                    text = if (media.isHls) "Qual" else "Get",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
