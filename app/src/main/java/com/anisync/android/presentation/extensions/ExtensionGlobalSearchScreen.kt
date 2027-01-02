package com.anisync.android.presentation.extensions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.ExtensionCatalogCard
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionIconRequest
import com.anisync.android.extension.ExtensionImageRequest
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionSearchGroup
import com.anisync.android.extension.ExtensionStreamCategory
import com.anisync.android.extension.ExtensionStatus
import com.anisync.android.extension.ExtensionType
import com.anisync.android.extension.friendlyExtensionError
import com.anisync.android.presentation.components.CollapsingTopBarScaffold
import com.anisync.android.presentation.util.adaptiveReadingWidth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Item 6: one query searched across every installed extension of a media
 * type (all engines — CloudStream + Aniyomi, Mihon, LNReader + Tsundoku),
 * results grouped by source. Tapping a card opens the existing extension
 * detail flow for that exact source + item.
 *
 * [initialQuery] prefills the field and auto-runs once (Discover's top bar
 * submits here while its Extensions chip is selected). [initialContentMode]
 * ANIME / TV_MOVIE narrows the ANIME sources to that stream category, the
 * same split the Discover extension grid shows; the pills below can switch.
 */
@Composable
fun ExtensionGlobalSearchScreen(
    initialType: ExtensionType,
    initialQuery: String = "",
    initialContentMode: AppContentMode? = null,
    onBackClick: () -> Unit,
    onOpenFallbackDetails: (
        extensionId: String,
        extensionName: String,
        isAnime: Boolean,
        itemUrl: String,
        title: String,
        coverUrl: String
    ) -> Unit,
    onOpenExtensionSettings: () -> Unit,
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val repository = viewModel.repository
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val lazyListState = rememberLazyListState()

    val extensions by repository.extensions.collectAsState()
    val showNsfw by repository.showNsfwExtensions.collectAsState()

    var selectedTypeName by rememberSaveable(initialType) {
        mutableStateOf(initialType.name)
    }
    val selectedType = remember(selectedTypeName) {
        runCatching { ExtensionType.valueOf(selectedTypeName) }
            .getOrDefault(ExtensionType.ANIME)
    }
    var queryText by rememberSaveable { mutableStateOf(initialQuery) }
    var streamFilterName by rememberSaveable {
        mutableStateOf(
            when {
                initialType != ExtensionType.ANIME -> ""
                initialContentMode == AppContentMode.TV_MOVIE ->
                    ExtensionStreamCategory.TV_MOVIE.name
                // Anime mode, or no mode given (opened from Extensions
                // settings): the Anime pill, TV-tagged sources excluded.
                else -> ExtensionStreamCategory.ANIME.name
            }
        )
    }
    val streamFilter = remember(streamFilterName) {
        runCatching { ExtensionStreamCategory.valueOf(streamFilterName) }.getOrNull()
    }

    // Same source split as the Discover extension grid: Anime is anime-tagged
    // CloudStream + Aniyomi, TV / Movie is TV-tagged CloudStream only. The
    // repository still queries every ANIME source; non-matching groups are
    // filtered out of the counts and results shown here.
    fun matchesStreamFilter(extension: ExtensionItem): Boolean = when (streamFilter) {
        null -> true
        ExtensionStreamCategory.ANIME ->
            extension.engine != ExtensionEngine.CLOUDSTREAM ||
                extension.streamCategory == ExtensionStreamCategory.ANIME
        ExtensionStreamCategory.TV_MOVIE ->
            extension.engine == ExtensionEngine.CLOUDSTREAM &&
                extension.streamCategory == ExtensionStreamCategory.TV_MOVIE
    }
    val modeLabel = when (streamFilter) {
        ExtensionStreamCategory.TV_MOVIE -> "TV / Movie"
        ExtensionStreamCategory.ANIME -> "anime"
        null -> selectedType.name.lowercase()
    }
    val enginesLabel = if (streamFilter == ExtensionStreamCategory.TV_MOVIE) {
        ExtensionEngine.CLOUDSTREAM.displayName
    } else {
        enginesForType(selectedType).joinToString(" + ") { it.displayName }
    }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var groups by remember { mutableStateOf<List<ExtensionSearchGroup>?>(null) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    // Installed sources for the selected type + stream filter, matching
    // what the Discover extension grid shows for that mode.
    val installedCount = remember(extensions, selectedType, showNsfw, streamFilter) {
        extensions.count {
            it.type == selectedType &&
                it.status != ExtensionStatus.AVAILABLE &&
                (showNsfw || !it.isNsfw) &&
                matchesStreamFilter(it)
        }
    }
    val hiddenNsfwCount = remember(extensions, selectedType, showNsfw, streamFilter) {
        if (showNsfw) 0 else extensions.count {
            it.type == selectedType &&
                it.status != ExtensionStatus.AVAILABLE && it.isNsfw &&
                matchesStreamFilter(it)
        }
    }

    fun runSearch(type: ExtensionType, rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isBlank()) return
        searchJob?.cancel()
        submittedQuery = query
        isSearching = true
        searchError = null
        groups = null
        groups = emptyList()
        searchJob = scope.launch {
            try {
                // Stream groups in as each source answers (25s per-source
                // timeout in the repository), ordered by installed order.
                repository.searchInstalledExtensionsFlow(type, query).collect { group ->
                    val current = groups.orEmpty()
                    groups = (current.filterNot { it.extension.id == group.extension.id } + group)
                        .sortedBy { it.extension.name.lowercase() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                searchError = friendlyExtensionError(e, "search installed extensions")
                groups = emptyList()
            } finally {
                // A cancelled search must not clear the spinner of its successor.
                if (isActive) isSearching = false
            }
        }
    }

    fun selectType(type: ExtensionType, filter: ExtensionStreamCategory? = null) {
        if (type == selectedType && filter == streamFilter) return
        selectedTypeName = type.name
        streamFilterName = filter?.name ?: ""
        searchJob?.cancel()
        isSearching = false
        groups = null
        searchError = null
        submittedQuery = ""
        if (queryText.isNotBlank()) runSearch(type, queryText)
    }

    // Submitted from Discover's top bar: run the prefilled query without
    // making the user submit it a second time here. groups == null also
    // re-runs after a recreation that dropped the streamed results.
    LaunchedEffect(Unit) {
        if (initialQuery.isNotBlank() && groups == null) {
            runSearch(selectedType, initialQuery)
        }
    }

    CollapsingTopBarScaffold(
        title = "Search extensions",
        onBackClick = onBackClick,
        scrollableState = lazyListState,
    ) { topContentPadding ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topContentPadding + 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = WindowInsets.navigationBars
                    .asPaddingValues().calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "search_controls") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveReadingWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Anime / TV / Manga / Novel pills, same style as Extensions.
                    // Anime and TV share ExtensionType.ANIME and differ only by
                    // the CloudStream stream-category filter.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val typeOptions = listOf(
                            GlobalSearchModeOption(
                                ExtensionType.ANIME,
                                "Anime",
                                Icons.Default.Movie,
                                ExtensionStreamCategory.ANIME,
                            ),
                            GlobalSearchModeOption(
                                ExtensionType.ANIME,
                                "TV / Movie",
                                Icons.Default.Movie,
                                ExtensionStreamCategory.TV_MOVIE,
                            ),
                            GlobalSearchModeOption(
                                ExtensionType.MANGA,
                                "Manga",
                                Icons.AutoMirrored.Filled.MenuBook,
                                null,
                            ),
                            GlobalSearchModeOption(
                                ExtensionType.NOVEL,
                                "Novel",
                                Icons.Default.Bookmark,
                                null,
                            ),
                        )
                        typeOptions.forEach { (type, label, icon, filter) ->
                            val selected = selectedType == type && streamFilter == filter
                            Surface(
                                shape = CircleShape,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .weight(if (selected) 2f else 0.85f)
                                    .height(48.dp)
                                    .clip(CircleShape)
                                    .clickable { selectType(type, filter) },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.size(19.dp),
                                    )
                                    if (selected) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Stadium search pill: single leading icon, IME search, clear.
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = 16.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    runSearch(selectedType, queryText)
                                    keyboardController?.hide()
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = "Search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (queryText.isEmpty()) {
                                    Text(
                                        text = "Search across installed extensions…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = queryText,
                                    onValueChange = { queryText = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = {
                                            runSearch(selectedType, queryText)
                                            keyboardController?.hide()
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (queryText.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        queryText = ""
                                        submittedQuery = ""
                                        groups = null
                                        searchError = null
                                        searchJob?.cancel()
                                        isSearching = false
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Clear",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = "Searches every installed " +
                            "$modeLabel source at once ($enginesLabel).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when {
                installedCount == 0 -> {
                    item(key = "no_sources") {
                        GlobalSearchMessageCard(
                            title = "No installed $modeLabel extensions",
                            body = if (hiddenNsfwCount > 0) {
                                "$hiddenNsfwCount installed source(s) are hidden because " +
                                    "adult content is off. Enable it in Extensions settings, " +
                                    "or install another source."
                            } else {
                                "Install a " +
                                    enginesLabel.replace(" + ", " or ") +
                                    " extension first, then search across all of them here."
                            },
                            actionLabel = "Open Extensions",
                            onAction = onOpenExtensionSettings,
                        )
                    }
                }

                isSearching && groups.isNullOrEmpty() -> {
                    item(key = "searching") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveReadingWidth()
                                .padding(vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                            )
                            Text(
                                text = "Searching $installedCount source(s) for " +
                                    "“$submittedQuery”…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                searchError != null -> {
                    item(key = "search_error") {
                        GlobalSearchMessageCard(
                            title = "Search failed",
                            body = searchError.orEmpty(),
                            actionLabel = "Retry",
                            onAction = { runSearch(selectedType, submittedQuery) },
                        )
                    }
                }

                groups == null -> {
                    item(key = "prompt") {
                        GlobalSearchMessageCard(
                            title = "Search $installedCount installed source(s)",
                            body = "Type a title and tap the search icon or Search on the keyboard. " +
                                "Results are grouped by source.",
                            actionLabel = null,
                            onAction = {},
                        )
                    }
                }

                else -> {
                    if (isSearching) {
                        item(key = "searching_more") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .adaptiveReadingWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.5.dp,
                                )
                                Text(
                                    text = "Searching remaining source(s) for “$submittedQuery”…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    val resultGroups = groups.orEmpty()
                        .filter { matchesStreamFilter(it.extension) }
                    val totalCards = resultGroups.sumOf { it.cards.size }
                    val sourcesWithResults = resultGroups.count { it.cards.isNotEmpty() }
                    item(key = "summary") {
                        Text(
                            text = if (isSearching && totalCards == 0) {
                                "Searching for “$submittedQuery”…"
                            } else if (totalCards == 0) {
                                "No results for “$submittedQuery”"
                            } else {
                                "$totalCards result(s) across $sourcesWithResults of " +
                                    "${resultGroups.size} source(s) for “$submittedQuery”"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveReadingWidth(),
                        )
                    }
                    items(resultGroups, key = { it.extension.id }) { group ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveReadingWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Extension,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                            .copy(alpha = 0.45f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    AsyncImage(
                                        model = ExtensionIconRequest(
                                            group.extension.id,
                                            group.extension.iconUrl,
                                        ),
                                        contentDescription = group.extension.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = group.extension.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${group.extension.engine.displayName} · " +
                                            group.extension.language.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (group.cards.isNotEmpty()) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            text = group.cards.size.toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(
                                                horizontal = 8.dp,
                                                vertical = 2.dp,
                                            ),
                                        )
                                    }
                                }
                            }
                            when {
                                group.error != null -> Text(
                                    text = group.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                group.cards.isEmpty() -> Text(
                                    text = "No results in ${group.extension.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                else -> LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(end = 4.dp),
                                ) {
                                    items(
                                        group.cards,
                                        key = { "${group.extension.id}_${it.id}_${it.url}" },
                                    ) { card ->
                                        GlobalSearchCard(
                                            card = card,
                                            extensionId = group.extension.id,
                                            onClick = {
                                                onOpenFallbackDetails(
                                                    group.extension.id,
                                                    group.extension.name,
                                                    group.extension.type == ExtensionType.ANIME,
                                                    card.url,
                                                    card.title,
                                                    card.coverUrl.orEmpty(),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalSearchMessageCard(
    title: String,
    body: String,
    actionLabel: String?,
    onAction: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .adaptiveReadingWidth()
            .padding(vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (actionLabel != null) {
                Button(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun GlobalSearchCard(
    card: ExtensionCatalogCard,
    extensionId: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(112.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = card.title.firstOrNull { it.isLetterOrDigit() }
                    ?.uppercaseChar()?.toString() ?: "?",
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
            )
            if (!card.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ExtensionImageRequest(
                        url = card.coverUrl,
                        extensionId = extensionId,
                        headers = card.coverHeaders,
                        baseUrl = card.coverBaseUrl,
                    ),
                    contentDescription = card.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            text = card.title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (card.subtitle.isNotBlank()) {
            Text(
                text = card.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class GlobalSearchModeOption(
    val type: ExtensionType,
    val label: String,
    val icon: ImageVector,
    val streamFilter: ExtensionStreamCategory?,
)
