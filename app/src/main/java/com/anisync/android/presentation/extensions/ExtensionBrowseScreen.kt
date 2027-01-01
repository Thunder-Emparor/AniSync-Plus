package com.anisync.android.presentation.extensions

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.anisync.android.extension.AppModeSync
import com.anisync.android.extension.ExtensionCatalogCard
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionFilterMode
import com.anisync.android.extension.ExtensionImageRequest
import com.anisync.android.extension.ExtensionMatchResolution
import com.anisync.android.extension.ExtensionStatus
import com.anisync.android.extension.ExtensionStreamCategory
import com.anisync.android.extension.ExtensionTitleCandidate
import com.anisync.android.extension.friendlyExtensionError
import com.anisync.android.simkl.SimklMediaItem
import com.anisync.android.presentation.components.filtersheet.SortSheet
import com.anisync.android.presentation.library.components.SortActionButton
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.launch

enum class ExtensionBrowseSortOption(val label: String) {
    POPULAR("Popular"),
    LATEST("Latest"),
    TITLE("Title"),
}

/**
 * Full-page extension browse view built with AniSync's native Material Design 3 search bar,
 * single-row native FilterChips, and native SortSheet (no AnymeX explore chrome or duplicate docks).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionBrowseScreen(
    extensionId: String,
    extensionName: String,
    isAnime: Boolean,
    onBackClick: () -> Unit,
    onMediaClick: (Int) -> Unit,
    onSimklClick: (simklId: String, isMovie: Boolean) -> Unit = { _, _ -> },
    onTrackerClick: (provider: com.anisync.android.extension.TrackerProvider, externalId: String, mode: com.anisync.android.extension.AppContentMode) -> Unit = { _, _, _ -> },
    onOpenFallbackDetails: (
        extensionId: String,
        extensionName: String,
        isAnime: Boolean,
        itemUrl: String,
        title: String,
        coverUrl: String
    ) -> Unit = { _, _, _, _, _, _ -> },
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val allExtensions by viewModel.repository.extensions.collectAsState()
    val showNsfw by viewModel.repository.showNsfwExtensions.collectAsState()

    var activeExtensionId by remember(extensionId) { mutableStateOf(extensionId) }
    val extension = remember(allExtensions, activeExtensionId) {
        allExtensions.find { it.id == activeExtensionId && it.status != ExtensionStatus.AVAILABLE }
    }
    val activeExtensionName = extension?.name ?: extensionName
    val activeIsAnime = extension?.type?.let { it == com.anisync.android.extension.ExtensionType.ANIME } ?: isAnime

    var sortOption by remember { mutableStateOf(ExtensionBrowseSortOption.POPULAR) }
    var isAscending by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var isGridView by remember { mutableStateOf(true) }
    var gridColumns by remember { mutableIntStateOf(3) }
    var queryText by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showExtensionSwitcher by remember { mutableStateOf(false) }
    var showDockMenu by remember { mutableStateOf(false) }

    var mihonFilters by remember(activeExtensionId) { mutableStateOf(FilterList()) }
    var activeFilterNonce by remember { mutableIntStateOf(0) }
    var cloudStreamSections by remember(activeExtensionId) { mutableStateOf<List<String>>(emptyList()) }
    var selectedSectionIndex by remember(activeExtensionId) { mutableStateOf<Int?>(null) }

    var cards by remember { mutableStateOf<List<ExtensionCatalogCard>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var canLoadMore by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    var resolvingCard by remember { mutableStateOf<ExtensionCatalogCard?>(null) }
    var candidateMatches by remember { mutableStateOf<List<ExtensionTitleCandidate>>(emptyList()) }

    val activeFilterMode = remember(sortOption, submittedQuery, activeFilterNonce) {
        when {
            submittedQuery.isNotBlank() || activeFilterNonce > 0 -> ExtensionFilterMode.CUSTOM
            sortOption == ExtensionBrowseSortOption.LATEST -> ExtensionFilterMode.LATEST
            else -> ExtensionFilterMode.POPULAR
        }
    }

    var pendingPickCard by remember { mutableStateOf<ExtensionCatalogCard?>(null) }

    val handleCardTap: (ExtensionCatalogCard) -> Unit = { card ->
        val ext = extension
        if (ext == null) {
            onOpenFallbackDetails(
                activeExtensionId,
                activeExtensionName,
                activeIsAnime,
                card.url,
                card.title,
                card.coverUrl.orEmpty()
            )
        } else {
            val directId = card.anilistMediaId
            if (directId != null && directId > 0) {
                viewModel.repository.rememberShowUrl(ext.id, directId, card.url, card.title)
                onMediaClick(directId)
            } else {
                val isTvMoviePlugin = ext.engine == ExtensionEngine.CLOUDSTREAM &&
                    ext.streamCategory == ExtensionStreamCategory.TV_MOVIE
                val currentTracker = AppModeSync.activeTracker.value
                val targetMode = when {
                    isTvMoviePlugin -> com.anisync.android.extension.AppContentMode.TV_MOVIE
                    ext.type == com.anisync.android.extension.ExtensionType.NOVEL -> com.anisync.android.extension.AppContentMode.NOVEL
                    activeIsAnime -> com.anisync.android.extension.AppContentMode.ANIME
                    else -> com.anisync.android.extension.AppContentMode.MANGA
                }
                val useSimkl = isTvMoviePlugin || (activeIsAnime && currentTracker == com.anisync.android.extension.TrackerProvider.SIMKL)
                val useYugenTracker = !useSimkl &&
                    currentTracker != com.anisync.android.extension.TrackerProvider.ANILIST &&
                    currentTracker.supports(targetMode)
                resolvingCard = card
                scope.launch {
                    if (useSimkl && viewModel.simklRepository.hasClientCredentials()) {
                        val simklMatch = viewModel.simklRepository.findBestMatch(
                            title = card.title,
                            includeMovies = isTvMoviePlugin,
                            includeTv = true,
                        )
                        if (simklMatch != null) {
                            val synId = SimklMediaItem.syntheticMediaId(simklMatch.simklId, simklMatch.isMovie)
                            viewModel.repository.rememberShowUrl(ext.id, synId, card.url, card.title)
                            resolvingCard = null
                            onSimklClick(simklMatch.simklId, simklMatch.isMovie)
                            return@launch
                        } else if (isTvMoviePlugin) {
                            resolvingCard = null
                            onOpenFallbackDetails(ext.id, ext.name, activeIsAnime, card.url, card.title, card.coverUrl.orEmpty())
                            return@launch
                        }
                    } else if (isTvMoviePlugin) {
                        resolvingCard = null
                        onOpenFallbackDetails(ext.id, ext.name, activeIsAnime, card.url, card.title, card.coverUrl.orEmpty())
                        return@launch
                    } else if (useYugenTracker) {
                        val trackerMatch = viewModel.resolveTrackerMatch(currentTracker, card.title, targetMode)
                        if (trackerMatch != null) {
                            val synId = com.anisync.android.tracker.TrackerSyntheticRegistry.register(
                                currentTracker,
                                trackerMatch.externalId,
                                trackerMatch.mediaKind,
                            )
                            viewModel.repository.rememberShowUrl(ext.id, synId, card.url, card.title)
                            resolvingCard = null
                            onTrackerClick(currentTracker, trackerMatch.externalId, trackerMatch.mediaKind)
                            return@launch
                        } else {
                            resolvingCard = null
                            onOpenFallbackDetails(ext.id, ext.name, activeIsAnime, card.url, card.title, card.coverUrl.orEmpty())
                            return@launch
                        }
                    }

                    when (val res = viewModel.resolveAniListMatch(card.title, activeIsAnime)) {
                        is ExtensionMatchResolution.ExactOrHigh -> {
                            viewModel.repository.rememberShowUrl(ext.id, res.mediaId, card.url, card.title)
                            resolvingCard = null
                            onMediaClick(res.mediaId)
                        }
                        is ExtensionMatchResolution.Ambiguous -> {
                            resolvingCard = null
                            pendingPickCard = card
                            candidateMatches = res.candidates
                        }
                        ExtensionMatchResolution.NoMatch -> {
                            resolvingCard = null
                            onOpenFallbackDetails(ext.id, ext.name, activeIsAnime, card.url, card.title, card.coverUrl.orEmpty())
                        }
                    }
                }
            }
        }
    }

    // Fetch the filter list once per extension. For Aniyomi this is the
    // adapted manga-shape list; the edited instance held here is what
    // getCatalog syncs back into the native AnimeFilterList, so it must not
    // be re-fetched between editing in the sheet and searching.
    LaunchedEffect(extension?.id) {
        val ext = extension ?: return@LaunchedEffect
        if (ext.engine == ExtensionEngine.CLOUDSTREAM) {
            mihonFilters = FilterList()
            cloudStreamSections = viewModel.repository.getCloudStreamSections(ext)
        } else {
            // Mihon, LNReader, Tsundoku and Aniyomi (via the adapter).
            mihonFilters = viewModel.repository.getMihonFilterList(ext)
            cloudStreamSections = emptyList()
        }
    }

    LaunchedEffect(extension?.id, activeFilterMode, submittedQuery, selectedSectionIndex, activeFilterNonce, reloadNonce) {
        val ext = extension
        if (ext == null) {
            cards = emptyList()
            loadError = "Extension is not installed."
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        loadError = null
        currentPage = 1
        canLoadMore = true
        val res = viewModel.repository.getCatalog(
            extension = ext,
            filter = activeFilterMode,
            query = submittedQuery,
            mihonFilters = mihonFilters.takeIf { activeFilterNonce > 0 },
            cloudStreamSectionIndex = selectedSectionIndex,
            page = 1,
        )
        res.onSuccess { list ->
            cards = list
            canLoadMore = list.isNotEmpty()
        }.onFailure { err ->
            cards = emptyList()
            canLoadMore = false
            loadError = friendlyExtensionError(err, "load the ${ext.name} catalog")
        }
        isLoading = false
    }

    val displayedCards = remember(cards, sortOption, isAscending) {
        val sorted = when (sortOption) {
            ExtensionBrowseSortOption.TITLE -> {
                if (isAscending) cards.sortedBy { it.title.lowercase() }
                else cards.sortedByDescending { it.title.lowercase() }
            }
            ExtensionBrowseSortOption.POPULAR,
            ExtensionBrowseSortOption.LATEST -> if (isAscending) cards.reversed() else cards
        }
        sorted
    }

    val modifiedFilterCount = remember(mihonFilters, activeFilterNonce, selectedSectionIndex) {
        var count = 0
        if (selectedSectionIndex != null) count++
        if (activeFilterNonce > 0) {
            fun countNode(f: Filter<*>): Int = when (f) {
                is Filter.CheckBox -> if (f.state) 1 else 0
                is Filter.TriState -> if (f.state != Filter.TriState.STATE_IGNORE) 1 else 0
                is Filter.Select<*> -> if (f.state != 0) 1 else 0
                is Filter.Text -> if (f.state.isNotBlank()) 1 else 0
                is Filter.Group<*> -> f.state.sumOf { child -> (child as? Filter<*>)?.let { countNode(it) } ?: 0 }
                else -> 0
            }
            count += mihonFilters.sumOf { countNode(it) }
        }
        count
    }

    val isNonDefaultSort = sortOption != ExtensionBrowseSortOption.POPULAR || isAscending

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 8.dp),
            ) {
                // Native AniSync Stadium Search Bar + Sort (legacy overflow dropdown removed; uses bottom dock)
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(54.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBackClick) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (queryText.isEmpty()) {
                                Text(
                                    text = "Search $activeExtensionName...",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = queryText,
                                onValueChange = { queryText = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        submittedQuery = queryText.trim()
                                        keyboardController?.hide()
                                    }
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (queryText.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    queryText = ""
                                    submittedQuery = ""
                                }
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Clear")
                            }
                        } else {
                            IconButton(onClick = { reloadNonce++ }) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh",
                                )
                            }
                            SortActionButton(
                                label = "Sort",
                                isAscending = isAscending,
                                highlighted = isNonDefaultSort,
                                onClick = { showSortSheet = true },
                            )
                        }
                    }
                }

                // Native horizontal FilterChip strip (Popular / Latest + Extension Filters / CloudStream sections)
                val showFiltersChip = extension != null &&
                    ((extension.engine != ExtensionEngine.CLOUDSTREAM && mihonFilters.isNotEmpty()) ||
                        (extension.engine == ExtensionEngine.CLOUDSTREAM && cloudStreamSections.isNotEmpty()))

                if (showFiltersChip || cloudStreamSections.isNotEmpty() || sortOption == ExtensionBrowseSortOption.TITLE) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showFiltersChip) {
                            FilterChip(
                                selected = modifiedFilterCount > 0,
                                onClick = { showFilterSheet = true },
                                leadingIcon = {
                                    BadgedBox(
                                        badge = {
                                            if (modifiedFilterCount > 0) {
                                                Badge { Text(modifiedFilterCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.FilterList,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                },
                                label = { Text("Filters") },
                            )
                        }
                        if (cloudStreamSections.size > 1) {
                            FilterChip(
                                selected = selectedSectionIndex == null && sortOption == ExtensionBrowseSortOption.POPULAR,
                                onClick = {
                                    selectedSectionIndex = null
                                    sortOption = ExtensionBrowseSortOption.POPULAR
                                    reloadNonce++
                                },
                                label = { Text("All") },
                            )
                            cloudStreamSections.forEachIndexed { idx, name ->
                                FilterChip(
                                    selected = selectedSectionIndex == idx,
                                    onClick = {
                                        selectedSectionIndex = idx
                                        reloadNonce++
                                    },
                                    label = { Text(name) },
                                )
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.height(6.dp))
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                extension?.isNsfw == true && !showNsfw -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "18+ Extension Hidden",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Enable \"Show adult content (18+)\" in Tracking Settings to browse this source.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Loading from $activeExtensionName…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                loadError != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Could not load catalog",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = loadError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(onClick = { reloadNonce++ }) {
                                Text("Retry")
                            }
                        }
                    }
                }

                displayedCards.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "No entries found",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            OutlinedButton(
                                onClick = {
                                    queryText = ""
                                    submittedQuery = ""
                                    selectedSectionIndex = null
                                    extension?.let { mihonFilters = viewModel.repository.getMihonFilterList(it) }
                                    activeFilterNonce++
                                }
                            ) {
                                Text("Reset filters")
                            }
                        }
                    }
                }

                isGridView -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridColumns),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(displayedCards, key = { "${it.id}_${it.url}" }) { card ->
                            ExtensionPosterCard(
                                card = card,
                                extensionId = activeExtensionId,
                                onClick = { handleCardTap(card) },
                            )
                        }
                        if (canLoadMore && extension != null) {
                            item(key = "load_more_grid", span = { GridItemSpan(maxLineSpan) }) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    OutlinedButton(
                                        enabled = !isLoadingMore,
                                        onClick = {
                                            val ext = extension ?: return@OutlinedButton
                                            scope.launch {
                                                isLoadingMore = true
                                                val nextPage = currentPage + 1
                                                viewModel.repository.getCatalog(
                                                    extension = ext,
                                                    filter = activeFilterMode,
                                                    query = submittedQuery,
                                                    mihonFilters = mihonFilters.takeIf { activeFilterNonce > 0 },
                                                    cloudStreamSectionIndex = selectedSectionIndex,
                                                    page = nextPage,
                                                ).onSuccess { more ->
                                                    if (more.isEmpty()) {
                                                        canLoadMore = false
                                                    } else {
                                                        currentPage = nextPage
                                                        cards = (cards + more).distinctBy { it.url }
                                                    }
                                                }
                                                isLoadingMore = false
                                            }
                                        },
                                    ) {
                                        Text(if (isLoadingMore) "Loading…" else "Load more")
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(displayedCards, key = { "list_${it.id}_${it.url}" }) { card ->
                            ExtensionListRowCard(
                                card = card,
                                extensionId = activeExtensionId,
                                onClick = { handleCardTap(card) },
                            )
                        }
                    }
                }
            }

            // AnymeX Floating Bottom Bar ([Extension | Grid | Menu]) styled in AniSync Material Design 3
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    tonalElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .clickable { showExtensionSwitcher = true },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Extension,
                            contentDescription = "Switch extension",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    tonalElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .clickable {
                            when {
                                !isGridView -> {
                                    isGridView = true
                                    gridColumns = 3
                                }
                                gridColumns == 2 -> gridColumns = 3
                                gridColumns == 3 -> gridColumns = 4
                                else -> isGridView = false
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isGridView) Icons.Outlined.GridView else Icons.Outlined.ViewAgenda,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isGridView) "Grid" else "List",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
                    modifier = Modifier
                        .size(width = 64.dp, height = 50.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { showDockMenu = true },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = "Catalog options",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
            }

            if (resolvingCard != null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp,
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text("Matching on AniList…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }

    if (showSortSheet) {
        SortSheet(
            columns = ExtensionBrowseSortOption.entries,
            label = { it.label },
            selected = sortOption,
            isAscending = isAscending,
            hasDirection = true,
            onColumnPick = { picked ->
                sortOption = picked
                showSortSheet = false
            },
            onDirectionChange = { asc -> isAscending = asc },
            onReset = {
                sortOption = ExtensionBrowseSortOption.POPULAR
                isAscending = false
            },
            resetEnabled = isNonDefaultSort,
            onDismiss = { showSortSheet = false },
        )
    }

    if (showFilterSheet && extension != null) {
        ExtensionFilterSheet(
            isCloudStream = extension.engine == ExtensionEngine.CLOUDSTREAM,
            cloudStreamSections = cloudStreamSections,
            selectedCloudStreamSection = selectedSectionIndex,
            mihonFilterList = mihonFilters,
            onDismiss = { showFilterSheet = false },
            onApplyCloudStreamSection = { sec ->
                selectedSectionIndex = sec
                showFilterSheet = false
                reloadNonce++
            },
            onApplyMihonFilters = { updated ->
                mihonFilters = updated
                activeFilterNonce++
                showFilterSheet = false
            },
            onResetFilters = {
                selectedSectionIndex = null
                mihonFilters = viewModel.repository.getMihonFilterList(extension)
                activeFilterNonce = 0
                reloadNonce++
            },
        )
    }

    if (pendingPickCard != null && candidateMatches.isNotEmpty() && extension != null) {
        val card = pendingPickCard!!
        AlertDialog(
            onDismissRequest = {
                pendingPickCard = null
                candidateMatches = emptyList()
            },
            title = { Text("Select Matching Title") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(candidateMatches, key = { it.mediaId }) { candidate ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    viewModel.repository.rememberShowUrl(
                                        extension.id,
                                        candidate.mediaId,
                                        card.url,
                                        card.title,
                                    )
                                    pendingPickCard = null
                                    candidateMatches = emptyList()
                                    onMediaClick(candidate.mediaId)
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AsyncImage(
                                    model = candidate.coverUrl,
                                    contentDescription = candidate.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = 44.dp, height = 62.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = candidate.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    candidate.format?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingPickCard = null
                        candidateMatches = emptyList()
                        onOpenFallbackDetails(
                            extension.id,
                            extension.name,
                            activeIsAnime,
                            card.url,
                            card.title,
                            card.coverUrl.orEmpty(),
                        )
                    }
                ) {
                    Text("Open Direct Source")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingPickCard = null
                        candidateMatches = emptyList()
                    }
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showExtensionSwitcher) {
        val targetType = extension?.type
            ?: if (isAnime) com.anisync.android.extension.ExtensionType.ANIME
            else com.anisync.android.extension.ExtensionType.MANGA
        val peers = remember(allExtensions, targetType, showNsfw) {
            allExtensions.filter {
                it.type == targetType &&
                    it.status != ExtensionStatus.AVAILABLE &&
                    (showNsfw || !it.isNsfw)
            }.sortedWith(compareByDescending<com.anisync.android.extension.ExtensionItem> { it.recommended }.thenBy { it.name })
        }
        ModalBottomSheet(
            onDismissRequest = { showExtensionSwitcher = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Switch Extension",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                peers.forEach { peer ->
                    val selected = peer.id == activeExtensionId
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                activeExtensionId = peer.id
                                selectedSectionIndex = null
                                activeFilterNonce = 0
                                queryText = ""
                                submittedQuery = ""
                                showExtensionSwitcher = false
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Extension,
                                contentDescription = null,
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = peer.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${peer.engine.displayName} · ${peer.language.uppercase()} · v${peer.version}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Active",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showDockMenu && extension != null) {
        ModalBottomSheet(
            onDismissRequest = { showDockMenu = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = activeExtensionName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${extension.engine.displayName} · Grid layout & source actions",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 4).forEach { cols ->
                        FilterChip(
                            selected = isGridView && gridColumns == cols,
                            onClick = {
                                isGridView = true
                                gridColumns = cols
                                showDockMenu = false
                            },
                            label = { Text("$cols Cols") },
                        )
                    }
                    FilterChip(
                        selected = !isGridView,
                        onClick = {
                            isGridView = false
                            showDockMenu = false
                        },
                        label = { Text("List") },
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                val hasExtensionFilters =
                    (extension.engine != ExtensionEngine.CLOUDSTREAM && mihonFilters.isNotEmpty()) ||
                        (extension.engine == ExtensionEngine.CLOUDSTREAM && cloudStreamSections.isNotEmpty())
                if (hasExtensionFilters) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                showDockMenu = false
                                showFilterSheet = true
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Default.FilterList, contentDescription = null)
                            Text("Extension Filters", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            showDockMenu = false
                            showSortSheet = true
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Default.SwapVert, contentDescription = null)
                        Text("Sort (${sortOption.label})", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            showDockMenu = false
                            reloadNonce++
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Text("Refresh Catalog", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                val baseUrl = viewModel.repository.getSourceBaseUrl(extension)
                if (!baseUrl.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                showDockMenu = false
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(baseUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }.onFailure {
                                    Toast.makeText(context, "Could not open URL", Toast.LENGTH_SHORT).show()
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                            Text("Open in Browser", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun ExtensionPosterCard(
    card: ExtensionCatalogCard,
    extensionId: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            ExtensionCoverPlaceholder(title = card.title, large = true)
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
    }
}

@Composable
private fun ExtensionListRowCard(
    card: ExtensionCatalogCard,
    extensionId: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 80.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                ExtensionCoverPlaceholder(title = card.title, large = false)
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (card.subtitle.isNotBlank()) {
                    Text(
                        text = card.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Tonal initial-letter placeholder drawn *behind* the cover image: a loaded poster
 * covers it, while a missing/failed poster shows the title initial instead of a
 * generic puzzle-piece icon.
 */
@Composable
private fun ExtensionCoverPlaceholder(title: String, large: Boolean) {
    val initial = title.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = if (large) MaterialTheme.typography.displayMedium
            else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
        )
    }
}
