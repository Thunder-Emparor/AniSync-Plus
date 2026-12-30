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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.MenuBook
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
import com.anisync.android.type.MediaType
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
    val mediaType: MediaType? = null,
    val comingSoon: Boolean = false,
)

private val HALO_NODES = listOf(
    HaloNode(
        id = "anime",
        label = "Anime",
        icon = Icons.Outlined.Tv,
        activeIcon = Icons.Default.Tv,
        angleDeg = 232f,
        mediaType = MediaType.ANIME,
    ),
    HaloNode(
        id = "manga",
        label = "Manga",
        icon = Icons.AutoMirrored.Outlined.MenuBook,
        activeIcon = Icons.Default.MenuBook,
        angleDeg = 197f,
        mediaType = MediaType.MANGA,
    ),
    HaloNode(
        id = "novel",
        label = "Novel",
        icon = Icons.Outlined.Book,
        activeIcon = Icons.Outlined.Book,
        angleDeg = 163f,
        comingSoon = true,
    ),
    HaloNode(
        id = "tv_movie",
        label = "TV Series / Movie",
        icon = Icons.Outlined.Movie,
        activeIcon = Icons.Outlined.Movie,
        angleDeg = 128f,
        comingSoon = true,
    ),
)

/**
 * Halo: One-Thumb App Switcher anchored on the right edge.
 * Features a concentric M3 Halo trigger orb with auto-hide/fade idle state,
 * tap or swipe-left drag gesture expansion, and a curved semi-circular radial arc
 * with icon-only toggles for Anime, Manga, Novel (Coming Soon), and TV Series / Movie (Coming Soon).
 */
