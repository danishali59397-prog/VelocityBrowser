package com.velocity.browser.media

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.CyanGlow
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.EmeraldSuccess
import com.velocity.browser.ui.theme.OledBlack
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

@Immutable
data class PlayerLaunchRequest(
    val uri: Uri,
    val title: String,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = false,
    val tempCleanupPath: String? = null
)

private val SPEED_STEPS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)

/**
 * Built-in Pro AndroidX Media3 (ExoPlayer) overlay supporting local/vault files, direct video/audio,
 * and HLS (.m3u8) streams with headers, 0.5x–3.0x speed, screen lock, double-tap ±10s seek,
 * vertical swipe brightness/volume gestures, embedded + external (.srt/.vtt) captions, PiP,
 * and background audio playback.
 */
@OptIn(UnstableApi::class)
@Composable
fun VelocityMediaPlayerOverlay(
    request: PlayerLaunchRequest,
    backgroundAudioEnabled: Boolean,
    onToggleBackgroundAudio: () -> Unit,
    onEnterPip: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    var isLocked by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var showSpeedPicker by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(true) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var boostPercent by remember { mutableStateOf(100) } // 100%..200% via LoudnessEnhancer
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var captionsEnabled by remember { mutableStateOf(true) }
    var gestureHud by remember { mutableStateOf<String?>(null) }
    var brightness by remember { mutableFloatStateOf(0.6f) }

    val playbackPrefs = remember {
        context.getSharedPreferences("velocity_playback_pos", Context.MODE_PRIVATE)
    }
    val positionKey = remember(request.uri, request.title, request.tempCleanupPath) {
        if (request.tempCleanupPath != null) "vault_${request.title.hashCode()}"
        else "uri_${request.uri.toString().hashCode()}"
    }

    val exoPlayer = remember(request.uri) {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(request.headers)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .build().apply {
                val item = MediaItem.Builder()
                    .setUri(request.uri)
                    .apply {
                        if (request.isHls) setMimeType(MimeTypes.APPLICATION_M3U8)
                    }
                    .build()
                setMediaItem(item)
                prepare()
                val savedPos = playbackPrefs.getLong(positionKey, 0L)
                if (savedPos > 5_000L) {
                    seekTo(savedPos)
                    gestureHud = "Resumed at ${formatPlayerTime(savedPos)}"
                }
                playWhenReady = true
            }
    }

    val loudnessEnhancer = remember(exoPlayer) {
        runCatching {
            android.media.audiofx.LoudnessEnhancer(exoPlayer.audioSessionId).apply {
                enabled = false
                setTargetGain(0)
            }
        }.getOrNull()
    }

    LaunchedEffect(boostPercent, loudnessEnhancer) {
        runCatching {
            val gainMb = ((boostPercent - 100) * 10).coerceIn(0, 1000)
            loudnessEnhancer?.setTargetGain(gainMb)
            loudnessEnhancer?.enabled = boostPercent > 100
        }
    }

    val subtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { subUri ->
        if (subUri != null) {
            val mime = if (subUri.toString().lowercase(Locale.ROOT).endsWith(".vtt")) {
                MimeTypes.TEXT_VTT
            } else {
                MimeTypes.APPLICATION_SUBRIP
            }
            val subConfig = MediaItem.SubtitleConfiguration.Builder(subUri)
                .setMimeType(mime)
                .setLanguage("en")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            val curPos = exoPlayer.currentPosition
            val updated = MediaItem.Builder()
                .setUri(request.uri)
                .apply { if (request.isHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
                .setSubtitleConfigurations(listOf(subConfig))
                .build()
            exoPlayer.setMediaItem(updated, curPos)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            captionsEnabled = true
            gestureHud = "Subtitle loaded"
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            val finalPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val totalDur = exoPlayer.duration.coerceAtLeast(0L)
            if (totalDur > 0L && finalPos < totalDur - 5_000L && finalPos > 5_000L) {
                playbackPrefs.edit().putLong(positionKey, finalPos).apply()
            } else if (totalDur > 0L && finalPos >= totalDur - 5_000L) {
                playbackPrefs.edit().remove(positionKey).apply()
            }
            runCatching { loudnessEnhancer?.release() }
            exoPlayer.removeListener(listener)
            if (backgroundAudioEnabled && exoPlayer.isPlaying) {
                BackgroundAudioService.start(context, request.title)
            }
            exoPlayer.release()
            request.tempCleanupPath?.let { path -> runCatching { File(path).delete() } }
        }
    }

    LaunchedEffect(exoPlayer) {
        var tick = 0
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            if (++tick % 14 == 0 && durationMs > 0L && positionMs > 5_000L) {
                playbackPrefs.edit().putLong(positionKey, positionMs).apply()
            }
            delay(350L)
        }
    }

    LaunchedEffect(gestureHud) {
        if (gestureHud != null) {
            delay(1100L)
            gestureHud = null
        }
    }

    LaunchedEffect(showControls, isLocked, showSpeedPicker) {
        if (showControls && !isLocked && !showSpeedPicker) {
            delay(4000L)
            showControls = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isLocked) {
                detectTapGestures(
                    onTap = {
                        showControls = !showControls
                        showSpeedPicker = false
                    },
                    onDoubleTap = { offset ->
                        if (isLocked) return@detectTapGestures
                        val delta = if (offset.x < size.width / 2f) -10_000L else 10_000L
                        val target = (exoPlayer.currentPosition + delta).coerceIn(0L, exoPlayer.duration.coerceAtLeast(0L))
                        exoPlayer.seekTo(target)
                        gestureHud = if (delta < 0) "-10s" else "+10s"
                    }
                )
            }
            .pointerInput(isLocked) {
                detectVerticalDragGestures { change, dragAmount ->
                    if (isLocked) return@detectVerticalDragGestures
                    val deltaNorm = (-dragAmount / size.height.coerceAtLeast(1)) * 1.4f
                    if (change.position.x < size.width / 2f) {
                        brightness = (brightness + deltaNorm).coerceIn(0.05f, 1.0f)
                        activity?.window?.let { win ->
                            val lp = win.attributes
                            lp.screenBrightness = brightness
                            win.attributes = lp
                        }
                        gestureHud = "Brightness ${(brightness * 100).toInt()}%"
                    } else if (audioManager != null) {
                        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val next = (cur + if (deltaNorm > 0) 1 else -1).coerceIn(0, max)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                        gestureHud = "Volume ${(next * 100 / max)}%"
                    }
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { it.player = exoPlayer },
            modifier = Modifier.fillMaxSize()
        )

        // Gesture / Feedback HUD
        AnimatedVisibility(
            visible = gestureHud != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xCC070A10))
                    .border(1.dp, ElectricCyan.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val label = gestureHud.orEmpty()
                if (label.startsWith("Brightness")) {
                    Icon(Icons.Rounded.BrightnessHigh, null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                } else if (label.startsWith("Volume")) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(label, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Screen-lock minimal unlock pill
        if (isLocked && showControls) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(18.dp)
                    .clip(CircleShape)
                    .background(Color(0xBB070A10))
                    .border(1.dp, ElectricCyan, CircleShape)
                    .clickable { isLocked = false }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lock, "Unlock", tint = ElectricCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Unlock", color = ElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Full Controls Overlay
        AnimatedVisibility(
            visible = showControls && !isLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color(0xCC070A10), Color.Transparent)))
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close player", tint = TextPrimary)
                    }
                    Text(
                        text = request.title,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (boostPercent > 100) "${boostPercent}%" else "Boost",
                        color = if (boostPercent > 100) Color(0xFF0A0D14) else TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (boostPercent > 100) ElectricCyan else Color(0x55FFFFFF))
                            .clickable {
                                boostPercent = when (boostPercent) {
                                    100 -> 125
                                    125 -> 150
                                    150 -> 175
                                    175 -> 200
                                    else -> 100
                                }
                                gestureHud = if (boostPercent > 100) "Audio Boost $boostPercent%" else "Audio Boost Off"
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    IconButton(onClick = { subtitleLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*")) }) {
                        Icon(
                            Icons.Rounded.ClosedCaption,
                            "Load subtitle",
                            tint = if (captionsEnabled) ElectricCyan else TextSecondary
                        )
                    }
                    IconButton(onClick = onToggleBackgroundAudio) {
                        Icon(
                            Icons.Rounded.Headphones,
                            "Background audio",
                            tint = if (backgroundAudioEnabled) EmeraldSuccess else TextSecondary
                        )
                    }
                    IconButton(onClick = onEnterPip) {
                        Icon(Icons.Rounded.PictureInPictureAlt, "PiP", tint = TextPrimary)
                    }
                    IconButton(onClick = { isLocked = true }) {
                        Icon(Icons.Rounded.LockOpen, "Lock controls", tint = TextPrimary)
                    }
                }

                // Center Transport Controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                            gestureHud = "-10s"
                        },
                        modifier = Modifier.size(54.dp).clip(CircleShape).background(Color(0x88070A10))
                    ) {
                        Icon(Icons.Rounded.Replay10, "Back 10s", tint = TextPrimary, modifier = Modifier.size(30.dp))
                    }
                    IconButton(
                        onClick = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        },
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(ElectricCyan)
                    ) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            "Play/Pause",
                            tint = OledBlack,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            val maxDur = exoPlayer.duration.coerceAtLeast(0L)
                            exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(maxDur))
                            gestureHud = "+10s"
                        },
                        modifier = Modifier.size(54.dp).clip(CircleShape).background(Color(0x88070A10))
                    ) {
                        Icon(Icons.Rounded.Forward10, "Forward 10s", tint = TextPrimary, modifier = Modifier.size(30.dp))
                    }
                }

                // Bottom Bar: Scrubber + Speed Picker + CC toggle
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD070A10))))
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    if (showSpeedPicker) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(SurfaceDark)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                                .padding(6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            SPEED_STEPS.forEach { sp ->
                                val selected = playbackSpeed == sp
                                Text(
                                    text = "${if (sp % 1f == 0f) sp.toInt().toString() else sp.toString()}x",
                                    color = if (selected) OledBlack else TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) ElectricCyan else Color.Transparent)
                                        .clickable {
                                            playbackSpeed = sp
                                            exoPlayer.playbackParameters = PlaybackParameters(sp)
                                            showSpeedPicker = false
                                        }
                                        .padding(horizontal = 7.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    Slider(
                        value = if (durationMs > 0L) positionMs.toFloat() / durationMs.toFloat() else 0f,
                        onValueChange = { frac ->
                            if (durationMs > 0L) {
                                exoPlayer.seekTo((frac * durationMs).toLong())
                            }
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCyan,
                            activeTrackColor = ElectricCyan,
                            inactiveTrackColor = Color(0x55FFFFFF)
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${formatTime(positionMs)} / ${formatTime(durationMs)}",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CyanGlow)
                                    .clickable {
                                        captionsEnabled = !captionsEnabled
                                        val builder = exoPlayer.trackSelectionParameters.buildUpon()
                                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captionsEnabled)
                                        exoPlayer.trackSelectionParameters = builder.build()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("CC", color = if (captionsEnabled) ElectricCyan else TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CyanGlow)
                                    .clickable { showSpeedPicker = !showSpeedPicker }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Speed, null, tint = ElectricCyan, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    "${if (playbackSpeed % 1f == 0f) playbackSpeed.toInt() else playbackSpeed}x",
                                    color = ElectricCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}
