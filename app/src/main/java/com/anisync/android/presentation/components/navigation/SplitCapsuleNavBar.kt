package com.anisync.android.presentation.components.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * 3rd Bottom Navigation Bar style ("Capsule") matching reference design:
 * - Left floating rounded capsule housing primary destinations where the selected item expands
 *   into an inner filled pill with icon + label while unselected items render icon-only.
 * - Right detached circular container holding the trailing destination (e.g. Profile) with
 *   badge support.
 *
 * Three clearly separated dynamic-colour shades, in light and dark alike: the capsule is the
 * neutral [androidx.compose.material3.ColorScheme.surfaceContainerHigh], the selected pill is
 * filled [androidx.compose.material3.ColorScheme.primary] (content `onPrimary`), and the detached
 * circle is [androidx.compose.material3.ColorScheme.tertiaryContainer] (content
 * `onTertiaryContainer`), filling with `tertiary`/`onTertiary` when it is the selected tab.
 * Adjacent neutral surface tones (the old `surfaceContainerHigh` bar + `surfaceContainerHighest`
 * pill + `surfaceContainerHigh` circle) were barely distinguishable — and collapse further under
 * the AMOLED container shift — so the selected and trailing elements now come from the chromatic
 * container families instead, which keep their separation in every scheme.
 */
@Composable
fun SplitCapsuleNavBar(
    cornerRadius: Float = 32f,
    modifier: Modifier = Modifier,
    leftContent: @Composable RowScope.() -> Unit,
    trailingContent: @Composable () -> Unit,
) {
    val systemBarInsets = WindowInsets.navigationBars.asPaddingValues()
    val outerRadius = cornerRadius.coerceAtLeast(24f).dp

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 16.dp,
                end = 16.dp,
                bottom = systemBarInsets.calculateBottomPadding() + 12.dp,
                top = 4.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(outerRadius),
            // Hairline so the pale neutral capsule still separates from a pale page in light
            // mode (and from pure black under AMOLED) without adding a fourth shade.
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            ),
            tonalElevation = 3.dp,
            shadowElevation = 4.dp,
            modifier = Modifier
                .weight(1f)
                .height(62.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                content = leftContent,
            )
        }

        trailingContent()
    }
}

@Composable
fun RowScope.SplitCapsuleLeftItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    label: @Composable () -> Unit,
    showLabel: Boolean = true,
    badge: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val pillPadding by animateDpAsState(
        targetValue = if (selected) 16.dp else 10.dp,
        label = "splitCapsuleItemPad",
    )
    // Filled primary pill: unmistakable against the neutral capsule in both polarities, unlike
    // the old surfaceContainerHighest pill one neutral step above the bar. Animating from
    // transparent primary keeps the fade in-hue instead of greying through the surface tones.
    val pillColor by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.primary.copy(alpha = 0f),
        label = "splitCapsulePill",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        label = "splitCapsuleContent",
    )

    Box(
        modifier = modifier
            .then(if (selected) Modifier else Modifier.weight(1f))
            .height(50.dp)
            .clip(CircleShape)
            .background(color = pillColor, shape = CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true),
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = pillPadding),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (badge != null) badge() else icon()
                }
                AnimatedVisibility(
                    visible = selected && showLabel,
                    enter = fadeIn() + expandHorizontally(),
                    exit = fadeOut() + shrinkHorizontally(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(8.dp))
                        label()
                    }
                }
            }
        }
    }
}

@Composable
fun SplitCapsuleTrailingButton(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    badge: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    // Tertiary family, not the bar's neutral surface tone: the detached circle reads as its own
    // shade at rest and fills solid (mirroring the selected pill) when Profile is open.
    val containerColor by animateColorAsState(
        targetValue = if (selected) colors.tertiary else colors.tertiaryContainer,
        label = "splitCapsuleTrailingContainer",
    )
    val iconColor by animateColorAsState(
        targetValue = if (selected) colors.onTertiary else colors.onTertiaryContainer,
        label = "splitCapsuleTrailingContent",
    )
    Surface(
        color = containerColor,
        shape = CircleShape,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f)),
        tonalElevation = 3.dp,
        shadowElevation = 4.dp,
        modifier = modifier.size(62.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true),
                    role = Role.Tab,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides iconColor) {
                if (badge != null) badge() else icon()
            }
        }
    }
}
