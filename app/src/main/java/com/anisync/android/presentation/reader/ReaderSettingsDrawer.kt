package com.anisync.android.presentation.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.CropLandscape
import androidx.compose.material.icons.filled.CropPortrait
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatPaint
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.ScreenLockRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerticalAlignCenter
import androidx.compose.material.icons.filled.ViewDay
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anisync.android.extension.DualPageMode
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ReaderBackgroundTheme
import com.anisync.android.extension.ReaderDirection
import com.anisync.android.extension.ReaderLayoutMode
import com.anisync.android.extension.ReaderSettingsConfig
import com.anisync.android.presentation.components.player.AnymeXSettingsHeader
import com.anisync.android.presentation.components.player.AnymeXSettingsSectionCard
import com.anisync.android.presentation.components.player.AnymeXSettingsSliderTile
import com.anisync.android.presentation.components.player.AnymeXSettingsTile
import com.anisync.android.presentation.components.player.AnymeXSettingsToggleTile

/**
 * Right-side slide-in drawer matching Screenshot 2 (`Reader Settings`):
 * 4 tabbed categories (`Reading Mode`, `General`, `Color Filter`, `Upscale`),
 * header download button, and instant live persistence.
 */
@Composable
fun ReaderSettingsDrawer(
    visible: Boolean,
    config: ReaderSettingsConfig,
    onUpdateConfig: ((ReaderSettingsConfig) -> ReaderSettingsConfig) -> Unit,
    onDownloadChapter: () -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showTapZonesDialog by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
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
                shape = RoundedCornerShape(topStart = 32.dp, bottomStart = 32.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)),
                tonalElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .widthIn(min = 280.dp, max = 390.dp)
                    .fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    AnymeXSettingsHeader(
                        title = "Reader Settings",
                        onClose = onDismiss,
                        trailingActions = {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(onClick = onDownloadChapter),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = "Download chapter",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                    )

                    ReaderCategoryTabRow(
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        when (selectedTab) {
                            0 -> ReadingModeTabContent(
                                config = config,
                                onUpdateConfig = onUpdateConfig,
                                onOpenTapZones = { showTapZonesDialog = true },
                            )
                            1 -> ReaderGeneralTabContent(
                                config = config,
                                onUpdateConfig = onUpdateConfig,
                            )
                            2 -> ReaderColorFilterTabContent(
                                config = config,
                                onUpdateConfig = onUpdateConfig,
                            )
                            else -> ReaderEnhancementTabContent(
                                config = config,
                                onUpdateConfig = onUpdateConfig,
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    if (showTapZonesDialog) {
        AlertDialog(
            onDismissRequest = { showTapZonesDialog = false },
            title = { Text("Tap Zones") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "• Tap Left Edge (30%): Previous page (or Next in RTL)\n" +
                            "• Tap Center (40%): Toggle reader overlay\n" +
                            "• Tap Right Edge (30%): Next page (or Previous in RTL)\n" +
                            "• Double-Tap: Zoom 2x / Reset",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    AnymeXSettingsToggleTile(
                        title = "Enable Tap Navigation",
                        subtitle = "Turn pages by tapping screen edges",
                        icon = Icons.Default.TouchApp,
                        checked = config.tapZonesEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateConfig { it.copy(tapZonesEnabled = enabled) }
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showTapZonesDialog = false }) { Text("Done") }
            },
        )
    }
}

@Composable
private fun ReaderCategoryTabRow(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
) {
    val tabs = listOf(
        Triple(0, "Reading Mode", Icons.AutoMirrored.Filled.MenuBook),
        Triple(1, "General", Icons.Default.Tune),
        Triple(2, "Color", Icons.Default.Palette),
        Triple(3, "Upscale", Icons.Default.AutoAwesome),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tabs.forEach { (idx, label, icon) ->
            val selected = selectedTab == idx
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onSelectTab(idx) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = if (selected) 16.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    if (selected) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadingModeTabContent(
    config: ReaderSettingsConfig,
    onUpdateConfig: ((ReaderSettingsConfig) -> ReaderSettingsConfig) -> Unit,
    onOpenTapZones: () -> Unit,
) {
    AnymeXSettingsSectionCard {
        AnymeXSettingsTile(
            title = "Layout",
            subtitle = config.layout.label,
            icon = Icons.Default.ViewDay,
            trailing = {
                SegmentedIconGroup(
                    items = listOf(
                        ReaderLayoutMode.CONTINUOUS to Icons.Default.VerticalAlignCenter,
                        ReaderLayoutMode.PAGED to Icons.Default.GridView,
                    ),
                    selected = config.layout,
                    onSelect = { mode -> onUpdateConfig { it.copy(layout = mode) } },
                )
            },
        )
        AnymeXSettingsTile(
            title = "Direction",
            subtitle = config.direction.label,
            icon = Icons.AutoMirrored.Filled.ArrowForward,
            trailing = {
                SegmentedIconGroup(
                    items = listOf(
                        ReaderDirection.BOTTOM_UP to Icons.Default.ArrowUpward,
                        ReaderDirection.TOP_DOWN to Icons.Default.ArrowDownward,
                        ReaderDirection.RTL to Icons.AutoMirrored.Filled.ArrowBack,
                        ReaderDirection.LTR to Icons.AutoMirrored.Filled.ArrowForward,
                    ),
                    selected = config.direction,
                    onSelect = { dir ->
                        val autoLayout = if (dir == ReaderDirection.LTR || dir == ReaderDirection.RTL) {
                            ReaderLayoutMode.PAGED
                        } else {
                            ReaderLayoutMode.CONTINUOUS
                        }
                        onUpdateConfig { it.copy(direction = dir, layout = autoLayout) }
                    },
                )
            },
        )
        AnymeXSettingsTile(
            title = "Dual Page Mode",
            subtitle = config.dualPageMode.label,
            icon = Icons.AutoMirrored.Filled.MenuBook,
            trailing = {
                SegmentedIconGroup(
                    items = listOf(
                        DualPageMode.SINGLE to Icons.Default.CropPortrait,
                        DualPageMode.AUTO to Icons.Default.Devices,
                        DualPageMode.FORCE to Icons.Default.CropLandscape,
                    ),
                    selected = config.dualPageMode,
                    onSelect = { mode -> onUpdateConfig { it.copy(dualPageMode = mode) } },
                )
            },
        )
        AnymeXSettingsTile(
            title = "Tap Zones",
            subtitle = if (config.tapZonesEnabled) "Customize gestures" else "Disabled",
            icon = Icons.Default.TouchApp,
            onClick = onOpenTapZones,
        )
    }

    AnymeXSettingsSectionCard {
        AnymeXSettingsToggleTile(
            title = "Spaced Pages",
            subtitle = "Continuous Mode only",
            icon = Icons.Default.VerticalAlignCenter,
            checked = config.spacedPages,
            onCheckedChange = { v -> onUpdateConfig { it.copy(spacedPages = v) } },
        )
        AnymeXSettingsToggleTile(
            title = "Overscroll",
            subtitle = "To Prev/Next Chapter",
            icon = Icons.Default.SwapHoriz,
            checked = config.overscrollToChapter,
            onCheckedChange = { v -> onUpdateConfig { it.copy(overscrollToChapter = v) } },
        )
        AnymeXSettingsToggleTile(
            title = "Auto Webtoon Mode",
            subtitle = "Automatically switch to continuous mode for long-strip manga",
            icon = Icons.Default.PhoneAndroid,
            checked = config.autoWebtoonMode,
            onCheckedChange = { v -> onUpdateConfig { it.copy(autoWebtoonMode = v) } },
        )
        AnymeXSettingsToggleTile(
            title = "Navigate by Number",
            subtitle = "Always checks current chapter number when stepping",
            icon = Icons.Default.Numbers,
            checked = config.navigateByNumber,
            onCheckedChange = { v -> onUpdateConfig { it.copy(navigateByNumber = v) } },
        )
        AnymeXSettingsToggleTile(
            title = "Fit to Screen Width",
            subtitle = "Stretch images cleanly to screen width",
            icon = Icons.Default.Fullscreen,
            checked = config.fitToWidth,
            onCheckedChange = { v -> onUpdateConfig { it.copy(fitToWidth = v) } },
        )
    }
}

@Composable
private fun ReaderGeneralTabContent(
    config: ReaderSettingsConfig,
    onUpdateConfig: ((ReaderSettingsConfig) -> ReaderSettingsConfig) -> Unit,
) {
    AnymeXSettingsSectionCard {
        AnymeXSettingsTile(
            title = "Background",
            subtitle = config.backgroundTheme.label,
            icon = Icons.Default.FormatPaint,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ReaderBackgroundTheme.entries.forEach { bg ->
                        val selected = bg == config.backgroundTheme
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onUpdateConfig { it.copy(backgroundTheme = bg) } },
                        ) {
                            Text(
                                text = bg.label.take(1),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            },
        )
        AnymeXSettingsToggleTile(
            title = "Persistent Page Indicator",
            subtitle = "Keep page pill visible while reading",
            icon = Icons.Default.Visibility,
            checked = config.persistentPageIndicator,
            onCheckedChange = { v -> onUpdateConfig { it.copy(persistentPageIndicator = v) } },
        )
        AnymeXSettingsToggleTile(
            title = "Keep Screen On",
            subtitle = "Prevent display timeout while reading",
            icon = Icons.Default.ScreenLockRotation,
            checked = config.keepScreenOn,
            onCheckedChange = { v -> onUpdateConfig { it.copy(keepScreenOn = v) } },
        )
    }

    AnymeXSettingsSectionCard {
        AnymeXSettingsToggleTile(
            title = "Volume Keys Navigation",
            subtitle = "Use volume buttons to step pages",
            icon = Icons.AutoMirrored.Filled.VolumeUp,
            checked = config.volumeKeysNav,
            onCheckedChange = { v -> onUpdateConfig { it.copy(volumeKeysNav = v) } },
        )
        if (config.volumeKeysNav) {
            AnymeXSettingsToggleTile(
                title = "Invert Volume Keys",
                subtitle = "Swap volume up and volume down directions",
                icon = Icons.Default.SwapHoriz,
                checked = config.invertVolumeKeys,
                onCheckedChange = { v -> onUpdateConfig { it.copy(invertVolumeKeys = v) } },
            )
        }
        AnymeXSettingsSliderTile(
            title = "Auto-Scroll Speed",
            subtitle = "%.1f sec / screen".format(config.autoScrollSpeedSec),
            icon = Icons.Default.Speed,
            value = config.autoScrollSpeedSec,
            valueRange = 1f..10f,
            onValueChange = { v -> onUpdateConfig { it.copy(autoScrollSpeedSec = v) } },
        )
        AnymeXSettingsSliderTile(
            title = "Preload Ahead",
            subtitle = "${config.preloadPages} pages cached in background",
            icon = Icons.Default.Image,
            value = config.preloadPages.toFloat(),
            valueRange = 1f..15f,
            onValueChange = { v -> onUpdateConfig { it.copy(preloadPages = v.toInt().coerceIn(1, 15)) } },
        )
    }
}

@Composable
private fun ReaderColorFilterTabContent(
    config: ReaderSettingsConfig,
    onUpdateConfig: ((ReaderSettingsConfig) -> ReaderSettingsConfig) -> Unit,
) {
    AnymeXSettingsSectionCard {
        AnymeXSettingsToggleTile(
            title = "Custom Brightness",
            subtitle = "Override brightness / dim dark panels",
            icon = Icons.Default.Brightness6,
            checked = config.customBrightnessEnabled,
            onCheckedChange = { v -> onUpdateConfig { it.copy(customBrightnessEnabled = v) } },
        )
        if (config.customBrightnessEnabled) {
            AnymeXSettingsSliderTile(
                title = "Brightness Level",
                subtitle = "${config.customBrightnessValue}%",
                icon = Icons.Default.Brightness6,
                value = config.customBrightnessValue.toFloat(),
                valueRange = -75f..100f,
                onValueChange = { v -> onUpdateConfig { it.copy(customBrightnessValue = v.toInt()) } },
            )
        }
    }

    AnymeXSettingsSectionCard {
        AnymeXSettingsToggleTile(
            title = "Enhance Colors",
            subtitle = "Boost line crispness & contrast",
            icon = Icons.Default.AutoAwesome,
            checked = config.enhanceColors,
            onCheckedChange = { v -> onUpdateConfig { it.copy(enhanceColors = v) } },
        )
        AnymeXSettingsToggleTile(
            title = "Color Filter Tint",
            subtitle = "Warm / blue-light paper overlay",
            icon = Icons.Default.ColorLens,
            checked = config.colorFilterEnabled,
            onCheckedChange = { v -> onUpdateConfig { it.copy(colorFilterEnabled = v) } },
        )
        if (config.colorFilterEnabled) {
            AnymeXSettingsSliderTile(
                title = "Red",
                subtitle = "${config.colorFilterR} / 255",
                icon = Icons.Default.ColorLens,
                value = config.colorFilterR.toFloat(),
                valueRange = 0f..255f,
                onValueChange = { v -> onUpdateConfig { it.copy(colorFilterR = v.toInt()) } },
            )
            AnymeXSettingsSliderTile(
                title = "Green",
                subtitle = "${config.colorFilterG} / 255",
                icon = Icons.Default.ColorLens,
                value = config.colorFilterG.toFloat(),
                valueRange = 0f..255f,
                onValueChange = { v -> onUpdateConfig { it.copy(colorFilterG = v.toInt()) } },
            )
            AnymeXSettingsSliderTile(
                title = "Blue",
                subtitle = "${config.colorFilterB} / 255",
                icon = Icons.Default.ColorLens,
                value = config.colorFilterB.toFloat(),
                valueRange = 0f..255f,
                onValueChange = { v -> onUpdateConfig { it.copy(colorFilterB = v.toInt()) } },
            )
            AnymeXSettingsSliderTile(
                title = "Tint Alpha",
                subtitle = "${config.colorFilterA} / 200",
                icon = Icons.Default.ColorLens,
                value = config.colorFilterA.toFloat(),
                valueRange = 0f..200f,
                onValueChange = { v -> onUpdateConfig { it.copy(colorFilterA = v.toInt()) } },
            )
        }
    }

    AnymeXSettingsSectionCard {
        AnymeXSettingsToggleTile(
            title = "Grayscale",
            subtitle = "Render all pages in black & white",
            icon = Icons.Default.Gradient,
            checked = config.grayscale,
            onCheckedChange = { v -> onUpdateConfig { it.copy(grayscale = v) } },
        )
        AnymeXSettingsToggleTile(
            title = "Invert Colors",
            subtitle = "Dark-mode invert for white margins",
            icon = Icons.Default.InvertColors,
            checked = config.invertColors,
            onCheckedChange = { v -> onUpdateConfig { it.copy(invertColors = v) } },
        )
    }
}

@Composable
private fun ReaderEnhancementTabContent(
    config: ReaderSettingsConfig,
    onUpdateConfig: ((ReaderSettingsConfig) -> ReaderSettingsConfig) -> Unit,
) {
    AnymeXSettingsSectionCard {
        Text(
            text = "Image Scaling & Crispness",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        val qualities = listOf(
            0 to "Low (Fastest / Nearest)",
            1 to "Medium (Bilinear Balanced)",
            2 to "High (Smooth Anti-Aliased)",
        )
        qualities.forEach { (level, label) ->
            val selected = config.imageFilterQuality == level
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onUpdateConfig { it.copy(imageFilterQuality = level) } },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    )
                    if (selected) {
                        Text(
                            text = "Active",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
        AnymeXSettingsToggleTile(
            title = "Contrast Boost Preset",
            subtitle = "Apply ${config.enhanceProfile} contrast curve on scans",
            icon = Icons.Default.AutoAwesome,
            checked = config.enhanceColors,
            onCheckedChange = { v -> onUpdateConfig { it.copy(enhanceColors = v) } },
        )
    }
}

@Composable
private fun <T> SegmentedIconGroup(
    items: List<Pair<T, ImageVector>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f)),
    ) {
        Row(modifier = Modifier.padding(3.dp)) {
            items.forEach { (value, icon) ->
                val isSelected = value == selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            else Color.Transparent
                        )
                        .clickable { onSelect(value) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderChaptersSheet(
    chapters: List<ExtensionMediaItem>,
    currentChapterNumber: Int,
    currentChapterUrl: String,
    onSelectChapter: (ExtensionMediaItem) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(chapters, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) chapters
        else chapters.filter {
            it.title.lowercase().contains(q) || "chapter ${it.number}".contains(q)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Chapters (${chapters.size})",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text("Search chapter…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { "${it.number}|${it.url}" }) { item ->
                    val isCurrent = (item.url == currentChapterUrl && currentChapterUrl.isNotBlank()) ||
                        item.number == currentChapterNumber
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                onSelectChapter(item)
                                onDismiss()
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title.ifBlank { "Chapter ${item.number}" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!item.dateText.isNullOrBlank()) {
                                    Text(
                                        text = item.dateText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (isCurrent) {
                                Text(
                                    text = "Reading",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
