package com.anisync.android.presentation.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionStreamLink
import com.anisync.android.presentation.components.player.AnymeXSettingsHeader

/**
 * Reusable AnymeX `EpisodeSidePane` + `WatchSettingsPane` slide-in right drawer host.
 * Uses AniSync Material 3 colorScheme cleanly.
 */
@Composable
fun AnymeXSidePaneScaffold(
    visible: Boolean,
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    headerActions: @Composable RowScope.() -> Unit = {},
    tabBar: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.50f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)),
                tonalElevation = 8.dp,
                modifier = Modifier
                    .widthIn(min = 310.dp, max = 400.dp)
                    .fillMaxWidth(0.56f)
                    .fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding(),
                ) {
                    AnymeXSettingsHeader(
                        title = title,
                        onClose = onDismiss,
                        trailingActions = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                content = headerActions,
                            )
                        },
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 6.dp),
                        )
                    }
                    tabBar()
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        content = content,
                    )
                }
            }
        }
    }
}

@Composable
private fun SidePaneTabRow(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .clickable { onSelect(idx) },
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** AnymeX Episodes / Playlist Side Pane with search and reverse toggle. */
@Composable
fun EpisodesSidePane(
    visible: Boolean,
    episodes: List<ExtensionMediaItem>,
    currentNumber: Int,
    onSelectEpisode: (ExtensionMediaItem) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var reversed by remember { mutableStateOf(false) }

    val displayed = remember(episodes, query, reversed) {
        val list = if (query.isBlank()) episodes else episodes.filter {
            it.title.contains(query, true) || it.number.toString().contains(query)
        }
        if (reversed) list.reversed() else list
    }

    AnymeXSidePaneScaffold(
        visible = visible,
        title = "Episodes (${episodes.size})",
        onDismiss = onDismiss,
        headerActions = {
            IconButton(onClick = { reversed = !reversed }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.SwapVert, contentDescription = "Reverse order")
            }
        },
        tabBar = {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .height(42.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Default.Search,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(
                                "Search episodes...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        },
    ) {
        if (displayed.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No matching episodes", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(displayed, key = { "${it.number}_${it.url}" }) { ep ->
                    val current = ep.number == currentNumber
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (current) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectEpisode(ep) },
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (current) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                            ) {
                                Text(
                                    text = "EP ${ep.number}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (current) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ep.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = listOfNotNull(
                                    ep.subtitle.takeIf { it.isNotBlank() },
                                    ep.runtimeMinutes?.let { "${it}m" },
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (current) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    contentDescription = "Playing",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * AnymeX Quality / Servers Side Pane (`source_popup.dart` parity):
 * - Servers tab: extracted CloudStream servers + concurrent Test Servers ping/latency badge
 * - Inbuilt tab: ExoPlayer internal adaptive video quality tracks
 */
@Composable
fun QualitySourcesSidePane(
    visible: Boolean,
    links: List<ExtensionStreamLink>,
    activeUrl: String,
    videoTracks: List<SelectableTrackOption>,
    probeResults: Map<String, ServerProbeResult>,
    isTestingServers: Boolean,
    onTestServers: () -> Unit,
    onSelectServer: (ExtensionStreamLink) -> Unit,
    onSelectVideoTrack: (SelectableTrackOption) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    AnymeXSidePaneScaffold(
        visible = visible,
        title = "Quality & Servers",
        onDismiss = onDismiss,
        headerActions = {
            if (selectedTab == 0 && links.isNotEmpty()) {
                IconButton(
                    enabled = !isTestingServers,
                    onClick = onTestServers,
                    modifier = Modifier.size(36.dp),
                ) {
                    if (isTestingServers) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.WifiTethering, contentDescription = "Test servers")
                    }
                }
            }
        },
        tabBar = {
            SidePaneTabRow(
                tabs = listOf("Servers (${links.size})", "Inbuilt (${videoTracks.size})"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
            )
        },
    ) {
        if (selectedTab == 0) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(links, key = { "${it.name}_${it.url}" }) { link ->
                    val selected = link.url == activeUrl
                    val probe = probeResults[link.url]
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectServer(link) },
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.HighQuality,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${link.name} · ${link.quality}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val detail = buildString {
                                    append(if (link.isHls) "HLS" else link.streamKind.name)
                                    if (link.subtitleCount > 0) append(" · ${link.subtitleCount} sub")
                                    probe?.let {
                                        when (it.state) {
                                            ServerProbeState.TESTING -> append(" · Testing…")
                                            ServerProbeState.OK -> append(" · ${it.latencyMs}ms (HTTP ${it.statusCode})")
                                            ServerProbeState.FAILED -> append(" · Unreachable${it.statusCode?.let { c -> " ($c)" } ?: ""}")
                                        }
                                    }
                                }
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (probe?.state) {
                                        ServerProbeState.OK -> MaterialTheme.colorScheme.primary
                                        ServerProbeState.FAILED -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (selected) {
                                Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        } else {
            TrackOptionList(options = videoTracks, emptyMessage = "Adaptive ABR automatic quality active", onSelect = onSelectVideoTrack)
        }
    }
}

/** AnymeX Subtitles Side Pane (Source / Inbuilt + Sync shortcut). */
@Composable
fun SubtitlesSidePane(
    visible: Boolean,
    tracks: List<SelectableTrackOption>,
    onSelectTrack: (SelectableTrackOption) -> Unit,
    onOpenSyncSubs: () -> Unit,
    onDismiss: () -> Unit,
) {
    AnymeXSidePaneScaffold(
        visible = visible,
        title = "Subtitles",
        onDismiss = onDismiss,
        headerActions = {
            IconButton(onClick = onOpenSyncSubs, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Sync, contentDescription = "Sync subtitles")
            }
        },
    ) {
        TrackOptionList(
            options = tracks,
            emptyMessage = "No subtitle tracks available on this stream",
            onSelect = onSelectTrack,
        )
    }
}

/** AnymeX Audio Side Pane (Embedded & MergingMediaSource tracks). */
@Composable
fun AudioSidePane(
    visible: Boolean,
    tracks: List<SelectableTrackOption>,
    onSelectTrack: (SelectableTrackOption) -> Unit,
    onDismiss: () -> Unit,
) {
    AnymeXSidePaneScaffold(
        visible = visible,
        title = "Audio Tracks",
        onDismiss = onDismiss,
    ) {
        TrackOptionList(
            options = tracks,
            emptyMessage = "Single default audio track",
            onSelect = onSelectTrack,
        )
    }
}

/** AnymeX Sync Subtitles Side Pane (`sync_subs_popup.dart` parity): +/- delay & live cue jump list. */
@Composable
fun SyncSubsSidePane(
    visible: Boolean,
    delayMs: Long,
    cues: List<ParsedSubtitleCue>,
    currentPositionMs: Long,
    onChangeDelay: (Long) -> Unit,
    onSeekToCue: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val adjustedPos = currentPositionMs - delayMs
    val activeIdx = remember(cues, adjustedPos) {
        cues.indexOfFirst { adjustedPos in it.startMs..it.endMs }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(visible, activeIdx) {
        if (visible && activeIdx >= 0) {
            runCatching { listState.animateScrollToItem((activeIdx - 1).coerceAtLeast(0)) }
        }
    }

    AnymeXSidePaneScaffold(
        visible = visible,
        title = "Sync Subtitles",
        subtitle = "Offset: ${if (delayMs >= 0) "+${delayMs}ms" else "${delayMs}ms"}",
        onDismiss = onDismiss,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(-500L to "-500", -100L to "-100").forEach { (delta, lbl) ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onChangeDelay(delayMs + delta) },
                ) {
                    Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text("${lbl}ms", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onChangeDelay(0L) },
            ) {
                Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.RestartAlt, contentDescription = "Reset", modifier = Modifier.size(16.dp))
                }
            }
            listOf(100L to "+100", 500L to "+500").forEach { (delta, lbl) ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onChangeDelay(delayMs + delta) },
                ) {
                    Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text("${lbl}ms", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        if (cues.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Cue timeline viewer supports external .vtt / .srt / .ass tracks.\nDelay still shifts external subtitles live.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(cues, key = { idx, c -> "${idx}_${c.startMs}" }) { idx, cue ->
                    val isActive = idx == activeIdx
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSeekToCue((cue.startMs + delayMs).coerceAtLeast(0L)) },
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${formatCueTimestamp(cue.startMs)} → ${formatCueTimestamp(cue.endMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = cue.text,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** AnymeX Speed Side Pane (`speed_popup.dart` parity): preset chips + fine slider. */
@Composable
fun SpeedSidePane(
    visible: Boolean,
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val presets = remember { listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f) }

    AnymeXSidePaneScaffold(
        visible = visible,
        title = "Playback Speed",
        subtitle = "%.2fx".format(currentSpeed),
        onDismiss = onDismiss,
        headerActions = {
            TextButton(onClick = { onSelectSpeed(1.0f) }) { Text("Reset") }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = { onSelectSpeed((currentSpeed - 0.1f).coerceIn(0.25f, 4.0f)) }) {
                    Icon(Icons.Default.Remove, contentDescription = "Slower")
                }
                Slider(
                    value = currentSpeed.coerceIn(0.25f, 4.0f),
                    onValueChange = { raw ->
                        val snapped = (kotlin.math.round(raw * 20f) / 20f).coerceIn(0.25f, 4.0f)
                        onSelectSpeed(snapped)
                    },
                    valueRange = 0.25f..4.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onSelectSpeed((currentSpeed + 0.1f).coerceIn(0.25f, 4.0f)) }) {
                    Icon(Icons.Default.Add, contentDescription = "Faster")
                }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets.chunked(2)) { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { spd ->
                            val selected = kotlin.math.abs(currentSpeed - spd) < 0.04f
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelectSpeed(spd) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = if (spd % 1f == 0f) "${spd.toInt()}x" else "${spd}x",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    )
                                    if (selected) {
                                        Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** AnymeX Visual Tone / Shaders Side Pane. */
@Composable
fun ShadersSidePane(
    visible: Boolean,
    activePreset: String,
    onSelectPreset: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val presets = remember {
        listOf(
            "Off" to "Natural studio grade",
            "Crisp" to "Boosted micro-contrast & sharp luminance",
            "Vivid" to "Richer cyan/blue punch for anime palettes",
            "Warm Cinema" to "Soft amber film warmth for late-night viewing",
            "Darkroom" to "Reduced peak brightness for pitch-dark rooms",
        )
    }

    AnymeXSidePaneScaffold(
        visible = visible,
        title = "Shaders & Tone",
        onDismiss = onDismiss,
    ) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(presets, key = { it.first }) { (name, desc) ->
                val selected = activePreset == name
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelectPreset(name) },
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (selected) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackOptionList(
    options: List<SelectableTrackOption>,
    emptyMessage: String,
    onSelect: (SelectableTrackOption) -> Unit,
) {
    if (options.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(emptyMessage, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options, key = { it.id }) { opt ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (opt.selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelect(opt) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(opt.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            if (opt.detail.isNotBlank()) {
                                Text(
                                    text = opt.detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (opt.selected) {
                            Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

private fun formatCueTimestamp(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%02d:%02d".format(min, sec)
}
