package com.anisync.android.presentation.extensions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.anisync.android.extension.ExtensionIconRequest
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionStatus
import com.anisync.android.extension.ExtensionType
import com.anisync.android.type.MediaType

/**
 * Categorized Extension Grid shown inside Discovery when Extension Mode is toggled active.
 * Strictly labels providers as CloudStream / Mihon, groups NSFW (18+) into its own category,
 * and respects the Show/Hide NSFW preference (hidden by default).
 */
@Composable
fun ExtensionModeGrid(
    mediaType: MediaType,
    onExtensionClick: (ExtensionItem) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val allExtensions by viewModel.repository.extensions.collectAsState()
    val showNsfw by viewModel.repository.showNsfwExtensions.collectAsState()
    var categoryFilter by remember(mediaType, showNsfw) { mutableIntStateOf(0) } // 0 = All, 1 = Safe, 2 = NSFW

    val targetType = if (mediaType == MediaType.MANGA) ExtensionType.MANGA else ExtensionType.ANIME
    val allInstalledForType = remember(allExtensions, targetType) {
        allExtensions
            .filter { it.type == targetType && it.status != ExtensionStatus.AVAILABLE }
            .sortedWith(compareByDescending<ExtensionItem> { it.recommended }.thenBy { it.name })
    }
    val hiddenNsfwCount = remember(allInstalledForType) {
        allInstalledForType.count { it.isNsfw }
    }
    val visibleInstalled = remember(allInstalledForType, showNsfw, categoryFilter) {
        allInstalledForType.filter { ext ->
            when {
                !showNsfw -> !ext.isNsfw
                categoryFilter == 1 -> !ext.isNsfw
                categoryFilter == 2 -> ext.isNsfw
                else -> true
            }
        }
    }
    val safeExtensions = remember(visibleInstalled) { visibleInstalled.filterNot { it.isNsfw } }
    val nsfwExtensions = remember(visibleInstalled) { visibleInstalled.filter { it.isNsfw } }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (targetType == ExtensionType.ANIME) "CloudStream" else "Mihon",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (!showNsfw && hiddenNsfwCount > 0) {
                        "${visibleInstalled.size} installed · $hiddenNsfwCount NSFW hidden"
                    } else {
                        "${visibleInstalled.size} installed · Tap any source to browse"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = showNsfw,
                    onClick = { viewModel.repository.setShowNsfwExtensions(!showNsfw) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (showNsfw) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = if (showNsfw) "Hide NSFW" else "Show NSFW",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(if (showNsfw) "18+ On" else "18+ Off") }
                )
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Extension Settings")
                }
            }
        }

        if (showNsfw && allInstalledForType.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = categoryFilter == 0,
                    onClick = { categoryFilter = 0 },
                    label = { Text("All (${allInstalledForType.size})") }
                )
                FilterChip(
                    selected = categoryFilter == 1,
                    onClick = { categoryFilter = 1 },
                    label = { Text("General (${allInstalledForType.count { !it.isNsfw }})") }
                )
                FilterChip(
                    selected = categoryFilter == 2,
                    onClick = { categoryFilter = 2 },
                    label = { Text("NSFW 18+ ($hiddenNsfwCount)") }
                )
            }
        }

        if (visibleInstalled.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (!showNsfw && hiddenNsfwCount > 0) {
                            "Only NSFW (18+) extensions are installed and currently hidden"
                        } else if (categoryFilter == 2) {
                            "No installed NSFW (18+) extensions"
                        } else {
                            "No ${if (targetType == ExtensionType.ANIME) "CloudStream" else "Mihon"} extensions installed"
                        },
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(10.dp))
                    if (!showNsfw && hiddenNsfwCount > 0) {
                        OutlinedButton(onClick = { viewModel.repository.setShowNsfwExtensions(true) }) {
                            Text("Show NSFW ($hiddenNsfwCount)")
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Button(onClick = onOpenSettings) {
                        Text("Open Extension Settings")
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (safeExtensions.isNotEmpty() && nsfwExtensions.isNotEmpty()) {
                    item(key = "header_general", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = "General",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
                items(safeExtensions, key = { it.id }) { ext ->
                    ExtensionModeCard(ext = ext, targetType = targetType, onClick = { onExtensionClick(ext) })
                }
                if (nsfwExtensions.isNotEmpty()) {
                    item(key = "header_nsfw", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = "NSFW (18+)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    items(nsfwExtensions, key = { it.id }) { ext ->
                        ExtensionModeCard(ext = ext, targetType = targetType, onClick = { onExtensionClick(ext) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtensionModeCard(
    ext: ExtensionItem,
    targetType: ExtensionType,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(46.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Extension,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.5f)
                        )
                        AsyncImage(
                            model = ExtensionIconRequest(ext.id, ext.iconUrl),
                            contentDescription = ext.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(18.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = if (targetType == ExtensionType.ANIME) "C" else "M",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ext.isNsfw) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = "18+",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (ext.recommended) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "REC",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            Column {
                Text(
                    text = ext.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${ext.engine.displayName} · ${ext.language} · ${ext.version}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
