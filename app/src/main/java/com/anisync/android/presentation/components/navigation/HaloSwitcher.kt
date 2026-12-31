package com.anisync.android.presentation.components.navigation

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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.TrackerProvider
import kotlinx.coroutines.delay
import kotlin.math.PI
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
    val contentMode: AppContentMode? = null,
    val comingSoon: Boolean = false,
)

private val HALO_NODES = listOf(
    HaloNode(
        id = "anime",
        label = "Anime",
        icon = Icons.Outlined.Tv,
        activeIcon = Icons.Default.Tv,
        angleDeg = 228f,
        contentMode = AppContentMode.ANIME,
    ),
    HaloNode(
        id = "manga",
        label = "Manga",
        icon = Icons.AutoMirrored.Outlined.MenuBook,
        activeIcon = Icons.Default.MenuBook,
        angleDeg = 196f,
        contentMode = AppContentMode.MANGA,
    ),
    HaloNode(
        id = "novel",
        label = "Novel",
        icon = Icons.Outlined.Book,
        activeIcon = Icons.Default.Book,
        angleDeg = 164f,
        contentMode = AppContentMode.NOVEL,
    ),
    HaloNode(
        id = "tv_movie",
        label = "TV Series / Movie",
        icon = Icons.Outlined.Movie,
        activeIcon = Icons.Default.Movie,
        angleDeg = 132f,
        contentMode = AppContentMode.TV_MOVIE,
    ),
)

private data class HaloTrackerSwitch(
    val id: String,
    val label: String,
    val shortCode: String,
    val provider: TrackerProvider,
    val angleDeg: Float,
    val tiltDeg: Float,
)

private val TRACKER_SWITCHES = listOf(
    HaloTrackerSwitch(
        id = "tracker_anilist",
        label = "AniList",
        shortCode = "AL",
        provider = TrackerProvider.ANILIST,
        angleDeg = 212f,
        tiltDeg = -56f,
    ),
    HaloTrackerSwitch(
        id = "tracker_simkl",
        label = "Simkl",
        shortCode = "SK",
        provider = TrackerProvider.SIMKL,
        angleDeg = 148f,
        tiltDeg = 56f,
    ),
)

