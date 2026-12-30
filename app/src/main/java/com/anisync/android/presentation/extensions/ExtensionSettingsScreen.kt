package com.anisync.android.presentation.extensions

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import coil3.compose.AsyncImage
import com.anisync.android.domain.getOrNull
import com.anisync.android.extension.AppModeSync
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionIconRequest
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionPreferenceItem
import com.anisync.android.extension.ExtensionRepo
import com.anisync.android.extension.ExtensionRepository
import com.anisync.android.extension.ExtensionStatus
import com.anisync.android.extension.ExtensionType
import com.anisync.android.type.MediaType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ExtensionSettingsViewModel @Inject constructor(
    val repository: ExtensionRepository,
    private val libraryRepository: com.anisync.android.domain.LibraryRepository,
    private val searchRepository: com.anisync.android.domain.SearchRepository
) : ViewModel() {
    suspend fun syncProgressLocal(mediaId: Int, progress: Int) {
        libraryRepository.updateProgressLocal(mediaId, progress)
    }

    /**
     * Resolves an extension card title to AniList using progressive keyword/variant fallback
     * (Yugen TitleMatcher + AnymeX SourceMapper scoring) with match caching.
     */
    suspend fun resolveAniListMatch(
        title: String,
        isAnime: Boolean
    ): com.anisync.android.extension.ExtensionMatchResolution {
        if (com.anisync.android.extension.TitleFuzzyMatcher.isInvalidTitle(title)) {
            return com.anisync.android.extension.ExtensionMatchResolution.NoMatch
        }
        repository.getCachedAniListMatch(title, isAnime)?.let { return it }

        val type = if (isAnime) MediaType.ANIME else MediaType.MANGA
        val queries = com.anisync.android.extension.TitleFuzzyMatcher.searchVariants(title).take(4)
        val scoredCandidates = linkedMapOf<Int, com.anisync.android.extension.ExtensionTitleCandidate>()

        for (query in queries) {
            val entries = searchRepository.searchMedia(query = query, type = type, perPage = 10)
                .getOrNull()
                ?.entries
                .orEmpty()
            for (entry in entries) {
                val names = com.anisync.android.extension.TitleFuzzyMatcher.allNamesOf(entry)
                val score = com.anisync.android.extension.TitleFuzzyMatcher.bestScore(listOf(title), names)
                val existing = scoredCandidates[entry.mediaId]
                if (existing == null || score > existing.matchScore) {
                    val secondary = listOfNotNull(entry.titleEnglish, entry.titleRomaji)
                        .firstOrNull { !it.equals(entry.titleUserPreferred, ignoreCase = true) }
                    scoredCandidates[entry.mediaId] = com.anisync.android.extension.ExtensionTitleCandidate(
                        mediaId = entry.mediaId,
                        title = entry.titleUserPreferred,
                        secondaryTitle = secondary,
                        coverUrl = entry.coverUrl,
                        format = entry.format?.name,
                        matchScore = score
                    )
                }
            }
            val currentBest = scoredCandidates.values.maxByOrNull { it.matchScore }
            if (currentBest != null && currentBest.matchScore >= 0.85f) break
        }

        val ranked = scoredCandidates.values
            .sortedByDescending { it.matchScore }
            .take(8)
        val top = ranked.firstOrNull()
        val runnerUp = ranked.getOrNull(1)

        val resolution = when {
            top == null -> com.anisync.android.extension.ExtensionMatchResolution.NoMatch
            top.matchScore >= 0.82f -> com.anisync.android.extension.ExtensionMatchResolution.ExactOrHigh(top.mediaId)
            top.matchScore >= 0.70f && (runnerUp == null || top.matchScore - runnerUp.matchScore >= 0.12f) ->
                com.anisync.android.extension.ExtensionMatchResolution.ExactOrHigh(top.mediaId)
            ranked.any { it.matchScore >= 0.30f } ->
                com.anisync.android.extension.ExtensionMatchResolution.Ambiguous(ranked.filter { it.matchScore >= 0.25f })
            else -> com.anisync.android.extension.ExtensionMatchResolution.Ambiguous(ranked)
        }
        if (resolution is com.anisync.android.extension.ExtensionMatchResolution.ExactOrHigh) {
            repository.cacheAniListMatch(title, isAnime, resolution)
        }
        return resolution
    }
}

