package com.anisync.android.presentation.settings

import android.os.Build
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RoundedCorner
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.anisync.android.R
import com.anisync.android.data.AppIcon
import com.anisync.android.data.AppSettings
import com.anisync.android.data.AvatarShape
import com.anisync.android.data.MotionStyle
import com.anisync.android.data.WhatsNewItem
import com.anisync.android.presentation.components.CollapsingTopBarScaffold
import com.anisync.android.presentation.components.LocalWhatsNew
import com.anisync.android.presentation.components.WhatsNewPill
import com.anisync.android.presentation.components.rememberControlledSliderState
import com.anisync.android.presentation.settings.components.CUSTOM_PALETTE_ID
import com.anisync.android.presentation.settings.components.ColorPickerSheet
import com.anisync.android.presentation.settings.components.ColorSchemeGrid
import com.anisync.android.presentation.settings.components.DisplaySizeChoices
import com.anisync.android.presentation.settings.components.LookAndFeelPreview
import com.anisync.android.presentation.settings.components.NavBarStyleChoices
import com.anisync.android.presentation.settings.components.PaletteStyleSheet
import com.anisync.android.presentation.settings.components.ThemeModeChoices
import com.anisync.android.presentation.util.adaptiveReadingWidth
import com.anisync.android.presentation.util.rememberAnimationsEnabled
import com.anisync.android.ui.theme.PresetPalettes
import com.anisync.android.ui.theme.paletteRoles
import com.anisync.android.ui.theme.resolveDarkTheme
import com.anisync.android.ui.theme.toDescription
import com.anisync.android.ui.theme.toDisplayName
import com.anisync.android.ui.theme.toMotionScheme
import com.materialkolor.PaletteStyle
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val DISPLAY_SIZE_SETTLE_FRAMES = 12

private const val MOTION_SAMPLE_BEAT_MILLIS = 1200L

/**
 * Everything about how the app looks, each choice drawn as what it produces. Theme choices apply
 * app-wide as they are made, so the preview at the top is the real result.
 *
 * On wide panes the preview and Appearance are pinned in the left column and the remaining choices
 * scroll beside them, so the preview stays in view while they change.
 */
