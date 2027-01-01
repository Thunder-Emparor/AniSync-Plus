package com.anisync.android.presentation.extensions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionIconRequest
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionStatus
import com.anisync.android.extension.ExtensionStreamCategory
import com.anisync.android.extension.ExtensionType
import com.anisync.android.type.MediaType

/**
 * Categorized Extension Grid shown inside Discovery when Extensions is toggled active.
 * - Mode-locked: Anime shows Anime-tagged CloudStream + Aniyomi extensions; TV Series /
 *   Movie shows TV/Movie-tagged CloudStream extensions only; Manga shows Mihon;
 *   Novel shows LNReader + Tsundoku.
 * - Centralizes NSFW visibility directly to AniList Settings (`AppSettings.showAdultContent`).
 */
@Composable
fun ExtensionModeGrid(
    mediaType: MediaType,
    onExtensionClick: (ExtensionItem) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGlobalSearch: () -> Unit = {},
    modifier: Modifier = Modifier,
    contentMode: AppContentMode = if (mediaType == MediaType.MANGA) AppContentMode.MANGA else AppContentMode.ANIME,
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val allExtensions by viewModel.repository.extensions.collectAsState()
    val showNsfw by viewModel.repository.showNsfwExtensions.collectAsState()
    var categoryFilter by remember(contentMode, showNsfw) { mutableIntStateOf(0) } // 0 = All, 1 = General, 2 = NSFW

    val targetType = when (contentMode) {
        AppContentMode.ANIME, AppContentMode.TV_MOVIE -> ExtensionType.ANIME
        AppContentMode.MANGA -> ExtensionType.MANGA
        AppContentMode.NOVEL -> ExtensionType.NOVEL
    }
    val requiredStreamCategory = if (contentMode == AppContentMode.TV_MOVIE) {
        ExtensionStreamCategory.TV_MOVIE
    } else {
        ExtensionStreamCategory.ANIME
    }
    val allInstalledForType = remember(allExtensions, targetType, requiredStreamCategory, contentMode) {
        allExtensions
            .filter {
                it.type == targetType &&
                    it.status != ExtensionStatus.AVAILABLE &&
                    when {
                        // TV/Movie is CloudStream-only; Aniyomi is anime-only
                        // and must not leak into the TV grid.
                        contentMode == AppContentMode.TV_MOVIE ->
                            it.engine == ExtensionEngine.CLOUDSTREAM &&
                                it.streamCategory == ExtensionStreamCategory.TV_MOVIE
                        targetType != ExtensionType.ANIME -> true
                        it.engine != ExtensionEngine.CLOUDSTREAM -> true
                        else -> it.streamCategory == requiredStreamCategory
                    }
            }
            .sortedWith(compareByDescending<ExtensionItem> { it.recommended }.thenBy { it.name })
    }
    val hiddenOtherStreamCategoryCount = remember(allExtensions, targetType, requiredStreamCategory, showNsfw) {
        if (targetType != ExtensionType.ANIME) 0
        else allExtensions.count {
            it.type == ExtensionType.ANIME &&
                it.status != ExtensionStatus.AVAILABLE &&
                (showNsfw || !it.isNsfw) &&
                it.engine == ExtensionEngine.CLOUDSTREAM &&
                it.streamCategory != requiredStreamCategory
        }
    }
    val visibleNsfwCount = remember(allInstalledForType) {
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
                    text = when (contentMode) {
                        AppContentMode.ANIME -> "Anime extensions"
                        AppContentMode.TV_MOVIE -> "CloudStream · TV Series / Movie"
                        AppContentMode.MANGA -> "Mihon · Manga"
                        AppContentMode.NOVEL -> "Novel extensions"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = buildString {
                        append("${visibleInstalled.size} installed")
                        if (hiddenOtherStreamCategoryCount > 0) {
                            val label = if (contentMode == AppContentMode.TV_MOVIE) "Anime" else "TV/Movie"
                            append(" · $hiddenOtherStreamCategoryCount $label filtered")
                        }
                        if (!showNsfw && visibleNsfwCount > 0) append(" · $visibleNsfwCount 18+ hidden")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onOpenGlobalSearch) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = "Search across installed extensions",
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Extensions")
            }
        }

        if (showNsfw && allInstalledForType.isNotEmpty() && visibleNsfwCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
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
                    label = { Text("NSFW ($visibleNsfwCount)") }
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
                        text = when {
                            !showNsfw && visibleNsfwCount > 0 ->
                                "18+ extensions are hidden by Tracking Content Filter"
                            hiddenOtherStreamCategoryCount > 0 && contentMode == AppContentMode.TV_MOVIE ->
                                "Tag installed CloudStream plugins as TV / Movie inside Extensions"
                            hiddenOtherStreamCategoryCount > 0 ->
                                "Installed CloudStream plugins are tagged TV / Movie"
                            categoryFilter == 2 ->
                                "No installed NSFW (18+) extensions"
                            else -> when (contentMode) {
                                AppContentMode.ANIME ->
                                    "No Anime extensions installed (CloudStream or Aniyomi)"
                                AppContentMode.TV_MOVIE -> "No TV / Movie CloudStream extensions installed"
                                AppContentMode.MANGA -> "No Mihon extensions installed"
                                AppContentMode.NOVEL ->
                                    "No Novel extensions installed (LNReader or Tsundoku)"
                            }
                        },
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = onOpenSettings) {
                        Text("Open Extensions")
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
                    ExtensionModeCard(ext = ext, onClick = { onExtensionClick(ext) })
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
                        ExtensionModeCard(ext = ext, onClick = { onExtensionClick(ext) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtensionModeCard(
    ext: ExtensionItem,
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
                                text = when (ext.engine) {
                                    ExtensionEngine.CLOUDSTREAM -> "C"
                                    ExtensionEngine.ANIYOMI -> "A"
                                    ExtensionEngine.MIHON -> "M"
                                    ExtensionEngine.LNREADER -> "L"
                                    ExtensionEngine.TSUNDOKU -> "T"
                                },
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
