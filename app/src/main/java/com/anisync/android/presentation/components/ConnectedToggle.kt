package com.anisync.android.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Shared metrics for the app's two-segment switches. */
object ConnectedToggleDefaults {
    /** Height of the rails these toggles sit in. */
    val Height = 40.dp

    /** Width of a segment that carries its icon alone, on compact widths. */
    val IconOnlyWidth = 44.dp

    /** The seam between the two segments. */
    val Spacing = 2.dp

    internal val OuterCorner = 17.dp
    internal val SeamCorner = 7.dp

    /**
     * Morphing corner shape driven by an isolated [Animatable] instead of `animateDpAsState`
     * to avoid Compose slot-table lambda collisions across fast mode/tracker switches.
     */
    @Composable
    fun shape(leading: Boolean, selected: Boolean, height: Dp): Shape {
        val spec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
        val full = height / 2
        val targetOuter = if (selected) full else OuterCorner
        val targetSeam = if (selected) full else SeamCorner
        val outerAnim = remember { Animatable(targetOuter, Dp.VectorConverter) }
        val seamAnim = remember { Animatable(targetSeam, Dp.VectorConverter) }

        LaunchedEffect(targetOuter, targetSeam) {
            launch { outerAnim.animateTo(targetOuter, spec) }
            launch { seamAnim.animateTo(targetSeam, spec) }
        }

        val start = (if (leading) outerAnim.value else seamAnim.value).coerceAtLeast(0.dp)
        val end = (if (leading) seamAnim.value else outerAnim.value).coerceAtLeast(0.dp)
        return RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end)
    }
}

/**
 * One half of a two-way switch, drawn the way the rest of the app draws its switchers.
 */
@Composable
fun ConnectedToggleSegment(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    leading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    height: Dp = ConnectedToggleDefaults.Height
) {
    val shape = ConnectedToggleDefaults.shape(leading = leading, selected = selected, height = height)
    val interactionSource = remember { MutableInteractionSource() }
    val rippleIndication = remember { ripple() }
    val content = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        shape = shape,
        modifier = modifier
            .height(height)
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = rippleIndication,
                role = Role.Tab,
                onClick = onClick
            )
            .clearAndSetSemantics {
                role = Role.Tab
                this.selected = selected
                contentDescription = label
            }
    ) {
        Row(
            modifier = if (showLabel) Modifier.padding(horizontal = 14.dp) else Modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp)
            )
            if (showLabel) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = content,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