@Composable
fun LookAndFeelScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val appIcon by viewModel.appIcon.collectAsStateWithLifecycle()
    val isDarkMode = uiState.themeMode.resolveDarkTheme()
    val whatsNewStore = LocalWhatsNew.current
    // Read once on entry so the pill stays up for the visit that clears it.
    val showMotionNew = remember { WhatsNewItem.LOOK_AND_FEEL_MOTION in whatsNewStore.active.value }
    LaunchedEffect(Unit) {
        whatsNewStore.markSeen(WhatsNewItem.SETTINGS_LOOK_AND_FEEL)
        whatsNewStore.markSeen(WhatsNewItem.LOOK_AND_FEEL_MOTION)
    }

    val supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val palettes = remember(supportsDynamicColor) {
        if (supportsDynamicColor) {
            PresetPalettes.all
        } else {
            // Pre-Android-12 "dynamic" resolves to the static brand scheme. It stays selectable as
            // "Default", since hiding it made the fallback below rewrite the persisted setting.
            listOf(PresetPalettes.Dynamic.copy(name = "Default")) +
                PresetPalettes.all.filter { !it.isDynamic }
        }
    }
    val selectedPaletteId = uiState.selectedPaletteId
    val customSeedColor = uiState.customSeedColor

    LaunchedEffect(selectedPaletteId, palettes, customSeedColor, uiState.isLoaded) {
        val known = palettes.any { it.id == selectedPaletteId } ||
            (selectedPaletteId == CUSTOM_PALETTE_ID && customSeedColor != null)
        if (uiState.isLoaded && !known) {
            viewModel.onAction(SettingsAction.SetSelectedPalette(palettes.firstOrNull()?.id ?: "dynamic"))
        }
    }

    // The seed the current palette builds from. Null for the dynamic palette, whose style the
    // wallpaper decides.
    val seedColor: Color? = if (selectedPaletteId == CUSTOM_PALETTE_ID) {
        customSeedColor
    } else {
        palettes.find { it.id == selectedPaletteId }?.takeUnless { it.isDynamic }?.seedColor
    }

    var showColorPicker by rememberSaveable { mutableStateOf(false) }
    var showStyleSheet by rememberSaveable { mutableStateOf(false) }
    var showReorderNavTabsDialog by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // A new display size relayouts the whole page. Where the tiles sat before the tap is kept, so
    // the page scrolls them back under the finger instead of letting the content above push them.
    // The top bar re-clamps over the next few frames, so the tiles are re-pinned until it settles.
    var displaySizeTilesY by remember { mutableFloatStateOf(0f) }
    var displaySizeAnchorY by remember { mutableStateOf<Float?>(null) }
    // The section's place in the list, which is still known when the relayout pushes it out of
    // view and its tiles are no longer placed to report where they are.
    var displaySizeIndex by remember { mutableIntStateOf(0) }
    var displaySizeSectionOffset by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    LaunchedEffect(density) {
        val anchor = displaySizeAnchorY ?: return@LaunchedEffect
        displaySizeAnchorY = null
        repeat(DISPLAY_SIZE_SETTLE_FRAMES) {
            withFrameNanos { }
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == displaySizeIndex }) {
                listState.scrollToItem(displaySizeIndex)
                listState.scrollBy(-displaySizeSectionOffset.toFloat())
            } else {
                val drift = displaySizeTilesY - anchor
                if (abs(drift) >= 1f) listState.scrollBy(drift)
            }
        }
    }

    if (showColorPicker) {
        ColorPickerSheet(
            currentColor = customSeedColor,
            isDarkMode = isDarkMode,
            paletteStyle = uiState.paletteStyle,
            onColorSelected = { color ->
                viewModel.onAction(SettingsAction.SetCustomSeedColor(color))
                viewModel.onAction(SettingsAction.SetSelectedPalette(CUSTOM_PALETTE_ID))
            },
            onDismiss = { showColorPicker = false }
        )
    }

    if (showStyleSheet && seedColor != null) {
        PaletteStyleSheet(
            seedColor = seedColor,
            isDarkMode = isDarkMode,
            selectedStyle = uiState.paletteStyle,
            onStyleSelected = {
                viewModel.onAction(SettingsAction.SetPaletteStyle(it))
                showStyleSheet = false
            },
            onDismiss = { showStyleSheet = false }
        )
    }

    if (showReorderNavTabsDialog) {
        ReorderNavigationTabsDialog(
            initialOrder = uiState.navTabOrder,
            initialHidden = uiState.hiddenNavTabs,
            onSave = { order, hidden ->
                viewModel.onAction(SettingsAction.SetNavTabsConfig(order, hidden))
                showReorderNavTabsDialog = false
            },
            onDismiss = { showReorderNavTabsDialog = false }
        )
    }

    // One entry per section, so the lazy list composes only the sections in view on the first frame.
    val pinned = listOf<@Composable ColumnScope.() -> Unit>(
        {
            SettingsSectionLabel(stringResource(R.string.preview))
            LookAndFeelPreview()
        },
        {
            SettingsSectionLabel(stringResource(R.string.settings_section_appearance))
            SettingsGroup {
                SettingsBlock {
                    ThemeModeChoices(
                        selected = uiState.themeMode,
                        onSelect = { viewModel.onAction(SettingsAction.SetThemeMode(it)) }
                    )
                }
                SwitchSettingsItem(
                    icon = Icons.Default.Contrast,
                    title = stringResource(R.string.setting_pure_black),
                    subtitle = stringResource(R.string.setting_pure_black_desc),
                    checked = uiState.amoledEnabled,
                    onCheckedChange = { viewModel.onAction(SettingsAction.SetAmoledEnabled(it)) }
                )
            }
        }
    )

    val choices = listOf<@Composable ColumnScope.() -> Unit>(
        {
            SettingsSectionLabel(stringResource(R.string.settings_section_display_size))
            SettingsGroup {
                SettingsBlock(modifier = Modifier.onGloballyPositioned { displaySizeTilesY = it.positionInRoot().y }) {
                    DisplaySizeChoices(
                        selected = uiState.displaySize,
                        onSelect = { size ->
                            if (size != uiState.displaySize) {
                                displaySizeAnchorY = displaySizeTilesY
                                displaySizeSectionOffset = listState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { it.index == displaySizeIndex }?.offset ?: 0
                                viewModel.onAction(SettingsAction.SetDisplaySize(size))
                            }
                        }
                    )
                }
            }
            Text(
                text = stringResource(R.string.setting_display_size_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        },
        {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingsSectionLabel(stringResource(R.string.settings_section_motion))
                if (showMotionNew) WhatsNewPill(WhatsNewItem.Kind.NEW)
            }
            SettingsGroup {
                SettingsBlock(modifier = Modifier.selectableGroup()) {
                    MotionStyleTiles(
                        selected = uiState.motionStyle,
                        onSelect = { viewModel.onAction(SettingsAction.SetMotionStyle(it)) }
                    )
                }
            }
            Text(
                text = stringResource(R.string.setting_motion_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        },
        {
            SettingsSectionLabel(stringResource(R.string.settings_section_color))
            SettingsGroup {
                SettingsBlock(contentPadding = PaddingValues(16.dp)) {
                    ColorSchemeGrid(
                        palettes = palettes,
                        selectedPaletteId = selectedPaletteId,
                        isDarkMode = isDarkMode,
                        paletteStyle = uiState.paletteStyle,
                        customSeedColor = customSeedColor,
                        onPaletteSelected = { viewModel.onAction(SettingsAction.SetSelectedPalette(it.id)) },
                        onCustomClick = { showColorPicker = true }
                    )
                }
                SettingsItem(
                    icon = Icons.Default.Palette,
                    title = stringResource(R.string.setting_color_style),
                    subtitle = if (seedColor != null) {
                        "${uiState.paletteStyle.toDisplayName()} · ${uiState.paletteStyle.toDescription()}"
                    } else {
                        stringResource(R.string.setting_color_style_dynamic_desc)
                    },
                    enabled = seedColor != null,
                    onClick = { showStyleSheet = true },
                    trailingContent = {
                        if (seedColor != null) StyleSwatches(seedColor, isDarkMode, uiState.paletteStyle)
                    }
                )
            }
            SettingsGroup {
                SwitchSettingsItem(
                    title = stringResource(R.string.setting_respect_profile_colors),
                    subtitle = stringResource(R.string.setting_respect_profile_colors_short_desc),
                    checked = uiState.respectUserProfileColors,
                    onCheckedChange = { viewModel.onAction(SettingsAction.SetRespectUserProfileColors(it)) }
                )
                SwitchSettingsItem(
                    title = stringResource(R.string.setting_media_artwork_theming),
                    subtitle = stringResource(R.string.setting_media_artwork_theming_short_desc),
                    checked = uiState.mediaArtworkTheming,
                    onCheckedChange = { viewModel.onAction(SettingsAction.SetMediaArtworkTheming(it)) }
                )
            }
        },
        {
            val visibleTabsCount = remember(uiState.navTabOrder, uiState.hiddenNavTabs) {
                val cleanOrder = AppSettings.sanitizeNavTabOrder(uiState.navTabOrder)
                val cleanHidden = AppSettings.sanitizeHiddenNavTabs(uiState.hiddenNavTabs, cleanOrder)
                cleanOrder.count { it !in cleanHidden }
            }
            SettingsSectionLabel(stringResource(R.string.settings_section_bottom_bar))
            SettingsGroup {
                SettingsBlock {
                    NavBarStyleChoices(
                        selected = uiState.navBarStyle,
                        onSelect = { viewModel.onAction(SettingsAction.SetNavBarStyle(it)) }
                    )
                }
                SwitchSettingsItem(
                    icon = Icons.AutoMirrored.Filled.Label,
                    title = stringResource(R.string.setting_nav_bar_show_labels),
                    subtitle = stringResource(R.string.setting_nav_bar_show_labels_desc),
                    checked = uiState.navBarShowLabels,
                    onCheckedChange = { viewModel.onAction(SettingsAction.SetNavBarShowLabels(it)) }
                )
                NavBarCornerRadiusItem(
                    value = uiState.navBarCornerRadius,
                    onValueChange = { viewModel.onAction(SettingsAction.SetNavBarCornerRadius(it)) }
                )
                SettingsItem(
                    icon = Icons.Default.SwapVert,
                    title = "Reorder Navigation Tabs",
                    subtitle = "$visibleTabsCount of ${AppSettings.MAIN_NAV_TAB_KEYS.size} tabs visible",
                    onClick = { showReorderNavTabsDialog = true }
                )
            }
        },
        {
            SettingsSectionLabel(stringResource(R.string.settings_section_avatars))
            SettingsGroup {
                SettingsBlock(modifier = Modifier.selectableGroup()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AvatarShape.entries.forEach { shape ->
                            AvatarShapeTile(
                                shape = shape,
                                selected = uiState.avatarShape == shape,
                                onClick = { viewModel.onAction(SettingsAction.SetAvatarShape(shape)) }
                            )
                        }
                    }
                }
                SwitchSettingsItem(
                    title = stringResource(R.string.avatar_shape_show_frame),
                    subtitle = stringResource(R.string.avatar_shape_show_frame_desc),
                    checked = uiState.avatarBackgroundEnabled,
                    onCheckedChange = { viewModel.onAction(SettingsAction.SetAvatarBackgroundEnabled(it)) }
                )
            }
        },
        {
            SettingsSectionLabel(stringResource(R.string.setting_app_icon))
            SettingsGroup {
                SettingsBlock(modifier = Modifier.selectableGroup()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppIcon.entries.forEach { icon ->
                            AppIconTile(
                                icon = icon,
                                selected = appIcon == icon,
                                onClick = { viewModel.onAction(SettingsAction.SetAppIcon(icon)) }
                            )
                        }
                    }
                }
            }
            Text(
                text = stringResource(R.string.setting_app_icon_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    )

    CollapsingTopBarScaffold(
        title = stringResource(R.string.settings_look_and_feel),
        onBackClick = onBackClick,
        modifier = modifier,
        scrollableState = listState,
    ) { topContentPadding ->
        val bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 32.dp
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val oneColumn = maxWidth < SettingsTwoColumnMinWidth
            SideEffect { displaySizeIndex = if (oneColumn) pinned.size else 0 }
            if (oneColumn) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = topContentPadding + 8.dp,
                        start = 16.dp,
                        end = 16.dp,
                        bottom = bottomPadding
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(pinned + choices) { section ->
                        LookAndFeelSection(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveReadingWidth(),
                            content = section
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 480.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(top = topContentPadding + 8.dp, bottom = bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pinned.forEach { section ->
                            LookAndFeelSection(modifier = Modifier.fillMaxWidth(), content = section)
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 480.dp)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = topContentPadding + 8.dp, bottom = bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(choices) { section ->
                            LookAndFeelSection(modifier = Modifier.fillMaxWidth(), content = section)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LookAndFeelSection(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/**
 * Each style drawn as what it produces, a dot crossing its track on that style's spring. Both dots
 * cross on one shared beat, so the bounce shows beside its absence. Still while animations are off.
 */
@Composable
private fun MotionStyleTiles(selected: MotionStyle, onSelect: (MotionStyle) -> Unit) {
    val animationsEnabled = rememberAnimationsEnabled()
    var crossed by remember { mutableStateOf(false) }
    LaunchedEffect(animationsEnabled) {
        if (!animationsEnabled) return@LaunchedEffect
        while (true) {
            delay(MOTION_SAMPLE_BEAT_MILLIS)
            crossed = !crossed
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionStyle.entries.forEach { style ->
            MotionStyleTile(
                style = style,
                selected = selected == style,
                crossed = { crossed },
                onClick = { onSelect(style) }
            )
        }
    }
}

@Composable
private fun RowScope.MotionStyleTile(
    style: MotionStyle,
    selected: Boolean,
    crossed: () -> Boolean,
    onClick: () -> Unit
) {
    val label = when (style) {
        MotionStyle.EXPRESSIVE -> R.string.motion_style_expressive
        MotionStyle.STANDARD -> R.string.motion_style_standard
    }
    SettingsChoiceTile(selected = selected, onClick = onClick, modifier = Modifier.weight(1f)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 12.dp)
        ) {
            Box(modifier = Modifier.height(44.dp), contentAlignment = Alignment.Center) {
                MotionSample(
                    style = style,
                    crossed = crossed,
                    color = if (selected) LocalContentColor.current else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(text = stringResource(label), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Small parts move on the fast spatial spring, where the two schemes differ most. */
@Composable
private fun MotionSample(style: MotionStyle, crossed: () -> Boolean, color: Color) {
    val spec = remember(style) { style.toMotionScheme().fastSpatialSpec<Float>() }
    val position by animateFloatAsState(if (crossed()) 1f else 0f, spec, label = "MotionSample")
    Canvas(modifier = Modifier.size(width = 72.dp, height = 16.dp)) {
        val radius = size.height / 2
        val y = size.height / 2
        drawLine(
            color = color.copy(alpha = 0.24f),
            start = Offset(radius, y),
            end = Offset(size.width - radius, y),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = color,
            radius = radius,
            center = Offset(lerp(radius, size.width - radius, position), y)
        )
    }
}

/** The four colors of the current style, overlapped, as the trailing hint on the Color style row. */
@Composable
private fun StyleSwatches(seedColor: Color, isDarkMode: Boolean, style: PaletteStyle) {
    val colors = remember(seedColor, isDarkMode, style) {
        val roles = paletteRoles(seedColor, isDarkMode, style)
        listOf(roles.primary(), roles.secondary(), roles.tertiary(), roles.primaryContainer())
    }
    val ring = MaterialTheme.colorScheme.surfaceContainer
    Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
        colors.forEach { color ->
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .background(ring, CircleShape)
                    .padding(2.dp)
                    .background(color, CircleShape)
            )
        }
    }
}

@Composable
private fun NavBarCornerRadiusItem(value: Float, onValueChange: (Float) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.RoundedCorner,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    text = stringResource(R.string.setting_nav_bar_corner_radius),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${value.toInt()}dp",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Slider(
                state = rememberControlledSliderState(
                    value = value,
                    valueRange = AppSettings.MIN_NAV_BAR_CORNER_RADIUS..AppSettings.MAX_NAV_BAR_CORNER_RADIUS
                ),
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@Composable
private fun RowScope.AvatarShapeTile(shape: AvatarShape, selected: Boolean, onClick: () -> Unit) {
    val label = when (shape) {
        AvatarShape.CLOVER_8_LEAF -> R.string.avatar_shape_short_clover
        AvatarShape.CIRCLE -> R.string.avatar_shape_circle
        AvatarShape.CLOVER_4_LEAF -> R.string.avatar_shape_short_clover_4_leaf
        AvatarShape.GHOSTISH -> R.string.avatar_shape_short_ghostish
        AvatarShape.NONE -> R.string.avatar_shape_none
    }
    SettingsChoiceTile(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.weight(1f)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(if (shape == AvatarShape.NONE) RoundedCornerShape(6.dp) else shape.toComposeShape())
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
            )
            Text(
                text = stringResource(label),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RowScope.AppIconTile(icon: AppIcon, selected: Boolean, onClick: () -> Unit) {
    SettingsChoiceTile(selected = selected, onClick = onClick, modifier = Modifier.weight(1f)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 12.dp)
        ) {
            AppIconPreview(icon = icon, modifier = Modifier.size(48.dp))
            Text(
                text = stringResource(icon.label),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * An adaptive icon drawn from its two layers. The layers are 108dp with the visible area in the
 * middle 72dp, so they are scaled up by that ratio before the circle crops them, as a launcher does.
 */
@Composable
private fun AppIconPreview(icon: AppIcon, modifier: Modifier = Modifier) {
    Box(modifier = modifier.clip(CircleShape)) {
        listOf(icon.background, icon.foreground).forEach { layer ->
            Image(
                painter = painterResource(layer),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = ADAPTIVE_ICON_SCALE
                        scaleY = ADAPTIVE_ICON_SCALE
                    }
            )
        }
    }
}

private const val ADAPTIVE_ICON_SCALE = 108f / 72f

@Composable
private fun navTabDisplayMeta(tabKey: String): Pair<Int, androidx.compose.ui.graphics.vector.ImageVector> =
    when (tabKey) {
        AppSettings.NAV_TAB_LIBRARY -> R.string.nav_library to Icons.Default.VideoLibrary
        AppSettings.NAV_TAB_DISCOVER -> R.string.nav_discover to Icons.Default.Explore
        AppSettings.NAV_TAB_FEED -> R.string.nav_feed to Icons.Default.DynamicFeed
        AppSettings.NAV_TAB_FORUM -> R.string.nav_forum to Icons.Default.Forum
        AppSettings.NAV_TAB_DOWNLOADS -> R.string.nav_downloads to Icons.Default.Download
        else -> R.string.nav_profile to Icons.Default.Person
    }

/**
 * Dialog matching the AnymeX "Reorder Navigation Tabs" UI: users can press, hold, and drag/swipe
 * visible bottom/rail tabs up or down to rearrange their order, and toggle visibility while keeping
 * at least two visible tabs.
 */
@Composable
private fun ReorderNavigationTabsDialog(
    initialOrder: List<String>,
    initialHidden: Set<String>,
    onSave: (order: List<String>, hidden: Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val cleanInitialOrder = remember(initialOrder) { AppSettings.sanitizeNavTabOrder(initialOrder) }
    val cleanInitialHidden = remember(cleanInitialOrder, initialHidden) {
        AppSettings.sanitizeHiddenNavTabs(initialHidden, cleanInitialOrder)
    }

    var visibleOrder by remember(cleanInitialOrder, cleanInitialHidden) {
        mutableStateOf(cleanInitialOrder.filter { it !in cleanInitialHidden })
    }
    var hiddenList by remember(cleanInitialOrder, cleanInitialHidden) {
        mutableStateOf(cleanInitialOrder.filter { it in cleanInitialHidden })
    }

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        visibleOrder = visibleOrder.toMutableList().apply {
            add(to.index, removeAt(from.index))
        }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 460.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
            ),
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 22.dp)
                    .heightIn(max = 620.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Reorder Navigation Tabs",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )

                Text(
                    text = "Press and hold any tab to drag up or down",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )

                Text(
                    text = "Visible Tabs",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )

                val canHide = visibleOrder.size > AppSettings.MIN_VISIBLE_MAIN_NAV_TABS
                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(visibleOrder, key = { _, key -> key }) { index, key ->
                        ReorderableItem(reorderableState, key = key) { isDragging ->
                            val (labelRes, icon) = navTabDisplayMeta(key)
                            val dragElevation by animateDpAsState(
                                targetValue = if (isDragging) 8.dp else 0.dp,
                                label = "nav_tab_drag_elev",
                            )
                            Surface(
                                shadowElevation = dragElevation,
                                shape = RoundedCornerShape(14.dp),
                                color = if (isDragging) {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isDragging) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f)
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .longPressDraggableHandle(
                                        onDragStarted = {
                                            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                        },
                                        onDragStopped = {
                                            haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                        },
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "${index + 1}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp),
                                    )

                                    Spacer(modifier = Modifier.width(10.dp))

                                    Text(
                                        text = stringResource(labelRes),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )

                                    IconButton(
                                        onClick = {
                                            if (canHide) {
                                                visibleOrder = visibleOrder.filterNot { it == key }
                                                hiddenList = hiddenList + key
                                            }
                                        },
                                        enabled = canHide,
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.VisibilityOff,
                                            contentDescription = "Hide tab",
                                            tint = if (canHide) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                                            },
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }

                                    Icon(
                                        imageVector = Icons.Default.DragIndicator,
                                        contentDescription = "Drag to reorder",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(24.dp)
                                            .draggableHandle(
                                                onDragStarted = {
                                                    haptics.performHapticFeedback(
                                                        HapticFeedbackType.GestureThresholdActivate
                                                    )
                                                },
                                                onDragStopped = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                                },
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }

                if (hiddenList.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 140.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Hidden Tabs",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        hiddenList.forEach { key ->
                            val (labelRes, icon) = navTabDisplayMeta(key)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.size(20.dp),
                                    )

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Text(
                                        text = stringResource(labelRes),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )

                                    IconButton(
                                        onClick = {
                                            hiddenList = hiddenList.filterNot { it == key }
                                            visibleOrder = visibleOrder + key
                                        },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Visibility,
                                            contentDescription = "Show tab",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        onClick = {
                            onSave(visibleOrder + hiddenList, hiddenList.toSet())
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Save")
                    }
                }
            }
        }
    }
}
