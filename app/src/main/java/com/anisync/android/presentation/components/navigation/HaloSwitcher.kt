package com.anisync.android.presentation.components.navigation

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.anisync.android.R
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.TrackerProvider
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private data class HaloNode(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector,
    val angleDeg: Float,
    val contentMode: AppContentMode,
)

private val HALO_NODES = listOf(
    HaloNode(
        id = "anime",
        label = "Anime",
        icon = Icons.Outlined.Tv,
        activeIcon = Icons.Default.Tv,
        angleDeg = 225f,
        contentMode = AppContentMode.ANIME,
    ),
    HaloNode(
        id = "manga",
        label = "Manga",
        icon = Icons.AutoMirrored.Outlined.MenuBook,
        activeIcon = Icons.Default.MenuBook,
        angleDeg = 195f,
        contentMode = AppContentMode.MANGA,
    ),
    HaloNode(
        id = "novel",
        label = "Novel",
        icon = Icons.Outlined.Book,
        activeIcon = Icons.Default.Book,
        angleDeg = 165f,
        contentMode = AppContentMode.NOVEL,
    ),
    HaloNode(
        id = "tv_movie",
        label = "TV Series / Movie",
        icon = Icons.Outlined.Movie,
        activeIcon = Icons.Default.Movie,
        angleDeg = 135f,
        contentMode = AppContentMode.TV_MOVIE,
    ),
)

private data class HaloTrackerSector(
    val id: String,
    val provider: TrackerProvider,
    @DrawableRes val iconRes: Int,
    val startAngleDeg: Float,
    val centerAngleDeg: Float,
    val isRasterArtwork: Boolean = false,
)

private const val TRACKER_ARC_START_DEG = 108f
private const val TRACKER_ARC_END_DEG = 252f
private const val TRACKER_SECTOR_SPAN_DEG = 24f // 144 / 6 symmetrical equal sections
private const val TRACKER_SECTOR_GAP_DEG = 2.4f

// Ordered top-to-bottom visually around the hub: AniList, Kitsu, MAL, MangaBaka, Shikimori, Simkl
private val TRACKER_SECTORS = listOf(
    HaloTrackerSector("tracker_anilist", TrackerProvider.ANILIST, R.drawable.ic_tracker_anilist, 228f, 240f),
    HaloTrackerSector("tracker_kitsu", TrackerProvider.KITSU, R.drawable.ic_tracker_kitsu, 204f, 216f),
    HaloTrackerSector("tracker_mal", TrackerProvider.MAL, R.drawable.ic_tracker_mal, 180f, 192f),
    HaloTrackerSector("tracker_mangabaka", TrackerProvider.MANGABAKA, R.drawable.ic_tracker_mangabaka, 156f, 168f, isRasterArtwork = true),
    HaloTrackerSector("tracker_shikimori", TrackerProvider.SHIKIMORI, R.drawable.ic_tracker_shikimori, 132f, 144f),
    HaloTrackerSector("tracker_simkl", TrackerProvider.SIMKL, R.drawable.ic_tracker_simkl, 108f, 120f),
)

private val INVERT_COLOR_FILTER = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )
    )
)

/**
 * Halo: One-Thumb App Switcher anchored neatly at the right thumb zone.
 * - Middle concentric C-track holds 4 symmetrical content-mode nodes (Anime, Manga, Novel, TV/Movie)
 * - Outer concentric segmented arc holds 6 symmetrical equal angular sections with icons only for all
 *   6 metadata/tracking providers (AniList, Kitsu, MAL, MangaBaka, Shikimori, Simkl)
 * - Supports auto-hide fade when idle plus both tap and one-thumb swipe-drag selection
 */
