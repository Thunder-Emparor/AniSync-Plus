package com.anisync.android.presentation.extensions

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.anisync.android.extension.ExtensionCatalogCard
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionFilterMode
import com.anisync.android.extension.ExtensionIconRequest
import com.anisync.android.extension.ExtensionImageRequest
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionStatus
import com.anisync.android.extension.ExtensionTitleCandidate
import com.anisync.android.extension.ExtensionType
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.launch

/**
 * Full-page extension Explore view matching AnymeX UI (Screenshot 1) wired directly
 * to Yugen's Mihon / CloudStream engines & ExtensionImageFetcher cover loader.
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
    val showNsfw by viewModel.repository.showNsfwExtensions.collectAsState()
    var activeExtId by rememberSaveable(extensionId) { mutableStateOf(extensionId) }

    val installedPeers = remember(allExtensions, isAnime, showNsfw) {
        val targetType = if (isAnime) ExtensionType.ANIME else ExtensionType.MANGA
        allExtensions
            .filter {
                it.type == targetType &&
                    it.status != ExtensionStatus.AVAILABLE &&
                    (showNsfw || !it.isNsfw || it.id == activeExtId)
            }
            .sortedWith(compareByDescending<ExtensionItem> { it.recommended }.thenBy { it.name })
    }

    val extension = remember(allExtensions, installedPeers, activeExtId, extensionName, isAnime) {
        allExtensions.find { it.id == activeExtId }
            ?: installedPeers.firstOrNull { it.id == activeExtId }
            ?: ExtensionItem(
                id = activeExtId,
                name = extensionName,
                type = if (isAnime) ExtensionType.ANIME else ExtensionType.MANGA,
                engine = if (isAnime) ExtensionEngine.CLOUDSTREAM else ExtensionEngine.MIHON,
                language = "EN",
                version = "v1"
            )
    }

    var filterMode by rememberSaveable(activeExtId) { mutableStateOf(ExtensionFilterMode.POPULAR) }
    var searchQuery by rememberSaveable(activeExtId) { mutableStateOf("") }
    var gridColumns by rememberSaveable { mutableIntStateOf(3) }
    var sortAlphabetical by rememberSaveable { mutableStateOf(false) }
    var showLayoutMenu by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showSwitchExtensionSheet by remember { mutableStateOf(false) }

    var mihonFilters by remember(extension.id) { mutableStateOf(FilterList()) }
    var activeMihonFilters by remember(extension.id) { mutableStateOf<FilterList?>(null) }
    var cloudStreamSections by remember(extension.id) { mutableStateOf<List<String>>(emptyList()) }
    var selectedSectionIndex by remember(extension.id) { mutableStateOf<Int?>(null) }

    var isLoading by remember { mutableStateOf(false) }
    var isResolvingCard by remember { mutableStateOf(false) }
    var pendingCard by remember { mutableStateOf<ExtensionCatalogCard?>(null) }
    var candidateMatches by remember { mutableStateOf<List<ExtensionTitleCandidate>>(emptyList()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var cards by remember(extension.id) { mutableStateOf<List<ExtensionCatalogCard>>(emptyList()) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val displayedCards = remember(cards, sortAlphabetical) {
        if (sortAlphabetical) cards.sortedBy { it.title.lowercase() } else cards
    }

    fun loadCatalog() {
        val handler = CoroutineExceptionHandler { _, t ->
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

    if (showSwitchExtensionSheet) {
        ModalBottomSheet(onDismissRequest = { showSwitchExtensionSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isAnime) "CloudStream" else "Mihon",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(installedPeers, key = { it.id }) { peer ->
                        val selected = peer.id == extension.id
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    activeExtId = peer.id
                                    showSwitchExtensionSheet = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Extension, contentDescription = null, modifier = Modifier.size(18.dp))
                                        AsyncImage(
                                            model = ExtensionIconRequest(peer.id, peer.iconUrl),
                                            contentDescription = peer.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(peer.name, fontWeight = FontWeight.Bold)
                                    Text("${peer.engine.displayName} · ${peer.language}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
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
                                viewModel.repository.rememberShowUrl(extension.id, candidate.mediaId, targetCard.url, targetCard.title)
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
        containerColor = MaterialTheme.colorScheme.background
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f),
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                // AnymeX Top Search Row: Back circle + pill search field
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onBackClick)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search ${extension.name}...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { loadCatalog() }),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        searchQuery = ""
                                        loadCatalog()
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                // Filter Chip Row: Popular | Latest | Filter | More
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BrowseTopPill(
                        label = "Popular",
                        selected = filterMode == ExtensionFilterMode.POPULAR && activeMihonFilters == null && selectedSectionIndex == null,
                        onClick = {
                            activeMihonFilters = null
                            selectedSectionIndex = null
                            filterMode = ExtensionFilterMode.POPULAR
                        }
                    )
                    BrowseTopPill(
                        label = "Latest",
                        selected = filterMode == ExtensionFilterMode.LATEST && activeMihonFilters == null && selectedSectionIndex == null,
                        onClick = {
                            activeMihonFilters = null
                            selectedSectionIndex = null
                            filterMode = ExtensionFilterMode.LATEST
                        }
                    )
                    BrowseTopPill(
                        label = "Filter",
                        leadingIcon = Icons.Default.Tune,
                        selected = filterMode == ExtensionFilterMode.CUSTOM || activeMihonFilters != null || selectedSectionIndex != null,
                        onClick = { showFilterSheet = true }
                    )
                    Box {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { showLayoutMenu = true }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Options", modifier = Modifier.size(18.dp))
                            }
                        }
                        DropdownMenu(
                            expanded = showLayoutMenu,
                            onDismissRequest = { showLayoutMenu = false }
                        ) {
                            listOf(3 to "3 Columns (Grid)", 2 to "2 Columns (Wide)", 1 to "1 Column (List)").forEach { (cols, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    trailingIcon = if (gridColumns == cols) { { Icon(Icons.Default.Check, null) } } else null,
                                    onClick = {
                                        gridColumns = cols
                                        showLayoutMenu = false
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Refresh catalog") },
                                onClick = {
                                    showLayoutMenu = false
                                    loadCatalog()
                                }
                            )
                        }
                    }
                }

                // "Explore" header + results count pill + sort pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Explore",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))
                    ) {
                        Text(
                            text = "${displayedCards.size} results",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp)
                ) {
                    BrowseTopPill(
                        label = if (sortAlphabetical) "A–Z" else "Relevance",
                        leadingIcon = Icons.Default.SwapVert,
                        selected = sortAlphabetical,
                        onClick = { sortAlphabetical = !sortAlphabetical }
                    )
                }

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
                    displayedCards.isEmpty() -> {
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
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(displayedCards, key = { it.id }) { card ->
                                val onCardTap: () -> Unit = {
                                    val directId = card.anilistMediaId
                                    if (directId != null) {
                                        viewModel.repository.rememberShowUrl(extension.id, directId, card.url, card.title)
                                        onMediaClick(directId)
                                    } else {
                                        scope.launch {
                                            isResolvingCard = true
                                            when (val res = viewModel.resolveAniListMatch(card.title, isAnime)) {
                                                is com.anisync.android.extension.ExtensionMatchResolution.ExactOrHigh -> {
                                                    viewModel.repository.rememberShowUrl(extension.id, res.mediaId, card.url, card.title)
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

                                if (gridColumns == 1) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable(enabled = !isResolvingCard, onClick = onCardTap)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                modifier = Modifier
                                                    .width(64.dp)
                                                    .height(92.dp)
                                            ) {
                                                if (!card.coverUrl.isNullOrBlank()) {
                                                    AsyncImage(
                                                        model = ExtensionImageRequest(card.coverUrl, extension.id),
                                                        contentDescription = card.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                }
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = card.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = card.subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable(enabled = !isResolvingCard, onClick = onCardTap),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(0.68f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                        ) {
                                            if (!card.coverUrl.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = ExtensionImageRequest(card.coverUrl, extension.id),
                                                    contentDescription = card.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                            Surface(
                                                shape = CircleShape,
                                                color = Color.Black.copy(alpha = 0.65f),
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(6.dp)
                                                    .size(28.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = if (isAnime) Icons.Default.PlayArrow else Icons.AutoMirrored.Filled.MenuBook,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = card.title,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Floating bottom bar matching AnymeX Explore (Extension icon | Grid pill | Filter)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .clickable { showSwitchExtensionSheet = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Extension,
                            contentDescription = "Switch extension",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                    shadowElevation = 10.dp,
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            gridColumns = when (gridColumns) {
                                3 -> 2
                                2 -> 1
                                else -> 3
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (gridColumns == 1) Icons.Default.ViewList else Icons.Default.GridView,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (gridColumns == 1) "List" else "Grid ($gridColumns)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                    shadowElevation = 8.dp,
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)),
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .clickable { showFilterSheet = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.FilterList,
                            contentDescription = "Filters",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseTopPill(
    label: String,
    selected: Boolean,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
        border = BorderStroke(
            width = 0.8.dp,
            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
        ),
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
