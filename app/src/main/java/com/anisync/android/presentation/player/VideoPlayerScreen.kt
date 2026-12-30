package com.anisync.android.presentation.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.os.Build
import android.util.Rational
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient

/**
 * Built-in Video Player: Native Android Jetpack Media3 (ExoPlayer) + OkHttpDataSource
 * (passing Referer, Origin, User-Agent headers) with AnymeX-style UI overlays & gestures.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    mediaId: Int,
    title: String,
    episodeNumber: Int,
    streamUrl: String,
    referer: String = "",
    origin: String = "",
    userAgent: String = "",
    onBackClick: () -> Unit,
    onProgressAutoSync: (mediaId: Int, episodeNumber: Int) -> Unit = { _, _ -> },
    onEpisodeStep: (delta: Int) -> Unit = {},
    extViewModel: com.anisync.android.presentation.extensions.ExtensionSettingsViewModel =
        androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val sharedHttpClient = extViewModel.repository.httpClient

    val exoPlayer = remember(streamUrl, referer, origin, userAgent, sharedHttpClient) {
        val headers = buildMap<String, String> {
            if (referer.isNotBlank()) put("Referer", referer)
            if (origin.isNotBlank()) put("Origin", origin)
            if (userAgent.isNotBlank()) put("User-Agent", userAgent)
        }
        val okHttpFactory = OkHttpDataSource.Factory(sharedHttpClient).apply {
            if (headers.isNotEmpty()) setDefaultRequestProperties(headers)
        }
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(okHttpFactory))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(streamUrl))
                prepare()
                playWhenReady = true
            }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(1L) }
    var speed by remember { mutableFloatStateOf(1.0f) }
    var aspectMode by remember { mutableStateOf("Fit") }
    var subtitleTrack by remember { mutableStateOf("English (ASS)") }
    var audioTrack by remember { mutableStateOf("Japanese") }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    var autoSynced by remember(episodeNumber) { mutableStateOf(false) }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(1L)
            isPlaying = exoPlayer.isPlaying
            val ratio = positionMs.toFloat() / durationMs.toFloat()
            if (ratio >= 0.85f && durationMs > 10_000L && !autoSynced) {
                autoSynced = true
                onProgressAutoSync(mediaId, episodeNumber)
                gestureHint = "Episode $episodeNumber synced to AniList"
            }
            delay(500L)
        }
    }

    LaunchedEffect(gestureHint) {
        if (gestureHint != null) {
            delay(1600L)
            gestureHint = null
        }
    }

    val contentScale = when (aspectMode) {
        "Fill" -> ContentScale.FillBounds
        "Zoom" -> ContentScale.Crop
        else -> ContentScale.Fit
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        PlayerSurface(
            player = exoPlayer,
            surfaceType = SURFACE_TYPE_SURFACE_VIEW,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isLocked) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        if (isLocked) return@detectHorizontalDragGestures
                        val deltaMs = (dragAmount * 120f).toLong()
                        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, durationMs)
                        exoPlayer.seekTo(target)
                        gestureHint = "Seek ${formatMs(target)}"
                    }
                }
        )

        // Gesture layer: left/right double-tap seek & vertical brightness/volume swipes
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(isLocked) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = {
                                if (!isLocked) {
                                    exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                                    gestureHint = "-10s"
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked) {
                        detectVerticalDragGestures { _, dragAmount ->
                            if (isLocked || activity == null) return@detectVerticalDragGestures
                            val attrs = activity.window.attributes
                            val current = if (attrs.screenBrightness < 0f) 0.5f else attrs.screenBrightness
                            val updated = (current - dragAmount / 500f).coerceIn(0.05f, 1.0f)
                            attrs.screenBrightness = updated
                            activity.window.attributes = attrs
                            gestureHint = "Brightness ${(updated * 100).toInt()}%"
                        }
                    }
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(isLocked) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = {
                                if (!isLocked) {
                                    exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(durationMs))
                                    gestureHint = "+10s"
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked) {
                        detectVerticalDragGestures { _, dragAmount ->
                            if (isLocked) return@detectVerticalDragGestures
                            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            val dir = if (dragAmount < 0) 1 else -1
                            val next = (curVol + dir).coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                            gestureHint = "Volume ${(next * 100 / maxVol.coerceAtLeast(1))}%"
                        }
                    }
            )
        }

        // Gesture toast badge
        AnimatedVisibility(
            visible = gestureHint != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.72f)
            ) {
                Text(
                    text = gestureHint.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        // AnymeX HUD Overlays
        AnimatedVisibility(
            visible = controlsVisible,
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
                        .background(
                            Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent))
                        )
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$title · Ep $episodeNumber",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Media3 ExoPlayer · $aspectMode · ${speed}x",
                            color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    IconButton(onClick = { isLocked = !isLocked }) {
                        Icon(
                            imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Lock controls",
                            tint = Color.White
                        )
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                        IconButton(onClick = {
                            runCatching {
                                activity.enterPictureInPictureMode(
                                    PictureInPictureParams.Builder()
                                        .setAspectRatio(Rational(16, 9))
                                        .build()
                                )
                            }
                        }) {
                            Icon(Icons.Default.PictureInPictureAlt, contentDescription = "PiP", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { showSettings = !showSettings }) {
                        Icon(Icons.Default.Settings, contentDescription = "Player settings", tint = Color.White)
                    }
                }

                // Center Play/Pause + Skip Controls
                if (!isLocked) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        IconButton(onClick = { onEpisodeStep(-1) }) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous episode", tint = Color.White)
                        }
                        IconButton(onClick = {
                            exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                        }) {
                            Icon(Icons.Default.Replay10, contentDescription = "Back 10s", tint = Color.White)
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                            modifier = Modifier.size(62.dp)
                        ) {
                            IconButton(onClick = {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            }) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }
                        IconButton(onClick = {
                            exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(durationMs))
                        }) {
                            Icon(Icons.Default.Forward10, contentDescription = "Forward 10s", tint = Color.White)
                        }
                        IconButton(onClick = { onEpisodeStep(1) }) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next episode", tint = Color.White)
                        }
                    }
                }

                // Bottom Seek Bar
                if (!isLocked) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${formatMs(positionMs)} / ${formatMs(durationMs)}",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                text = if (autoSynced) "Synced to AniList" else "Auto-syncs at 85%",
                                color = if (autoSynced) Color(0xFF6EE7B7) else Color.White.copy(alpha = 0.78f),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Slider(
                            value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                            onValueChange = { fraction ->
                                exoPlayer.seekTo((fraction * durationMs).toLong())
                            }
                        )
                    }
                }

                // Settings Pane (Speed / Aspect / Subtitles / Audio)
                if (showSettings && !isLocked) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xE813161C),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 14.dp)
                            .width(250.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Player Settings", color = Color.White, fontWeight = FontWeight.Bold)
                                IconButton(onClick = { showSettings = false }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                                }
                            }
                            Text("Speed", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { value ->
                                    FilterChip(
                                        selected = speed == value,
                                        onClick = {
                                            speed = value
                                            exoPlayer.playbackParameters = PlaybackParameters(value)
                                        },
                                        label = { Text("${value}x", style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                            Text("Aspect Ratio", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Fit", "Fill", "Zoom").forEach { mode ->
                                    FilterChip(
                                        selected = aspectMode == mode,
                                        onClick = { aspectMode = mode },
                                        label = { Text(mode) }
                                    )
                                }
                            }
                            Text("Subtitles (ASS/SSA/VTT/SRT)", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("English (ASS)", "Off").forEach { sub ->
                                    FilterChip(
                                        selected = subtitleTrack == sub,
                                        onClick = { subtitleTrack = sub },
                                        label = { Text(sub) }
                                    )
                                }
                            }
                            Text("Audio", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Japanese", "English").forEach { aud ->
                                    FilterChip(
                                        selected = audioTrack == aud,
                                        onClick = { audioTrack = aud },
                                        label = { Text(aud) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
