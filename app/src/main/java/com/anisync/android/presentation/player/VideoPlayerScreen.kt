package com.anisync.android.presentation.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import com.anisync.android.extension.AnimeStreamProbe
import com.anisync.android.extension.AnimeStreamProxy
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionStreamLink
import com.anisync.android.extension.ExtensionSubtitleTrack
import com.anisync.android.extension.PlayerOrientationMode
import com.anisync.android.extension.PlayerResizeMode
import com.anisync.android.extension.StreamKind
import com.anisync.android.extension.StreamMediaKind
import com.anisync.android.presentation.components.player.AnymeXExpressiveSlider
import com.anisync.android.presentation.components.player.AnymeXFlowerBadge
import com.anisync.android.presentation.extensions.ExtensionSettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Headers

/**
 * Built-in Video Player: Jetpack Media3 (ExoPlayer) + OkHttpDataSource with AnymeX Single-Dock HUD
 * & Player Settings Drawer (Screenshots 1 & 4), opening in Landscape mode by default.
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
    extViewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val sharedHttpClient = extViewModel.repository.httpClient

    val playerConfig by extViewModel.repository.playerSettings.collectAsState()
    val session by extViewModel.repository.episodeSession.collectAsState()

    var activeEpisodeNumber by remember(episodeNumber) { mutableIntStateOf(episodeNumber) }
    var activeStreamUrl by remember(streamUrl) { mutableStateOf(streamUrl) }
    var activeReferer by remember(referer) { mutableStateOf(referer) }
    var activeOrigin by remember(origin) { mutableStateOf(origin) }
    var activeUserAgent by remember(userAgent) { mutableStateOf(userAgent) }
    var pendingSeekMs by remember { mutableLongStateOf(0L) }

    val activeLink = remember(session.links, activeStreamUrl) {
        session.links.find { it.url == activeStreamUrl }
    }
    val activeEpisodeMeta = remember(session.episodes, activeEpisodeNumber) {
        session.episodes.find { it.number == activeEpisodeNumber }
    }
    val activeSeriesTitle = session.seriesTitle.ifBlank { title }
    val activeEpisodeTitle = activeEpisodeMeta?.title?.takeIf { it.isNotBlank() }
        ?: session.currentEpisodeTitle.takeIf { it.isNotBlank() }
        ?: "Episode $activeEpisodeNumber"
    val activeSubtitles: List<ExtensionSubtitleTrack> = remember(activeLink) {
        when {
            activeLink != null && activeLink.subtitles.isNotEmpty() -> activeLink.subtitles
            !activeLink?.subtitleUrl.isNullOrBlank() -> listOf(
                ExtensionSubtitleTrack(url = activeLink!!.subtitleUrl!!, label = "Default")
            )
            else -> emptyList()
        }
    }

    // Apply orientation mode (defaults to SENSOR_LANDSCAPE!) & fullscreen system bars cleanly
    DisposableEffect(activity, view, playerConfig.defaultOrientation) {
        val originalOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (activity != null) {
            activity.requestedOrientation = when (playerConfig.defaultOrientation) {
                PlayerOrientationMode.AUTO_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                PlayerOrientationMode.LANDSCAPE_LEFT -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                PlayerOrientationMode.LANDSCAPE_RIGHT -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                PlayerOrientationMode.AUTO_SENSOR -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                PlayerOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowCompat.getInsetsController(activity.window, view).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        onDispose {
            if (activity != null) {
                activity.requestedOrientation = originalOrientation
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                WindowCompat.getInsetsController(activity.window, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val openInExternalPlayer: () -> Unit = {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(activeStreamUrl), "video/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Play with external player"))
        }.onFailure {
            Toast.makeText(context, "No external video player found", Toast.LENGTH_SHORT).show()
        }
    }

    var isPlaying by remember { mutableStateOf(!playerConfig.useExternalPlayer) }
    var isBuffering by remember { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showSettingsDrawer by remember { mutableStateOf(false) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showVisualDialog by remember { mutableStateOf(false) }

    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(1L) }
    var videoWidth by remember { mutableIntStateOf(16) }
    var videoHeight by remember { mutableIntStateOf(9) }
    var captionLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    var autoSynced by remember(activeEpisodeNumber) { mutableStateOf(false) }
    var isSwitchingEpisode by remember { mutableStateOf(false) }

    // CloudStream playback state: proxy fallback, format fallback, server failover, and actionable errors
    var useProxy by remember(activeStreamUrl) { mutableStateOf(false) }
    var forcedKind by remember(activeStreamUrl) { mutableStateOf<StreamKind?>(null) }
    val triedKinds = remember(activeStreamUrl) { mutableSetOf<StreamKind>() }
    val failedUrls = remember(activeEpisodeNumber) { mutableSetOf<String>() }
    var activeStreamKind by remember(activeStreamUrl) { mutableStateOf(StreamKind.PROGRESSIVE) }
    var playerErrorText by remember(activeStreamUrl) { mutableStateOf<String?>(null) }
    var loadNonce by remember(activeStreamUrl) { mutableIntStateOf(0) }

    val exoPlayer = remember(context) {
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setAllowAudioMixedMimeTypeAdaptiveness(true)
                    .setConstrainAudioChannelCountToDeviceCapabilities(true)
            )
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 2_500, 5_000)
            .setBackBuffer(10_000, true)
            .build()
        ExoPlayer.Builder(context, renderers)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
    }

    val tryNextServerOnFailure: () -> Boolean = {
        failedUrls += activeStreamUrl
        val next = session.links.firstOrNull { it.url !in failedUrls }
        if (next != null) {
            pendingSeekMs = 0L
            activeStreamUrl = next.url
            activeReferer = next.referer
            activeOrigin = next.origin
            activeUserAgent = next.userAgent
            gestureHint = "Trying ${next.name}…"
            true
        } else {
            false
        }
    }

    // CloudStream Media Engine preparation: full ExtractorLink headers, 4KB StreamProbe,
    // MergingMediaSource audio tracks, external subtitles, and AnimeStreamProxy support.
    LaunchedEffect(activeStreamUrl, activeReferer, activeOrigin, activeUserAgent, useProxy, forcedKind, loadNonce, playerConfig.useExternalPlayer) {
        if (playerConfig.useExternalPlayer) {
            exoPlayer.pause()
            openInExternalPlayer()
            return@LaunchedEffect
        }
        isBuffering = true
        playerErrorText = null

        val mergedHeaders = LinkedHashMap<String, String>().apply {
            activeLink?.headers?.forEach { (k, v) -> if (v.isNotBlank()) put(k, v) }
            if (activeReferer.isNotBlank() && keys.none { it.equals("Referer", true) }) {
                put("Referer", activeReferer)
            }
            if (activeOrigin.isNotBlank() && keys.none { it.equals("Origin", true) }) {
                put("Origin", activeOrigin)
            }
            val ua = activeUserAgent.ifBlank { ExtensionMediaItem.DEFAULT_USER_AGENT }
            if (keys.none { it.equals("User-Agent", true) }) {
                put("User-Agent", ua)
            }
        }
        val okHeaders = Headers.Builder().apply {
            mergedHeaders.forEach { (k, v) -> runCatching { add(k, v) } }
        }.build()

        val probe = if (forcedKind != null) {
            com.anisync.android.extension.StreamProbe(forcedKind!!)
        } else {
            AnimeStreamProbe.probeUrl(
                client = sharedHttpClient,
                url = activeStreamUrl,
                headers = okHeaders,
                hintKind = activeLink?.streamKind ?: StreamMediaKind.AUTO,
            )
        }

        if (probe.kind == StreamKind.ERROR && forcedKind == null && !useProxy) {
            if (tryNextServerOnFailure()) return@LaunchedEffect
            isBuffering = false
            playerErrorText = (probe.note ?: "Stream could not be loaded.") +
                (probe.detail?.let { "\n($it)" }.orEmpty())
            return@LaunchedEffect
        }

        val effectiveKind = probe.kind.takeUnless { it == StreamKind.ERROR }
            ?: when (activeLink?.streamKind) {
                StreamMediaKind.HLS -> StreamKind.HLS
                StreamMediaKind.DASH -> StreamKind.DASH
                else -> StreamKind.PROGRESSIVE
            }
        activeStreamKind = effectiveKind
        triedKinds += effectiveKind

        val isLocal = activeStreamUrl.startsWith("file://") || activeStreamUrl.startsWith("/")
        fun routeUrl(rawUrl: String): String =
            if (useProxy && !isLocal) AnimeStreamProxy.proxyUrl(sharedHttpClient, rawUrl, mergedHeaders) else rawUrl

        val dataSourceFactory: DataSource.Factory = if (useProxy && !isLocal) {
            DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        } else {
            val ua = mergedHeaders.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                ?: ExtensionMediaItem.DEFAULT_USER_AGENT
            val reqProps = mergedHeaders.filterKeys { !it.equals("User-Agent", true) }
            OkHttpDataSource.Factory(sharedHttpClient)
                .setUserAgent(ua)
                .apply { if (reqProps.isNotEmpty()) setDefaultRequestProperties(reqProps) }
        }

        val extractors = DefaultExtractorsFactory().setTsExtractorFlags(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS,
        )
        val sourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractors)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))

        val subtitleConfigs = activeSubtitles.mapIndexed { idx, sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(routeUrl(sub.url)))
                .setMimeType(inferSubtitleMime(sub.url))
                .setLanguage(sub.language.ifBlank { "en" })
                .setLabel(sub.label)
                .apply { if (idx == 0) setSelectionFlags(C.SELECTION_FLAG_DEFAULT) }
                .build()
        }

        val mainItem = MediaItem.Builder()
            .setUri(routeUrl(activeStreamUrl))
            .setMediaMetadata(MediaMetadata.Builder().setTitle("$activeSeriesTitle · $activeEpisodeTitle").build())
            .setSubtitleConfigurations(subtitleConfigs)
            .apply {
                when (effectiveKind) {
                    StreamKind.HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
                    StreamKind.DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
                    else -> Unit
                }
            }
            .build()

        var source: MediaSource = sourceFactory.createMediaSource(mainItem)
        val extraAudio = activeLink?.audioTracks.orEmpty()
        if (extraAudio.isNotEmpty()) {
            val merged = mutableListOf<MediaSource>(source)
            extraAudio.forEach { track ->
                val lower = track.url.substringBefore('?').lowercase()
                val audioItem = MediaItem.Builder()
                    .setUri(routeUrl(track.url))
                    .apply {
                        when {
                            lower.endsWith(".m3u8") -> setMimeType(MimeTypes.APPLICATION_M3U8)
                            lower.endsWith(".mpd") -> setMimeType(MimeTypes.APPLICATION_MPD)
                        }
                    }
                    .build()
                merged += sourceFactory.createMediaSource(audioItem)
            }
            source = MergingMediaSource(true, true, *merged.toTypedArray())
        }

        exoPlayer.setMediaSource(source)
        if (pendingSeekMs > 0L) exoPlayer.seekTo(pendingSeekMs)
        exoPlayer.playbackParameters = PlaybackParameters(playerConfig.playbackSpeed)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(playerConfig.playbackSpeed, exoPlayer) {
        exoPlayer.playbackParameters = PlaybackParameters(playerConfig.playbackSpeed)
    }

    val switchToEpisode: (ExtensionMediaItem) -> Unit = { targetEp ->
        val ext = session.extension
        if (ext == null) {
            onEpisodeStep(targetEp.number - activeEpisodeNumber)
        } else {
            scope.launch {
                isSwitchingEpisode = true
                gestureHint = "Loading Ep ${targetEp.number}…"
                extViewModel.repository.loadStreamLinks(ext, targetEp.url)
                    .onSuccess { links ->
                        val chosen = links.firstOrNull()
                        if (chosen != null) {
                            extViewModel.repository.markActivePlayback(ext, activeSeriesTitle, targetEp, links)
                            pendingSeekMs = 0L
                            activeEpisodeNumber = targetEp.number
                            activeStreamUrl = chosen.url
                            activeReferer = chosen.referer
                            activeOrigin = chosen.origin
                            activeUserAgent = chosen.userAgent
                        } else {
                            Toast.makeText(context, "No streams for Ep ${targetEp.number}", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .onFailure {
                        Toast.makeText(context, "Failed loading Ep ${targetEp.number}", Toast.LENGTH_SHORT).show()
                    }
                isSwitchingEpisode = false
            }
        }
    }

    val stepEpisode: (Int) -> Unit = { delta ->
        val adj = extViewModel.repository.findAdjacentEpisode(activeEpisodeNumber, delta)
        if (adj != null) {
            switchToEpisode(adj)
        } else {
            onEpisodeStep(delta)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) {
                    videoWidth = size.width
                    videoHeight = size.height
                }
            }

            override fun onCues(cueGroup: CueGroup) {
                captionLines = cueGroup.cues.mapNotNull { it.text?.toString()?.takeIf { s -> s.isNotBlank() } }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    playerErrorText = null
                }
                if (playbackState == Player.STATE_ENDED && playerConfig.autoPlayNext) {
                    stepEpisode(1)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                val parseError =
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                        error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                        error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED

                if (parseError) {
                    val alt = when (activeStreamKind) {
                        StreamKind.PROGRESSIVE -> StreamKind.HLS
                        StreamKind.HLS, StreamKind.DASH -> StreamKind.PROGRESSIVE
                        StreamKind.ERROR -> null
                    }
                    if (alt != null && alt !in triedKinds) {
                        forcedKind = alt
                        return
                    }
                }
                if (!useProxy && !activeStreamUrl.startsWith("file://")) {
                    useProxy = true
                    gestureHint = "Retrying via CloudStream proxy…"
                    return
                }
                if (tryNextServerOnFailure()) return
                isBuffering = false
                val causeMsg = generateSequence<Throwable>(error) { it.cause }
                    .lastOrNull()?.message
                    ?: error.errorCodeName
                playerErrorText = "Playback failed (${error.errorCodeName})\n$causeMsg"
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            bufferedMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(1L)
            isPlaying = exoPlayer.isPlaying
            val ratio = positionMs.toFloat() / durationMs.toFloat()
            if (ratio >= 0.85f && durationMs > 10_000L && !autoSynced) {
                autoSynced = true
                onProgressAutoSync(mediaId, activeEpisodeNumber)
                gestureHint = "Episode $activeEpisodeNumber synced to AniList"
            }
            delay(400L)
        }
    }

    LaunchedEffect(gestureHint) {
        if (gestureHint != null) {
            delay(1500L)
            gestureHint = null
        }
    }

    val qualityLabel = remember(activeLink, videoHeight) {
        val raw = activeLink?.quality.orEmpty()
        val token = Regex("""(\d{3,4}p|4k|2k)""", RegexOption.IGNORE_CASE).find(raw)?.value
        when {
            token != null -> token
            videoHeight > 100 -> "${videoHeight}p"
            raw.isNotBlank() -> raw.take(8)
            else -> "Auto"
        }
    }

    val cycleSpeed: () -> Unit = {
        val presets = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val curIdx = presets.indexOfFirst { kotlin.math.abs(it - playerConfig.playbackSpeed) < 0.05f }
        val next = presets[(curIdx + 1) % presets.size]
        extViewModel.repository.updatePlayerSettings { it.copy(playbackSpeed = next) }
        gestureHint = "Speed ${formatSpeedBadge(next)}"
    }

    val cycleResizeMode: () -> Unit = {
        val modes = PlayerResizeMode.entries
        val next = modes[(modes.indexOf(playerConfig.resizeMode) + 1) % modes.size]
        extViewModel.repository.updatePlayerSettings { it.copy(resizeMode = next) }
        gestureHint = "Resize: ${next.label}"
    }

    val toggleOrientationQuick: () -> Unit = {
        val next = if (playerConfig.defaultOrientation == PlayerOrientationMode.PORTRAIT) {
            PlayerOrientationMode.AUTO_LANDSCAPE
        } else {
            PlayerOrientationMode.PORTRAIT
        }
        extViewModel.repository.updatePlayerSettings { it.copy(defaultOrientation = next) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // Resize-aware Media3 PlayerSurface
        val aspect = (videoWidth.toFloat() / videoHeight.toFloat()).coerceIn(0.4f, 3.0f)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            val containerW = maxWidth
            val containerH = maxHeight
            val surfaceModifier = when (playerConfig.resizeMode) {
                PlayerResizeMode.FILL -> Modifier.fillMaxSize()
                PlayerResizeMode.FIT_WIDTH -> Modifier
                    .width(containerW)
                    .height(containerW / aspect)
                PlayerResizeMode.FIT_HEIGHT -> Modifier
                    .height(containerH)
                    .width(containerH * aspect)
                PlayerResizeMode.COVER -> {
                    val containerRatio = containerW / containerH
                    if (containerRatio > aspect) {
                        Modifier.width(containerW).height(containerW / aspect)
                    } else {
                        Modifier.height(containerH).width(containerH * aspect)
                    }
                }
                PlayerResizeMode.CONTAIN -> {
                    val containerRatio = containerW / containerH
                    if (containerRatio > aspect) {
                        Modifier.height(containerH).width(containerH * aspect)
                    } else {
                        Modifier.width(containerW).height(containerW / aspect)
                    }
                }
            }
            PlayerSurface(
                player = exoPlayer,
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                modifier = surfaceModifier,
            )
        }

        // Visual color filter overlay if preset selected
        val presetTint = when (playerConfig.visualPreset) {
            "Warm Cinema" -> Color(0x22FF9E40)
            "Vivid" -> Color(0x1438BDF8)
            "Crisp" -> Color(0x12FFFFFF)
            else -> Color.Transparent
        }
        if (presetTint != Color.Transparent) {
            Box(modifier = Modifier.fillMaxSize().background(presetTint))
        }

        // Ambient glow behind controls (if toggled on)
        if (playerConfig.ambientMode && controlsVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.06f))
            )
        }

        // Gesture layer (double tap seek, vertical brightness/volume swipes, horizontal scrub)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isLocked) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        if (isLocked) return@detectHorizontalDragGestures
                        val deltaMs = (dragAmount * 110f).toLong()
                        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, durationMs)
                        exoPlayer.seekTo(target)
                        gestureHint = "Seek ${formatMs(target)}"
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(isLocked, playerConfig.doubleTapSeekSeconds) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = {
                                if (!isLocked) {
                                    val seekMs = playerConfig.doubleTapSeekSeconds * 1000L
                                    exoPlayer.seekTo((exoPlayer.currentPosition - seekMs).coerceAtLeast(0L))
                                    gestureHint = "-${playerConfig.doubleTapSeekSeconds}s"
                                }
                            },
                        )
                    }
                    .pointerInput(isLocked, playerConfig.swipeGesturesEnabled) {
                        detectVerticalDragGestures { _, dragAmount ->
                            if (isLocked || !playerConfig.swipeGesturesEnabled || activity == null) {
                                return@detectVerticalDragGestures
                            }
                            val attrs = activity.window.attributes
                            val current = if (attrs.screenBrightness < 0f) 0.5f else attrs.screenBrightness
                            val updated = (current - dragAmount / 520f).coerceIn(0.05f, 1.0f)
                            attrs.screenBrightness = updated
                            activity.window.attributes = attrs
                            gestureHint = "Brightness ${(updated * 100).toInt()}%"
                        }
                    },
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(isLocked, playerConfig.doubleTapSeekSeconds) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = {
                                if (!isLocked) {
                                    val seekMs = playerConfig.doubleTapSeekSeconds * 1000L
                                    exoPlayer.seekTo((exoPlayer.currentPosition + seekMs).coerceAtMost(durationMs))
                                    gestureHint = "+${playerConfig.doubleTapSeekSeconds}s"
                                }
                            },
                        )
                    }
                    .pointerInput(isLocked, playerConfig.swipeGesturesEnabled) {
                        detectVerticalDragGestures { _, dragAmount ->
                            if (isLocked || !playerConfig.swipeGesturesEnabled) {
                                return@detectVerticalDragGestures
                            }
                            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            val dir = if (dragAmount < 0) 1 else -1
                            val next = (curVol + dir).coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                            gestureHint = "Volume ${(next * 100 / maxVol.coerceAtLeast(1))}%"
                        }
                    },
            )
        }

        // Subtitle Cues Overlay
        if (captionLines.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 32.dp)
                    .padding(bottom = if (controlsVisible && !isLocked) 146.dp else 28.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.Black.copy(alpha = playerConfig.subtitleBgOpacity.coerceIn(0f, 0.95f)),
                ) {
                    Text(
                        text = captionLines.joinToString("\n"),
                        color = Color.White,
                        fontSize = playerConfig.subtitleFontSizeSp.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Gesture / Auto-sync feedback badge
        AnimatedVisibility(
            visible = gestureHint != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
            ) {
                Text(
                    text = gestureHint.orEmpty(),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                )
            }
        }

        // External player banner when enabled
        if (playerConfig.useExternalPlayer) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Opened in External Player",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = openInExternalPlayer),
                        ) {
                            Text(
                                text = "Relaunch",
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    extViewModel.repository.updatePlayerSettings {
                                        it.copy(useExternalPlayer = false)
                                    }
                                    exoPlayer.play()
                                },
                        ) {
                            Text(
                                text = "Play Inside App",
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        } else if (playerErrorText != null) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .widthIn(max = 460.dp),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = playerErrorText.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    playerErrorText = null
                                    triedKinds.clear()
                                    forcedKind = null
                                    useProxy = !activeStreamUrl.startsWith("file://")
                                    loadNonce++
                                },
                        ) {
                            Text(
                                text = "Retry Proxy",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showQualityDialog = true },
                        ) {
                            Text(
                                text = "Servers",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = openInExternalPlayer),
                        ) {
                            Text(
                                text = "External",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        // Locked HUD Unlock Button
        AnimatedVisibility(
            visible = isLocked && controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 20.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                modifier = Modifier.padding(4.dp),
            ) {
                IconButton(onClick = { isLocked = false }) {
                    Icon(
                        imageVector = Icons.Default.LockOpen,
                        contentDescription = "Unlock player",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // AnymeX Single-Dock HUD Overlays (Screenshot 1)
        AnimatedVisibility(
            visible = controlsVisible && !isLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                // Top Row: Left info pill + Right controls pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(36.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
                        modifier = Modifier.weight(1f, fill = false).widthIn(max = 420.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 8.dp, top = 7.dp, end = 20.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AnymeXFlowerBadge(
                                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                size = 44.dp,
                                iconSize = 24.dp,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                onClick = onBackClick,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = activeEpisodeTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "$activeSeriesTitle · Ep $activeEpisodeNumber",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(12.dp))

                    Surface(
                        shape = RoundedCornerShape(36.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            IconButton(onClick = { isLocked = true }) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Lock controls",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                                IconButton(
                                    onClick = {
                                        runCatching {
                                            activity.enterPictureInPictureMode(
                                                PictureInPictureParams.Builder()
                                                    .setAspectRatio(Rational(16, 9))
                                                    .build()
                                            )
                                        }
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PictureInPictureAlt,
                                        contentDescription = "Picture in Picture",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    val next = !playerConfig.autoPlayNext
                                    extViewModel.repository.updatePlayerSettings {
                                        it.copy(autoPlayNext = next)
                                    }
                                    gestureHint = if (next) "Auto-play Next ON" else "Auto-play Next OFF"
                                },
                            ) {
                                Icon(
                                    imageVector = if (playerConfig.autoPlayNext) {
                                        Icons.Default.PlayCircleFilled
                                    } else {
                                        Icons.Default.PlayCircleOutline
                                    },
                                    contentDescription = "Auto-play next",
                                    tint = if (playerConfig.autoPlayNext) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                            IconButton(onClick = { showSettingsDrawer = !showSettingsDrawer }) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = "Player settings",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                // Center Play/Pause + Episode Prev/Next Controls (Screenshot 1)
                if (!playerConfig.useExternalPlayer) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(26.dp),
                    ) {
                        IconButton(onClick = { stepEpisode(-1) }) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = "Previous episode",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        if (isBuffering || isSwitchingEpisode) {
                            Box(
                                modifier = Modifier.size(64.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
                            }
                        } else {
                            AnymeXFlowerBadge(
                                icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                size = 66.dp,
                                iconSize = 34.dp,
                                containerColor = Color(0x990B1218),
                                contentColor = Color.White,
                                onClick = {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                },
                            )
                        }
                        IconButton(onClick = { stepEpisode(1) }) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = "Next episode",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    }
                }

                // Bottom Single-Dock Rounded Control Container (Screenshot 1)
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = slideInVertically { it },
                    exit = slideOutVertically { it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Surface(
                        shape = RoundedCornerShape(32.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.93f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
                        tonalElevation = 6.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Seek row: timestamp + M3 expressive vertical-pill slider + total time
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = formatMs(positionMs),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                AnymeXExpressiveSlider(
                                    value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                                    valueRange = 0f..1f,
                                    bufferedFraction = (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                                    onValueChange = { frac ->
                                        exoPlayer.seekTo((frac * durationMs).toLong())
                                    },
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    trackHeight = 7.dp,
                                    thumbHeight = 24.dp,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = formatMs(durationMs),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            // Pill bar + far-right scalloped primary More button
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    DockControlPill(
                                        icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                                        label = null,
                                        onClick = { showPlaylistDialog = true },
                                    )
                                    DockControlPill(
                                        icon = Icons.Default.ScreenRotation,
                                        label = null,
                                        onClick = toggleOrientationQuick,
                                    )
                                    DockControlPill(
                                        icon = Icons.Default.Tune,
                                        label = "Shaders",
                                        onClick = { showVisualDialog = true },
                                    )
                                    DockControlPill(
                                        icon = null,
                                        label = qualityLabel,
                                        onClick = { showQualityDialog = true },
                                    )
                                    DockControlPill(
                                        icon = Icons.Default.Subtitles,
                                        label = "Subtitles",
                                        onClick = { showSubtitleDialog = true },
                                    )
                                    DockControlPill(
                                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                                        label = "Audio",
                                        onClick = { showAudioDialog = true },
                                    )
                                    DockControlPill(
                                        icon = null,
                                        label = formatSpeedBadge(playerConfig.playbackSpeed),
                                        onClick = cycleSpeed,
                                    )
                                    DockControlPill(
                                        icon = Icons.Default.FitScreen,
                                        label = null,
                                        onClick = cycleResizeMode,
                                    )
                                }

                                Spacer(Modifier.width(8.dp))

                                Box {
                                    AnymeXFlowerBadge(
                                        icon = Icons.Default.MoreHoriz,
                                        size = 46.dp,
                                        iconSize = 22.dp,
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        onClick = { showMoreMenu = true },
                                    )
                                    DropdownMenu(
                                        expanded = showMoreMenu,
                                        onDismissRequest = { showMoreMenu = false },
                                    ) {
                                        DropdownMenuItem(
                                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
                                            text = { Text("Open in External Player") },
                                            onClick = {
                                                showMoreMenu = false
                                                openInExternalPlayer()
                                            },
                                        )
                                        DropdownMenuItem(
                                            leadingIcon = { Icon(Icons.Default.Settings, null) },
                                            text = { Text("Player Settings") },
                                            onClick = {
                                                showMoreMenu = false
                                                showSettingsDrawer = true
                                            },
                                        )
                                        DropdownMenuItem(
                                            leadingIcon = { Icon(Icons.Default.Lock, null) },
                                            text = { Text("Lock Controls") },
                                            onClick = {
                                                showMoreMenu = false
                                                isLocked = true
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Slide-In Player Settings Drawer (Screenshot 4)
        PlayerSettingsDrawer(
            visible = showSettingsDrawer,
            config = playerConfig,
            onUpdateConfig = { extViewModel.repository.updatePlayerSettings(it) },
            onOpenSubtitles = { showSubtitleDialog = true },
            onOpenAudioTracks = { showAudioDialog = true },
            onOpenExternalNow = openInExternalPlayer,
            onDismiss = { showSettingsDrawer = false },
        )

        if (showPlaylistDialog) {
            EpisodePlaylistDialog(
                episodes = session.episodes,
                currentNumber = activeEpisodeNumber,
                onSelectEpisode = { ep ->
                    showPlaylistDialog = false
                    switchToEpisode(ep)
                },
                onDismiss = { showPlaylistDialog = false },
            )
        }

        if (showQualityDialog) {
            val links = session.links.ifEmpty {
                listOf(ExtensionStreamLink(url = activeStreamUrl, name = "Current Stream", quality = qualityLabel))
            }
            QualityServerDialog(
                links = links,
                activeUrl = activeStreamUrl,
                onSelectLink = { chosen ->
                    showQualityDialog = false
                    pendingSeekMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    activeStreamUrl = chosen.url
                    activeReferer = chosen.referer
                    activeOrigin = chosen.origin
                    activeUserAgent = chosen.userAgent
                },
                onDismiss = { showQualityDialog = false },
            )
        }

        if (showSubtitleDialog) {
            val textGroups = exoPlayer.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
            val anySelected = textGroups.any { it.isSelected } &&
                !exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            val options = buildList {
                add(SelectableTrackOption(id = "off", label = "Off", selected = !anySelected))
                textGroups.forEachIndexed { gIdx, grp ->
                    for (tIdx in 0 until grp.length) {
                        val fmt = grp.getTrackFormat(tIdx)
                        val titleStr = fmt.label ?: fmt.language?.uppercase() ?: "Subtitle ${gIdx + 1}"
                        add(
                            SelectableTrackOption(
                                id = "${gIdx}_$tIdx",
                                label = titleStr,
                                detail = fmt.sampleMimeType.orEmpty(),
                                selected = grp.isTrackSelected(tIdx) && anySelected,
                            )
                        )
                    }
                }
            }
            TrackSelectionDialog(
                title = "Subtitles",
                tracks = options,
                onSelect = { opt ->
                    if (opt.id == "off") {
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                    } else {
                        val parts = opt.id.split('_')
                        val gIdx = parts.getOrNull(0)?.toIntOrNull()
                        val tIdx = parts.getOrNull(1)?.toIntOrNull() ?: 0
                        val grp = gIdx?.let { textGroups.getOrNull(it) }
                        if (grp != null) {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .addOverride(TrackSelectionOverride(grp.mediaTrackGroup, tIdx))
                                .build()
                        }
                    }
                    showSubtitleDialog = false
                },
                onDismiss = { showSubtitleDialog = false },
            )
        }

        if (showAudioDialog) {
            val audioGroups = exoPlayer.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            val options = buildList {
                audioGroups.forEachIndexed { gIdx, grp ->
                    for (tIdx in 0 until grp.length) {
                        val fmt = grp.getTrackFormat(tIdx)
                        val titleStr = fmt.label ?: fmt.language?.uppercase() ?: "Audio Track ${gIdx + 1}"
                        add(
                            SelectableTrackOption(
                                id = "${gIdx}_$tIdx",
                                label = titleStr,
                                detail = "${fmt.channelCount}ch • ${fmt.sampleMimeType.orEmpty()}",
                                selected = grp.isTrackSelected(tIdx),
                            )
                        )
                    }
                }
            }
            TrackSelectionDialog(
                title = "Audio Track",
                tracks = options,
                onSelect = { opt ->
                    val parts = opt.id.split('_')
                    val gIdx = parts.getOrNull(0)?.toIntOrNull()
                    val tIdx = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    val grp = gIdx?.let { audioGroups.getOrNull(it) }
                    if (grp != null) {
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .addOverride(TrackSelectionOverride(grp.mediaTrackGroup, tIdx))
                            .build()
                    }
                    showAudioDialog = false
                },
                onDismiss = { showAudioDialog = false },
            )
        }

        if (showVisualDialog) {
            val presets = listOf("Off", "Crisp", "Vivid", "Warm Cinema")
            OptionPickerDialog(
                title = "Shaders / Visual Tone",
                options = presets,
                selected = playerConfig.visualPreset,
                labelOf = { it },
                onSelect = { preset ->
                    extViewModel.repository.updatePlayerSettings { it.copy(visualPreset = preset) }
                    showVisualDialog = false
                },
                onDismiss = { showVisualDialog = false },
            )
        }
    }
}

@Composable
private fun DockControlPill(
    icon: ImageVector?,
    label: String?,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.88f),
        modifier = Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (label != null) 14.dp else 12.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(19.dp),
                )
            }
            if (!label.isNullOrBlank()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun formatSpeedBadge(speed: Float): String {
    val clean = if (speed == speed.toInt().toFloat()) {
        speed.toInt().toString()
    } else {
        speed.toString()
    }
    return "${clean}x"
}

private fun inferSubtitleMime(url: String): String = when {
    url.contains(".ass", ignoreCase = true) || url.contains(".ssa", ignoreCase = true) ->
        MimeTypes.TEXT_SSA
    url.contains(".srt", ignoreCase = true) -> MimeTypes.APPLICATION_SUBRIP
    else -> MimeTypes.TEXT_VTT
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val min = (totalSec % 3600L) / 60L
    val sec = totalSec % 60L
    return if (hrs > 0L) "%02d:%02d:%02d".format(hrs, min, sec) else "%02d:%02d".format(min, sec)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