/**
 * Halo: One-Thumb App Switcher anchored neatly at the right thumb zone.
 * - Fixed center-aligned orbital placement inside the crescent C-track (zero clipping/drift)
 * - Auto-hides/fades smoothly when idle and expands via tap or swipe-left drag gesture
 * - Outer modes: Anime, Manga, Novel, TV Series / Movie
 * - Inner tracker switches: AniList & Simkl for metadata and tracking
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

    val arcRadiusDp = 114.dp
    val trackerRadiusDp = 58.dp
    val orbSizeDp = 52.dp
    val nodeSizeDp = 46.dp
    val trackerSwitchWidthDp = 44.dp
    val trackerSwitchHeightDp = 22.dp
    val boxSizeDp = 310.dp

    val boxSizePx = with(density) { boxSizeDp.toPx() }
    val arcRadiusPx = with(density) { arcRadiusDp.toPx() }
    val trackerRadiusPx = with(density) { trackerRadiusDp.toPx() }
    val hitRadiusPx = with(density) { 40.dp.toPx() }
    val trackerHitRadiusPx = with(density) { 28.dp.toPx() }
    val orbRadiusPx = with(density) { (orbSizeDp / 2).toPx() }
    val nodeHalfPx = with(density) { (nodeSizeDp / 2).toPx() }
    val trackerHalfWPx = with(density) { (trackerSwitchWidthDp / 2).toPx() }
    val trackerHalfHPx = with(density) { (trackerSwitchHeightDp / 2).toPx() }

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

    val trackerOffsetsPx = remember(trackerRadiusPx) {
        TRACKER_SWITCHES.associate { sw ->
            val rad = sw.angleDeg * PI / 180.0
            sw.id to Offset(
                x = (trackerRadiusPx * cos(rad)).toFloat(),
                y = (trackerRadiusPx * sin(rad)).toFloat(),
            )
        }
    }

    val triggerNodeAction: (HaloNode) -> Unit = { node ->
        interactionTick++
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        isExpanded = false
        hoveredNodeId = null
        hoveredTrackerId = null
        if (node.contentMode != null) {
            onSelectContentMode(node.contentMode)
        } else if (node.comingSoon) {
            onComingSoon(node.label)
        }
    }

    val triggerTrackerAction: (HaloTrackerSwitch) -> Unit = { sw ->
        interactionTick++
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        isExpanded = false
        hoveredNodeId = null
        hoveredTrackerId = null
        onSelectTracker(sw.provider)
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
            val highlightedTracker = TRACKER_SWITCHES.firstOrNull { it.id == hoveredTrackerId }
            val idleActiveNode = if (isExpanded && highlightedNode == null && highlightedTracker == null) {
                HALO_NODES.firstOrNull { it.contentMode == activeContentMode }
            } else null

            val pillText: String? = when {
                highlightedTracker != null -> "Tracker: ${highlightedTracker.label}"
                highlightedNode != null -> highlightedNode.label
                idleActiveNode != null -> "${idleActiveNode.label} · ${activeTracker.label}"
                else -> null
            }

            // Cleanly aligned floating mode label pill just above the concentric Halo orb
            AnimatedVisibility(
                visible = isExpanded && pillText != null,
                enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.9f),
                exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        IntOffset(
                            x = (hubCenterPx.x - with(density) { 128.dp.toPx() }).roundToInt(),
                            y = (hubCenterPx.y - with(density) { 84.dp.toPx() }).roundToInt(),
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

            // Curved semi-circular Halo track & concentric outer accent ring
            if (arcProgress > 0.02f) {
                val trackColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(
                    alpha = 0.95f * arcProgress.coerceIn(0f, 1f)
                )
                val ringBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(
                    alpha = 0.36f * arcProgress.coerceIn(0f, 1f)
                )
                val strokeTrackPx = with(density) { 68.dp.toPx() }
                val outerRingRadiusPx = arcRadiusPx + with(density) { 46.dp.toPx() }
                val currentRadius = arcRadiusPx * arcProgress

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val hubCenter = Offset(size.width - orbRadiusPx, size.height / 2f)
                    drawArc(
                        color = ringBorderColor,
                        startAngle = 108f,
                        sweepAngle = 144f,
                        useCenter = false,
                        topLeft = Offset(
                            hubCenter.x - outerRingRadiusPx * arcProgress,
                            hubCenter.y - outerRingRadiusPx * arcProgress,
                        ),
                        size = Size(outerRingRadiusPx * 2f * arcProgress, outerRingRadiusPx * 2f * arcProgress),
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                    drawArc(
                        color = trackColor,
                        startAngle = 116f,
                        sweepAngle = 128f,
                        useCenter = false,
                        topLeft = Offset(hubCenter.x - currentRadius, hubCenter.y - currentRadius),
                        size = Size(currentRadius * 2f, currentRadius * 2f),
                        style = Stroke(width = strokeTrackPx, cap = StrokeCap.Round),
                    )
                }

                // 4 strictly center-aligned icon circles inside the curved C-track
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
                        node.comingSoon -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val borderColor = when {
                        isHovered -> MaterialTheme.colorScheme.primary
                        isSelectedMode -> MaterialTheme.colorScheme.primary
                        node.comingSoon -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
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
                            .alpha(arcProgress.coerceIn(0f, 1f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(nodeSizeDp)
                                .clip(CircleShape)
                                .background(containerColor)
                                .border(width = 1.6.dp, color = borderColor, shape = CircleShape)
                                .clickable { triggerNodeAction(node) }
                                .semantics {
                                    contentDescription = if (node.comingSoon) {
                                        "${node.label}, Coming Soon"
                                    } else {
                                        node.label
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isSelectedMode) node.activeIcon else node.icon,
                                contentDescription = node.label,
                                tint = iconTint,
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        if (node.comingSoon) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .offset(y = 14.dp),
                            ) {
                                Text(
                                    text = "Soon",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }

                // Inner tracker switches (AniList top, Simkl bottom) along the inner curved bay
                TRACKER_SWITCHES.forEach { sw ->
                    val targetOffset = trackerOffsetsPx.getValue(sw.id)
                    val curX = targetOffset.x * arcProgress
                    val curY = targetOffset.y * arcProgress
                    val isSelectedTracker = activeTracker == sw.provider
                    val isHoveredTracker = hoveredTrackerId == sw.id

                    val switchScale by animateFloatAsState(
                        targetValue = when {
                            isHoveredTracker -> 1.18f
                            isSelectedTracker -> 1.08f
                            else -> 1f
                        },
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 480f),
                        label = "haloTrackerScale_${sw.id}",
                    )

                    val trackBg = when {
                        isHoveredTracker -> MaterialTheme.colorScheme.primary
                        isSelectedTracker -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f)
                    }
                    val trackBorder = when {
                        isHoveredTracker || isSelectedTracker -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                    }
                    val textTint = when {
                        isHoveredTracker -> MaterialTheme.colorScheme.onPrimary
                        isSelectedTracker -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val dotTint = when {
                        isHoveredTracker -> MaterialTheme.colorScheme.onPrimary
                        isSelectedTracker -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.outline
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .offset {
                                IntOffset(
                                    x = (hubCenterPx.x + curX - trackerHalfWPx).roundToInt(),
                                    y = (hubCenterPx.y + curY - trackerHalfHPx).roundToInt(),
                                )
                            }
                            .size(width = trackerSwitchWidthDp, height = trackerSwitchHeightDp)
                            .scale(switchScale)
                            .alpha(arcProgress.coerceIn(0f, 1f))
                            .graphicsLayer { rotationZ = sw.tiltDeg }
                            .clip(CircleShape)
                            .background(trackBg)
                            .border(width = 1.4.dp, color = trackBorder, shape = CircleShape)
                            .clickable { triggerTrackerAction(sw) }
                            .semantics {
                                contentDescription = "Switch metadata tracker to ${sw.label}"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(dotTint)
                            )
                            Text(
                                text = sw.shortCode,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    lineHeight = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                ),
                                color = textTint,
                                modifier = Modifier.graphicsLayer { rotationZ = -sw.tiltDeg },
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
                                        TRACKER_SWITCHES.find { it.id == id }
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
                                    var bestNodeId: String? = null
                                    var bestTrackerId: String? = null
                                    var bestWeightedDist = Float.MAX_VALUE

                                    HALO_NODES.forEach { node ->
                                        val target = nodeOffsetsPx.getValue(node.id)
                                        val dist = hypot(
                                            vecFromOrbCenter.x - target.x,
                                            vecFromOrbCenter.y - target.y,
                                        )
                                        if (dist < hitRadiusPx && dist < bestWeightedDist) {
                                            bestWeightedDist = dist
                                            bestNodeId = node.id
                                            bestTrackerId = null
                                        }
                                    }
                                    TRACKER_SWITCHES.forEach { sw ->
                                        val target = trackerOffsetsPx.getValue(sw.id)
                                        val dist = hypot(
                                            vecFromOrbCenter.x - target.x,
                                            vecFromOrbCenter.y - target.y,
                                        )
                                        if (dist < trackerHitRadiusPx && dist < bestWeightedDist) {
                                            bestWeightedDist = dist
                                            bestTrackerId = sw.id
                                            bestNodeId = null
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
