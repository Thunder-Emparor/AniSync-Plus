package com.anisync.android.presentation.extensions

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import coil3.compose.AsyncImage
import com.anisync.android.domain.getOrNull
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.AppModeSync
import com.anisync.android.extension.ExtensionActionException
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionIconRequest
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionPreferenceItem
import com.anisync.android.extension.ExtensionRepo
import com.anisync.android.extension.ExtensionRepository
import com.anisync.android.extension.ExtensionStatus
import com.anisync.android.extension.ExtensionStreamCategory
import com.anisync.android.extension.ExtensionType
import com.anisync.android.extension.SuggestedExtensionRepos
import com.anisync.android.extension.friendlyExtensionError
import com.anisync.android.presentation.components.CollapsingTopBarScaffold
import com.anisync.android.presentation.settings.SettingsSectionLabel
import com.anisync.android.presentation.util.adaptiveReadingWidth
import com.anisync.android.type.MediaType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ExtensionSettingsViewModel @Inject constructor(
    val repository: ExtensionRepository,
    val simklRepository: com.anisync.android.simkl.SimklRepository,
    val trackerHubRepository: com.anisync.android.tracker.TrackerHubRepository,
    private val libraryRepository: com.anisync.android.domain.LibraryRepository,
    private val searchRepository: com.anisync.android.domain.SearchRepository
) : ViewModel() {
    suspend fun syncProgressLocal(mediaId: Int, progress: Int) {
        libraryRepository.updateProgressLocal(mediaId, progress)
    }

    suspend fun syncSimklProgressBySyntheticId(mediaId: Int, progress: Int) {
        trackerHubRepository.syncProgressBySyntheticId(mediaId, progress)
    }

    suspend fun syncTrackerProgressBySyntheticId(mediaId: Int, progress: Int) {
        trackerHubRepository.syncProgressBySyntheticId(mediaId, progress)
    }

    suspend fun resolveTrackerMatch(
        provider: com.anisync.android.extension.TrackerProvider,
        title: String,
        mode: com.anisync.android.extension.AppContentMode,
    ): com.anisync.android.tracker.TrackerMediaItem? =
        trackerHubRepository.findBestMatch(provider, title, mode)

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
 * Extensions screen styled cleanly with AniSync's Material Design 3 Settings scaffolding:
 * - Renamed from "Extension Settings" to "Extensions".
 * - Single-row Category (All / General / NSFW) + Language DropdownMenu (no downward push).
 * - Centralized NSFW visibility directly bound to AniList Settings (`AppSettings.showAdultContent`).
 * - CloudStream manual Anime / TV & Movie categorization toggle right on installed extension cards.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionSettingsScreen(
    onBackClick: () -> Unit,
    onOpenGlobalSearch: (ExtensionType) -> Unit = {},
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = viewModel.repository
    val lazyListState = rememberLazyListState()

    val repos by repository.repos.collectAsState()
    val extensions by repository.extensions.collectAsState()
    val showNsfw by repository.showNsfwExtensions.collectAsState()
    val activeContentMode by AppModeSync.activeContentMode.collectAsState()

    var selectedType by remember(activeContentMode) {
        mutableStateOf(
            when (activeContentMode) {
                AppContentMode.ANIME, AppContentMode.TV_MOVIE -> ExtensionType.ANIME
                AppContentMode.MANGA -> ExtensionType.MANGA
                AppContentMode.NOVEL -> ExtensionType.NOVEL
            }
        )
    }
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Installed, 1=Available
    var categoryFilter by remember { mutableIntStateOf(0) } // 0=All, 1=General, 2=NSFW
    // Engine filter within the type; null = All engines. Reset on type switch.
    var selectedEngine by remember(selectedType) { mutableStateOf<ExtensionEngine?>(null) }
    var selectedLanguage by remember { mutableStateOf("ALL") }
    var showLanguageMenu by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showRepoDialog by remember { mutableStateOf(false) }
    var showUpdatesDialog by remember { mutableStateOf(false) }
    var busyExtensionIds by remember { mutableStateOf(setOf<String>()) }
    var isSyncingRepos by remember { mutableStateOf(false) }
    var settingsTarget by remember { mutableStateOf<ExtensionItem?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        repository.rescanInstalledPackages()
    }

    val typeRepos = remember(repos, selectedType) { repos.filter { it.type == selectedType } }
    val allTypeExts = remember(extensions, selectedType) { extensions.filter { it.type == selectedType } }
    val engineExts = remember(allTypeExts, selectedEngine) {
        val engine = selectedEngine
        if (engine == null) allTypeExts else allTypeExts.filter { it.engine == engine }
    }
    val installedUpdates = remember(engineExts, showNsfw) {
        engineExts.filter {
            it.status == ExtensionStatus.UPDATE_AVAILABLE && (showNsfw || !it.isNsfw)
        }
    }

    val availableLanguages = remember(engineExts, selectedTab, showNsfw) {
        engineExts
            .filter { ext ->
                (showNsfw || !ext.isNsfw) &&
                    when (selectedTab) {
                        0 -> ext.status != ExtensionStatus.AVAILABLE
                        else -> ext.status == ExtensionStatus.AVAILABLE
                    }
            }
            .map { it.language.uppercase() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
    }

    LaunchedEffect(availableLanguages) {
        if (selectedLanguage != "ALL" && selectedLanguage !in availableLanguages) {
            selectedLanguage = "ALL"
        }
    }

    val filtered = remember(engineExts, selectedTab, categoryFilter, selectedLanguage, searchQuery, showNsfw) {
        engineExts
            .filter { ext ->
                val tabOk = when (selectedTab) {
                    0 -> ext.status != ExtensionStatus.AVAILABLE
                    else -> ext.status == ExtensionStatus.AVAILABLE
                }
                val nsfwAllowed = when {
                    categoryFilter == 2 -> showNsfw && ext.isNsfw
                    categoryFilter == 1 -> !ext.isNsfw
                    else -> showNsfw || !ext.isNsfw
                }
                val langOk = selectedLanguage == "ALL" || ext.language.equals(selectedLanguage, ignoreCase = true)
                val qOk = searchQuery.isBlank() ||
                    ext.name.contains(searchQuery, ignoreCase = true) ||
                    ext.pkgName.contains(searchQuery, ignoreCase = true)
                tabOk && nsfwAllowed && langOk && qOk
            }
            .sortedWith(
                compareByDescending<ExtensionItem> { it.recommended }
                    .thenBy { it.isNsfw }
                    .thenBy { it.name }
            )
    }

    // Recursive so the failure snackbar's Retry action can re-run the same install.
    fun installExtension(item: ExtensionItem) {
        scope.launch {
            busyExtensionIds = busyExtensionIds + item.id
            val result = repository.installOrUpdate(item)
            busyExtensionIds = busyExtensionIds - item.id
            result.onSuccess { msg ->
                snackbarHostState.showSnackbar(msg)
            }.onFailure { err ->
                // Repository already maps failures to actionable text; never show
                // raw exception messages (e.g. DNS hostname errors) here.
                val msg = friendlyExtensionError(err, "install ${item.name}")
                if (msg.contains("Unknown app", ignoreCase = true)) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                                .setData(Uri.parse("package:${context.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
                val retryable = (err as? ExtensionActionException)?.retryable ?: true
                if (retryable) {
                    val action = snackbarHostState.showSnackbar(
                        message = msg,
                        actionLabel = "Retry",
                        duration = SnackbarDuration.Long,
                    )
                    if (action == SnackbarResult.ActionPerformed) installExtension(item)
                } else {
                    snackbarHostState.showSnackbar(msg)
                }
            }
        }
    }
    val handleInstall: (ExtensionItem) -> Unit = { item -> installExtension(item) }

    Box(modifier = Modifier.fillMaxSize()) {
        CollapsingTopBarScaffold(
            title = "Extensions",
            onBackClick = onBackClick,
            scrollableState = lazyListState,
            actions = {
                IconButton(onClick = { showRepoDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Repositories")
                }
                IconButton(
                    onClick = {
                        if (isSyncingRepos) return@IconButton
                        scope.launch {
                            isSyncingRepos = true
                            var total = 0
                            val errors = mutableListOf<String>()
                            typeRepos.forEach { repo ->
                                repository.refreshRepository(repo)
                                    .onSuccess { total += it }
                                    .onFailure { errors += friendlyExtensionError(it, "sync ${repo.name}") }
                            }
                            isSyncingRepos = false
                            val feedback = when {
                                typeRepos.isEmpty() -> "Tap the folder icon to add a repo first"
                                errors.isNotEmpty() -> "Sync error: ${errors.first()}"
                                else -> "Synced $total extensions across ${typeRepos.size} repo(s)"
                            }
                            snackbarHostState.showSnackbar(feedback)
                        }
                    }
                ) {
                    if (isSyncingRepos) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Sync repositories")
                    }
                }
            },
        ) { topContentPadding ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topContentPadding + 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "engine_and_status") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .adaptiveReadingWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // AnymeX Image 5 Type Pill Bar: Anime (Movies), Manga (Book), Novel (Bookmark)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val typeOptions = listOf(
                            Triple(ExtensionType.ANIME, "Anime", Icons.Default.Movie),
                            Triple(ExtensionType.MANGA, "Manga", Icons.AutoMirrored.Filled.MenuBook),
                            Triple(ExtensionType.NOVEL, "Novel", Icons.Default.Bookmark),
                        )
                        typeOptions.forEach { (type, label, icon) ->
                            val selected = selectedType == type
                            Surface(
                                shape = CircleShape,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .weight(if (selected) 1.7f else 0.85f)
                                    .height(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        selectedType = type
                                        selectedLanguage = "ALL"
                                        categoryFilter = 0
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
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

                    // AnymeX Image 5 Installed / Available Weighted Pill Row
                    val installedCount = engineExts.count {
                        it.status != ExtensionStatus.AVAILABLE && (showNsfw || !it.isNsfw)
                    }
                    val availableCount = engineExts.count {
                        it.status == ExtensionStatus.AVAILABLE && (showNsfw || !it.isNsfw)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val statusOptions = listOf(
                            0 to "Installed ($installedCount)",
                            1 to "Available ($availableCount)",
                        )
                        statusOptions.forEach { (tabIdx, label) ->
                            val selected = selectedTab == tabIdx
                            Surface(
                                shape = CircleShape,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .weight(if (selected) 1.45f else 1f)
                                    .height(48.dp)
                                    .clip(CircleShape)
                                    .clickable { selectedTab = tabIdx },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // AnymeX Image 5 Stadium Search Bar with inline Folder (Repo) + Translate (Language) buttons
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = 16.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search extensions...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                                }
                            }
                            IconButton(
                                onClick = { showRepoDialog = true },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CreateNewFolder,
                                    contentDescription = "Manage Repositories",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { showLanguageMenu = true },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Translate,
                                        contentDescription = "Filter by language",
                                        tint = if (selectedLanguage != "ALL") {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showLanguageMenu,
                                    onDismissRequest = { showLanguageMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("All Languages") },
                                        trailingIcon = {
                                            if (selectedLanguage == "ALL") Icon(Icons.Default.Check, null)
                                        },
                                        onClick = {
                                            selectedLanguage = "ALL"
                                            showLanguageMenu = false
                                        },
                                    )
                                    if (availableLanguages.isNotEmpty()) HorizontalDivider()
                                    availableLanguages.forEach { lang ->
                                        DropdownMenuItem(
                                            text = { Text(lang) },
                                            trailingIcon = {
                                                if (selectedLanguage == lang) Icon(Icons.Default.Check, null)
                                            },
                                            onClick = {
                                                selectedLanguage = lang
                                                showLanguageMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Engine filter pills (All + engines for this type) and
                    // General/NSFW category chips, one scrollable row.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val engineOptions: List<ExtensionEngine?> =
                            listOf(null) + enginesForType(selectedType)
                        engineOptions.forEach { engine ->
                            val selected = selectedEngine == engine
                            Surface(
                                shape = CircleShape,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { selectedEngine = engine },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = if (engine == null) {
                                            Icons.Default.Power
                                        } else {
                                            Icons.Default.Extension
                                        },
                                        contentDescription = null,
                                        tint = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = engine?.displayName ?: "All",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        if (showNsfw) {
                            FilterChip(
                                selected = categoryFilter == 1,
                                onClick = {
                                    categoryFilter = if (categoryFilter == 1) 0 else 1
                                },
                                label = { Text("General") },
                            )
                            FilterChip(
                                selected = categoryFilter == 2,
                                onClick = {
                                    categoryFilter = if (categoryFilter == 2) 0 else 2
                                },
                                label = { Text("NSFW") },
                            )
                        }
                    }

                    // Item 6 entry: search every installed source of this type at once.
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(CircleShape)
                            .clickable { onOpenGlobalSearch(selectedType) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(19.dp),
                            )
                            Text(
                                text = "Search across installed extensions",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Update available banner inside Installed tab
                    if (selectedTab == 0 && installedUpdates.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { showUpdatesDialog = true },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SystemUpdateAlt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${installedUpdates.size} update(s) available",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                    Text(
                                        text = "Tap to review and update installed extensions",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                    )
                                }
                                TextButton(onClick = { showUpdatesDialog = true }) {
                                    Text("View")
                                }
                            }
                        }
                    }

                    if (typeRepos.isNotEmpty()) {
                        SettingsSectionLabel(
                            if (selectedTab == 0) {
                                selectedEngine?.let { "Installed ${it.displayName}" }
                                    ?: when (selectedType) {
                                        ExtensionType.ANIME -> "Installed Anime extensions"
                                        ExtensionType.MANGA -> "Installed Mihon"
                                        ExtensionType.NOVEL -> "Installed Novel extensions"
                                    }
                            } else "Catalog (${typeRepos.size} repo${if (typeRepos.size == 1) "" else "s"})"
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item(key = "empty_state") {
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
                                text = when {
                                    categoryFilter == 2 && !showNsfw ->
                                        "NSFW (18+) is turned off"
                                    selectedTab == 1 &&
                                        typeRepos.none {
                                            selectedEngine == null || it.engine == selectedEngine
                                        } ->
                                        selectedEngine?.let { "No ${it.displayName} repositories added" }
                                            ?: when (selectedType) {
                                                ExtensionType.ANIME -> "No Anime repositories added"
                                                ExtensionType.MANGA -> "No Mihon repositories added"
                                                ExtensionType.NOVEL -> "No Novel repositories added"
                                            }
                                    selectedTab == 0 ->
                                        "No installed extensions match current filters"
                                    else ->
                                        "No available extensions match your filters"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = when {
                                    categoryFilter == 2 && !showNsfw ->
                                        "Controlled centrally by Settings → AniList → Show adult content (18+)."
                                    typeRepos.isEmpty() ->
                                        "Tap + in the top bar to add a repository URL and sync sources."
                                    selectedTab == 1 && selectedEngine != null &&
                                        typeRepos.none { it.engine == selectedEngine } ->
                                        "Add a ${selectedEngine?.displayName} repository to browse its catalog here."
                                    else ->
                                        "Adjust category, language, or search query above."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (typeRepos.isEmpty() ||
                                (selectedTab == 1 && selectedEngine != null &&
                                    typeRepos.none { it.engine == selectedEngine })
                            ) {
                                Button(onClick = { showRepoDialog = true }) {
                                    Text("Add Repository")
                                }
                            }
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { item ->
                    val repoCreator = remember(item.repoUrl) { formatRepoCreator(item.repoUrl) }
                    ExtensionSettingsCard(
                        item = item,
                        repoCreator = repoCreator,
                        isBusy = item.id in busyExtensionIds,
                        onInstall = { handleInstall(item) },
                        onOpenSettings = { settingsTarget = item },
                        onToggleCloudStreamCategory = {
                            val next = if (item.streamCategory == ExtensionStreamCategory.ANIME) {
                                ExtensionStreamCategory.TV_MOVIE
                            } else {
                                ExtensionStreamCategory.ANIME
                            }
                            repository.setCloudStreamCategory(item, next)
                            scope.launch {
                                snackbarHostState.showSnackbar("${item.name} tagged as ${next.label}")
                            }
                        },
                        onUninstall = {
                            scope.launch {
                                repository.uninstall(item)
                                snackbarHostState.showSnackbar("Removed ${item.name}")
                            }
                        },
                        modifier = Modifier.adaptiveReadingWidth(),
                    )
                }
            }
        }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp),
        )
    }

    if (showRepoDialog) {
        AddRepositoryDialog(
            repos = typeRepos,
            selectedType = selectedType,
            onDismiss = { showRepoDialog = false },
            onAdd = { url, engine ->
                scope.launch {
                    isSyncingRepos = true
                    repository.addAndSyncRepository(url, selectedType, engine)
                        .onSuccess { count ->
                            snackbarHostState.showSnackbar("Synced $count extension(s)")
                        }
                        .onFailure { err ->
                            snackbarHostState.showSnackbar(friendlyExtensionError(err, "sync the repository"))
                        }
                    isSyncingRepos = false
                }
            },
            onRemove = { url ->
                repository.removeRepository(url)
                scope.launch { snackbarHostState.showSnackbar("Repository removed") }
            },
        )
    }

    if (showUpdatesDialog && installedUpdates.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showUpdatesDialog = false },
            title = { Text("Extension Updates (${installedUpdates.size})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    installedUpdates.forEach { upd ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AsyncImage(
                                    model = ExtensionIconRequest(upd.id, upd.iconUrl),
                                    contentDescription = upd.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(upd.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${upd.version} → ${upd.latestVersion}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        showUpdatesDialog = false
                                        handleInstall(upd)
                                    }
                                ) { Text("Update") }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUpdatesDialog = false
                        installedUpdates.forEach(handleInstall)
                    }
                ) { Text("Update All") }
            },
            dismissButton = {
                TextButton(onClick = { showUpdatesDialog = false }) { Text("Later") }
            },
        )
    }

    settingsTarget?.let { target ->
        ExtensionPreferencesSheet(
            item = target,
            repository = repository,
            onDismiss = { settingsTarget = null },
            onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
        )
    }
}

@Composable
private fun ExtensionSettingsCard(
    item: ExtensionItem,
    repoCreator: String,
    isBusy: Boolean,
    onInstall: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleCloudStreamCategory: () -> Unit,
    onUninstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Extension,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.45f),
                    )
                    AsyncImage(
                        model = ExtensionIconRequest(item.id, item.iconUrl),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (item.isNsfw) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.errorContainer,
                            ) {
                                Text(
                                    text = "18+",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }

                    Text(
                        text = buildString {
                            append(item.engine.displayName)
                            append(" · ")
                            append(item.language)
                            append(" · ")
                            append(item.version)
                            if (repoCreator.isNotBlank()) append(" · $repoCreator")
                            if (item.status != ExtensionStatus.AVAILABLE && item.installMode.label.isNotBlank()) {
                                append(" · ${item.installMode.label}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    when (item.status) {
                        ExtensionStatus.AVAILABLE -> {
                            IconButton(onClick = onInstall) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = "Install",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        ExtensionStatus.UPDATE_AVAILABLE -> {
                            IconButton(onClick = onInstall) {
                                Icon(
                                    imageVector = Icons.Default.SystemUpdateAlt,
                                    contentDescription = "Update",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            IconButton(onClick = onOpenSettings) {
                                Icon(Icons.Outlined.Tune, contentDescription = "Source settings")
                            }
                            IconButton(onClick = onUninstall) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Uninstall")
                            }
                        }
                        ExtensionStatus.INSTALLED -> {
                            IconButton(onClick = onOpenSettings) {
                                Icon(Icons.Outlined.Tune, contentDescription = "Source settings")
                            }
                            IconButton(onClick = onUninstall) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Uninstall")
                            }
                        }
                    }
                }
            }

            // Yugen-style manual CloudStream Anime / TV & Movie categorization pill on installed cards
            if (item.status != ExtensionStatus.AVAILABLE && item.engine == ExtensionEngine.CLOUDSTREAM) {
                val isAnimeCategory = item.streamCategory == ExtensionStreamCategory.ANIME
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (isAnimeCategory) {
                            "Shown in Anime mode"
                        } else {
                            "Hidden in Anime mode (TV / Movie)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isAnimeCategory) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onToggleCloudStreamCategory),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = if (isAnimeCategory) Icons.Outlined.LiveTv else Icons.Outlined.Movie,
                                contentDescription = "Toggle category",
                                tint = if (isAnimeCategory) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = item.streamCategory.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isAnimeCategory) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtensionPreferencesSheet(
    item: ExtensionItem,
    repository: ExtensionRepository,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var prefs by remember(item.id) { mutableStateOf<List<ExtensionPreferenceItem>>(emptyList()) }
    var isLoading by remember(item.id) { mutableStateOf(true) }
    var hasNativeSettings by remember(item.id) { mutableStateOf(false) }

    var editingChoice by remember { mutableStateOf<ExtensionPreferenceItem.SingleChoice?>(null) }
    var editingMulti by remember { mutableStateOf<ExtensionPreferenceItem.MultiChoice?>(null) }
    var editingText by remember { mutableStateOf<ExtensionPreferenceItem.TextValue?>(null) }

    LaunchedEffect(item.id) {
        isLoading = true
        prefs = repository.getExtensionPreferences(item)
        hasNativeSettings = repository.hasExtensionNativeSettings(item)
        isLoading = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = ExtensionIconRequest(item.id, item.iconUrl),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "${item.engine.displayName} · ${item.version} · ${item.language}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (hasNativeSettings) {
                Button(
                    onClick = {
                        val opened = repository.openExtensionNativeSettings(item, context)
                        if (!opened) onMessage("Plugin does not provide native settings screen")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Open Plugin Native Settings")
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    prefs.forEach { pref ->
                        when (pref) {
                            is ExtensionPreferenceItem.Category -> {
                                Text(
                                    text = pref.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            is ExtensionPreferenceItem.Toggle -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(pref.title, fontWeight = FontWeight.SemiBold)
                                            if (!pref.summary.isNullOrBlank()) {
                                                Text(
                                                    text = pref.summary,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = pref.checked,
                                            onCheckedChange = { newVal ->
                                                scope.launch {
                                                    repository.updateExtensionPreference(item, pref.key, newVal)
                                                    prefs = repository.getExtensionPreferences(item)
                                                }
                                            },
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
                                        .clickable { editingChoice = pref },
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                        Text(pref.title, fontWeight = FontWeight.SemiBold)
                                        val idx = pref.entryValues.indexOf(pref.selectedValue)
                                        val display = pref.entries.getOrNull(idx) ?: pref.summary ?: "Select option"
                                        Text(
                                            text = display,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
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
                                        .clickable { editingMulti = pref },
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                        Text(pref.title, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            text = "${pref.selectedValues.size} selected",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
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
                                        .clickable { editingText = pref },
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                        Text(pref.title, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            text = pref.value.ifBlank { pref.summary ?: "Tap to edit" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        repository.clearExtensionData(item, clearPrefs = false)
                        onMessage("Cleared cookies for ${item.name}")
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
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
                    shape = RoundedCornerShape(12.dp),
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
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = valStr == pref.selectedValue, onClick = null)
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editingChoice = null }) { Text("Close") } },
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
                                .clickable { draft = if (checked) draft - valStr else draft + valStr }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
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
            dismissButton = { TextButton(onClick = { editingMulti = null }) { Text("Cancel") } },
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
                    modifier = Modifier.fillMaxWidth(),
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
            dismissButton = { TextButton(onClick = { editingText = null }) { Text("Cancel") } },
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

/** Engines that serve [type], in pill/selector order. */
internal fun enginesForType(type: ExtensionType): List<ExtensionEngine> = when (type) {
    ExtensionType.ANIME -> listOf(ExtensionEngine.CLOUDSTREAM, ExtensionEngine.ANIYOMI)
    ExtensionType.MANGA -> listOf(ExtensionEngine.MIHON)
    ExtensionType.NOVEL -> listOf(ExtensionEngine.LNREADER, ExtensionEngine.TSUNDOKU)
}

@Composable
private fun AddRepositoryDialog(
    repos: List<ExtensionRepo>,
    selectedType: ExtensionType,
    onDismiss: () -> Unit,
    onAdd: (url: String, engine: ExtensionEngine) -> Unit,
    onRemove: (String) -> Unit
) {
    var urlText by remember { mutableStateOf("") }
    val engines = enginesForType(selectedType)
    var selectedEngine by remember(selectedType) { mutableStateOf(engines.first()) }
    val suggested = remember(selectedType) {
        SuggestedExtensionRepos.all.filter { it.type == selectedType }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (selectedType) {
                    ExtensionType.ANIME -> "Anime Repositories"
                    ExtensionType.MANGA -> "Manga Repositories"
                    ExtensionType.NOVEL -> "Novel Repositories"
                }
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (engines.size > 1) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        engines.forEach { engine ->
                            FilterChip(
                                selected = selectedEngine == engine,
                                onClick = { selectedEngine = engine },
                                label = { Text(engine.displayName) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    placeholder = {
                        Text(
                            when (selectedEngine) {
                                ExtensionEngine.CLOUDSTREAM -> "https://.../repo.json"
                                ExtensionEngine.ANIYOMI -> "https://.../index.min.json or index.pb"
                                ExtensionEngine.MIHON -> "https://.../index.pb or index.min.json"
                                ExtensionEngine.LNREADER -> "https://.../plugins.min.json"
                                ExtensionEngine.TSUNDOKU -> "https://.../index.pb"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (suggested.isNotEmpty()) {
                    Text(
                        text = "Suggested (third-party)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    suggested.forEach { repo ->
                        val alreadyAdded = repos.any { it.url == repo.url }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(repo.name, style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = "${repo.engine.displayName} · Third-party catalogue",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Button(
                                enabled = !alreadyAdded,
                                onClick = {
                                    onAdd(repo.url, repo.engine)
                                    onDismiss()
                                },
                            ) {
                                Text(if (alreadyAdded) "Added" else "Add")
                            }
                        }
                    }
                }
                if (repos.isNotEmpty()) {
                    Text(
                        text = "Added repositories",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                repos.forEach { repo ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(repo.name, style = MaterialTheme.typography.labelLarge)
                            Text(
                                text = "${repo.engine.displayName} · ${repo.url}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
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
                        onAdd(urlText, selectedEngine)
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
        },
    )
}
