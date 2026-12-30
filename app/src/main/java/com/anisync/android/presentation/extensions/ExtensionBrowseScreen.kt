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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.anisync.android.extension.ExtensionCatalogCard
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionFilterMode
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionType
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.launch

/**
 * Full-page extension browse view wired to real Mihon / CloudStream engines.
 * - Supports dynamic Filter Bottom Sheet (Mihon FilterList & CloudStream MainPageData sections).
 * - Resolves tapped extension cards directly to AniList IDs for the AnymeX-style Details screen.
 * - Logs and displays visible debug/error states (never fails silently).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionBrowseScreen(
    extensionId: String,
    extensionName: String,
    isAnime: Boolean,
    onBackClick: () -> Unit,
    onMediaClick: (anilistMediaId: Int) -> Unit,
    onOpenFallbackDetails: (extensionId: String, extensionName: String, isAnime: Boolean, itemUrl: String, title: String, coverUrl: String) -> Unit = { _, _, _, _, _, _ -> },
    modifier: Modifier = Modifier,
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val allExtensions by viewModel.repository.extensions.collectAsState()
    val extension = remember(allExtensions, extensionId, extensionName, isAnime) {
        allExtensions.find { it.id == extensionId } ?: ExtensionItem(
            id = extensionId,
            name = extensionName,
            type = if (isAnime) ExtensionType.ANIME else ExtensionType.MANGA,
            engine = if (isAnime) ExtensionEngine.CLOUDSTREAM else ExtensionEngine.MIHON,
            language = "EN",
            version = "v1"
        )
    }

    var filterMode by remember { mutableStateOf(ExtensionFilterMode.POPULAR) }
    var searchQuery by remember { mutableStateOf("") }
    var gridColumns by remember { mutableIntStateOf(2) }
    var showLayoutMenu by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }

    var mihonFilters by remember(extension.id) { mutableStateOf(FilterList()) }
    var activeMihonFilters by remember(extension.id) { mutableStateOf<FilterList?>(null) }
    var cloudStreamSections by remember(extension.id) { mutableStateOf<List<String>>(emptyList()) }
    var selectedSectionIndex by remember(extension.id) { mutableStateOf<Int?>(null) }

    var isLoading by remember { mutableStateOf(false) }
    var isResolvingCard by remember { mutableStateOf(false) }
    var pendingCard by remember { mutableStateOf<ExtensionCatalogCard?>(null) }
    var candidateMatches by remember { mutableStateOf<List<com.anisync.android.extension.ExtensionTitleCandidate>>(emptyList()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var cards by remember { mutableStateOf<List<ExtensionCatalogCard>>(emptyList()) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun loadCatalog() {
        val handler = kotlinx.coroutines.CoroutineExceptionHandler { _, t ->
            cards = emptyList()
            errorMessage = "${t.javaClass.simpleName}: ${t.message ?: "Failed to load ${extension.name}"}"
            isLoading = false
        }
        scope.launch(handler) {
            isLoading = true
            errorMessage = null
            if (extension.engine == ExtensionEngine.MIHON && mihonFilters.isEmpty()) {
                mihonFilters = viewModel.repository.getMihonFilterList(extension)
            } else if (extension.engine == ExtensionEngine.CLOUDSTREAM && cloudStreamSections.isEmpty()) {
                cloudStreamSections = viewModel.repository.getCloudStreamSections(extension)
            }
            viewModel.repository.getCatalog(
                extension = extension,
                filter = filterMode,
                query = searchQuery,
                mihonFilters = activeMihonFilters,
                cloudStreamSectionIndex = selectedSectionIndex
            ).onSuccess { list ->
                cards = list
            }.onFailure { err ->
                cards = emptyList()
                errorMessage = "${err.javaClass.simpleName}: ${err.message ?: "Failed to load ${extension.name}"}"
            }
            isLoading = false
        }
    }

    LaunchedEffect(extension.id, filterMode, selectedSectionIndex) {
        loadCatalog()
    }

    if (showFilterSheet) {
        ExtensionFilterSheet(
            isCloudStream = extension.engine == ExtensionEngine.CLOUDSTREAM,
            cloudStreamSections = cloudStreamSections,
            selectedCloudStreamSection = selectedSectionIndex,
            mihonFilterList = mihonFilters,
            onDismiss = { showFilterSheet = false },
            onApplyCloudStreamSection = { idx ->
                selectedSectionIndex = idx
                loadCatalog()
            },
            onApplyMihonFilters = { filters ->
                activeMihonFilters = filters
                filterMode = ExtensionFilterMode.CUSTOM
                loadCatalog()
            },
            onResetFilters = {
                activeMihonFilters = null
                selectedSectionIndex = null
                mihonFilters = viewModel.repository.getMihonFilterList(extension)
            }
        )
    }

    if (pendingCard != null && candidateMatches.isNotEmpty()) {
        val card = pendingCard!!
        ModalBottomSheet(onDismissRequest = {
            pendingCard = null
            candidateMatches = emptyList()
        }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Select AniList Match",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Partial matches for \"${card.title}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                candidateMatches.take(5).forEach { candidate ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                val targetCard = card
                                pendingCard = null
                                candidateMatches = emptyList()
                                viewModel.repository.rememberShowUrl(extension.id, candidate.mediaId, targetCard.url)
                                viewModel.repository.cacheAniListMatch(
                                    targetCard.title,
                                    isAnime,
                                    com.anisync.android.extension.ExtensionMatchResolution.ExactOrHigh(candidate.mediaId)
                                )
                                onMediaClick(candidate.mediaId)
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(62.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            ) {
                                if (!candidate.coverUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = candidate.coverUrl,
                                        contentDescription = candidate.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = candidate.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!candidate.secondaryTitle.isNullOrBlank()) {
                                    Text(
                                        text = candidate.secondaryTitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${(candidate.matchScore * 100).toInt()}% match" +
                                        (candidate.format?.let { " · $it" } ?: ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
                HorizontalDivider()
                OutlinedButton(
                    onClick = {
                        val targetCard = card
                        pendingCard = null
                        candidateMatches = emptyList()
                        onOpenFallbackDetails(
                            extension.id,
                            extension.name,
                            isAnime,
                            targetCard.url,
                            targetCard.title,
                            targetCard.coverUrl.orEmpty()
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open directly from ${extension.name}")
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = extension.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${extension.engine.displayName} · $gridColumns-col grid",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showFilterSheet = true }) {
                        Icon(Icons.Default.FilterList, contentDescription = "Extension Filters")
                    }
                    IconButton(onClick = { loadCatalog() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    Box {
                        IconButton(onClick = { showLayoutMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Grid layout options")
                        }
                        DropdownMenu(
                            expanded = showLayoutMenu,
                            onDismissRequest = { showLayoutMenu = false }
                        ) {
                            listOf(1 to "1 Column (Compact)", 2 to "2 Columns (Grid)", 3 to "3 Columns (Dense)").forEach { (cols, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    trailingIcon = if (gridColumns == cols) {
                                        { Icon(Icons.Default.Check, contentDescription = null) }
                                    } else null,
                                    onClick = {
                                        gridColumns = cols
                                        showLayoutMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = filterMode == ExtensionFilterMode.POPULAR,
                    onClick = {
                        activeMihonFilters = null
                        filterMode = ExtensionFilterMode.POPULAR
                    },
                    label = { Text("Popular") }
                )
                FilterChip(
                    selected = filterMode == ExtensionFilterMode.LATEST,
                    onClick = {
                        activeMihonFilters = null
                        filterMode = ExtensionFilterMode.LATEST
                    },
                    label = { Text("Latest") }
                )
                FilterChip(
                    selected = filterMode == ExtensionFilterMode.CUSTOM || activeMihonFilters != null || selectedSectionIndex != null,
                    onClick = { showFilterSheet = true },
                    label = { Text("Filters") }
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search ${extension.name}…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { loadCatalog() }) {
                            Icon(Icons.Default.Search, contentDescription = "Run search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )

            if (isResolvingCard) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            when {
                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center
                            )
                            Button(onClick = { loadCatalog() }) {
                                Text("Retry")
                            }
                        }
                    }
                }
                cards.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No results returned by ${extension.name}.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridColumns),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(cards, key = { it.id }) { card ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable(enabled = !isResolvingCard) {
                                        val directId = card.anilistMediaId
                                        if (directId != null) {
                                            viewModel.repository.rememberShowUrl(extension.id, directId, card.url)
                                            onMediaClick(directId)
                                        } else {
                                            scope.launch {
                                                isResolvingCard = true
                                                when (val res = viewModel.resolveAniListMatch(card.title, isAnime)) {
                                                    is com.anisync.android.extension.ExtensionMatchResolution.ExactOrHigh -> {
                                                        viewModel.repository.rememberShowUrl(extension.id, res.mediaId, card.url)
                                                        isResolvingCard = false
                                                        onMediaClick(res.mediaId)
                                                    }
                                                    is com.anisync.android.extension.ExtensionMatchResolution.Ambiguous -> {
                                                        isResolvingCard = false
                                                        pendingCard = card
                                                        candidateMatches = res.candidates
                                                    }
                                                    com.anisync.android.extension.ExtensionMatchResolution.NoMatch -> {
                                                        isResolvingCard = false
                                                        onOpenFallbackDetails(
                                                            extension.id,
                                                            extension.name,
                                                            isAnime,
                                                            card.url,
                                                            card.title,
                                                            card.coverUrl.orEmpty()
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                            ) {
                                Column {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(if (gridColumns == 3) 115.dp else 156.dp)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    ) {
                                        if (!card.coverUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = card.coverUrl,
                                                contentDescription = card.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = card.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (card.subtitle.isNotBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = card.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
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
}
