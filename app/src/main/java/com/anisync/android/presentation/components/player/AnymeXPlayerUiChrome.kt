package com.anisync.android.presentation.components.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 10-petal Material 3 Expressive scalloped flower shape matching AnymeX's
 * `M3EShapeContainer(kind: getAppAccentShapeKind())` badge across player, reader, and settings.
 */
fun scallopedFlowerShape(lobes: Int = 10, amplitudeFraction: Float = 0.095f): Shape =
    androidx.compose.foundation.shape.GenericShape { size, _ ->
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outerR = min(cx, cy)
        val baseR = outerR * (1f - amplitudeFraction)
        val amp = outerR * amplitudeFraction
        val steps = 120
        val path = Path()
        for (i in 0..steps) {
            val theta = (2.0 * PI * i / steps)
            val r = baseR + amp * cos(lobes * theta).toFloat()
            val x = cx + r * cos(theta).toFloat()
            val y = cy + r * sin(theta).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        addPath(path)
    }

@Composable
fun AnymeXFlowerBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = MaterialTheme.colorScheme.primary,
    iconSize: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
) {
    val shape = remember { scallopedFlowerShape() }
    Surface(
        shape = shape,
        color = containerColor,
        modifier = modifier
            .size(size)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/**
 * Material 3 Expressive seek slider matching AnymeX's player & reader bars:
 * supports DefaultM3 (pill thumb), Capsule, and Wavy animated styles, buffered track,
 * OP/ED skip segment highlights, and optional scrubbing preview tooltip.
 */
@Composable
fun AnymeXExpressiveSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    bufferedFraction: Float = 0f,
    activeTrackColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    bufferedTrackColor: Color = activeTrackColor.copy(alpha = 0.35f),
    thumbColor: Color = MaterialTheme.colorScheme.primary,
    segmentColor: Color = MaterialTheme.colorScheme.tertiary,
    trackHeight: Dp = 8.dp,
    thumbHeight: Dp = 26.dp,
    sliderStyle: String = "DefaultM3",
    isPlaying: Boolean = false,
    skipSegments: List<Pair<Float, Float>> = emptyList(),
    totalDurationMs: Long = 0L,
    onScrubStart: (() -> Unit)? = null,
    onScrubEnd: (() -> Unit)? = null,
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val externalFraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    var widthPx by remember { mutableIntStateOf(1) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(externalFraction) }
    val displayFraction = if (isDragging) dragFraction else externalFraction
    val density = LocalDensity.current

    val wavePhase by rememberInfiniteTransition(label = "wavePhase").animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "waveOffset",
    )
    val showWave = sliderStyle.equals("Wavy", ignoreCase = true)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    onScrubStart?.invoke()
                    val nextFrac = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                    dragFraction = nextFrac
                    onValueChange(valueRange.start + nextFrac * span)
                    onScrubEnd?.invoke()
                }
            }
            .pointerInput(valueRange) {
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        isDragging = true
                        onScrubStart?.invoke()
                        val nextFrac = (startOffset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        dragFraction = nextFrac
                        onValueChange(valueRange.start + nextFrac * span)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val nextFrac = (change.position.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        dragFraction = nextFrac
                        onValueChange(valueRange.start + nextFrac * span)
                    },
                    onDragEnd = {
                        isDragging = false
                        onScrubEnd?.invoke()
                    },
                    onDragCancel = {
                        isDragging = false
                        onScrubEnd?.invoke()
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (isDragging && totalDurationMs > 0L) {
            val previewSec = ((displayFraction * totalDurationMs.toFloat()).toLong() / 1000L).coerceAtLeast(0L)
            val m = previewSec / 60L
            val s = previewSec % 60L
            val h = m / 60L
            val previewStr = if (h > 0L) "%d:%02d:%02d".format(h, m % 60L, s) else "%02d:%02d".format(m, s)
            val thumbOffsetX = ((widthPx * displayFraction) - with(density) { 28.dp.toPx() })
                .coerceIn(0f, (widthPx - with(density) { 58.dp.toPx() }).coerceAtLeast(0f))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(thumbOffsetX.roundToInt(), with(density) { (-38).dp.roundToPx() }) },
            ) {
                Text(
                    text = previewStr,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }

        Canvas(modifier = Modifier.fillMaxWidth().height(thumbHeight)) {
            val w = size.width
            val h = size.height
            val cy = h / 2f
            val trkH = if (sliderStyle.equals("Capsule", ignoreCase = true)) 12.dp.toPx().coerceAtMost(h) else trackHeight.toPx().coerceAtMost(h)
            val trkTop = cy - trkH / 2f
            val corner = CornerRadius(trkH / 2f, trkH / 2f)
            val thumbW = 5.dp.toPx()
            val gap = if (sliderStyle.equals("Capsule", ignoreCase = true)) 0f else 4.dp.toPx()
            val usableW = (w - thumbW).coerceAtLeast(1f)
            val thumbX = (usableW * displayFraction).coerceIn(0f, usableW)

            // Base full background for Capsule style
            if (sliderStyle.equals("Capsule", ignoreCase = true)) {
                drawRoundRect(
                    color = inactiveTrackColor,
                    topLeft = Offset(0f, trkTop),
                    size = Size(w, trkH),
                    cornerRadius = corner,
                )
                val bufEnd = (w * bufferedFraction.coerceIn(0f, 1f))
                if (bufEnd > 2f) {
                    drawRoundRect(
                        color = bufferedTrackColor,
                        topLeft = Offset(0f, trkTop),
                        size = Size(bufEnd, trkH),
                        cornerRadius = corner,
                    )
                }
                val activeW = (w * displayFraction).coerceAtLeast(trkH)
                drawRoundRect(
                    color = activeTrackColor,
                    topLeft = Offset(0f, trkTop),
                    size = Size(activeW.coerceAtMost(w), trkH),
                    cornerRadius = corner,
                )
            } else {
                // Active track on left of thumb (Wavy or Straight)
                val activeEnd = (thumbX - gap).coerceAtLeast(0f)
                if (activeEnd > 1f) {
                    if (showWave && activeEnd > 12f) {
                        val amp = if (isPlaying) 3.dp.toPx() else 1.5.dp.toPx()
                        val freq = 0.085f
                        val phase = if (isPlaying) wavePhase else 0f
                        val wavePath = Path()
                        val step = 4.dp.toPx().coerceAtLeast(4f)
                        var x = 0f
                        while (x <= activeEnd) {
                            val y = cy + amp * sin(x * freq - phase)
                            if (x == 0f) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                            x += step
                        }
                        wavePath.lineTo(activeEnd, cy + amp * sin(activeEnd * freq - phase))
                        drawPath(
                            path = wavePath,
                            color = activeTrackColor,
                            style = Stroke(width = trkH * 0.72f, cap = StrokeCap.Round),
                        )
                    } else {
                        drawRoundRect(
                            color = activeTrackColor,
                            topLeft = Offset(0f, trkTop),
                            size = Size(activeEnd, trkH),
                            cornerRadius = corner,
                        )
                    }
                }

                // Inactive track on right of thumb
                val inactiveStart = (thumbX + thumbW + gap).coerceAtMost(w)
                val inactiveW = (w - inactiveStart).coerceAtLeast(0f)
                if (inactiveW > 1f) {
                    drawRoundRect(
                        color = inactiveTrackColor,
                        topLeft = Offset(inactiveStart, trkTop),
                        size = Size(inactiveW, trkH),
                        cornerRadius = corner,
                    )
                    val bufEnd = (w * bufferedFraction.coerceIn(0f, 1f))
                    if (bufEnd > inactiveStart + 2f) {
                        drawRoundRect(
                            color = bufferedTrackColor,
                            topLeft = Offset(inactiveStart, trkTop),
                            size = Size((bufEnd - inactiveStart).coerceAtMost(inactiveW), trkH),
                            cornerRadius = corner,
                        )
                    }
                }
            }

            // Skip Intro/Outro OP/ED segment markers on track
            skipSegments.forEach { (startFrac, endFrac) ->
                val sx = (w * startFrac.coerceIn(0f, 1f))
                val ex = (w * endFrac.coerceIn(0f, 1f))
                if (ex > sx + 2f) {
                    drawRoundRect(
                        color = segmentColor.copy(alpha = 0.85f),
                        topLeft = Offset(sx, trkTop),
                        size = Size((ex - sx).coerceAtLeast(4f), trkH),
                        cornerRadius = corner,
                    )
                }
            }

            // Expressive vertical pill thumb (unless pure Capsule without pill handle)
            if (!sliderStyle.equals("Capsule", ignoreCase = true) || isDragging) {
                drawRoundRect(
                    color = thumbColor,
                    topLeft = Offset(thumbX, 0f),
                    size = Size(thumbW, h),
                    cornerRadius = CornerRadius(thumbW / 2f, thumbW / 2f),
                )
            }
        }
    }
}

@Composable
fun AnymeXSettingsHeader(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    trailingActions: @Composable () -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailingActions()
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onClose),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
fun AnymeXSettingsSectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.16f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
fun AnymeXSettingsAccordionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.16f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onToggleExpand)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnymeXFlowerBadge(
                    icon = icon,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
fun AnymeXSettingsTile(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnymeXFlowerBadge(
            icon = icon,
            size = 40.dp,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
            contentColor = MaterialTheme.colorScheme.primary,
            iconSize = 19.dp,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        } else if (onClick != null) {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun AnymeXSettingsToggleTile(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    AnymeXSettingsTile(
        title = title,
        subtitle = subtitle,
        icon = icon,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                ),
            )
        },
    )
}

@Composable
fun AnymeXSettingsSliderTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        AnymeXSettingsTile(
            title = title,
            subtitle = subtitle,
            icon = icon,
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier.padding(start = 52.dp),
        )
    }
}
