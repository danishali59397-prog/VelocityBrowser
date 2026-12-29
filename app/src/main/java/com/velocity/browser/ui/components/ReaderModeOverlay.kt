package com.velocity.browser.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.browser.ReaderArticle
import com.velocity.browser.browser.ReaderTheme
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.TextSecondary

@Composable
fun ReaderModeOverlay(
    article: ReaderArticle,
    themeId: String,
    fontSizeSp: Int,
    onThemeChange: (String) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onSaveOffline: () -> Unit,
    onClose: () -> Unit
) {
    val activeTheme = ReaderTheme.entries.firstOrNull { it.id == themeId } ?: ReaderTheme.OLED
    val bgColor = remember(activeTheme) { Color(activeTheme.bgHex) }
    val textColor = remember(activeTheme) { Color(activeTheme.textHex) }
    val secondaryColor = remember(activeTheme) { Color(activeTheme.secondaryHex) }
    val scrollState = rememberScrollState()

    var autoScrollActive by remember { mutableStateOf(false) }
    var autoScrollSpeed by remember { mutableFloatStateOf(1.2f) } // 0.5x..5.0x
    var showControls by remember { mutableStateOf(true) }

    LaunchedEffect(autoScrollActive, autoScrollSpeed) {
        if (!autoScrollActive) return@LaunchedEffect
        var lastNs = 0L
        while (autoScrollActive) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val deltaSec = ((now - lastNs) / 1_000_000_000f).coerceAtMost(0.1f)
                    scrollState.let { state ->
                        if (state.value >= state.maxValue && state.maxValue > 0) {
                            autoScrollActive = false
                        }
                    }
                    lastNs = now
                    deltaSec
                } else {
                    lastNs = now
                    0f
                }
            }
            if (autoScrollActive) {
                val pxStep = 0.85f * autoScrollSpeed
                val consumed = scrollState.scrollBy(pxStep)
                if (consumed == 0f && scrollState.value >= scrollState.maxValue && scrollState.maxValue > 0) {
                    autoScrollActive = false
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .clickable(
                    interactionSource = null,
                    indication = null
                ) { showControls = !showControls }
                .padding(horizontal = 22.dp, vertical = 28.dp)
        ) {
            Spacer(modifier = Modifier.height(42.dp))
            Text(
                text = article.title,
                color = textColor,
                fontSize = (fontSizeSp + 7).sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Serif,
                lineHeight = (fontSizeSp + 14).sp
            )
            if (article.byline.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = article.byline,
                    color = secondaryColor,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = secondaryColor.copy(alpha = 0.25f))
            Spacer(modifier = Modifier.height(20.dp))

            article.blocks.forEach { paragraph ->
                Text(
                    text = paragraph,
                    color = textColor,
                    fontSize = fontSizeSp.sp,
                    fontFamily = FontFamily.Serif,
                    lineHeight = (fontSizeSp * 1.62f).sp
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            if (article.blocks.isEmpty()) {
                Text(
                    text = "No readable article text was detected on this page.",
                    color = secondaryColor,
                    fontSize = 15.sp
                )
            }
            Spacer(modifier = Modifier.height(120.dp))
        }

        // Top bar
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                color = SurfaceDark.copy(alpha = 0.94f),
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "Exit Reader", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Reader Mode",
                            color = ElectricCyan,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = article.byline.ifBlank { article.url },
                            color = TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onSaveOffline) {
                        Icon(
                            Icons.Rounded.DownloadDone,
                            contentDescription = "Save Offline",
                            tint = ElectricCyan
                        )
                    }
                }
            }
        }

        // Bottom typography + auto-scroll dock
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = SurfaceDark.copy(alpha = 0.96f),
                shadowElevation = 10.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Theme chips
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ReaderTheme.entries.forEach { t ->
                                val selected = t == activeTheme
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (selected) ElectricCyan.copy(alpha = 0.2f)
                                            else Color.White.copy(alpha = 0.06f)
                                        )
                                        .clickable { onThemeChange(t.id) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = t.label,
                                        color = if (selected) ElectricCyan else Color.White.copy(alpha = 0.8f),
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }

                        // Font size stepper
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.TextFields,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            IconButton(
                                onClick = { onFontSizeChange((fontSizeSp - 1).coerceIn(13, 28)) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Smaller", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                            Text(
                                text = "${fontSizeSp}",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            IconButton(
                                onClick = { onFontSizeChange((fontSizeSp + 1).coerceIn(13, 28)) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Larger", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    if (autoScrollActive) ElectricCyan else Color.White.copy(alpha = 0.1f)
                                )
                                .clickable { autoScrollActive = !autoScrollActive },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (autoScrollActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Auto-scroll",
                                tint = if (autoScrollActive) Color(0xFF0A0D14) else Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Auto-Scroll ${String.format("%.1f", autoScrollSpeed)}x",
                            color = if (autoScrollActive) ElectricCyan else TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.width(96.dp)
                        )
                        Slider(
                            value = autoScrollSpeed,
                            onValueChange = { autoScrollSpeed = it },
                            valueRange = 0.5f..5.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = ElectricCyan,
                                activeTrackColor = ElectricCyan,
                                inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