@Composable
fun HaloOneThumbSwitcher(
    visible: Boolean,
    activeMediaType: MediaType,
    onSelectMediaType: (MediaType) -> Unit,
    onComingSoon: (String) -> Unit,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
) {
    if (!visible) return

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    var isExpanded by remember { mutableStateOf(false) }
    var isDormant by remember { mutableStateOf(false) }
    var hoveredNodeId by remember { mutableStateOf<String?>(null) }
    var interactionTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(isExpanded, interactionTick) {
        isDormant = false
        if (!isExpanded) {
            delay(3200L)
            isDormant = true
        }
    }

    val orbAlpha by animateFloatAsState(
        targetValue = when {
            isExpanded -> 1f
            isDormant -> 0.40f
            else -> 0.94f
        },
        animationSpec = tween(durationMillis = 360),
        label = "haloOrbAlpha",
    )
    val orbIdlePeekOffset by animateDpAsState(
        targetValue = if (!isExpanded && isDormant) 16.dp else 0.dp,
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

    val arcRadiusDp = 116.dp
    val orbSizeDp = 54.dp
    val nodeSizeDp = 46.dp
    val canvasBoxSizeDp = 310.dp
    val arcRadiusPx = with(density) { arcRadiusDp.toPx() }
    val hitRadiusPx = with(density) { 42.dp.toPx() }
    val orbRadiusPx = with(density) { (orbSizeDp / 2).toPx() }

    val nodeOffsetsPx = remember(arcRadiusPx) {
        HALO_NODES.map { node ->
            val rad = node.angleDeg * PI / 180.0
            node.id to Offset(
                x = (arcRadiusPx * cos(rad)).toFloat(),
                y = (arcRadiusPx * sin(rad)).toFloat(),
            )
        }.toMap()
    }

    val triggerNodeAction: (HaloNode) -> Unit = { node ->
        interactionTick++
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        isExpanded = false
        hoveredNodeId = null
        if (node.mediaType != null) {
            onSelectMediaType(node.mediaType)
        } else if (node.comingSoon) {
            onComingSoon(node.label)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Scrim to dismiss when expanded
        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        isExpanded = false
                        hoveredNodeId = null
                        interactionTick++
                    }
            )
        }

        // Right-thumb Halo assembly
        val edgeAnchorOffsetBottom = bottomClearance + 26.dp
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = edgeAnchorOffsetBottom)
                .size(width = canvasBoxSizeDp, height = canvasBoxSizeDp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            val hubAnchorOffsetFromBoxCenterEnd = Offset(x = -orbRadiusPx, y = 0f)

            // Active node label pill while hovering / expanded
            val highlightedNode = HALO_NODES.firstOrNull { it.id == hoveredNodeId }
                ?: if (isExpanded) {
                    HALO_NODES.firstOrNull { it.mediaType == activeMediaType }
                } else null

            AnimatedVisibility(
                visible = isExpanded && highlightedNode != null,
                enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.9f),
                exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 6.dp, top = 4.dp),
            ) {
                highlightedNode?.let { node ->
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
                                text = node.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (node.comingSoon) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                ) {
                                    Text(
                                        text = "Coming Soon",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Curved semi-circular Halo arc & faint outer Halo ring
            if (arcProgress > 0.02f) {
                val trackColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f * arcProgress.coerceIn(0f, 1f))
                val ringBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f * arcProgress.coerceIn(0f, 1f))
                val strokeTrackPx = with(density) { 68.dp.toPx() }
                val outerRingRadiusPx = arcRadiusPx + with(density) { 46.dp.toPx() }
                val currentRadius = arcRadiusPx * arcProgress

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val hubCenter = Offset(size.width - orbRadiusPx, size.height / 2f)
                    // Subtle outer Halo concentric ring
                    drawArc(
                        color = ringBorderColor,
                        startAngle = 104f,
                        sweepAngle = 152f,
                        useCenter = false,
                        topLeft = Offset(
                            hubCenter.x - outerRingRadiusPx * arcProgress,
                            hubCenter.y - outerRingRadiusPx * arcProgress,
                        ),
                        size = Size(outerRingRadiusPx * 2f * arcProgress, outerRingRadiusPx * 2f * arcProgress),
                        style = Stroke(width = 3.dp.toPx()),
                    )
                    // Main curved C-track housing the radial icons
                    drawArc(
                        color = trackColor,
                        startAngle = 114f,
                        sweepAngle = 132f,
                        useCenter = false,
                        topLeft = Offset(hubCenter.x - currentRadius, hubCenter.y - currentRadius),
                        size = Size(currentRadius * 2f, currentRadius * 2f),
                        style = Stroke(width = strokeTrackPx, cap = StrokeCap.Round),
                    )
                }

                // 4 Icon-Only Radial Nodes along the semi-circle
                HALO_NODES.forEach { node ->
                    val targetOffset = nodeOffsetsPx.getValue(node.id)
                    val curX = targetOffset.x * arcProgress
                    val curY = targetOffset.y * arcProgress
                    val isSelectedMode = node.mediaType == activeMediaType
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
                            .align(Alignment.CenterEnd)
                            .offset {
                                IntOffset(
                                    x = (hubAnchorOffsetFromBoxCenterEnd.x + curX - with(density) { (nodeSizeDp / 2).toPx() }).roundToInt(),
                                    y = (curY).roundToInt(),
                                )
                            }
                            .scale(nodeScale)
                            .alpha(arcProgress.coerceIn(0f, 1f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            if (node.comingSoon) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.padding(top = 2.dp),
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
                }
            }

            // Concentric Halo Trigger Orb + Gesture Detector (Tap OR Swipe-Left & Drag onto Arc)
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
                    .align(Alignment.CenterEnd)
                    .offset(x = orbIdlePeekOffset)
                    .size(orbSizeDp)
                    .alpha(orbAlpha)
                    .clip(CircleShape)
                    .background(orbBgColor)
                    .semantics {
                        contentDescription = "Halo: One-Thumb App Switcher"
                        Role.Button
                    }
                    .pointerInput(activeMediaType) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            interactionTick++
                            isDormant = false
                            var totalDelta = Offset.Zero
                            var openedByDrag = isExpanded
                            var wasOriginallyExpanded = isExpanded
                            var lastHapticHover: String? = null

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null) break
                                if (!change.pressed) {
                                    change.consume()
                                    val chosen = hoveredNodeId?.let { id -> HALO_NODES.find { it.id == id } }
                                    if (chosen != null) {
                                        triggerNodeAction(chosen)
                                    } else if (openedByDrag) {
                                        // Dragged open then released back inside hub or off target
                                        if (totalDelta.getDistance() > 20f) {
                                            isExpanded = false
                                        }
                                        hoveredNodeId = null
                                    } else {
                                        // Clean tap toggles Halo open/closed
                                        isExpanded = !wasOriginallyExpanded
                                        hoveredNodeId = null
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
                                    val currentVecFromOrbCenter = Offset(
                                        x = change.position.x - orbRadiusPx,
                                        y = change.position.y - orbRadiusPx,
                                    )
                                    var bestId: String? = null
                                    var bestDist = hitRadiusPx
                                    HALO_NODES.forEach { node ->
                                        val target = nodeOffsetsPx.getValue(node.id)
                                        val dist = hypot(
                                            currentVecFromOrbCenter.x - target.x,
                                            currentVecFromOrbCenter.y - target.y,
                                        )
                                        if (dist < bestDist) {
                                            bestDist = dist
                                            bestId = node.id
                                        }
                                    }
                                    if (bestId != hoveredNodeId) {
                                        hoveredNodeId = bestId
                                        if (bestId != null && bestId != lastHapticHover) {
                                            lastHapticHover = bestId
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
