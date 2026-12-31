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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Forward30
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
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.AudioAttributes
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
import androidx.media3.datasource.DefaultDataSource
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
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class WatchSidePane {
    NONE,
    SETTINGS,
    EPISODES,
    QUALITY_SOURCES,
    SUBTITLES,
    SYNC_SUBS,
    AUDIO,
    SPEED,
    SHADERS,
}

/**
 * Full AnymeX Replacement Video Player backed by Jetpack Media3 ExoPlayer + OkHttp +
 * CloudStream ExtractorLink / AnimeStreamProxy fallback:
 * - Single-Dock HUD matching AnymeX `SingleDockPlayerControlTheme`
 * - Coordinated gesture engine (`DoubleTapSeekWidget` parity): 7s auto-hide, cumulative double-tap
 *   seek chains with ripples/chevrons, long-press Hold-to-2x + vertical speed drag, horizontal
 *   slide-to-seek preview pill, and smooth vertical brightness/volume swipes
 * - Slide-in AnymeX side panes (`Episodes`, `Quality + Test Servers`, `Subtitles + Sync Cue Offset`,
 *   `Audio`, `Speed`, `Shaders`, and `Player Settings`) styled in AniSync's Material 3 theme
 * - AniSkip OP/ED markers & 5s countdown auto-skip pill + automatic AniList watch sync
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
    extViewModel: ExtensionSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val viewConfig = LocalViewConfiguration.current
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

    // Apply orientation mode (defaults to Landscape) + sticky fullscreen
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
            val uri = if (activeStreamUrl.startsWith("/")) {
                Uri.fromFile(java.io.File(activeStreamUrl))
            } else {
                Uri.parse(activeStreamUrl)
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Play with external player"))
        }.onFailure {
            Toast.makeText(context, "No external video player found", Toast.LENGTH_SHORT).show()
        }
    }

    // Core UI & Pane States
    var isPlaying by remember { mutableStateOf(!playerConfig.useExternalPlayer) }
    var isBuffering by remember { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showRemainingTime by remember { mutableStateOf(false) }
    var activeSidePane by remember { mutableStateOf(WatchSidePane.NONE) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var controlsInteractionTick by remember { mutableIntStateOf(0) }

    // Playback Metrics
    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(1L) }
    var videoWidth by remember { mutableIntStateOf(16) }
    var videoHeight by remember { mutableIntStateOf(9) }
    var captionLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var parsedExternalCues by remember { mutableStateOf<List<ParsedSubtitleCue>>(emptyList()) }
    var selectedExternalSubUrl by remember(activeStreamUrl) {
        mutableStateOf(activeSubtitles.firstOrNull()?.url)
    }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    var autoSynced by remember(activeEpisodeNumber) { mutableStateOf(false) }
    var isSwitchingEpisode by remember { mutableStateOf(false) }

    // Gesture & Overlay HUD States (AnymeX DoubleTapSeekWidget parity)
    var leftTapCount by remember { mutableIntStateOf(0) }
    var rightTapCount by remember { mutableIntStateOf(0) }
    var seekChainTargetMs by remember { mutableStateOf<Long?>(null) }
    var lastTapLocalPos by remember { mutableStateOf<Offset?>(null) }
    val rippleProgress = remember { Animatable(0f) }

    var isHoldingSpeed by remember { mutableStateOf(false) }
    var holdSpeedValue by remember { mutableFloatStateOf(2.0f) }

    var isHorizontalScrubbing by remember { mutableStateOf(false) }
    var scrubTargetMs by remember { mutableLongStateOf(0L) }
    var scrubDeltaMs by remember { mutableLongStateOf(0L) }

    var activeMediaIndicatorIsBrightness by remember { mutableStateOf<Boolean?>(null) }
    var mediaIndicatorFraction by remember { mutableFloatStateOf(0f) }

    // Server ping test results (AnymeX source_popup parity)
    var serverProbeResults by remember(activeEpisodeNumber) {
        mutableStateOf<Map<String, ServerProbeResult>>(emptyMap())
    }
    var isTestingServers by remember { mutableStateOf(false) }

    // AniSkip segments & 5s countdown state
    var skipSegments by remember(mediaId, activeEpisodeNumber) {
        mutableStateOf<List<PlayerSkipSegment>>(emptyList())
    }
    var cancelledSegmentKeys by remember(mediaId, activeEpisodeNumber) {
        mutableStateOf<Set<Long>>(emptySet())
    }
    var autoSkipCountdownSec by remember { mutableIntStateOf(0) }

    // Engine Retry & Failover State (Direct -> Alt Kind -> Proxy -> Server Failover)
    var useProxy by remember(activeStreamUrl) { mutableStateOf(false) }
    var forcedKind by remember(activeStreamUrl) { mutableStateOf<StreamKind?>(null) }
    val triedKinds = remember(activeStreamUrl) { mutableSetOf<StreamKind>() }
    val failedUrls = remember(activeEpisodeNumber) { mutableSetOf<String>() }
    var activeStreamKind by remember(activeStreamUrl) { mutableStateOf(StreamKind.PROGRESSIVE) }
    var playerErrorText by remember(activeStreamUrl) { mutableStateOf<String?>(null) }
    var loadNonce by remember(activeStreamUrl) { mutableIntStateOf(0) }

    // Media3 ExoPlayer (keyed cleanly on hardware decoding preference so HW/AUTO/SW switches apply cleanly)
    val exoPlayer = remember(context, playerConfig.hardwareDecodingMode) {
        val extMode = when (playerConfig.hardwareDecodingMode) {
            "yes" -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
            "no" -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            else -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        }
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(extMode)
            .setEnableDecoderFallback(true)
        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setAllowAudioMixedMimeTypeAdaptiveness(true)
                    .setConstrainAudioChannelCountToDeviceCapabilities(true)
            )
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 60_000, 1_500, 3_000)
            .setBackBuffer(15_000, true)
            .build()
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .setUsage(C.USAGE_MEDIA)
            .build()
        ExoPlayer.Builder(context, renderers)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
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

    // Fetch AniSkip intervals asynchronously (non-blocking)
    LaunchedEffect(mediaId, activeEpisodeNumber) {
        if (mediaId > 0 && activeEpisodeNumber > 0) {
            skipSegments = AnymeXWatchHelpers.fetchAniSkipSegments(sharedHttpClient, mediaId, activeEpisodeNumber)
        }
    }

    // Parse active external subtitle cues for live Subtitle Delay & Sync Viewer
    LaunchedEffect(selectedExternalSubUrl, activeReferer, activeUserAgent) {
        val subUrl = selectedExternalSubUrl
        if (subUrl.isNullOrBlank()) {
            parsedExternalCues = emptyList()
        } else {
            val headers = buildMap {
                if (activeUserAgent.isNotBlank()) put("User-Agent", activeUserAgent)
                if (activeReferer.isNotBlank()) put("Referer", activeReferer)
            }
            parsedExternalCues = AnymeXWatchHelpers.fetchSubtitleCues(sharedHttpClient, subUrl, headers)
        }
    }

    // Build headers & prepare Media3 directly (stage 1) or via AnimeStreamProxy (recovery stage)
    LaunchedEffect(
        exoPlayer,
        activeStreamUrl,
        activeReferer,
        activeOrigin,
        activeUserAgent,
        useProxy,
        forcedKind,
        loadNonce,
        playerConfig.useExternalPlayer,
    ) {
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

        val cleanPath = activeStreamUrl.substringBefore('?').lowercase()
        val inferredKind = forcedKind ?: when {
            activeLink?.streamKind == StreamMediaKind.HLS || cleanPath.endsWith(".m3u8") || cleanPath.endsWith(".m3u") -> StreamKind.HLS
            activeLink?.streamKind == StreamMediaKind.DASH || cleanPath.endsWith(".mpd") -> StreamKind.DASH
            else -> StreamKind.PROGRESSIVE
        }
        activeStreamKind = inferredKind
        triedKinds += inferredKind

        val isLocal = activeStreamUrl.startsWith("file://", ignoreCase = true) ||
            activeStreamUrl.startsWith("content://", ignoreCase = true) ||
            activeStreamUrl.startsWith("/")

        val localFile = when {
            activeStreamUrl.startsWith("/") -> java.io.File(activeStreamUrl)
            activeStreamUrl.startsWith("file://", ignoreCase = true) -> {
                val parsed = Uri.parse(activeStreamUrl).path ?: activeStreamUrl.removePrefix("file://")
                java.io.File(parsed)
            }
            else -> null
        }

        if (isLocal && localFile != null && (!localFile.isFile || localFile.length() <= 0L)) {
            isBuffering = false
            playerErrorText = "Downloaded file not found or empty:\n${localFile.absolutePath}"
            return@LaunchedEffect
        }

        fun routeUrl(rawUrl: String): String =
            if (useProxy && !isLocal) AnimeStreamProxy.proxyUrl(sharedHttpClient, rawUrl, mergedHeaders) else rawUrl

        val dataSourceFactory: DataSource.Factory = when {
            isLocal -> DefaultDataSource.Factory(context)
            useProxy -> DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
            else -> {
                val ua = mergedHeaders.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                    ?: ExtensionMediaItem.DEFAULT_USER_AGENT
                val reqProps = mergedHeaders.filterKeys { !it.equals("User-Agent", true) }
                OkHttpDataSource.Factory(sharedHttpClient)
                    .setUserAgent(ua)
                    .apply { if (reqProps.isNotEmpty()) setDefaultRequestProperties(reqProps) }
            }
        }

        val extractors = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setTsExtractorFlags(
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

        val mainUri = if (localFile != null) {
            Uri.fromFile(localFile)
        } else {
            Uri.parse(routeUrl(activeStreamUrl))
        }
        val mainItem = MediaItem.Builder()
            .setUri(mainUri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle("$activeSeriesTitle · $activeEpisodeTitle").build())
            .setSubtitleConfigurations(subtitleConfigs)
            .apply {
                if (isLocal) {
                    when {
                        cleanPath.endsWith(".ts") || cleanPath.endsWith(".m2ts") ->
                            setMimeType(MimeTypes.VIDEO_MP2T)
                        cleanPath.endsWith(".mp4") || cleanPath.endsWith(".m4v") ->
                            setMimeType(MimeTypes.VIDEO_MP4)
                        cleanPath.endsWith(".mkv") ->
                            setMimeType(MimeTypes.VIDEO_MATROSKA)
                        cleanPath.endsWith(".webm") ->
                            setMimeType(MimeTypes.VIDEO_WEBM)
                    }
                } else {
                    when (inferredKind) {
                        StreamKind.HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
                        StreamKind.DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
                        else -> Unit
                    }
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

    LaunchedEffect(playerConfig.playbackSpeed, isHoldingSpeed, holdSpeedValue, exoPlayer) {
        val targetRate = if (isHoldingSpeed) holdSpeedValue else playerConfig.playbackSpeed
        exoPlayer.playbackParameters = PlaybackParameters(targetRate)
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
                val localSource = activeStreamUrl.startsWith("file://", ignoreCase = true) ||
                    activeStreamUrl.startsWith("content://", ignoreCase = true) ||
                    activeStreamUrl.startsWith("/")
                if (localSource) {
                    isBuffering = false
                    val causeMsg = generateSequence<Throwable>(error) { it.cause }
                        .lastOrNull()?.message
                        ?: error.errorCodeName
                    playerErrorText = "Offline playback failed (${error.errorCodeName})\n$causeMsg"
                    return
                }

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
                        pendingSeekMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                        forcedKind = alt
                        return
                    }
                }
                if (!useProxy) {
                    pendingSeekMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    useProxy = true
                    gestureHint = "Routing via CloudStream header proxy…"
                    return
                }
                if (tryNextServerOnFailure()) return

                // Run diagnostic probe to tell user exact cause (expired HTML / 403 / timeout)
                scope.launch {
                    val okHeaders = Headers.Builder().apply {
                        if (activeReferer.isNotBlank()) runCatching { add("Referer", activeReferer) }
                        if (activeOrigin.isNotBlank()) runCatching { add("Origin", activeOrigin) }
                        if (activeUserAgent.isNotBlank()) runCatching { add("User-Agent", activeUserAgent) }
                    }.build()
                    val diag = runCatching {
                        AnimeStreamProbe.probeUrl(sharedHttpClient, activeStreamUrl, okHeaders)
                    }.getOrNull()
                    isBuffering = false
                    val causeMsg = diag?.note ?: generateSequence<Throwable>(error) { it.cause }
                        .lastOrNull()?.message
                        ?: error.errorCodeName
                    playerErrorText = "Playback failed (${error.errorCodeName})\n$causeMsg"
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Main playback ticker + AniList 85% auto-sync + AniSkip segment tracking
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
            delay(250L)
        }
    }

    // AnymeX 7-second HUD auto-hide timer
    LaunchedEffect(controlsVisible, controlsInteractionTick, activeSidePane, isHoldingSpeed, isHorizontalScrubbing, isPlaying) {
        if (controlsVisible &&
            activeSidePane == WatchSidePane.NONE &&
            !isHoldingSpeed &&
            !isHorizontalScrubbing &&
            isPlaying
        ) {
            delay(7000L)
            controlsVisible = false
        }
    }

    // Auto-clear transient badges
    LaunchedEffect(gestureHint) {
        if (gestureHint != null) {
            delay(1500L)
            gestureHint = null
        }
    }
    LaunchedEffect(leftTapCount, rightTapCount) {
        if (leftTapCount > 0 || rightTapCount > 0) {
            rippleProgress.snapTo(0f)
            rippleProgress.animateTo(1f, tween(340))
            delay(700L)
            leftTapCount = 0
            rightTapCount = 0
            seekChainTargetMs = null
        }
    }

    val currentSkipSegment = remember(skipSegments, positionMs, cancelledSegmentKeys) {
        skipSegments.firstOrNull {
            it.startMs !in cancelledSegmentKeys && positionMs in it.startMs until (it.endMs - 800L)
        }
    }

    // AnymeX 5-second Auto-Skip countdown loop for OP / ED
    LaunchedEffect(currentSkipSegment, playerConfig.autoSkipIntro, playerConfig.autoSkipOutro) {
        autoSkipCountdownSec = 0
        val seg = currentSkipSegment ?: return@LaunchedEffect
        val autoEnabled = when {
            seg.type.contains("op", true) -> playerConfig.autoSkipIntro
            seg.type.contains("ed", true) -> playerConfig.autoSkipOutro
            else -> false
        }
        if (!autoEnabled) return@LaunchedEffect
        for (sec in 5 downTo 1) {
            autoSkipCountdownSec = sec
            delay(1000L)
        }
        autoSkipCountdownSec = 0
        exoPlayer.seekTo(seg.endMs.coerceAtMost(durationMs))
        gestureHint = "Skipped ${seg.label}"
    }

    // Live Subtitle Display (supports delay shifting when parsedExternalCues are present!)
    val effectiveSubtitleLines = remember(captionLines, parsedExternalCues, positionMs, playerConfig.subtitleDelayMs) {
        if (playerConfig.subtitleDelayMs != 0L && parsedExternalCues.isNotEmpty()) {
            val shiftedPos = positionMs - playerConfig.subtitleDelayMs
            parsedExternalCues
                .filter { shiftedPos in it.startMs..it.endMs }
                .map { it.text }
        } else {
            captionLines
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
        val curIdx = presets.indexOfFirst { abs(it - playerConfig.playbackSpeed) < 0.05f }
        val next = presets[(curIdx + 1) % presets.size]
        extViewModel.repository.updatePlayerSettings { it.copy(playbackSpeed = next) }
        gestureHint = "Speed ${formatSpeedBadge(next)}"
        controlsInteractionTick++
    }

    val cycleResizeMode: () -> Unit = {
        val modes = PlayerResizeMode.entries
        val next = modes[(modes.indexOf(playerConfig.resizeMode) + 1) % modes.size]
        extViewModel.repository.updatePlayerSettings { it.copy(resizeMode = next) }
        gestureHint = "Resize: ${next.label}"
        controlsInteractionTick++
    }

    val cycleDecoderMode: () -> Unit = {
        val modes = listOf("auto", "yes", "no")
        val next = modes[(modes.indexOf(playerConfig.hardwareDecodingMode) + 1) % modes.size]
        pendingSeekMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        extViewModel.repository.updatePlayerSettings { it.copy(hardwareDecodingMode = next) }
        gestureHint = when (next) {
            "yes" -> "Decoder: HW Only"
            "no" -> "Decoder: SW Preferred"
            else -> "Decoder: Auto"
        }
        controlsInteractionTick++
    }

    val toggleOrientationQuick: () -> Unit = {
        val next = when (playerConfig.defaultOrientation) {
            PlayerOrientationMode.AUTO_LANDSCAPE -> PlayerOrientationMode.LANDSCAPE_LEFT
            PlayerOrientationMode.LANDSCAPE_LEFT -> PlayerOrientationMode.LANDSCAPE_RIGHT
            PlayerOrientationMode.LANDSCAPE_RIGHT -> PlayerOrientationMode.PORTRAIT
            else -> PlayerOrientationMode.AUTO_LANDSCAPE
        }
        extViewModel.repository.updatePlayerSettings { it.copy(defaultOrientation = next) }
        gestureHint = "Orientation: ${next.label}"
        controlsInteractionTick++
    }

    val normalizedSkipRanges = remember(skipSegments, durationMs) {
        if (durationMs <= 1000L) emptyList()
        else skipSegments.map { seg ->
            (seg.startMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) to
                (seg.endMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        }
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

        // Visual color filter overlay if Shader / Tone preset selected
        val presetTint = when (playerConfig.visualPreset) {
            "Warm Cinema" -> Color(0x22FF9E40)
            "Vivid" -> Color(0x1638BDF8)
            "Crisp" -> Color(0x14FFFFFF)
            "Darkroom" -> Color(0x45000000)
            else -> Color.Transparent
        }
        if (presetTint != Color.Transparent) {
            Box(modifier = Modifier.fillMaxSize().background(presetTint))
        }

        // AnymeX PlayerOverlay subtle dark vertical gradient when HUD is visible
        if (controlsVisible && !isLocked) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.45f),
                                Color.Black.copy(alpha = if (playerConfig.ambientMode) 0.25f else 0.14f),
                                Color.Black.copy(alpha = 0.55f),
                            )
                        )
                    )
            )
        }

        // Unified AnymeX DoubleTapSeekWidget Gesture Engine
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(
                    isLocked,
                    playerConfig.doubleTapSeekSeconds,
                    playerConfig.swipeGesturesEnabled,
                    playerConfig.slideToSeekEnabled,
                    playerConfig.holdFor2xEnabled,
                    durationMs,
                ) {
                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                    val heightPx = size.height.toFloat().coerceAtLeast(1f)
                    val touchSlop = viewConfig.touchSlop
                    var lastTapUpTime = 0L
                    var lastTapUpX = -1f
                    var singleTapJob: kotlinx.coroutines.Job? = null

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var mode = 0 // 0=undecided, 1=horizontal scrub, 2=vertical swipe, 3=hold speed
                        var accumulatedX = 0f
                        var accumulatedY = 0f
                        var hadControlsBeforeGesture = controlsVisible
                        var wasPlayingBeforeScrub = exoPlayer.isPlaying
                        var dragStartMs = exoPlayer.currentPosition
                        var curScrubMs = dragStartMs
                        var lastSeekDispatch = 0L

                        // Fractional accumulators for buttery brightness / volume scaling
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        var volAccum = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                        var brightAccum = activity?.window?.attributes?.screenBrightness
                            ?.takeIf { it >= 0f } ?: 0.5f

                        // Long-press Hold-to-2x coroutine arm
                        var holdJob: kotlinx.coroutines.Job? = null
                        if (!isLocked && playerConfig.holdFor2xEnabled && exoPlayer.isPlaying) {
                            holdJob = scope.launch {
                                delay(240L)
                                if (mode == 0) {
                                    mode = 3
                                    singleTapJob?.cancel()
                                    isHoldingSpeed = true
                                    holdSpeedValue = 2.0f
                                    if (controlsVisible) controlsVisible = false
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }
                        }

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null) break

                                if (!change.pressed) {
                                    change.consume()
                                    holdJob?.cancel()

                                    when (mode) {
                                        0 -> {
                                            // Tap or Double-Tap!
                                            val now = System.currentTimeMillis()
                                            val isLeftHalf = startPos.x < widthPx / 2f
                                            val wasLeftLast = lastTapUpX < widthPx / 2f
                                            val isDoubleTap = !isLocked &&
                                                playerConfig.doubleTapSeekSeconds > 0 &&
                                                now - lastTapUpTime < 260L &&
                                                lastTapUpX >= 0f &&
                                                isLeftHalf == wasLeftLast

                                            if (isDoubleTap) {
                                                singleTapJob?.cancel()
                                                lastTapUpTime = now
                                                val stepMs = playerConfig.doubleTapSeekSeconds * 1000L
                                                val base = seekChainTargetMs ?: exoPlayer.currentPosition
                                                val target = if (isLeftHalf) {
                                                    (base - stepMs).coerceAtLeast(0L)
                                                } else {
                                                    (base + stepMs).coerceAtMost(durationMs)
                                                }
                                                seekChainTargetMs = target
                                                lastTapLocalPos = startPos
                                                exoPlayer.seekTo(target)
                                                if (isLeftHalf) {
                                                    leftTapCount += 1
                                                    rightTapCount = 0
                                                } else {
                                                    rightTapCount += 1
                                                    leftTapCount = 0
                                                }
                                                if (controlsVisible) controlsVisible = false
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            } else {
                                                lastTapUpTime = now
                                                lastTapUpX = startPos.x
                                                singleTapJob?.cancel()
                                                singleTapJob = scope.launch {
                                                    if (!isLocked && playerConfig.doubleTapSeekSeconds > 0) {
                                                        delay(250L)
                                                    }
                                                    controlsVisible = !controlsVisible
                                                    controlsInteractionTick++
                                                }
                                            }
                                        }
                                        1 -> {
                                            // Finish horizontal scrub
                                            exoPlayer.seekTo(curScrubMs)
                                            isHorizontalScrubbing = false
                                            if (wasPlayingBeforeScrub) exoPlayer.play()
                                            controlsVisible = hadControlsBeforeGesture
                                            controlsInteractionTick++
                                        }
                                        2 -> {
                                            // Finish brightness / volume vertical swipe
                                            scope.launch {
                                                delay(650L)
                                                activeMediaIndicatorIsBrightness = null
                                            }
                                        }
                                        3 -> {
                                            // Finish Hold-for-2x
                                            isHoldingSpeed = false
                                            holdSpeedValue = 2.0f
                                            controlsVisible = hadControlsBeforeGesture
                                            controlsInteractionTick++
                                        }
                                    }
                                    break
                                }

                                val delta = change.positionChange()
                                accumulatedX += delta.x
                                accumulatedY += delta.y

                                if (mode == 0 && hypot(accumulatedX, accumulatedY) > touchSlop) {
                                    holdJob?.cancel()
                                    singleTapJob?.cancel()
                                    if (!isLocked) {
                                        if (abs(accumulatedX) > abs(accumulatedY)) {
                                            if (playerConfig.slideToSeekEnabled) {
                                                mode = 1
                                                hadControlsBeforeGesture = controlsVisible
                                                wasPlayingBeforeScrub = exoPlayer.isPlaying
                                                dragStartMs = exoPlayer.currentPosition
                                                curScrubMs = dragStartMs
                                                scrubTargetMs = curScrubMs
                                                scrubDeltaMs = 0L
                                                isHorizontalScrubbing = true
                                                if (wasPlayingBeforeScrub) exoPlayer.pause()
                                                if (controlsVisible) controlsVisible = false
                                            }
                                        } else if (playerConfig.swipeGesturesEnabled) {
                                            mode = 2
                                        }
                                    }
                                }

                                when (mode) {
                                    1 -> {
                                        change.consume()
                                        val msPerPx = (durationMs * 0.80f) / widthPx
                                        val step = (delta.x * msPerPx).toLong()
                                        curScrubMs = (curScrubMs + step).coerceIn(0L, durationMs)
                                        scrubTargetMs = curScrubMs
                                        scrubDeltaMs = curScrubMs - dragStartMs
                                        val now = System.currentTimeMillis()
                                        if (now - lastSeekDispatch > 160L) {
                                            lastSeekDispatch = now
                                            exoPlayer.seekTo(curScrubMs)
                                        }
                                    }
                                    2 -> {
                                        change.consume()
                                        val isLeft = startPos.x < widthPx / 2f
                                        val fracDelta = -delta.y / (heightPx * 0.65f)
                                        if (isLeft && activity != null) {
                                            brightAccum = (brightAccum + fracDelta).coerceIn(0.02f, 1.0f)
                                            val attrs = activity.window.attributes
                                            attrs.screenBrightness = brightAccum
                                            activity.window.attributes = attrs
                                            activeMediaIndicatorIsBrightness = true
                                            mediaIndicatorFraction = brightAccum
                                        } else if (!isLeft) {
                                            volAccum = (volAccum + fracDelta * maxVol).coerceIn(0f, maxVol.toFloat())
                                            val roundedVol = volAccum.roundToInt().coerceIn(0, maxVol)
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, roundedVol, 0)
                                            activeMediaIndicatorIsBrightness = false
                                            mediaIndicatorFraction = roundedVol.toFloat() / maxVol.toFloat()
                                        }
                                    }
                                    3 -> {
                                        change.consume()
                                        // Drag vertically up/down to modulate hold speed between 1.0x and 4.0x
                                        val totalDy = change.position.y - startPos.y
                                        val norm = (-totalDy / (heightPx * 0.35f)).coerceIn(-0.5f, 1.0f)
                                        val raw = if (norm >= 0f) 2.0f + norm * 2.0f else 2.0f + norm * 2.0f
                                        val stepped = ((raw * 2f).roundToInt() / 2f).coerceIn(0.5f, 4.0f)
                                        if (stepped != holdSpeedValue) {
                                            holdSpeedValue = stepped
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                }
                            }
                        } finally {
                            holdJob?.cancel()
                        }
                    }
                },
        ) {
            // Double-Tap Seek Ripple + Chevrons Overlay
            if (leftTapCount > 0) {
                DoubleTapSeekRipple(
                    isLeft = true,
                    secondsTotal = leftTapCount * playerConfig.doubleTapSeekSeconds,
                    progress = rippleProgress.value,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (rightTapCount > 0) {
                DoubleTapSeekRipple(
                    isLeft = false,
                    secondsTotal = rightTapCount * playerConfig.doubleTapSeekSeconds,
                    progress = rippleProgress.value,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Top-Center Glowing Hold-for-2x Speed Pill
        AnimatedVisibility(
            visible = isHoldingSpeed,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 18.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                tonalElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.FastForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = formatSpeedBadge(holdSpeedValue),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // Top-Center Horizontal Scrub Preview Capsule
        AnimatedVisibility(
            visible = isHorizontalScrubbing,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 18.dp),
        ) {
            val deltaSec = scrubDeltaMs / 1000L
            val deltaPrefix = if (deltaSec >= 0L) "+${deltaSec}s" else "${deltaSec}s"
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.95f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                tonalElevation = 8.dp,
                modifier = Modifier.width(248.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (scrubDeltaMs >= 0L) Icons.Default.FastForward else Icons.Default.FastRewind,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = formatMs(scrubTargetMs),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "$deltaPrefix / ${formatMs(durationMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (scrubTargetMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                    )
                }
            }
        }

        // Brightness / Volume Vertical Swipe MediaIndicator Pill
        AnimatedVisibility(
            visible = activeMediaIndicatorIsBrightness != null,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 74.dp),
        ) {
            val isBright = activeMediaIndicatorIsBrightness ?: true
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                tonalElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = when {
                            isBright -> Icons.Default.Brightness6
                            mediaIndicatorFraction <= 0.01f -> Icons.AutoMirrored.Filled.VolumeOff
                            else -> Icons.AutoMirrored.Filled.VolumeUp
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    LinearProgressIndicator(
                        progress = { mediaIndicatorFraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .width(108.dp)
                            .height(6.dp)
                            .clip(CircleShape),
                    )
                    Text(
                        text = "${(mediaIndicatorFraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // Subtitle Cues Overlay
        if (effectiveSubtitleLines.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 32.dp)
                    .padding(bottom = if (controlsVisible && !isLocked) 152.dp else 28.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.Black.copy(alpha = playerConfig.subtitleBgOpacity.coerceIn(0f, 0.95f)),
                ) {
                    Text(
                        text = effectiveSubtitleLines.joinToString("\n"),
                        color = Color.White,
                        fontSize = playerConfig.subtitleFontSizeSp.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Transient Toast/Sync Feedback Badge
        AnimatedVisibility(
            visible = gestureHint != null && !isHorizontalScrubbing && !isHoldingSpeed,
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

        // External Player or Playback Failure Card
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
                                    val isLocalFile = activeStreamUrl.startsWith("file://", ignoreCase = true) ||
                                        activeStreamUrl.startsWith("content://", ignoreCase = true) ||
                                        activeStreamUrl.startsWith("/")
                                    playerErrorText = null
                                    triedKinds.clear()
                                    forcedKind = null
                                    useProxy = !isLocalFile
                                    loadNonce++
                                },
                        ) {
                            Text(
                                text = if (activeStreamUrl.startsWith("file://", ignoreCase = true) ||
                                    activeStreamUrl.startsWith("content://", ignoreCase = true) ||
                                    activeStreamUrl.startsWith("/")
                                ) "Retry" else "Retry Proxy",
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
                                .clickable { activeSidePane = WatchSidePane.QUALITY_SOURCES },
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

        // Locked Controls: Unlock Pill + Passive Bottom Progress Bar (AnymeX Locked HUD parity)
        if (isLocked && controlsVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(18.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    IconButton(
                        onClick = {
                            isLocked = false
                            controlsInteractionTick++
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.LockOpen,
                            contentDescription = "Unlock player",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp)
                        .height(5.dp)
                        .clip(CircleShape),
                )
            }
        }

        // Standalone AniSkip Skip Intro / Outro Pill (visible even when HUD is hidden!)
        if (currentSkipSegment != null && !isLocked) {
            val seg = currentSkipSegment
            val bottomOffset = if (controlsVisible) 136.dp else 24.dp
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .safeDrawingPadding()
                    .padding(end = 20.dp, bottom = bottomOffset),
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    tonalElevation = 6.dp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            exoPlayer.seekTo(seg.endMs.coerceAtMost(durationMs))
                            cancelledSegmentKeys = cancelledSegmentKeys + seg.startMs
                            autoSkipCountdownSec = 0
                            gestureHint = "Skipped ${seg.label}"
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = if (autoSkipCountdownSec > 0) {
                                "Skipping ${seg.label} (${autoSkipCountdownSec}s)"
                            } else {
                                "Skip ${seg.label}"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (autoSkipCountdownSec > 0) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cancel auto-skip",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable {
                                        cancelledSegmentKeys = cancelledSegmentKeys + seg.startMs
                                        autoSkipCountdownSec = 0
                                    },
                            )
                        }
                    }
                }
            }
        }

        // AnymeX Single-Dock HUD Overlays
        AnimatedVisibility(
            visible = controlsVisible && !isLocked,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(220)),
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
                        modifier = Modifier.weight(1f, fill = false).widthIn(max = 460.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 8.dp, top = 7.dp, end = 16.dp, bottom = 7.dp),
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
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = activeEpisodeTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "$activeSeriesTitle · Ep $activeEpisodeNumber",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Text(
                                            text = qualityLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                        )
                                    }
                                }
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
                            // AnymeX DecoderQuickButton badge (AUTO / HW / SW)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(onClick = cycleDecoderMode),
                            ) {
                                Text(
                                    text = when (playerConfig.hardwareDecodingMode) {
                                        "yes" -> "HW"
                                        "no" -> "SW"
                                        else -> "AUTO"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    isLocked = true
                                    controlsInteractionTick++
                                }
                            ) {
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
                                    controlsInteractionTick++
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
                            IconButton(onClick = { activeSidePane = WatchSidePane.SETTINGS }) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = "Player settings",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                // Center Play/Pause + Episode Prev/Next Controls
                if (!playerConfig.useExternalPlayer) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(26.dp),
                    ) {
                        IconButton(onClick = { stepEpisode(-1); controlsInteractionTick++ }) {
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
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                onClick = {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    controlsInteractionTick++
                                },
                            )
                        }
                        IconButton(onClick = { stepEpisode(1); controlsInteractionTick++ }) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = "Next episode",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    }
                }

                // Bottom Single-Dock Rounded Control Container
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
                            // Seek row: timestamp + M3 expressive slider + remaining-toggleable duration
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
                                    sliderStyle = playerConfig.sliderStyle,
                                    isPlaying = isPlaying,
                                    skipSegments = normalizedSkipRanges,
                                    totalDurationMs = durationMs,
                                    onScrubStart = { controlsInteractionTick++ },
                                    onScrubEnd = { controlsInteractionTick++ },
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
                                    text = if (showRemainingTime) {
                                        "-${formatMs((durationMs - positionMs).coerceAtLeast(0L))}"
                                    } else {
                                        formatMs(durationMs)
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            showRemainingTime = !showRemainingTime
                                            controlsInteractionTick++
                                        }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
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
                                        onClick = { activeSidePane = WatchSidePane.EPISODES },
                                    )
                                    DockControlPill(
                                        icon = Icons.Default.ScreenRotation,
                                        label = null,
                                        onClick = toggleOrientationQuick,
                                    )
                                    DockControlPill(
                                        icon = Icons.Default.Tune,
                                        label = "Shaders",
                                        onClick = { activeSidePane = WatchSidePane.SHADERS },
                                    )
                                    DockControlPill(
                                        icon = null,
                                        label = qualityLabel,
                                        onClick = { activeSidePane = WatchSidePane.QUALITY_SOURCES },
                                    )
                                    DockControlPill(
                                        icon = Icons.Default.Subtitles,
                                        label = "Subtitles",
                                        onClick = { activeSidePane = WatchSidePane.SUBTITLES },
                                    )
                                    DockControlPill(
                                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                                        label = "Audio",
                                        onClick = { activeSidePane = WatchSidePane.AUDIO },
                                    )
                                    DockControlPill(
                                        icon = null,
                                        label = formatSpeedBadge(playerConfig.playbackSpeed),
                                        onClick = { activeSidePane = WatchSidePane.SPEED },
                                    )
                                    DockControlPill(
                                        icon = Icons.Default.FitScreen,
                                        label = null,
                                        onClick = cycleResizeMode,
                                    )
                                    DockControlPill(
                                        icon = Icons.Default.Forward30,
                                        label = "+${playerConfig.megaSeekDurationSeconds}s",
                                        onClick = {
                                            val target = (exoPlayer.currentPosition + playerConfig.megaSeekDurationSeconds * 1000L)
                                                .coerceAtMost(durationMs)
                                            exoPlayer.seekTo(target)
                                            gestureHint = "+${playerConfig.megaSeekDurationSeconds}s"
                                            controlsInteractionTick++
                                        },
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
                                        onClick = {
                                            showMoreMenu = true
                                            controlsInteractionTick++
                                        },
                                    )
                                    DropdownMenu(
                                        expanded = showMoreMenu,
                                        onDismissRequest = { showMoreMenu = false },
                                    ) {
                                        DropdownMenuItem(
                                            leadingIcon = { Icon(Icons.Default.Sync, null) },
                                            text = { Text("Sync Subtitles") },
                                            onClick = {
                                                showMoreMenu = false
                                                activeSidePane = WatchSidePane.SYNC_SUBS
                                            },
                                        )
                                        DropdownMenuItem(
                                            leadingIcon = { Icon(Icons.Default.Speed, null) },
                                            text = { Text("Speed Controls (${formatSpeedBadge(playerConfig.playbackSpeed)})") },
                                            onClick = {
                                                showMoreMenu = false
                                                activeSidePane = WatchSidePane.SPEED
                                            },
                                        )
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
                                                activeSidePane = WatchSidePane.SETTINGS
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

        // Slide-In Player Settings Drawer
        PlayerSettingsDrawer(
            visible = activeSidePane == WatchSidePane.SETTINGS,
            config = playerConfig,
            onUpdateConfig = { extViewModel.repository.updatePlayerSettings(it) },
            onOpenSubtitles = { activeSidePane = WatchSidePane.SUBTITLES },
            onOpenSyncSubtitles = { activeSidePane = WatchSidePane.SYNC_SUBS },
            onOpenAudioTracks = { activeSidePane = WatchSidePane.AUDIO },
            onOpenExternalNow = openInExternalPlayer,
            onDismiss = {
                activeSidePane = WatchSidePane.NONE
                controlsInteractionTick++
            },
        )

        // Episodes Playlist Side Pane
        EpisodesSidePane(
            visible = activeSidePane == WatchSidePane.EPISODES,
            episodes = session.episodes,
            currentNumber = activeEpisodeNumber,
            onSelectEpisode = { ep ->
                activeSidePane = WatchSidePane.NONE
                switchToEpisode(ep)
            },
            onDismiss = {
                activeSidePane = WatchSidePane.NONE
                controlsInteractionTick++
            },
        )

        // Quality & Servers Side Pane (with concurrent server health ping tester)
        run {
            val links = session.links.ifEmpty {
                listOf(ExtensionStreamLink(url = activeStreamUrl, name = "Current Stream", quality = qualityLabel))
            }
            val videoGroups = exoPlayer.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
            val videoOpts = buildList {
                val hasOverride = exoPlayer.trackSelectionParameters.overrides.any {
                    it.value.type == C.TRACK_TYPE_VIDEO
                }
                add(SelectableTrackOption("auto", "Auto (ABR)", "Adaptive bitrate", selected = !hasOverride))
                videoGroups.forEachIndexed { gIdx, grp ->
                    for (tIdx in 0 until grp.length) {
                        val fmt = grp.getTrackFormat(tIdx)
                        val labelStr = if (fmt.height > 0) "${fmt.height}p" else "Video ${gIdx + 1}"
                        val kbps = if (fmt.bitrate > 0) "${fmt.bitrate / 1000} kbps" else ""
                        add(
                            SelectableTrackOption(
                                id = "${gIdx}_$tIdx",
                                label = labelStr,
                                detail = kbps,
                                selected = hasOverride && grp.isTrackSelected(tIdx),
                            )
                        )
                    }
                }
            }
            QualitySourcesSidePane(
                visible = activeSidePane == WatchSidePane.QUALITY_SOURCES,
                links = links,
                activeUrl = activeStreamUrl,
                videoTracks = videoOpts,
                probeResults = serverProbeResults,
                isTestingServers = isTestingServers,
                onTestServers = {
                    if (!isTestingServers && links.isNotEmpty()) {
                        scope.launch {
                            isTestingServers = true
                            serverProbeResults = links.associate {
                                it.url to ServerProbeResult(ServerProbeState.TESTING)
                            }
                            links.forEach { srv ->
                                val res = AnymeXWatchHelpers.testServerConnection(sharedHttpClient, srv)
                                serverProbeResults = serverProbeResults + (srv.url to res)
                            }
                            isTestingServers = false
                        }
                    }
                },
                onSelectServer = { chosen ->
                    activeSidePane = WatchSidePane.NONE
                    pendingSeekMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    activeStreamUrl = chosen.url
                    activeReferer = chosen.referer
                    activeOrigin = chosen.origin
                    activeUserAgent = chosen.userAgent
                    selectedExternalSubUrl = chosen.subtitles.firstOrNull()?.url ?: chosen.subtitleUrl
                },
                onSelectVideoTrack = { opt ->
                    if (opt.id == "auto") {
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                            .build()
                    } else {
                        val parts = opt.id.split('_')
                        val gIdx = parts.getOrNull(0)?.toIntOrNull()
                        val tIdx = parts.getOrNull(1)?.toIntOrNull() ?: 0
                        val grp = gIdx?.let { videoGroups.getOrNull(it) }
                        if (grp != null) {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                .addOverride(TrackSelectionOverride(grp.mediaTrackGroup, tIdx))
                                .build()
                        }
                    }
                    activeSidePane = WatchSidePane.NONE
                },
                onDismiss = {
                    activeSidePane = WatchSidePane.NONE
                    controlsInteractionTick++
                },
            )
        }

        // Subtitles Side Pane
        run {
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
            SubtitlesSidePane(
                visible = activeSidePane == WatchSidePane.SUBTITLES,
                tracks = options,
                onSelectTrack = { opt ->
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
                            val chosenLabel = grp.getTrackFormat(tIdx).label
                            val matchedExt = activeSubtitles.find { it.label == chosenLabel }
                            if (matchedExt != null) selectedExternalSubUrl = matchedExt.url
                        }
                    }
                    activeSidePane = WatchSidePane.NONE
                },
                onOpenSyncSubs = { activeSidePane = WatchSidePane.SYNC_SUBS },
                onDismiss = {
                    activeSidePane = WatchSidePane.NONE
                    controlsInteractionTick++
                },
            )
        }

        // Sync Subtitles Side Pane
        SyncSubsSidePane(
            visible = activeSidePane == WatchSidePane.SYNC_SUBS,
            delayMs = playerConfig.subtitleDelayMs,
            cues = parsedExternalCues,
            currentPositionMs = positionMs,
            onChangeDelay = { nextDelay ->
                extViewModel.repository.updatePlayerSettings { it.copy(subtitleDelayMs = nextDelay) }
            },
            onSeekToCue = { tsMs ->
                exoPlayer.seekTo(tsMs)
                gestureHint = "Jumped to ${formatMs(tsMs)}"
            },
            onDismiss = {
                activeSidePane = WatchSidePane.NONE
                controlsInteractionTick++
            },
        )

        // Audio Track Side Pane
        run {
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
            AudioSidePane(
                visible = activeSidePane == WatchSidePane.AUDIO,
                tracks = options,
                onSelectTrack = { opt ->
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
                    activeSidePane = WatchSidePane.NONE
                },
                onDismiss = {
                    activeSidePane = WatchSidePane.NONE
                    controlsInteractionTick++
                },
            )
        }

        // Playback Speed Side Pane
        SpeedSidePane(
            visible = activeSidePane == WatchSidePane.SPEED,
            currentSpeed = playerConfig.playbackSpeed,
            onSelectSpeed = { spd ->
                extViewModel.repository.updatePlayerSettings { it.copy(playbackSpeed = spd) }
            },
            onDismiss = {
                activeSidePane = WatchSidePane.NONE
                controlsInteractionTick++
            },
        )

        // Shaders / Tone Preset Side Pane
        ShadersSidePane(
            visible = activeSidePane == WatchSidePane.SHADERS,
            activePreset = playerConfig.visualPreset,
            onSelectPreset = { preset ->
                extViewModel.repository.updatePlayerSettings { it.copy(visualPreset = preset) }
                gestureHint = "Tone: $preset"
                activeSidePane = WatchSidePane.NONE
            },
            onDismiss = {
                activeSidePane = WatchSidePane.NONE
                controlsInteractionTick++
            },
        )
    }
}

@Composable
private fun DoubleTapSeekRipple(
    isLeft: Boolean,
    secondsTotal: Int,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val cx = if (isLeft) -size.width * 0.14f else size.width * 1.14f
            val maxR = size.height * 0.85f
            val r = maxR * (0.38f + 0.62f * progress.coerceIn(0f, 1f))
            drawCircle(
                color = primaryColor.copy(alpha = 0.24f * (1f - progress * 0.55f)),
                radius = r,
                center = Offset(cx, cy),
            )
        }
        Column(
            modifier = Modifier
                .align(if (isLeft) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 46.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (isLeft) Icons.Default.FastRewind else Icons.Default.FastForward,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(34.dp),
            )
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.65f),
            ) {
                Text(
                    text = if (isLeft) "-${secondsTotal}s" else "+${secondsTotal}s",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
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
