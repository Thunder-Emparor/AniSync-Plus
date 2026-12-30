package com.anisync.android.presentation.extensions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

/**
 * Dynamic Jetpack Compose Filter Bottom Sheet supporting:
 * - Mihon's live [FilterList] hierarchy (Header, Separator, Text, CheckBox, TriState, Select, Sort, Group)
 *   mutating the active Filter.state values directly before passing back to `getSearchManga`.
 * - CloudStream's dynamic `MainPageData` section selector (`All sections`, `Trending`, etc.).
 */
@OptIn(ExperimentalMaterial3Api::class)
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

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isCloudStream) "Sections & Filters" else "Extension Filters",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = {
                    tempSection = null
                    onResetFilters()
                    versionTick++
                }) {
                    Text("Reset")
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isCloudStream) {
                    if (cloudStreamSections.isEmpty()) {
                        Text(
                            text = "This CloudStream plugin has no separate sections.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Main Page Section",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = tempSection == null,
                                onClick = { tempSection = null }
                            )
                            Text(
                                text = "All sections",
                                modifier = Modifier.clickable { tempSection = null }
                            )
                        }
                        cloudStreamSections.forEachIndexed { idx, name ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = tempSection == idx,
                                    onClick = { tempSection = idx }
                                )
                                Text(
                                    text = name,
                                    modifier = Modifier.clickable { tempSection = idx }
                                )
                            }
                        }
                    }
                } else {
                    if (mihonFilterList.isEmpty()) {
                        Text(
                            text = "This Mihon extension exposes no custom filters.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        // Force recomposition when any filter.state mutates
                        val tick = versionTick
                        mihonFilterList.forEach { filter ->
                            MihonFilterNode(
                                filter = filter,
                                keySeed = tick,
                                onMutated = { versionTick++ }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        if (isCloudStream) {
                            onApplyCloudStreamSection(tempSection)
                        } else {
                            onApplyMihonFilters(mihonFilterList)
                        }
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Apply Filters")
                }
            }
        }
    }
}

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
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        is Filter.Separator -> {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        }
        is Filter.Text -> {
            var text by remember(filter, keySeed) { mutableStateOf(filter.state) }
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    filter.state = it
                    onMutated()
                },
                label = { Text(filter.name) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        is Filter.CheckBox -> {
            var checked by remember(filter, keySeed) { mutableStateOf(filter.state) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        checked = !checked
                        filter.state = checked
                        onMutated()
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = {
                        checked = it
                        filter.state = it
                        onMutated()
                    }
                )
                Text(text = filter.name, style = MaterialTheme.typography.bodyMedium)
            }
        }
        is Filter.TriState -> {
            var state by remember(filter, keySeed) { mutableIntStateOf(filter.state) }
            val stateLabel = when (state) {
                Filter.TriState.STATE_INCLUDE -> "Include"
                Filter.TriState.STATE_EXCLUDE -> "Exclude"
                else -> "Ignore"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        state = (state + 1) % 3
                        filter.state = state
                        onMutated()
                    }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = filter.name, style = MaterialTheme.typography.bodyMedium)
                FilterChip(
                    selected = state != Filter.TriState.STATE_IGNORE,
                    onClick = {
                        state = (state + 1) % 3
                        filter.state = state
                        onMutated()
                    },
                    label = { Text(stateLabel) }
                )
            }
        }
        is Filter.Select<*> -> {
            var expanded by remember { mutableStateOf(false) }
            var selectedIdx by remember(filter, keySeed) { mutableIntStateOf(filter.state) }
            val selectedLabel = filter.values.getOrNull(selectedIdx)?.toString().orEmpty()
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { expanded = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("${filter.name}: $selectedLabel")
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    filter.values.forEachIndexed { idx, value ->
                        DropdownMenuItem(
                            text = { Text(value.toString()) },
                            onClick = {
                                selectedIdx = idx
                                filter.state = idx
                                expanded = false
                                onMutated()
                            }
                        )
                    }
                }
            }
        }
        is Filter.Sort -> {
            var expanded by remember { mutableStateOf(false) }
            var selection by remember(filter, keySeed) { mutableStateOf(filter.state) }
            val activeIdx = selection?.index ?: 0
            val activeAsc = selection?.ascending ?: false
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(filter.name, style = MaterialTheme.typography.labelLarge)
                    Icon(
                        imageVector = if (activeAsc) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                        contentDescription = if (activeAsc) "Ascending" else "Descending",
                        modifier = Modifier.clickable {
                            val next = Filter.Sort.Selection(activeIdx, !activeAsc)
                            selection = next
                            filter.state = next
                            onMutated()
                        }
                    )
                }
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { expanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val label = filter.values.getOrNull(activeIdx).orEmpty()
                        Text("$label (${if (activeAsc) "Asc" else "Desc"})")
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        filter.values.forEachIndexed { idx, value ->
                            DropdownMenuItem(
                                text = { Text(value) },
                                onClick = {
                                    val next = Filter.Sort.Selection(idx, activeAsc)
                                    selection = next
                                    filter.state = next
                                    expanded = false
                                    onMutated()
                                }
                            )
                        }
                    }
                }
            }
        }
        is Filter.Group<*> -> {
            var expanded by remember { mutableStateOf(false) }
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = !expanded }
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = filter.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null
                    )
                }
                if (expanded) {
                    Column(
                        modifier = Modifier.padding(start = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        filter.state.forEach { child ->
                            if (child is Filter<*>) {
                                MihonFilterNode(filter = child, keySeed = keySeed, onMutated = onMutated)
                            }
                        }
                    }
                }
            }
        }
    }
}
