package com.velocity.browser.media

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.OledBlack
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Fullscreen HTML5 video container with gesture controls:
 * - Left vertical drag: Brightness
 * - Right vertical drag: Media Volume
 * - Horizontal drag: Seek (-/+ seconds)
 * - Double-tap left/right: -10s / +10s seek
 * - Long-press: 2x playback speed
 * - Top pills: PiP, Background Audio toggle, and Exit
 */
@Composable
fun FullscreenVideoOverlay(
    customView: View,
    backgroundAudioEnabled: Boolean,
    onToggleBackgroundAudio: () -> Unit,
    onEnterPip: () -> Unit,
    onSeekBySeconds: (Int) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    var showControls by remember { mutableStateOf(true) }
    var hudText by remember { mutableStateOf<String?>(null) }
    var is2xSpeed by remember { mutableStateOf(false) }
    var brightness by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it in 0.01f..1f } ?: 0.5f
        )
    }
    var accumulatedSeekPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(hudText) {
        if (hudText != null) {
            delay(900L)
            hudText = null
        }
    }

    LaunchedEffect(showControls) {
        if (showControls) {
            delay(3500L)
            showControls = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = {
                (customView.parent as? ViewGroup)?.removeView(customView)
                customView
            },
            modifier = Modifier.fillMaxSize()
        )

        // Transparent gesture surface
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { showControls = !showControls },
                        onDoubleTap = { offset ->
                            val isLeft = offset.x < size.width / 2f
                            if (isLeft) {
                                onSeekBySeconds(-10)
                                hudText = "« -10s"
                            } else {
                                onSeekBySeconds(10)
                                hudText = "+10s »"
                            }
                        },
                        onLongPress = {
                            is2xSpeed = true
                            onSetPlaybackSpeed(2.0f)
                        },
                        onPress = {
                            tryAwaitRelease()
                            if (is2xSpeed) {
                                is2xSpeed = false
                                onSetPlaybackSpeed(1.0f)
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { accumulatedSeekPx = 0f },
                        onDragEnd = {
                            val sec = (accumulatedSeekPx / 18f).toInt()
                            if (abs(sec) >= 2) {
                                onSeekBySeconds(sec)
                                hudText = if (sec > 0) "Seek +${sec}s" else "Seek ${sec}s"
                            }
                            accumulatedSeekPx = 0f
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val isHorizontal = abs(dragAmount.x) > abs(dragAmount.y)
                            if (isHorizontal) {
                                accumulatedSeekPx += dragAmount.x
                                val preview = (accumulatedSeekPx / 18f).toInt()
                                if (abs(preview) >= 1) {
                                    hudText = if (preview > 0) "+${preview}s" else "${preview}s"
                                }
                            } else {
                                val deltaRatio = -dragAmount.y / (size.height.coerceAtLeast(1) * 0.6f)
                                if (change.position.x < size.width / 2f) {
                                    brightness = (brightness + deltaRatio).coerceIn(0.05f, 1f)
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = brightness
                                        win.attributes = lp
                                    }
                                    hudText = "Brightness ${(brightness * 100).toInt()}%"
                                } else {
                                    val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val step = if (deltaRatio > 0) 1 else if (deltaRatio < 0) -1 else 0
                                    if (abs(dragAmount.y) > 12f && step != 0) {
                                        val next = (current + step).coerceIn(0, maxVolume)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                        hudText = "Volume ${(next * 100 / maxVolume)}%"
                                    }
                                }
                            }
                        }
                    )
                }
        )

        // 2x Speed Pill
        AnimatedVisibility(
            visible = is2xSpeed,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 64.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(ElectricCyan)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.FastForward, null, tint = OledBlack, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("2x Speed", color = OledBlack, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Gesture Feedback HUD
        AnimatedVisibility(
            visible = hudText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val txt = hudText.orEmpty()
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    txt.startsWith("Brightness") -> Icon(Icons.Rounded.Brightness6, null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                    txt.startsWith("Volume") -> Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(txt, color = ElectricCyan, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Top action pills (PiP, Background Audio, Close)
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black.copy(alpha = 0.7f))
                        .clickable { onExit() }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Close, "Exit", tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Exit", color = Color.White, fontSize = 12.sp)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                if (backgroundAudioEnabled) ElectricCyan else Color.Black.copy(alpha = 0.7f)
                            )
                            .clickable { onToggleBackgroundAudio() }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Headphones,
                            "Bg Audio",
                            tint = if (backgroundAudioEnabled) OledBlack else Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "Bg Audio",
                            color = if (backgroundAudioEnabled) OledBlack else Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.Black.copy(alpha = 0.7f))
                            .clickable { onEnterPip() }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PictureInPictureAlt, "PiP", tint = ElectricCyan, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("PiP", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