@Composable
fun HaloOneThumbSwitcher(
    visible: Boolean,
    activeContentMode: AppContentMode,
    onSelectContentMode: (AppContentMode) -> Unit,
    activeTracker: TrackerProvider = TrackerProvider.ANILIST,
    onSelectTracker: (TrackerProvider) -> Unit = {},
    onComingSoon: (String) -> Unit = {},
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
) {
    if (!visible) return

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    var isExpanded by remember { mutableStateOf(false) }
    var isDormant by remember { mutableStateOf(false) }
    var hoveredNodeId by remember { mutableStateOf<String?>(null) }
    var hoveredTrackerId by remember { mutableStateOf<String?>(null) }
    var interactionTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(isExpanded, interactionTick) {
        isDormant = false
        if (!isExpanded) {
            delay(3000L)
            isDormant = true
        }
    }

    val orbAlpha by animateFloatAsState(
        targetValue = when {
            isExpanded -> 1f
            isDormant -> 0.34f
            else -> 0.92f
        },
        animationSpec = tween(durationMillis = 360),
        label = "haloOrbAlpha",
    )
    val orbIdlePeekOffset by animateDpAsState(
        targetValue = if (!isExpanded && isDormant) 20.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f),
        label = "haloIdlePeek",
    )
    val arcProgress by animateFloatAsState(
        targetValue = if (isExpanded) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "haloArcProgress",
    )

    val boxSizeDp = 372.dp
    val orbSizeDp = 52.dp
    val nodeSizeDp = 44.dp
    val arcRadiusDp = 108.dp
    val modeTrackStrokeDp = 62.dp

    // Outer 6 equal tracker sectors separated cleanly by a gap from the middle mode track
    val trackerBandInnerDp = 146.dp
    val trackerBandStrokeDp = 42.dp
    val trackerBandCenterDp = trackerBandInnerDp + trackerBandStrokeDp / 2f // 167.dp
    val trackerBandOuterDp = trackerBandInnerDp + trackerBandStrokeDp // 188.dp
    val trackerIconHitSizeDp = 40.dp

    val boxSizePx = with(density) { boxSizeDp.toPx() }
    val orbRadiusPx = with(density) { (orbSizeDp / 2).toPx() }
    val nodeHalfPx = with(density) { (nodeSizeDp / 2).toPx() }
    val arcRadiusPx = with(density) { arcRadiusDp.toPx() }
    val hitRadiusPx = with(density) { 36.dp.toPx() }

    val trackerCenterRadiusPx = with(density) { trackerBandCenterDp.toPx() }
    val trackerInnerPx = with(density) { (trackerBandInnerDp - 4.dp).toPx() }
    val trackerOuterPx = with(density) { (trackerBandOuterDp + 16.dp).toPx() }
    val trackerHitHalfPx = with(density) { (trackerIconHitSizeDp / 2).toPx() }

    val hubCenterPx = remember(boxSizePx, orbRadiusPx) {
        Offset(x = boxSizePx - orbRadiusPx, y = boxSizePx / 2f)
    }

    val nodeOffsetsPx = remember(arcRadiusPx) {
        HALO_NODES.associate { node ->
            val rad = node.angleDeg * PI / 180.0
            node.id to Offset(
                x = (arcRadiusPx * cos(rad)).toFloat(),
                y = (arcRadiusPx * sin(rad)).toFloat(),
            )
        }
    }

    val trackerIconOffsetsPx = remember(trackerCenterRadiusPx) {
        TRACKER_SECTORS.associate { sec ->
            val rad = sec.centerAngleDeg * PI / 180.0
            sec.id to Offset(
                x = (trackerCenterRadiusPx * cos(rad)).toFloat(),
                y = (trackerCenterRadiusPx * sin(rad)).toFloat(),
            )
        }
    }

    val triggerNodeAction: (HaloNode) -> Unit = { node ->
        interactionTick++
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        isExpanded = false
        hoveredNodeId = null
        hoveredTrackerId = null
        onSelectContentMode(node.contentMode)
    }

    val triggerTrackerAction: (HaloTrackerSector) -> Unit = { sec ->
        interactionTick++
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        isExpanded = false
        hoveredNodeId = null
        hoveredTrackerId = null
        onSelectTracker(sec.provider)
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Scrim when expanded
        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        isExpanded = false
                        hoveredNodeId = null
                        hoveredTrackerId = null
                        interactionTick++
                    }
            )
        }

        // Right-thumb Halo assembly anchored symmetrically above bottom navigation clearance
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = bottomClearance + 20.dp)
                .size(boxSizeDp),
        ) {
            val highlightedNode = HALO_NODES.firstOrNull { it.id == hoveredNodeId }
            val highlightedTracker = TRACKER_SECTORS.firstOrNull { it.id == hoveredTrackerId }
            val idleActiveNode = if (isExpanded && highlightedNode == null && highlightedTracker == null) {
                HALO_NODES.firstOrNull { it.contentMode == activeContentMode }
            } else null

            val pillText: String? = when {
                highlightedTracker != null -> highlightedTracker.provider.label
                highlightedNode != null -> highlightedNode.label
                idleActiveNode != null -> "${idleActiveNode.label} · ${activeTracker.label}"
                else -> null
            }

            // Floating indicator pill just above the concentric Halo orb
            AnimatedVisibility(
                visible = isExpanded && pillText != null,
                enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.9f),
                exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        IntOffset(
                            x = (hubCenterPx.x - with(density) { 126.dp.toPx() }).roundToInt(),
                            y = (hubCenterPx.y - with(density) { 78.dp.toPx() }).roundToInt(),
                        )
                    },
            ) {
                pillText?.let { labelText ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
                        tonalElevation = 4.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = labelText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Middle C-track + Outer 6 equal tracker segments
            if (arcProgress > 0.02f) {
                val p = arcProgress.coerceIn(0f, 1f)
                val trackColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f * p)
                val strokeTrackPx = with(density) { modeTrackStrokeDp.toPx() }
                val sectorStrokePx = with(density) { trackerBandStrokeDp.toPx() }

                val sectorBaseColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f * p)
                val sectorSelectedColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.98f * p)
                val sectorHoverColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.98f * p)
                val sectorBorderNormal = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.36f * p)
                val sectorBorderActive = MaterialTheme.colorScheme.primary.copy(alpha = 0.95f * p)

                val currentModeRadius = arcRadiusPx * arcProgress
                val currentTrackerRadius = trackerCenterRadiusPx * arcProgress
                val sectorSweepDeg = TRACKER_SECTOR_SPAN_DEG - TRACKER_SECTOR_GAP_DEG

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val hubCenter = Offset(size.width - orbRadiusPx, size.height / 2f)

                    // Outer 6 symmetrical equal sectors
                    TRACKER_SECTORS.forEach { sec ->
                        val isSelected = activeTracker == sec.provider
                        val isHovered = hoveredTrackerId == sec.id
                        val fillColor = when {
                            isHovered -> sectorHoverColor
                            isSelected -> sectorSelectedColor
                            else -> sectorBaseColor
                        }
                        val edgeColor = if (isHovered || isSelected) sectorBorderActive else sectorBorderNormal
                        val arcTopLeft = Offset(
                            hubCenter.x - currentTrackerRadius,
                            hubCenter.y - currentTrackerRadius,
                        )
                        val arcSize = Size(currentTrackerRadius * 2f, currentTrackerRadius * 2f)
                        val startDeg = sec.startAngleDeg + TRACKER_SECTOR_GAP_DEG / 2f

                        drawArc(
                            color = fillColor,
                            startAngle = startDeg,
                            sweepAngle = sectorSweepDeg,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = sectorStrokePx, cap = StrokeCap.Butt),
                        )

                        // Crisp outer rim highlight along each symmetrical slice
                        val outerEdgeR = (trackerCenterRadiusPx + sectorStrokePx / 2f - 1.dp.toPx()) * arcProgress
                        drawArc(
                            color = edgeColor,
                            startAngle = startDeg,
                            sweepAngle = sectorSweepDeg,
                            useCenter = false,
                            topLeft = Offset(hubCenter.x - outerEdgeR, hubCenter.y - outerEdgeR),
                            size = Size(outerEdgeR * 2f, outerEdgeR * 2f),
                            style = Stroke(width = if (isHovered || isSelected) 2.2.dp.toPx() else 1.2.dp.toPx()),
                        )
                    }

                    // Middle 4-node mode C-track
                    drawArc(
                        color = trackColor,
                        startAngle = 114f,
                        sweepAngle = 132f,
                        useCenter = false,
                        topLeft = Offset(hubCenter.x - currentModeRadius, hubCenter.y - currentModeRadius),
                        size = Size(currentModeRadius * 2f, currentModeRadius * 2f),
                        style = Stroke(width = strokeTrackPx, cap = StrokeCap.Round),
                    )
                }

                // Icons inside the 6 equal outer tracker sectors (strictly icon-only, zero text labels)
                TRACKER_SECTORS.forEach { sec ->
                    val targetOffset = trackerIconOffsetsPx.getValue(sec.id)
                    val curX = targetOffset.x * arcProgress
                    val curY = targetOffset.y * arcProgress
                    val isSelected = activeTracker == sec.provider
                    val isHovered = hoveredTrackerId == sec.id

                    val sectorSurface = when {
                        isHovered -> MaterialTheme.colorScheme.primary
                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                    val iconTint = when {
                        isHovered -> MaterialTheme.colorScheme.onPrimary
                        isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val iconScale by animateFloatAsState(
                        targetValue = when {
                            isHovered -> 1.22f
                            isSelected -> 1.12f
                            else -> 1f
                        },
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 480f),
                        label = "haloTrackerIconScale_${sec.id}",
                    )

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .offset {
                                IntOffset(
                                    x = (hubCenterPx.x + curX - trackerHitHalfPx).roundToInt(),
                                    y = (hubCenterPx.y + curY - trackerHitHalfPx).roundToInt(),
                                )
                            }
                            .size(trackerIconHitSizeDp)
                            .scale(iconScale)
                            .alpha(p)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { triggerTrackerAction(sec) }
                            .semantics {
                                contentDescription = "Switch tracker to ${sec.provider.label}"
                                Role.Button
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (sec.isRasterArtwork) {
                            Image(
                                painter = painterResource(sec.iconRes),
                                contentDescription = sec.provider.label,
                                colorFilter = if (sectorSurface.luminance() < 0.5f) INVERT_COLOR_FILTER else null,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape),
                            )
                        } else {
                            Icon(
                                painter = painterResource(sec.iconRes),
                                contentDescription = sec.provider.label,
                                tint = iconTint,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }

                // 4 strictly center-aligned icon circles inside the middle curved C-track
                HALO_NODES.forEach { node ->
                    val targetOffset = nodeOffsetsPx.getValue(node.id)
                    val curX = targetOffset.x * arcProgress
                    val curY = targetOffset.y * arcProgress
                    val isSelectedMode = node.contentMode == activeContentMode
                    val isHovered = hoveredNodeId == node.id

                    val nodeScale by animateFloatAsState(
                        targetValue = when {
                            isHovered -> 1.18f
                            isSelectedMode -> 1.06f
                            else -> 1f
                        },
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 480f),
                        label = "haloNodeScale_${node.id}",
                    )

                    val containerColor = when {
                        isHovered -> MaterialTheme.colorScheme.primary
                        isSelectedMode -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                    val iconTint = when {
                        isHovered -> MaterialTheme.colorScheme.onPrimary
                        isSelectedMode -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val borderColor = when {
                        isHovered -> MaterialTheme.colorScheme.primary
                        isSelectedMode -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .offset {
                                IntOffset(
                                    x = (hubCenterPx.x + curX - nodeHalfPx).roundToInt(),
                                    y = (hubCenterPx.y + curY - nodeHalfPx).roundToInt(),
                                )
                            }
                            .size(nodeSizeDp)
                            .scale(nodeScale)
                            .alpha(p),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(nodeSizeDp)
                                .clip(CircleShape)
                                .background(containerColor)
                                .border(width = 1.6.dp, color = borderColor, shape = CircleShape)
                                .clickable { triggerNodeAction(node) }
                                .semantics { contentDescription = node.label },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isSelectedMode) node.activeIcon else node.icon,
                                contentDescription = node.label,
                                tint = iconTint,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            // Concentric Halo Trigger Orb
            val orbBgColor = if (isExpanded) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.primaryContainer
            }
            val orbRingColor = if (isExpanded) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        IntOffset(
                            x = (hubCenterPx.x - orbRadiusPx).roundToInt(),
                            y = (hubCenterPx.y - orbRadiusPx).roundToInt(),
                        )
                    }
                    .offset(x = orbIdlePeekOffset)
                    .size(orbSizeDp)
                    .alpha(orbAlpha)
                    .clip(CircleShape)
                    .background(orbBgColor)
                    .semantics {
                        contentDescription = "Halo: One-Thumb App Switcher"
                        Role.Button
                    }
                    .pointerInput(activeContentMode, activeTracker) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            interactionTick++
                            isDormant = false
                            var totalDelta = Offset.Zero
                            var openedByDrag = isExpanded
                            val wasOriginallyExpanded = isExpanded
                            var lastHapticHover: String? = null

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null) break
                                if (!change.pressed) {
                                    change.consume()
                                    val chosenTracker = hoveredTrackerId?.let { id ->
                                        TRACKER_SECTORS.find { it.id == id }
                                    }
                                    val chosenNode = hoveredNodeId?.let { id ->
                                        HALO_NODES.find { it.id == id }
                                    }
                                    if (chosenTracker != null) {
                                        triggerTrackerAction(chosenTracker)
                                    } else if (chosenNode != null) {
                                        triggerNodeAction(chosenNode)
                                    } else if (openedByDrag) {
                                        if (totalDelta.getDistance() > 20f) {
                                            isExpanded = false
                                        }
                                        hoveredNodeId = null
                                        hoveredTrackerId = null
                                    } else {
                                        isExpanded = !wasOriginallyExpanded
                                        hoveredNodeId = null
                                        hoveredTrackerId = null
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    break
                                }

                                val delta = change.positionChange()
                                totalDelta += delta
                                if (!openedByDrag && (totalDelta.x < -14f || totalDelta.getDistance() > 18f)) {
                                    openedByDrag = true
                                    isExpanded = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }

                                if (isExpanded) {
                                    val vecFromOrbCenter = Offset(
                                        x = change.position.x - orbRadiusPx,
                                        y = change.position.y - orbRadiusPx,
                                    )
                                    val radius = hypot(vecFromOrbCenter.x, vecFromOrbCenter.y)
                                    var angleDeg = (atan2(vecFromOrbCenter.y.toDouble(), vecFromOrbCenter.x.toDouble()) * 180.0 / PI).toFloat()
                                    if (angleDeg < 0f) angleDeg += 360f

                                    var bestNodeId: String? = null
                                    var bestTrackerId: String? = null

                                    if (radius in trackerInnerPx..trackerOuterPx && angleDeg in (TRACKER_ARC_START_DEG - 4f)..(TRACKER_ARC_END_DEG + 4f)) {
                                        val idx = ((TRACKER_ARC_END_DEG - angleDeg) / TRACKER_SECTOR_SPAN_DEG)
                                            .toInt()
                                            .coerceIn(0, TRACKER_SECTORS.lastIndex)
                                        bestTrackerId = TRACKER_SECTORS[idx].id
                                    } else {
                                        var bestDist = Float.MAX_VALUE
                                        HALO_NODES.forEach { node ->
                                            val target = nodeOffsetsPx.getValue(node.id)
                                            val dist = hypot(
                                                vecFromOrbCenter.x - target.x,
                                                vecFromOrbCenter.y - target.y,
                                            )
                                            if (dist < hitRadiusPx && dist < bestDist) {
                                                bestDist = dist
                                                bestNodeId = node.id
                                            }
                                        }
                                    }

                                    val hoverToken = bestTrackerId ?: bestNodeId
                                    if (bestNodeId != hoveredNodeId || bestTrackerId != hoveredTrackerId) {
                                        hoveredNodeId = bestNodeId
                                        hoveredTrackerId = bestTrackerId
                                        if (hoverToken != null && hoverToken != lastHapticHover) {
                                            lastHapticHover = hoverToken
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(orbSizeDp)) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val outerRingR = size.minDimension * 0.30f
                    val innerDotR = size.minDimension * 0.11f
                    drawCircle(
                        color = orbRingColor,
                        radius = outerRingR,
                        center = c,
                        style = Stroke(width = 2.6.dp.toPx()),
                    )
                    drawCircle(
                        color = orbRingColor,
                        radius = innerDotR,
                        center = c,
                    )
                }
            }
        }
    }
}
