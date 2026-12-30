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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionStreamLink
import com.anisync.android.extension.PlayerOrientationMode
import com.anisync.android.extension.PlayerResizeMode
import com.anisync.android.extension.PlayerSettingsConfig
import com.anisync.android.presentation.components.player.AnymeXSettingsAccordionCard
import com.anisync.android.presentation.components.player.AnymeXSettingsHeader
import com.anisync.android.presentation.components.player.AnymeXSettingsSliderTile
import com.anisync.android.presentation.components.player.AnymeXSettingsTile
import com.anisync.android.presentation.components.player.AnymeXSettingsToggleTile

data class SelectableTrackOption(
    val id: String,
    val label: String,
    val detail: String = "",
    val selected: Boolean = false,
)

/**
 * Right-side slide-in drawer matching Screenshot 4 (`Player Settings`):
 * collapsible accordion sections (`Quick Defaults`, `Controls & Gestures`, `Subtitles`,
 * `Shaders & Engine`), defaulting orientation to `Auto (Landscape)`.
 */
@Composable
fun PlayerSettingsDrawer(
    visible: Boolean,
    config: PlayerSettingsConfig,
    onUpdateConfig: ((PlayerSettingsConfig) -> PlayerSettingsConfig) -> Unit,
    onOpenSubtitles: () -> Unit,
    onOpenSyncSubtitles: () -> Unit,
    onOpenAudioTracks: () -> Unit,
    onOpenExternalNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    var quickExpanded by remember { mutableStateOf(true) }
    var gesturesExpanded by remember { mutableStateOf(false) }
    var subtitlesExpanded by remember { mutableStateOf(false) }
    var engineExpanded by remember { mutableStateOf(false) }

    var showOrientationDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showResizeDialog by remember { mutableStateOf(false) }
    var showSeekDialog by remember { mutableStateOf(false) }
    var showMegaSeekDialog by remember { mutableStateOf(false) }
    var showVisualDialog by remember { mutableStateOf(false) }
    var showSliderStyleDialog by remember { mutableStateOf(false) }
    var showDecoderDialog by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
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
                    .widthIn(min = 300.dp, max = 380.dp)
                    .fillMaxWidth(0.54f)
                    .fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding(),
                ) {
                    AnymeXSettingsHeader(
                        title = "Player Settings",
                        onClose = onDismiss,
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AnymeXSettingsAccordionCard(
                            title = "Quick Defaults",
                            subtitle = "Orientation, speed, resize mode & external player",
                            icon = Icons.Default.Tune,
                            expanded = quickExpanded,
                            onToggleExpand = { quickExpanded = !quickExpanded },
                        ) {
                            AnymeXSettingsTile(
                                title = "Default Orientation",
                                subtitle = config.defaultOrientation.label,
                                icon = Icons.Default.ScreenRotation,
                                onClick = { showOrientationDialog = true },
                            )
                            AnymeXSettingsTile(
                                title = "Playback Speed",
                                subtitle = "%.2fx".format(config.playbackSpeed),
                                icon = Icons.Default.Speed,
                                onClick = { showSpeedDialog = true },
                            )
                            AnymeXSettingsTile(
                                title = "Resize Mode",
                                subtitle = config.resizeMode.label,
                                icon = Icons.Default.AspectRatio,
                                onClick = { showResizeDialog = true },
                            )
                            AnymeXSettingsToggleTile(
                                title = "Use External Player",
                                subtitle = "Open video streams in an external player by default",
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                checked = config.useExternalPlayer,
                                onCheckedChange = { v ->
                                    onUpdateConfig { it.copy(useExternalPlayer = v) }
                                    if (v) onOpenExternalNow()
                                },
                            )
                            AnymeXSettingsToggleTile(
                                title = "Ambient Mode",
                                subtitle = "Soft glowing frame highlight behind player",
                                icon = Icons.Default.BlurOn,
                                checked = config.ambientMode,
                                onCheckedChange = { v -> onUpdateConfig { it.copy(ambientMode = v) } },
                            )
                        }

                        AnymeXSettingsAccordionCard(
                            title = "Controls & Gestures",
                            subtitle = "Seek intervals, swipe controls & auto-play",
                            icon = Icons.Default.TouchApp,
                            expanded = gesturesExpanded,
                            onToggleExpand = { gesturesExpanded = !gesturesExpanded },
                        ) {
                            AnymeXSettingsTile(
                                title = "Double-Tap Seek",
                                subtitle = "${config.doubleTapSeekSeconds} seconds",
                                icon = Icons.Default.FastForward,
                                onClick = { showSeekDialog = true },
                            )
                            AnymeXSettingsTile(
                                title = "Mega / Intro Skip",
                                subtitle = "+${config.megaSeekDurationSeconds} seconds",
                                icon = Icons.Default.FastForward,
                                onClick = { showMegaSeekDialog = true },
                            )
                            AnymeXSettingsToggleTile(
                                title = "Slide to Seek",
                                subtitle = "Horizontal scrub gesture with preview pill",
                                icon = Icons.Default.TouchApp,
                                checked = config.slideToSeekEnabled,
                                onCheckedChange = { v -> onUpdateConfig { it.copy(slideToSeekEnabled = v) } },
                            )
                            AnymeXSettingsToggleTile(
                                title = "Hold for 2x Speed",
                                subtitle = "Press and hold; slide vertically to vary speed",
                                icon = Icons.Default.Speed,
                                checked = config.holdFor2xEnabled,
                                onCheckedChange = { v -> onUpdateConfig { it.copy(holdFor2xEnabled = v) } },
                            )
                            AnymeXSettingsToggleTile(
                                title = "Swipe Gestures",
                                subtitle = "Vertical slide for brightness & volume",
                                icon = Icons.Default.TouchApp,
                                checked = config.swipeGesturesEnabled,
                                onCheckedChange = { v ->
                                    onUpdateConfig { it.copy(swipeGesturesEnabled = v) }
                                },
                            )
                            AnymeXSettingsToggleTile(
                                title = "Auto-Skip Intro (OP)",
                                subtitle = "5s countdown when Opening segment begins",
                                icon = Icons.Default.FastForward,
                                checked = config.autoSkipIntro,
                                onCheckedChange = { v -> onUpdateConfig { it.copy(autoSkipIntro = v) } },
                            )
                            AnymeXSettingsToggleTile(
                                title = "Auto-Skip Outro (ED)",
                                subtitle = "5s countdown when Ending segment begins",
                                icon = Icons.Default.FastForward,
                                checked = config.autoSkipOutro,
                                onCheckedChange = { v -> onUpdateConfig { it.copy(autoSkipOutro = v) } },
                            )
                            AnymeXSettingsToggleTile(
                                title = "Auto-Play Next Episode",
                                subtitle = "Advance automatically when episode finishes",
                                icon = Icons.Default.PlayCircleOutline,
                                checked = config.autoPlayNext,
                                onCheckedChange = { v -> onUpdateConfig { it.copy(autoPlayNext = v) } },
                            )
                        }

                        AnymeXSettingsAccordionCard(
                            title = "Subtitles & Audio",
                            subtitle = "Track selection, sync offset, text size & readability",
                            icon = Icons.Default.Subtitles,
                            expanded = subtitlesExpanded,
                            onToggleExpand = { subtitlesExpanded = !subtitlesExpanded },
                        ) {
                            AnymeXSettingsTile(
                                title = "Subtitle Track",
                                subtitle = "Choose active embedded or external captions",
                                icon = Icons.Default.Subtitles,
                                onClick = onOpenSubtitles,
                            )
                            AnymeXSettingsTile(
                                title = "Sync Subtitles",
                                subtitle = "Offset: ${if (config.subtitleDelayMs >= 0) "+${config.subtitleDelayMs}" else config.subtitleDelayMs} ms",
                                icon = Icons.Default.Sync,
                                onClick = onOpenSyncSubtitles,
                            )
                            AnymeXSettingsTile(
                                title = "Audio Track",
                                subtitle = "Switch audio language streams",
                                icon = Icons.AutoMirrored.Filled.VolumeUp,
                                onClick = onOpenAudioTracks,
                            )
                            AnymeXSettingsSliderTile(
                                title = "Subtitle Text Size",
                                subtitle = "${config.subtitleFontSizeSp.toInt()}sp",
                                icon = Icons.Default.Subtitles,
                                value = config.subtitleFontSizeSp,
                                valueRange = 12f..28f,
                                onValueChange = { v ->
                                    onUpdateConfig { it.copy(subtitleFontSizeSp = v) }
                                },
                            )
                            AnymeXSettingsSliderTile(
                                title = "Caption Background",
                                subtitle = "${(config.subtitleBgOpacity * 100).toInt()}% opacity",
                                icon = Icons.Default.Subtitles,
                                value = config.subtitleBgOpacity,
                                valueRange = 0f..0.9f,
                                onValueChange = { v ->
                                    onUpdateConfig { it.copy(subtitleBgOpacity = v) }
                                },
                            )
                        }

                        AnymeXSettingsAccordionCard(
                            title = "Shaders & Engine",
                            subtitle = "Progress slider, decoder mode & color presets",
                            icon = Icons.Default.AutoAwesome,
                            expanded = engineExpanded,
                            onToggleExpand = { engineExpanded = !engineExpanded },
                        ) {
                            AnymeXSettingsTile(
                                title = "Progress Slider Style",
                                subtitle = config.sliderStyle,
                                icon = Icons.Default.Waves,
                                onClick = { showSliderStyleDialog = true },
                            )
                            AnymeXSettingsTile(
                                title = "Visual Preset",
                                subtitle = config.visualPreset,
                                icon = Icons.Default.AutoAwesome,
                                onClick = { showVisualDialog = true },
                            )
                            AnymeXSettingsTile(
                                title = "Hardware Decoding",
                                subtitle = when (config.hardwareDecodingMode) {
                                    "yes" -> "Hardware Strict (MediaCodec)"
                                    "no" -> "Software Preferred"
                                    else -> "Auto (HW with Fallback)"
                                },
                                icon = Icons.Default.Memory,
                                onClick = { showDecoderDialog = true },
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    if (showOrientationDialog) {
        OptionPickerDialog(
            title = "Default Orientation",
            options = PlayerOrientationMode.entries,
            selected = config.defaultOrientation,
            labelOf = { it.label },
            onSelect = { mode ->
                onUpdateConfig { it.copy(defaultOrientation = mode) }
                showOrientationDialog = false
            },
            onDismiss = { showOrientationDialog = false },
        )
    }
    if (showSpeedDialog) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        OptionPickerDialog(
            title = "Playback Speed",
            options = speeds,
            selected = config.playbackSpeed,
            labelOf = { "%.2fx".format(it) },
            onSelect = { spd ->
                onUpdateConfig { it.copy(playbackSpeed = spd) }
                showSpeedDialog = false
            },
            onDismiss = { showSpeedDialog = false },
        )
    }
    if (showResizeDialog) {
        OptionPickerDialog(
            title = "Resize Mode",
            options = PlayerResizeMode.entries,
            selected = config.resizeMode,
            labelOf = { it.label },
            onSelect = { mode ->
                onUpdateConfig { it.copy(resizeMode = mode) }
                showResizeDialog = false
            },
            onDismiss = { showResizeDialog = false },
        )
    }
    if (showSeekDialog) {
        val seeks = listOf(5, 10, 15, 30)
        OptionPickerDialog(
            title = "Double-Tap Seek Duration",
            options = seeks,
            selected = config.doubleTapSeekSeconds,
            labelOf = { "$it seconds" },
            onSelect = { sec ->
                onUpdateConfig { it.copy(doubleTapSeekSeconds = sec) }
                showSeekDialog = false
            },
            onDismiss = { showSeekDialog = false },
        )
    }
    if (showMegaSeekDialog) {
        val seeks = listOf(60, 85, 90, 120)
        OptionPickerDialog(
            title = "Mega / Intro Skip Duration",
            options = seeks,
            selected = config.megaSeekDurationSeconds,
            labelOf = { "+$it seconds" },
            onSelect = { sec ->
                onUpdateConfig { it.copy(megaSeekDurationSeconds = sec) }
                showMegaSeekDialog = false
            },
            onDismiss = { showMegaSeekDialog = false },
        )
    }
    if (showSliderStyleDialog) {
        val styles = listOf("Wavy", "Capsule", "DefaultM3")
        OptionPickerDialog(
            title = "Progress Slider Style",
            options = styles,
            selected = config.sliderStyle,
            labelOf = { it },
            onSelect = { st ->
                onUpdateConfig { it.copy(sliderStyle = st) }
                showSliderStyleDialog = false
            },
            onDismiss = { showSliderStyleDialog = false },
        )
    }
    if (showDecoderDialog) {
        val modes = listOf("auto", "yes", "no")
        OptionPickerDialog(
            title = "Hardware Decoding Mode",
            options = modes,
            selected = config.hardwareDecodingMode,
            labelOf = {
                when (it) {
                    "yes" -> "HW Only (MediaCodec)"
                    "no" -> "SW Preferred"
                    else -> "Auto (HW + Fallback)"
                }
            },
            onSelect = { m ->
                onUpdateConfig { it.copy(hardwareDecodingMode = m) }
                showDecoderDialog = false
            },
            onDismiss = { showDecoderDialog = false },
        )
    }
    if (showVisualDialog) {
        val presets = listOf("Off", "Crisp", "Vivid", "Warm Cinema", "Darkroom")
        OptionPickerDialog(
            title = "Visual Color Preset",
            options = presets,
            selected = config.visualPreset,
            labelOf = { it },
            onSelect = { preset ->
                onUpdateConfig { it.copy(visualPreset = preset) }
                showVisualDialog = false
            },
            onDismiss = { showVisualDialog = false },
        )
    }
}

@Composable
fun <T> OptionPickerDialog(
    title: String,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { option ->
                    val isSelected = option == selected
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(option) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = labelOf(option),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
fun TrackSelectionDialog(
    title: String,
    tracks: List<SelectableTrackOption>,
    onSelect: (SelectableTrackOption) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            if (tracks.isEmpty()) {
                Text("No selectable tracks exposed for this stream.")
            } else {
                LazyColumn(
                    modifier = Modifier.height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(tracks, key = { it.id }) { option ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (option.selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(option) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (option.selected) FontWeight.Bold else FontWeight.Medium,
                                    )
                                    if (option.detail.isNotBlank()) {
                                        Text(
                                            text = option.detail,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (option.selected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
fun QualityServerDialog(
    links: List<ExtensionStreamLink>,
    activeUrl: String,
    onSelectLink: (ExtensionStreamLink) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quality / Server", fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(
                modifier = Modifier.height(260.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(links, key = { "${it.name}|${it.url}" }) { link ->
                    val isSelected = link.url == activeUrl
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectLink(link) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.HighQuality,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = link.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${link.quality} • ${link.subtitleCount} subtitles",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (isSelected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
fun EpisodePlaylistDialog(
    episodes: List<ExtensionMediaItem>,
    currentNumber: Int,
    onSelectEpisode: (ExtensionMediaItem) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Episodes (${episodes.size})", fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(
                modifier = Modifier.height(280.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(episodes, key = { "${it.number}|${it.url}" }) { ep ->
                    val isCurrent = ep.number == currentNumber
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectEpisode(ep) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "EP ${ep.number} · ${ep.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!ep.airDate.isNullOrBlank()) {
                                    Text(
                                        text = ep.airDate,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (isCurrent) {
                                Text(
                                    text = "Playing",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
