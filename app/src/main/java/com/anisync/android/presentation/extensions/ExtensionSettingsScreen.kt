package com.anisync.android.presentation.extensions

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Switch
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.anisync.android.domain.getOrNull
import com.anisync.android.extension.AppModeSync
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionItem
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

        val type = if (isAnime) com.anisync.android.type.MediaType.ANIME else com.anisync.android.type.MediaType.MANGA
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
            // Auto-open when high confidence match and clearly ahead of runner-up (or near-exact)
            top.matchScore >= 0.82f -> com.anisync.android.extension.ExtensionMatchResolution.ExactOrHigh(top.mediaId)
            top.matchScore >= 0.70f && (runnerUp == null || top.matchScore - runnerUp.matchScore >= 0.12f) ->
                com.anisync.android.extension.ExtensionMatchResolution.ExactOrHigh(top.mediaId)
            // Partial / ambiguous matches: surface interactive picker with direct-source option
            ranked.any { it.matchScore >= 0.30f } ->
                com.anisync.android.extension.ExtensionMatchResolution.Ambiguous(ranked.filter { it.matchScore >= 0.25f })
            // Still offer top search hits if AniList returned results even on low score
            else -> com.anisync.android.extension.ExtensionMatchResolution.Ambiguous(ranked)
        }
        if (resolution is com.anisync.android.extension.ExtensionMatchResolution.ExactOrHigh) {
            repository.cacheAniListMatch(title, isAnime, resolution)
        }
        return resolution
    }
}

/**
 * AnymeX-style Extension Settings & Repository Manager backed by Yugen's CloudStream / Mihon
 * repository parsing engine.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionSettingsScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val repository = viewModel.repository
    val extensions by repository.extensions.collectAsState()
    val repos by repository.repos.collectAsState()
    val sandboxMode by repository.sandboxMode.collectAsState()
    val activeMediaType by AppModeSync.activeLibraryType.collectAsState()

    var selectedType by remember(activeMediaType) {
        mutableStateOf(
            if (activeMediaType == MediaType.MANGA) ExtensionType.MANGA else ExtensionType.ANIME
        )
    }
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Installed, 1=Available, 2=Updates
    var query by remember { mutableStateOf("") }
    var selectedLang by remember { mutableStateOf("ALL") }
    var showRepoDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var isSyncing by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        repository.rescanInstalledPackages()
    }

    val tabLabels = listOf("Installed", "Available", "Updates")
    val targetStatus = when (selectedTab) {
        0 -> ExtensionStatus.INSTALLED
        1 -> ExtensionStatus.AVAILABLE
        else -> ExtensionStatus.UPDATE_AVAILABLE
    }

    val availableLangs = remember(extensions, selectedType) {
        listOf("ALL") + extensions
            .filter { it.type == selectedType }
            .map { it.language.uppercase() }
            .distinct()
            .sorted()
    }

    val filtered = remember(extensions, selectedType, targetStatus, query, selectedLang) {
        extensions.filter { item ->
            item.type == selectedType &&
                item.status == targetStatus &&
                (selectedLang == "ALL" || item.language.equals(selectedLang, ignoreCase = true)) &&
                (query.isBlank() || item.name.contains(query, ignoreCase = true))
        }.sortedWith(compareByDescending<ExtensionItem> { it.recommended }.thenBy { it.name })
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
                            text = if (selectedType == ExtensionType.ANIME) {
                                "CloudStream Repositories (Anime)"
                            } else {
                                "Mihon Repositories (Manga)"
                            },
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
            // Anime (CloudStream) / Manga (Mihon) switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedType == ExtensionType.ANIME,
                    onClick = { selectedType = ExtensionType.ANIME; selectedLang = "ALL" },
                    label = { Text("Anime · CloudStream") }
                )
                FilterChip(
                    selected = selectedType == ExtensionType.MANGA,
                    onClick = { selectedType = ExtensionType.MANGA; selectedLang = "ALL" },
                    label = { Text("Manga · Mihon") }
                )
            }

            if (selectedType == ExtensionType.MANGA) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Internal Sandbox Mode (Yugen-Style)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Install Mihon APKs into private storage without OS popups",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = sandboxMode,
                            onCheckedChange = { repository.setSandboxMode(it) }
                        )
                    }
                }
            }

            // Installed / Available / Updates tabs
            TabRow(selectedTabIndex = selectedTab) {
                tabLabels.forEachIndexed { idx, label ->
                    val count = extensions.count {
                        it.type == selectedType && it.status == when (idx) {
                            0 -> ExtensionStatus.INSTALLED
                            1 -> ExtensionStatus.AVAILABLE
                            else -> ExtensionStatus.UPDATE_AVAILABLE
                        }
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
                placeholder = { Text("Search ${selectedType.name.lowercase()} extensions…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )

            // Language filter chips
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
                    Text(
                        text = "No ${selectedType.name.lowercase()} extensions in ${tabLabels[selectedTab]}.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        ExtensionListCard(
                            item = item,
                            onAction = {
                                when (item.status) {
                                    ExtensionStatus.INSTALLED -> {
                                        repository.uninstall(item)
                                        scope.launch { snackbarHostState.showSnackbar("Uninstalling ${item.name}…") }
                                    }
                                    ExtensionStatus.AVAILABLE, ExtensionStatus.UPDATE_AVAILABLE -> {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Downloading ${item.name}…")
                                            repository.installOrUpdate(item)
                                                .onSuccess { msg -> snackbarHostState.showSnackbar(msg) }
                                                .onFailure { err -> snackbarHostState.showSnackbar("Failed: ${err.message}") }
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtensionListCard(
    item: ExtensionItem,
    onAction: () -> Unit
) {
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
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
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
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    }
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.recommended) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "REC",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (item.status != ExtensionStatus.AVAILABLE && item.installMode.label.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (item.installMode == com.anisync.android.extension.ExtensionInstallMode.SANDBOXED) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            }
                        ) {
                            Text(
                                text = item.installMode.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.installMode == com.anisync.android.extension.ExtensionInstallMode.SANDBOXED) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                val versionText = if (item.status == ExtensionStatus.UPDATE_AVAILABLE) {
                    "${item.version} → ${item.latestVersion}"
                } else {
                    item.version
                }
                Text(
                    text = "${item.engine.displayName} · ${item.language} · $versionText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            when (item.status) {
                ExtensionStatus.INSTALLED -> {
                    OutlinedButton(onClick = onAction) {
                        Text("Uninstall")
                    }
                }
                ExtensionStatus.AVAILABLE -> {
                    Button(onClick = onAction) {
                        Text("Install")
                    }
                }
                ExtensionStatus.UPDATE_AVAILABLE -> {
                    Button(onClick = onAction) {
                        Text("Update")
                    }
                }
            }
        }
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