/**
 * AnymeX-style Extension Settings & Repository Manager backed by CloudStream / Mihon.
 * - Strict CloudStream / Mihon provider naming
 * - Silent Sandbox Mode enabled automatically in background (no manual switch)
 * - Clean Installed / Available tabs with AnymeX update prompts directly inside Installed
 * - Real extension icons, metadata badges, and per-extension settings buttons
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionSettingsScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val repository = viewModel.repository
    val extensions by repository.extensions.collectAsState()
    val repos by repository.repos.collectAsState()
    val showNsfw by repository.showNsfwExtensions.collectAsState()
    val activeMediaType by AppModeSync.activeLibraryType.collectAsState()

    var selectedType by remember(activeMediaType) {
        mutableStateOf(
            if (activeMediaType == MediaType.MANGA) ExtensionType.MANGA else ExtensionType.ANIME
        )
    }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Installed, 1 = Available
    var query by remember { mutableStateOf("") }
    var selectedLang by remember { mutableStateOf("ALL") }
    var nsfwCategoryFilter by remember(showNsfw, selectedType) { mutableIntStateOf(0) } // 0 = All, 1 = Safe, 2 = NSFW
    var showRepoDialog by remember { mutableStateOf(false) }

    var updatePromptItem by remember { mutableStateOf<ExtensionItem?>(null) }
    var uninstallPromptItem by remember { mutableStateOf<ExtensionItem?>(null) }
    var settingsTargetItem by remember { mutableStateOf<ExtensionItem?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var isSyncing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        repository.rescanInstalledPackages()
    }

    val tabLabels = listOf("Installed", "Available")
    val availableLangs = remember(extensions, selectedType, showNsfw) {
        listOf("ALL") + extensions
            .filter { it.type == selectedType && (showNsfw || !it.isNsfw) }
            .map { it.language.uppercase() }
            .distinct()
            .sorted()
    }

    val hiddenNsfwCount = remember(extensions, selectedType, selectedTab) {
        extensions.count { item ->
            val matchesTab = if (selectedTab == 0) {
                item.status != ExtensionStatus.AVAILABLE
            } else {
                item.status == ExtensionStatus.AVAILABLE
            }
            item.type == selectedType && matchesTab && item.isNsfw
        }
    }

    val filtered = remember(extensions, selectedType, selectedTab, query, selectedLang, showNsfw, nsfwCategoryFilter) {
        extensions.filter { item ->
            val matchesTab = if (selectedTab == 0) {
                item.status != ExtensionStatus.AVAILABLE
            } else {
                item.status == ExtensionStatus.AVAILABLE
            }
            val matchesNsfw = when {
                !showNsfw -> !item.isNsfw
                nsfwCategoryFilter == 1 -> !item.isNsfw
                nsfwCategoryFilter == 2 -> item.isNsfw
                else -> true
            }
            item.type == selectedType &&
                matchesTab &&
                matchesNsfw &&
                (selectedLang == "ALL" || item.language.equals(selectedLang, ignoreCase = true)) &&
                (query.isBlank() || item.name.contains(query, ignoreCase = true))
        }.sortedWith(
            compareByDescending<ExtensionItem> { it.status == ExtensionStatus.UPDATE_AVAILABLE }
                .thenByDescending { it.recommended }
                .thenBy { it.name }
        )
    }

    if (showRepoDialog) {
        AddRepositoryDialog(
            repos = repos.filter { it.type == selectedType },
            selectedType = selectedType,
            onDismiss = { showRepoDialog = false },
            onAdd = { url ->
                scope.launch {
                    isSyncing = true
                    val result = repository.addAndSyncRepository(url, selectedType)
                    isSyncing = false
                    snackbarHostState.showSnackbar(
                        result.fold(
                            onSuccess = { "Synced $it extensions from repository" },
                            onFailure = { "Repo sync failed: ${it.message}" }
                        )
                    )
                }
            },
            onRemove = { url -> repository.removeRepository(url) }
        )
    }

    updatePromptItem?.let { item ->
        AlertDialog(
            onDismissRequest = { updatePromptItem = null },
            title = { Text("Update ${item.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "A newer ${item.engine.displayName} version is available.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "${item.version} → ${item.latestVersion}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        updatePromptItem = null
                        scope.launch {
                            snackbarHostState.showSnackbar("Updating ${item.name}…")
                            repository.installOrUpdate(item)
                                .onSuccess { msg -> snackbarHostState.showSnackbar(msg) }
                                .onFailure { err -> snackbarHostState.showSnackbar("Update failed: ${err.message}") }
                        }
                    }
                ) {
                    Text("Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { updatePromptItem = null }) {
                    Text("Later")
                }
            }
        )
    }

    uninstallPromptItem?.let { item ->
        AlertDialog(
            onDismissRequest = { uninstallPromptItem = null },
            title = { Text("Uninstall ${item.name}?") },
            text = {
                Text("This will remove ${item.name} (${item.version}) from ${item.engine.displayName}.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        uninstallPromptItem = null
                        repository.uninstall(item)
                        scope.launch { snackbarHostState.showSnackbar("Uninstalled ${item.name}") }
                    }
                ) {
                    Text("Uninstall")
                }
            },
            dismissButton = {
                TextButton(onClick = { uninstallPromptItem = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    settingsTargetItem?.let { item ->
        ExtensionPreferencesSheet(
            item = item,
            repository = repository,
            onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
            onDismiss = { settingsTargetItem = null },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Extension Settings",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (selectedType == ExtensionType.ANIME) "CloudStream" else "Mihon",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            isSyncing = true
                            repository.rescanInstalledPackages()
                            var count = 0
                            var lastError: String? = null
                            repos.filter { it.type == selectedType }.forEach { repo ->
                                repository.refreshRepository(repo)
                                    .onSuccess { count += it }
                                    .onFailure { lastError = it.message }
                            }
                            isSyncing = false
                            snackbarHostState.showSnackbar(
                                if (lastError != null && count == 0) "Sync error: $lastError"
                                else "Refreshed repositories ($count items)"
                            )
                        }
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh repositories")
                    }
                    IconButton(onClick = { showRepoDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Manage repositories")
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
            if (isSyncing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // Strictly CloudStream / Mihon provider switcher + Show/Hide NSFW (18+) toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedType == ExtensionType.ANIME,
                    onClick = { selectedType = ExtensionType.ANIME; selectedLang = "ALL" },
                    label = { Text("CloudStream") }
                )
                FilterChip(
                    selected = selectedType == ExtensionType.MANGA,
                    onClick = { selectedType = ExtensionType.MANGA; selectedLang = "ALL" },
                    label = { Text("Mihon") }
                )
                Spacer(Modifier.weight(1f))
                FilterChip(
                    selected = showNsfw,
                    onClick = { repository.setShowNsfwExtensions(!showNsfw) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (showNsfw) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = if (showNsfw) "Hide NSFW" else "Show NSFW",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            if (showNsfw) "NSFW Shown"
                            else if (hiddenNsfwCount > 0) "NSFW ($hiddenNsfwCount)"
                            else "NSFW Hidden"
                        )
                    }
                )
            }

            // Installed / Available tabs (update prompts now live on Installed cards)
            TabRow(selectedTabIndex = selectedTab) {
                tabLabels.forEachIndexed { idx, label ->
                    val count = extensions.count {
                        it.type == selectedType &&
                            (showNsfw || !it.isNsfw) &&
                            if (idx == 0) it.status != ExtensionStatus.AVAILABLE
                            else it.status == ExtensionStatus.AVAILABLE
                    }
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text("$label ($count)") }
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(
                        if (selectedType == ExtensionType.ANIME) {
                            "Search CloudStream extensions…"
                        } else {
                            "Search Mihon extensions…"
                        }
                    )
                },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )

            if (showNsfw) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = nsfwCategoryFilter == 0,
                        onClick = { nsfwCategoryFilter = 0 },
                        label = { Text("All Categories") }
                    )
                    FilterChip(
                        selected = nsfwCategoryFilter == 1,
                        onClick = { nsfwCategoryFilter = 1 },
                        label = { Text("General") }
                    )
                    FilterChip(
                        selected = nsfwCategoryFilter == 2,
                        onClick = { nsfwCategoryFilter = 2 },
                        label = { Text("NSFW (18+)") }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                availableLangs.forEach { lang ->
                    FilterChip(
                        selected = selectedLang == lang,
                        onClick = { selectedLang = lang },
                        label = { Text(lang) }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (!showNsfw && hiddenNsfwCount > 0) {
                                "$hiddenNsfwCount NSFW (18+) extension(s) hidden in ${tabLabels[selectedTab]}."
                            } else {
                                "No ${if (selectedType == ExtensionType.ANIME) "CloudStream" else "Mihon"} extensions in ${tabLabels[selectedTab]}."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!showNsfw && hiddenNsfwCount > 0) {
                            OutlinedButton(onClick = { repository.setShowNsfwExtensions(true) }) {
                                Text("Show NSFW (18+)")
                            }
                        }
                    }
                }
            } else {
                val safeFiltered = filtered.filterNot { it.isNsfw }
                val nsfwFiltered = filtered.filter { it.isNsfw }
                val showGroupHeaders = showNsfw && nsfwCategoryFilter == 0 && safeFiltered.isNotEmpty() && nsfwFiltered.isNotEmpty()

                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (showGroupHeaders) {
                        item(key = "cat_general") {
                            Text(
                                text = "General (${safeFiltered.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    items(safeFiltered, key = { it.id }) { item ->
                        ExtensionListCard(
                            item = item,
                            onInstall = {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Installing ${item.name}…")
                                    repository.installOrUpdate(item)
                                        .onSuccess { msg -> snackbarHostState.showSnackbar(msg) }
                                        .onFailure { err -> snackbarHostState.showSnackbar("Failed: ${err.message}") }
                                }
                            },
                            onUpdateClick = { updatePromptItem = item },
                            onUninstallClick = { uninstallPromptItem = item },
                            onOpenSettings = {
                                if (!repository.openExtensionNativeSettings(item, context)) {
                                    settingsTargetItem = item
                                }
                            }
                        )
                    }
                    if (showGroupHeaders) {
                        item(key = "cat_nsfw") {
                            Text(
                                text = "NSFW 18+ (${nsfwFiltered.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                    items(nsfwFiltered, key = { it.id }) { item ->
                        ExtensionListCard(
                            item = item,
                            onInstall = {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Installing ${item.name}…")
                                    repository.installOrUpdate(item)
                                        .onSuccess { msg -> snackbarHostState.showSnackbar(msg) }
                                        .onFailure { err -> snackbarHostState.showSnackbar("Failed: ${err.message}") }
                                }
                            },
                            onUpdateClick = { updatePromptItem = item },
                            onUninstallClick = { uninstallPromptItem = item },
                            onOpenSettings = {
                                if (!repository.openExtensionNativeSettings(item, context)) {
                                    settingsTargetItem = item
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtensionListCard(
    item: ExtensionItem,
    onInstall: () -> Unit,
    onUpdateClick: () -> Unit,
    onUninstallClick: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val repoCreator = remember(item.repoUrl) { formatRepoCreator(item.repoUrl) }
    val hasUpdate = item.status == ExtensionStatus.UPDATE_AVAILABLE

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.size(50.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            if (item.engine == ExtensionEngine.CLOUDSTREAM) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Extension,
                        contentDescription = null,
                        tint = if (item.engine == ExtensionEngine.CLOUDSTREAM) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.55f)
                        }
                    )
                    AsyncImage(
                        model = ExtensionIconRequest(item.id, item.iconUrl),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(18.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (item.engine == ExtensionEngine.CLOUDSTREAM) "C" else "M",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    MetadataPill(
                        text = item.language,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    val versionText = if (hasUpdate) {
                        "${item.version} → ${item.latestVersion}"
                    } else {
                        item.version
                    }
                    MetadataPill(
                        text = versionText,
                        containerColor = if (hasUpdate) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        contentColor = if (hasUpdate) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (repoCreator.isNotBlank()) {
                        MetadataPill(
                            text = repoCreator,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            onClick = { clipboard.setText(AnnotatedString(item.repoUrl)) }
                        )
                    }
                    if (item.sourceCount > 1) {
                        MetadataPill(
                            text = "${item.sourceCount} srcs",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (item.isNsfw) {
                        MetadataPill(
                            text = "18+",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            if (item.status == ExtensionStatus.AVAILABLE) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onInstall)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Install",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasUpdate) {
                        Surface(
                            shape = RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp, topEnd = 6.dp, bottomEnd = 6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp, topEnd = 6.dp, bottomEnd = 6.dp))
                                .clickable(onClick = onUpdateClick)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Update extension",
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onUninstallClick)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Uninstall",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 18.dp, bottomEnd = 18.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 18.dp, bottomEnd = 18.dp))
                            .clickable(onClick = onOpenSettings)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Extension settings",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = containerColor,
        modifier = if (onClick != null) Modifier.clip(RoundedCornerShape(7.dp)).clickable(onClick = onClick) else Modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtensionPreferencesSheet(
    item: ExtensionItem,
    repository: ExtensionRepository,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var prefs by remember(item.id) { mutableStateOf<List<ExtensionPreferenceItem>?>(null) }
    var editingChoice by remember { mutableStateOf<ExtensionPreferenceItem.SingleChoice?>(null) }
    var editingMulti by remember { mutableStateOf<ExtensionPreferenceItem.MultiChoice?>(null) }
    var editingText by remember { mutableStateOf<ExtensionPreferenceItem.TextValue?>(null) }

    LaunchedEffect(item.id) {
        prefs = repository.getExtensionPreferences(item)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Extension, contentDescription = null)
                        AsyncImage(
                            model = ExtensionIconRequest(item.id, item.iconUrl),
                            contentDescription = item.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${item.name} Settings",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${item.engine.displayName} · ${item.version} · ${item.language}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (prefs == null) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (prefs!!.isEmpty()) {
                        Text(
                            text = "This ${item.engine.displayName} extension exposes no custom source preferences.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    prefs!!.forEach { pref ->
                        when (pref) {
                            is ExtensionPreferenceItem.Category -> {
                                Text(
                                    text = pref.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            is ExtensionPreferenceItem.Toggle -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(pref.title, fontWeight = FontWeight.SemiBold)
                                            if (!pref.summary.isNullOrBlank()) {
                                                Text(
                                                    pref.summary,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = pref.checked,
                                            onCheckedChange = { checked ->
                                                scope.launch {
                                                    repository.updateExtensionPreference(item, pref.key, checked)
                                                    prefs = repository.getExtensionPreferences(item)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            is ExtensionPreferenceItem.SingleChoice -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { editingChoice = pref }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                        Text(pref.title, fontWeight = FontWeight.SemiBold)
                                        val idx = pref.entryValues.indexOf(pref.selectedValue)
                                        val display = pref.entries.getOrNull(idx) ?: pref.summary ?: "Select option"
                                        Text(
                                            text = display,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            is ExtensionPreferenceItem.MultiChoice -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { editingMulti = pref }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                        Text(pref.title, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            text = "${pref.selectedValues.size} selected",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            is ExtensionPreferenceItem.TextValue -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { editingText = pref }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                        Text(pref.title, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            text = pref.value.ifBlank { pref.summary ?: "Tap to edit" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        repository.clearExtensionData(item, clearPrefs = false)
                        onMessage("Cleared cookies for ${item.name}")
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Clear Cookies")
                }
                OutlinedButton(
                    onClick = {
                        repository.clearExtensionData(item, clearPrefs = true)
                        scope.launch { prefs = repository.getExtensionPreferences(item) }
                        onMessage("Reset preferences for ${item.name}")
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Reset Prefs")
                }
            }
        }
    }

    editingChoice?.let { pref ->
        AlertDialog(
            onDismissRequest = { editingChoice = null },
            title = { Text(pref.title) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    pref.entries.forEachIndexed { idx, label ->
                        val valStr = pref.entryValues.getOrNull(idx) ?: label
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        repository.updateExtensionPreference(item, pref.key, valStr)
                                        prefs = repository.getExtensionPreferences(item)
                                        editingChoice = null
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = valStr == pref.selectedValue,
                                onClick = null
                            )
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingChoice = null }) { Text("Close") }
            }
        )
    }

    editingMulti?.let { pref ->
        var draft by remember(pref) { mutableStateOf(pref.selectedValues) }
        AlertDialog(
            onDismissRequest = { editingMulti = null },
            title = { Text(pref.title) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    pref.entries.forEachIndexed { idx, label ->
                        val valStr = pref.entryValues.getOrNull(idx) ?: label
                        val checked = valStr in draft
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    draft = if (checked) draft - valStr else draft + valStr
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.updateExtensionPreference(item, pref.key, draft)
                            prefs = repository.getExtensionPreferences(item)
                            editingMulti = null
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingMulti = null }) { Text("Cancel") }
            }
        )
    }

    editingText?.let { pref ->
        var draft by remember(pref) { mutableStateOf(pref.value) }
        AlertDialog(
            onDismissRequest = { editingText = null },
            title = { Text(pref.title) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.updateExtensionPreference(item, pref.key, draft)
                            prefs = repository.getExtensionPreferences(item)
                            editingText = null
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingText = null }) { Text("Cancel") }
            }
        )
    }
}

private fun formatRepoCreator(repoUrl: String): String {
    val clean = repoUrl.trim()
    if (clean.isBlank()) return ""
    val uri = runCatching { Uri.parse(clean) }.getOrNull() ?: return ""
    val host = uri.host?.lowercase().orEmpty()
    val segs = uri.pathSegments.orEmpty().filter { it.isNotBlank() }
    return when {
        (host == "raw.githubusercontent.com" || host == "github.com" || host == "gitlab.com" || host == "codeberg.org") &&
            segs.isNotEmpty() -> "@${segs.first()}"
        host == "cdn.jsdelivr.net" && segs.size >= 2 && segs.first() == "gh" -> "@${segs[1]}"
        host.endsWith(".github.io") -> "@${host.substringBefore('.')}"
        host.isNotBlank() -> host.removePrefix("www.")
        else -> ""
    }
}

@Composable
private fun AddRepositoryDialog(
    repos: List<ExtensionRepo>,
    selectedType: ExtensionType,
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    var urlText by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (selectedType == ExtensionType.ANIME) {
                    "CloudStream Repositories"
                } else {
                    "Mihon Repositories"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    placeholder = {
                        Text(
                            if (selectedType == ExtensionType.ANIME) {
                                "https://.../repo.json"
                            } else {
                                "https://.../index.pb or index.min.json"
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                repos.forEach { repo ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(repo.name, style = MaterialTheme.typography.labelLarge)
                            Text(
                                repo.url,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onRemove(repo.url) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove repo")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (urlText.isNotBlank()) {
                        onAdd(urlText)
                        urlText = ""
                    }
                    onDismiss()
                }
            ) {
                Text("Add & Sync")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
