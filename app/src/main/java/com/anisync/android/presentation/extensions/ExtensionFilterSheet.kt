package com.anisync.android.presentation.extensions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

/**
 * AnymeX-inspired Collapsible Filter Bottom Sheet rendered strictly in AniSync's Material Design 3
 * color system (`Filters / Refine your search results`, accordion cards, pill chips, and sticky
 * `Apply Filters` + circular Reset button).
 * Supports both Mihon / LNReader `FilterList` trees and CloudStream `MainPageData` sections.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExtensionFilterSheet(
    isCloudStream: Boolean,
    cloudStreamSections: List<String>,
    selectedCloudStreamSection: Int?,
    mihonFilterList: FilterList,
    onDismiss: () -> Unit,
    onApplyCloudStreamSection: (Int?) -> Unit,
    onApplyMihonFilters: (FilterList) -> Unit,
    onResetFilters: () -> Unit
) {
    var versionTick by remember { mutableIntStateOf(0) }
    var tempSection by remember(selectedCloudStreamSection) { mutableStateOf(selectedCloudStreamSection) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp),
        ) {
            // Top Icon Badge + "Filters / Refine your search results" Header
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
                ),
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Filters",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Refine your search results",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isCloudStream) {
                    if (cloudStreamSections.isEmpty()) {
                        Text(
                            text = "This CloudStream plugin exposes no custom sections or filters.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        CollapsibleFilterCard(
                            title = "Browse Section",
                            initiallyExpanded = true,
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterPillChip(
                                    label = "All Sections",
                                    selected = tempSection == null,
                                    onClick = { tempSection = null },
                                )
                                cloudStreamSections.forEachIndexed { idx, name ->
                                    FilterPillChip(
                                        label = name,
                                        selected = tempSection == idx,
                                        onClick = { tempSection = idx },
                                    )
                                }
                            }
                        }
                    }
                } else {
                    if (mihonFilterList.isEmpty()) {
                        Text(
                            text = "No extension filters provided.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        val tick = versionTick
                        mihonFilterList.forEach { filter ->
                            MihonFilterNode(
                                filter = filter,
                                keySeed = tick,
                                onMutated = { versionTick++ },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Sticky Bottom Row: Pill "Apply Filters" + Circular Reset Icon Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        if (isCloudStream) {
                            onApplyCloudStreamSection(tempSection)
                        } else {
                            onApplyMihonFilters(mihonFilterList)
                        }
                        onDismiss()
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Apply Filters",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                    ),
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .clickable {
                            tempSection = null
                            onResetFilters()
                            versionTick++
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Reset filters",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleFilterCard(
    title: String,
    initiallyExpanded: Boolean = false,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.16f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    headerAction?.invoke()
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (expanded) {
                                    Icons.Default.KeyboardArrowUp
                                } else {
                                    Icons.Default.KeyboardArrowDown
                                },
                                contentDescription = if (expanded) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun FilterPillChip(
    label: String,
    selected: Boolean,
    isExcluded: Boolean = false,
    onClick: () -> Unit,
) {
    val container = when {
        isExcluded -> MaterialTheme.colorScheme.errorContainer
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        isExcluded -> MaterialTheme.colorScheme.onErrorContainer
        selected -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (isExcluded) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected || isExcluded) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MihonFilterNode(
    filter: Filter<*>,
    keySeed: Int,
    onMutated: () -> Unit
) {
    when (filter) {
        is Filter.Header -> {
            Text(
                text = filter.name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 6.dp, start = 4.dp),
            )
        }
        is Filter.Separator -> {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
        is Filter.Text -> {
            var text by remember(filter, keySeed) { mutableStateOf(filter.state) }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.16f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = filter.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = {
                            text = it
                            filter.state = it
                            onMutated()
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        is Filter.CheckBox -> {
            var checked by remember(filter, keySeed) { mutableStateOf(filter.state) }
            FilterPillChip(
                label = filter.name,
                selected = checked,
                onClick = {
                    checked = !checked
                    filter.state = checked
                    onMutated()
                },
            )
        }
        is Filter.TriState -> {
            var state by remember(filter, keySeed) { mutableIntStateOf(filter.state) }
            FilterPillChip(
                label = filter.name,
                selected = state == Filter.TriState.STATE_INCLUDE,
                isExcluded = state == Filter.TriState.STATE_EXCLUDE,
                onClick = {
                    state = (state + 1) % 3
                    filter.state = state
                    onMutated()
                },
            )
        }
        is Filter.Select<*> -> {
            var selectedIdx by remember(filter, keySeed) { mutableIntStateOf(filter.state) }
            val hasNonDefault = selectedIdx != 0
            CollapsibleFilterCard(
                title = filter.name,
                initiallyExpanded = hasNonDefault,
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    filter.values.forEachIndexed { idx, value ->
                        FilterPillChip(
                            label = value.toString(),
                            selected = selectedIdx == idx,
                            onClick = {
                                selectedIdx = idx
                                filter.state = idx
                                onMutated()
                            },
                        )
                    }
                }
            }
        }
        is Filter.Sort -> {
            var selection by remember(filter, keySeed) { mutableStateOf(filter.state) }
            val activeIdx = selection?.index ?: 0
            val activeAsc = selection?.ascending ?: false
            CollapsibleFilterCard(
                title = filter.name,
                initiallyExpanded = true,
                headerAction = {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                val next = Filter.Sort.Selection(activeIdx, !activeAsc)
                                selection = next
                                filter.state = next
                                onMutated()
                            },
                    ) {
                        Icon(
                            imageVector = if (activeAsc) {
                                Icons.Default.ArrowUpward
                            } else {
                                Icons.Default.ArrowDownward
                            },
                            contentDescription = if (activeAsc) "Ascending" else "Descending",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(5.dp)
                                .size(16.dp),
                        )
                    }
                },
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    filter.values.forEachIndexed { idx, value ->
                        FilterPillChip(
                            label = value,
                            selected = activeIdx == idx,
                            onClick = {
                                val next = Filter.Sort.Selection(idx, activeAsc)
                                selection = next
                                filter.state = next
                                onMutated()
                            },
                        )
                    }
                }
            }
        }
        is Filter.Group<*> -> {
            val childFilters = filter.state.filterIsInstance<Filter<*>>()
            val hasActiveChild = remember(childFilters, keySeed) {
                childFilters.any { child ->
                    when (child) {
                        is Filter.CheckBox -> child.state
                        is Filter.TriState -> child.state != Filter.TriState.STATE_IGNORE
                        is Filter.Select<*> -> child.state != 0
                        is Filter.Text -> child.state.isNotBlank()
                        else -> false
                    }
                }
            }
            val onlyPillChildren = childFilters.all { it is Filter.CheckBox || it is Filter.TriState }
            CollapsibleFilterCard(
                title = filter.name,
                initiallyExpanded = hasActiveChild,
            ) {
                if (onlyPillChildren) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        childFilters.forEach { child ->
                            MihonFilterNode(
                                filter = child,
                                keySeed = keySeed,
                                onMutated = onMutated,
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        childFilters.forEach { child ->
                            MihonFilterNode(
                                filter = child,
                                keySeed = keySeed,
                                onMutated = onMutated,
                            )
                        }
                    }
                }
            }
        }
    }
}
