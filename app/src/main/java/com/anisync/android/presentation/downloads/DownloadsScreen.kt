package com.anisync.android.presentation.downloads

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil3.compose.AsyncImage
import com.anisync.android.extension.ExtensionCatalogCard
import com.anisync.android.extension.ExtensionDownloadEntry
import com.anisync.android.extension.ExtensionDownloadStatus
import com.anisync.android.extension.ExtensionImageRequest
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionStatus
import com.anisync.android.extension.ExtensionStreamLink
import com.anisync.android.extension.ExtensionStreamCategory
import com.anisync.android.extension.ExtensionType
import com.anisync.android.extension.GopeedDownloadEngine
import com.anisync.android.extension.GopeedDownloadService
import com.anisync.android.presentation.details.components.ServerSelectorBottomSheet
import com.anisync.android.presentation.extensions.ExtensionSettingsViewModel
import com.anisync.android.presentation.util.LocalMainNavBarInset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

private data class DownloadedSeriesGroup(
    val mediaKey: String,
    val title: String,
    val extensionId: String,
    val extensionName: String,
    val isAnime: Boolean,
    val mediaKind: String,
    val posterUrl: String?,
    val entries: List<ExtensionDownloadEntry>,
)

private data class SearchCatalogHit(
    val extension: ExtensionItem,
    val card: ExtensionCatalogCard,
)

/**
 * AnymeX-style Downloads Manager powered by `GopeedDownloadEngine` (`libgopeed.aar`)
 * with Android storage/notification permission onboarding, custom folder picking
 * (`Anime/` and `Manga/` subfolders), live queue progress + speed, and offline playback/reading.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    onPlayOfflineEpisode: (mediaId: Int, title: String, epNumber: Int, fileUrl: String) -> Unit,
    onReadOfflineChapter: (mediaId: Int, title: String, chapterNumber: Int, sourceName: String, localDir: String) -> Unit,
    onReadOfflineNovel: (mediaId: Int, title: String, chapterNumber: Int, sourceName: String, localUrl: String) -> Unit = { _, _, _, _, _ -> },
    modifier: Modifier = Modifier,
    viewModel: ExtensionSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = viewModel.repository
    val navBarInset = LocalMainNavBarInset.current

    val downloadsMap by repository.downloads.collectAsState()
    val scanState by repository.downloadScanState.collectAsState()
    val downloadRoot by repository.downloadRootPath.collectAsState()
    val folderConfigured by repository.hasDownloadFolderConfigured.collectAsState()
    val extensions by repository.extensions.collectAsState()
    val showNsfw by repository.showNsfwExtensions.collectAsState()

    var hasStoragePerm by remember { mutableStateOf(GopeedDownloadEngine.hasStoragePermissions(context)) }
    var hasNotifPerm by remember { mutableStateOf(GopeedDownloadEngine.hasNotificationPermission(context)) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasStoragePerm = GopeedDownloadEngine.hasStoragePermissions(context)
        hasNotifPerm = GopeedDownloadEngine.hasNotificationPermission(context)
        // Re-detect downloads in shared storage (reinstall / permission
        // just granted / files added outside the app). Throttled in repo.
        scope.launch { repository.rescanDownloads() }
    }

    LaunchedEffect(Unit) {
        repository.rescanDownloads(force = true)
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted || GopeedDownloadEngine.hasNotificationPermission(context)
    }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        hasStoragePerm = GopeedDownloadEngine.hasStoragePermissions(context)
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val resolved = GopeedDownloadEngine.resolveTreeUriToPath(treeUri)
                ?: GopeedDownloadEngine.defaultDownloadRoot(context).absolutePath
            repository.setDownloadRootPath(resolved)
        }
    }

    var topTab by remember { mutableIntStateOf(0) } // 0 = Downloaded Media, 1 = New Download
    var mediaTab by remember { mutableIntStateOf(0) } // 0 = Anime, 1 = Manga, 2 = Novel, 3 = TV/Movie
    var downloadQuery by remember { mutableStateOf("") }
    var showQueueSheet by remember { mutableStateOf(false) }
    var selectedGroup by remember { mutableStateOf<DownloadedSeriesGroup?>(null) }
    var groupPendingRemoveAll by remember { mutableStateOf<DownloadedSeriesGroup?>(null) }
    var showCategoryRemoveAll by remember { mutableStateOf(false) }

    // Search state for "+" New Download tab
    var searchType by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<SearchCatalogHit>>(emptyList()) }
    var hasSearched by remember { mutableStateOf(false) }
    var lastSearchQuery by remember { mutableStateOf("") }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchDetailTarget by remember { mutableStateOf<SearchCatalogHit?>(null) }
    var searchDetailItems by remember { mutableStateOf<List<ExtensionMediaItem>>(emptyList()) }
    var isLoadingDetailItems by remember { mutableStateOf(false) }
    var isFetchingDlServers by remember { mutableStateOf(false) }
    var dlServerError by remember { mutableStateOf<String?>(null) }
    var dlServerHit by remember { mutableStateOf<SearchCatalogHit?>(null) }
    var dlServerMediaKey by remember { mutableStateOf("") }
    var dlServerItem by remember { mutableStateOf<ExtensionMediaItem?>(null) }
    var dlServerLinks by remember { mutableStateOf<List<ExtensionStreamLink>>(emptyList()) }

    val allEntries = remember(downloadsMap) { downloadsMap.values.toList() }
    val activeEntries = remember(allEntries) {
        allEntries.filter {
            it.status == ExtensionDownloadStatus.QUEUED ||
                it.status == ExtensionDownloadStatus.DOWNLOADING ||
                it.status == ExtensionDownloadStatus.PAUSED ||
                it.status == ExtensionDownloadStatus.FAILED
        }.sortedBy { it.itemNumber }
    }
    val completedEntries = remember(allEntries) {
        allEntries.filter { it.status == ExtensionDownloadStatus.COMPLETED }
    }

    val groupedMedia = remember(completedEntries, mediaTab, extensions) {
        val wantKind = when (mediaTab) {
            0 -> "ANIME"
            1 -> "MANGA"
            3 -> "TV"
            else -> "NOVEL"
        }
        completedEntries
            .filter { it.resolvedKind == wantKind }
            .groupBy { "${it.extensionId}|${it.mediaKey}|${it.resolvedKind}" }
            .map { (_, items) ->
                val first = items.first()
                val extName = first.extensionName.ifBlank {
                    extensions.find { it.id == first.extensionId }?.name ?: "Local"
                }
                DownloadedSeriesGroup(
                    mediaKey = first.mediaKey,
                    title = first.mediaTitle,
                    extensionId = first.extensionId,
                    extensionName = extName,
                    isAnime = first.isAnime,
                    mediaKind = first.resolvedKind,
                    posterUrl = items.firstNotNullOfOrNull { it.thumbnailUrl },
                    entries = items.sortedBy { it.itemNumber },
                )
            }
            .sortedBy { it.title }
    }

    val filteredGroupedMedia = remember(groupedMedia, downloadQuery) {
        val q = downloadQuery.trim()
        if (q.isBlank()) groupedMedia
        else groupedMedia.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.extensionName.contains(q, ignoreCase = true)
        }
    }

    val installedSearchSources = remember(extensions, searchType, showNsfw) {
        // 0 Anime / 1 Manga / 2 Novel / 3 TV-Movie (TV-tagged anime sources)
        extensions.filter { ext ->
            val typeMatches = when (searchType) {
                0 -> ext.type == ExtensionType.ANIME &&
                    ext.streamCategory == ExtensionStreamCategory.ANIME
                1 -> ext.type == ExtensionType.MANGA
                3 -> ext.type == ExtensionType.ANIME &&
                    ext.streamCategory == ExtensionStreamCategory.TV_MOVIE
                else -> ext.type == ExtensionType.NOVEL
            }
            typeMatches &&
                ext.status != ExtensionStatus.AVAILABLE &&
                (showNsfw || !ext.isNsfw)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        // AnymeX Header Pill + Folder & Queue Actions (Screenshot 2)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Inventory2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Downloads",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable { folderPickerLauncher.launch(null) },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = "Change download folder",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable { showQueueSheet = true },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        BadgedBox(
                            badge = {
                                if (activeEntries.isNotEmpty()) {
                                    Badge { Text("${activeEntries.size}") }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Active downloads queue",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }

        when {
            !hasStoragePerm || !hasNotifPerm -> {
                DownloadsPermissionGate(
                    hasStorage = hasStoragePerm,
                    hasNotifications = hasNotifPerm,
                    onRequestStorage = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            runCatching {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            }
                        } else {
                            legacyStorageLauncher.launch(
                                arrayOf(
                                    Manifest.permission.READ_EXTERNAL_STORAGE,
                                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                )
                            )
                        }
                    },
                    onRequestNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            hasNotifPerm = true
                        }
                    },
                )
            }
            !folderConfigured -> {
                DownloadsFolderPickerGate(
                    defaultPath = downloadRoot,
                    onPickFolder = { folderPickerLauncher.launch(null) },
                    onUseDefault = { repository.ensureDefaultDownloadFolder() },
                )
            }
            else -> {
                // Downloaded Media / + Mode Switcher (Screenshot 2)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (topTab == 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .weight(1.4f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { topTab = 0 },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Inventory2,
                                contentDescription = null,
                                tint = if (topTab == 0) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Downloaded Media",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (topTab == 0) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (topTab == 1) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .weight(0.75f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { topTab = 1 },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "New Download",
                                tint = if (topTab == 1) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (topTab == 0) {
                    // Anime / Manga / Novel Segmented Switch
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MediaTypePill(
                            selected = mediaTab == 0,
                            label = "Anime",
                            icon = Icons.Default.Movie,
                            onClick = { mediaTab = 0 },
                            modifier = Modifier.weight(1f),
                        )
                        MediaTypePill(
                            selected = mediaTab == 1,
                            label = "Manga",
                            icon = Icons.AutoMirrored.Filled.MenuBook,
                            onClick = { mediaTab = 1 },
                            modifier = Modifier.weight(1f),
                        )
                        MediaTypePill(
                            selected = mediaTab == 2,
                            label = "Novel",
                            icon = Icons.Default.Bookmark,
                            onClick = { mediaTab = 2 },
                            modifier = Modifier.weight(1f),
                        )
                        MediaTypePill(
                            selected = mediaTab == 3,
                            label = "TV",
                            icon = Icons.Default.Tv,
                            onClick = { mediaTab = 3 },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    DownloadsSearchField(
                        value = downloadQuery,
                        onValueChange = { downloadQuery = it },
                        placeholder = "Search downloaded titles…",
                        onSearch = {},
                        onClear = { downloadQuery = "" },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 10.dp),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Folder: $downloadRoot/${when (mediaTab) { 0 -> "Anime"; 1 -> "Manga"; 3 -> "TV"; else -> "Novel" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (groupedMedia.isNotEmpty()) {
                            TextButton(onClick = { showCategoryRemoveAll = true }) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Remove all",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    if (scanState.scanning || scanState.addedCount > 0) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (scanState.scanning) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp))
                                Text(
                                    text = "Checking storage for existing downloads…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Inventory2,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "Found ${scanState.addedCount} existing download" +
                                        "${if (scanState.addedCount == 1) "" else "s"} in storage and added " +
                                        "${if (scanState.addedCount == 1) "it" else "them"} back.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }

                    if (filteredGroupedMedia.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = when (mediaTab) {
                                        0 -> Icons.Default.Movie
                                        1 -> Icons.AutoMirrored.Filled.MenuBook
                                        3 -> Icons.Default.Tv
                                        else -> Icons.Default.Bookmark
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.size(56.dp),
                                )
                                Text(
                                    text = when {
                                        downloadQuery.isNotBlank() && groupedMedia.isNotEmpty() ->
                                            "No matches for \"${downloadQuery.trim()}\""
                                        mediaTab == 0 -> "No downloaded anime yet"
                                        mediaTab == 1 -> "No downloaded manga yet"
                                        mediaTab == 3 -> "No downloaded TV / movies yet"
                                        else -> "No downloaded novels yet"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (downloadQuery.isNotBlank() && groupedMedia.isNotEmpty()) {
                                        "Try a different title, or clear the search."
                                    } else {
                                        "Tap + above or download episodes/chapters from any details page."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 4.dp,
                                bottom = navBarInset + 20.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(filteredGroupedMedia, key = { "${it.extensionId}|${it.mediaKey}|${it.isAnime}" }) { group ->
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable { selectedGroup = group },
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(0.72f)
                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (!group.posterUrl.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = ExtensionImageRequest(group.posterUrl, group.extensionId),
                                                    contentDescription = group.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = if (group.isAnime) Icons.Default.Movie else Icons.AutoMirrored.Filled.MenuBook,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                                    modifier = Modifier.size(40.dp),
                                                )
                                            }
                                        }
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Text(
                                                text = group.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Extension,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Text(
                                                    text = group.extensionName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                            ) {
                                                Text(
                                                    text = if (group.isAnime) {
                                                        "${group.entries.size} eps"
                                                    } else {
                                                        "${group.entries.size} ch"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // "+" New Download Search Tab (search across installed CloudStream / Mihon sources)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MediaTypePill(
                                selected = searchType == 0,
                                label = "Anime",
                                icon = Icons.Default.Movie,
                                onClick = { searchType = 0; searchResults = emptyList(); hasSearched = false; searchError = null },
                                modifier = Modifier.weight(1f),
                            )
                            MediaTypePill(
                                selected = searchType == 1,
                                label = "Manga",
                                icon = Icons.AutoMirrored.Filled.MenuBook,
                                onClick = { searchType = 1; searchResults = emptyList(); hasSearched = false; searchError = null },
                                modifier = Modifier.weight(1f),
                            )
                            MediaTypePill(
                                selected = searchType == 2,
                                label = "Novel",
                                icon = Icons.Default.Bookmark,
                                onClick = { searchType = 2; searchResults = emptyList(); hasSearched = false; searchError = null },
                                modifier = Modifier.weight(1f),
                            )
                            MediaTypePill(
                                selected = searchType == 3,
                                label = "TV",
                                icon = Icons.Default.Tv,
                                onClick = { searchType = 3; searchResults = emptyList(); hasSearched = false; searchError = null },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        val runExtensionSearch: () -> Unit = {
                            val q = searchQuery.trim()
                            if (q.isNotBlank() && !isSearching) {
                                lastSearchQuery = q
                                hasSearched = true
                                searchError = null
                                if (installedSearchSources.isEmpty()) {
                                    searchResults = emptyList()
                                } else {
                                    scope.launch {
                                        isSearching = true
                                        try {
                                            val perSource = installedSearchSources.map { ext ->
                                                async {
                                                    ext to repository.getCatalog(
                                                        extension = ext,
                                                        filter = com.anisync.android.extension.ExtensionFilterMode.CUSTOM,
                                                        query = q,
                                                    )
                                                }
                                            }.awaitAll()
                                            val allHits = perSource.flatMap { (ext, result) ->
                                                result.getOrNull().orEmpty()
                                                    .map { card -> SearchCatalogHit(ext, card) }
                                            }
                                            searchResults = allHits
                                            val failures = perSource.filter { it.second.isFailure }
                                            searchError = if (allHits.isEmpty() && failures.isNotEmpty()) {
                                                val firstError = failures.first().second
                                                    .exceptionOrNull()?.message
                                                "Search failed on ${failures.size} of " +
                                                    "${perSource.size} sources" +
                                                    (firstError?.let { ": $it" } ?: ".")
                                            } else {
                                                null
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            searchResults = emptyList()
                                            searchError = "Search failed: ${e.message ?: "unknown error"}"
                                        } finally {
                                            isSearching = false
                                        }
                                    }
                                }
                            }
                        }

                        DownloadsSearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = "Search installed extensions…",
                            onSearch = runExtensionSearch,
                            onClear = {
                                searchQuery = ""
                                searchResults = emptyList()
                                hasSearched = false
                                searchError = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        if (isSearching) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularProgressIndicator()
                                    Text(
                                        text = "Searching ${installedSearchSources.size} installed " +
                                            "extension${if (installedSearchSources.size == 1) "" else "s"}…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else if (searchResults.isEmpty()) {
                            val searchTypeLabel = when (searchType) {
                                0 -> "Anime"
                                1 -> "Manga"
                                3 -> "TV/Movie"
                                else -> "Novel"
                            }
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
                                        text = when {
                                            searchError != null -> searchError!!
                                            installedSearchSources.isEmpty() ->
                                                "No installed $searchTypeLabel extensions to search."
                                            hasSearched ->
                                                "No results for \"$lastSearchQuery\" across " +
                                                    "${installedSearchSources.size} installed " +
                                                    "extension${if (installedSearchSources.size == 1) "" else "s"}."
                                            else -> "Search any title to queue offline downloads."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (searchError != null) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        textAlign = TextAlign.Center,
                                    )
                                    when {
                                        searchError != null -> TextButton(onClick = runExtensionSearch) {
                                            Text("Retry search")
                                        }
                                        installedSearchSources.isEmpty() -> Text(
                                            text = "Install a $searchTypeLabel extension from the " +
                                                "Extensions tab, then search again.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(bottom = navBarInset + 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(searchResults, key = { "${it.extension.id}|${it.card.id}" }) { hit ->
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable {
                                                searchDetailTarget = hit
                                                searchDetailItems = emptyList()
                                                scope.launch {
                                                    isLoadingDetailItems = true
                                                    repository.getDetailsFromExtension(
                                                        extension = hit.extension,
                                                        itemUrl = hit.card.url,
                                                        fallbackTitle = hit.card.title,
                                                        fallbackCover = hit.card.coverUrl,
                                                    ).onSuccess { detail ->
                                                        searchDetailItems = detail.items
                                                    }
                                                    isLoadingDetailItems = false
                                                }
                                            },
                                    ) {
                                        Column {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(0.72f)
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                            ) {
                                                if (!hit.card.coverUrl.isNullOrBlank()) {
                                                    AsyncImage(
                                                        model = ExtensionImageRequest(hit.card.coverUrl, hit.extension.id),
                                                        contentDescription = hit.card.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                            }
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                Text(
                                                    text = hit.card.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = hit.extension.name,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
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

    groupPendingRemoveAll?.let { grp ->
        AlertDialog(
            onDismissRequest = { groupPendingRemoveAll = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("Remove all downloads?") },
            text = {
                Text(
                    "Delete all ${grp.entries.size} downloaded " +
                        "${if (grp.isAnime) "episodes" else "chapters"} of \"${grp.title}\" " +
                        "from storage? This cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        repository.deleteDownloads(grp.entries.map { it.key })
                        groupPendingRemoveAll = null
                        selectedGroup = null
                    }
                ) { Text("Remove all") }
            },
            dismissButton = {
                TextButton(onClick = { groupPendingRemoveAll = null }) { Text("Cancel") }
            },
        )
    }

    if (showCategoryRemoveAll) {
        val kindLabel = when (mediaTab) {
            0 -> "anime"; 1 -> "manga"; 3 -> "TV / movie"; else -> "novel"
        }
        val kindCount = groupedMedia.sumOf { it.entries.size }
        AlertDialog(
            onDismissRequest = { showCategoryRemoveAll = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("Remove all $kindLabel downloads?") },
            text = {
                Text(
                    "Delete all $kindCount downloaded $kindLabel " +
                        "${if (mediaTab == 0 || mediaTab == 3) "episodes" else "chapters"} " +
                        "from storage? This cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        repository.deleteAllDownloadsOfKind(
                            when (mediaTab) { 0 -> "ANIME"; 1 -> "MANGA"; 3 -> "TV"; else -> "NOVEL" }
                        )
                        showCategoryRemoveAll = false
                    }
                ) { Text("Remove all") }
            },
            dismissButton = {
                TextButton(onClick = { showCategoryRemoveAll = false }) { Text("Cancel") }
            },
        )
    }

    // Active Downloads Queue Sheet (with Gopeed speeds, Pause/Resume/Retry/Cancel)
    if (showQueueSheet) {
        ModalBottomSheet(onDismissRequest = { showQueueSheet = false }) {
            val totalSpeed = activeEntries
                .filter { it.status == ExtensionDownloadStatus.DOWNLOADING }
                .sumOf { it.speedBytesPerSec }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Active Downloads (${activeEntries.size})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    if (totalSpeed > 0L) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Speed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = GopeedDownloadService.formatDownloadSpeed(totalSpeed),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                if (activeEntries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No active downloads in Gopeed queue.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(activeEntries, key = { it.key }) { item ->
                            ActiveDownloadQueueCard(
                                entry = item,
                                onPause = { repository.pauseDownload(item.key) },
                                onResume = { repository.resumeDownload(item.key) },
                                onRetry = { repository.retryDownload(item.key) },
                                onCancel = { repository.deleteDownload(item.key) },
                            )
                        }
                    }
                }
            }
        }
    }

    // Downloaded Media Details Sheet (Play / Read / Delete offline entries)
    selectedGroup?.let { grp ->
        ModalBottomSheet(onDismissRequest = { selectedGroup = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = grp.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${grp.extensionName} · ${grp.entries.size} offline",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(onClick = { groupPendingRemoveAll = grp }) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete all",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(grp.entries, key = { it.key }) { entry ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    selectedGroup = null
                                    val mId = entry.mediaKey.toIntOrNull() ?: 0
                                    when (entry.resolvedKind) {
                                        "ANIME", "TV" -> onPlayOfflineEpisode(
                                            mId,
                                            entry.mediaTitle,
                                            entry.itemNumber,
                                            Uri.fromFile(java.io.File(entry.localPath)).toString(),
                                        )
                                        "NOVEL" -> onReadOfflineNovel(
                                            mId,
                                            entry.mediaTitle,
                                            entry.itemNumber,
                                            grp.extensionName,
                                            "local_novel://${entry.localPath}",
                                        )
                                        else -> onReadOfflineChapter(
                                            mId,
                                            entry.mediaTitle,
                                            entry.itemNumber,
                                            grp.extensionName,
                                            "local_chapter://${entry.localPath}",
                                        )
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (entry.isAnime) {
                                            "Episode ${entry.itemNumber} · ${entry.itemTitle}"
                                        } else {
                                            "Chapter ${entry.itemNumber} · ${entry.itemTitle}"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (entry.totalBytes > 0L) {
                                        Text(
                                            text = "%.1f MB".format(entry.totalBytes / (1024.0 * 1024.0)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { repository.deleteDownload(entry.key) }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Delete item",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // New Download Episode/Chapter Selector Sheet
    searchDetailTarget?.let { hit ->
        ModalBottomSheet(onDismissRequest = { searchDetailTarget = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = hit.card.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Tap any item to start Gopeed download",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isLoadingDetailItems) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(searchDetailItems, key = { "${it.number}|${it.url}" }) { item ->
                            val mediaKey = hit.card.anilistMediaId?.toString()
                                ?: "dl_${hit.extension.id}_${hit.card.url.hashCode()}"
                            val dlKey = repository.buildDownloadKey(
                                extensionId = hit.extension.id,
                                mediaKey = mediaKey,
                                isAnime = hit.extension.type == ExtensionType.ANIME,
                                itemUrl = item.url,
                                number = item.number,
                            )
                            val existing = downloadsMap[dlKey]
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        val existingStatus = existing?.status
                                        if (existingStatus == ExtensionDownloadStatus.DOWNLOADING ||
                                            existingStatus == ExtensionDownloadStatus.QUEUED
                                        ) {
                                            return@clickable
                                        }
                                        if (hit.extension.type != ExtensionType.ANIME) {
                                            repository.enqueueDownload(
                                                extension = hit.extension,
                                                mediaKey = mediaKey,
                                                mediaTitle = hit.card.title,
                                                item = item,
                                                isAnime = false,
                                                posterUrl = hit.card.coverUrl,
                                            )
                                        } else {
                                            scope.launch {
                                                isFetchingDlServers = true
                                                dlServerError = null
                                                repository.loadStreamLinks(hit.extension, item.url)
                                                    .onSuccess { links ->
                                                        if (links.isEmpty()) {
                                                            dlServerError = "No downloadable servers found for Ep ${item.number}."
                                                        } else {
                                                            dlServerHit = hit
                                                            dlServerMediaKey = mediaKey
                                                            dlServerItem = item
                                                            dlServerLinks = links
                                                        }
                                                    }
                                                    .onFailure { err ->
                                                        dlServerError = err.message ?: "Failed loading download servers."
                                                    }
                                                isFetchingDlServers = false
                                            }
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "${if (hit.extension.type == ExtensionType.ANIME) "EP" else "Ch"} ${item.number} · ${item.title}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = when (existing?.status) {
                                            ExtensionDownloadStatus.COMPLETED -> "Downloaded"
                                            ExtensionDownloadStatus.DOWNLOADING -> "${(existing.progress * 100).toInt()}%"
                                            ExtensionDownloadStatus.QUEUED -> "Queued"
                                            ExtensionDownloadStatus.PAUSED -> "Paused"
                                            else -> "Download"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isFetchingDlServers) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Fetching Download Servers") },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Text("Extracting servers & quality links…")
                }
            },
        )
    }

    dlServerError?.let { msg ->
        AlertDialog(
            onDismissRequest = { dlServerError = null },
            title = { Text("Download Server Error") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { dlServerError = null }) { Text("OK") }
            },
        )
    }

    if (dlServerHit != null && dlServerItem != null && dlServerLinks.isNotEmpty()) {
        val hit = dlServerHit!!
        val ep = dlServerItem!!
        ServerSelectorBottomSheet(
            episodeNumber = ep.number,
            episodeTitle = ep.title,
            links = dlServerLinks,
            initialRemember = repository.getRememberedDownloadServer(hit.extension.id, dlServerMediaKey) != null,
            headerLabel = "Download · Episode ${ep.number}",
            isDownloadMode = true,
            onSelectServer = { chosenLink, rememberChoice ->
                if (rememberChoice) {
                    repository.setRememberedDownloadServer(hit.extension.id, dlServerMediaKey, chosenLink.name)
                } else {
                    repository.setRememberedDownloadServer(hit.extension.id, dlServerMediaKey, null)
                }
                dlServerHit = null
                dlServerItem = null
                dlServerLinks = emptyList()
                repository.enqueueDownload(
                    extension = hit.extension,
                    mediaKey = dlServerMediaKey,
                    mediaTitle = hit.card.title,
                    item = ep,
                    isAnime = true,
                    posterUrl = hit.card.coverUrl,
                    preferredLink = chosenLink,
                    preferredServerName = chosenLink.name,
                )
            },
            onDismiss = {
                dlServerHit = null
                dlServerItem = null
                dlServerLinks = emptyList()
            },
        )
    }
}

@Composable
private fun MediaTypePill(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ActiveDownloadQueueCard(
    entry: ExtensionDownloadEntry,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            if (entry.status == ExtensionDownloadStatus.DOWNLOADING) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.mediaTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${if (entry.isAnime) "Episode" else "Chapter"} ${entry.itemNumber} · ${entry.itemTitle}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (entry.status) {
                        ExtensionDownloadStatus.DOWNLOADING, ExtensionDownloadStatus.QUEUED -> {
                            IconButton(onClick = onPause) {
                                Icon(Icons.Default.Pause, contentDescription = "Pause")
                            }
                        }
                        ExtensionDownloadStatus.PAUSED -> {
                            IconButton(onClick = onResume) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Resume")
                            }
                        }
                        ExtensionDownloadStatus.FAILED -> {
                            IconButton(onClick = onRetry) {
                                Icon(Icons.Default.Refresh, contentDescription = "Retry")
                            }
                        }
                        else -> Unit
                    }
                    IconButton(onClick = onCancel) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Cancel",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { entry.progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val statusLabel = when (entry.status) {
                    ExtensionDownloadStatus.DOWNLOADING ->
                        "${(entry.progress * 100).toInt()}% · ${GopeedDownloadService.formatDownloadSpeed(entry.speedBytesPerSec)}"
                    ExtensionDownloadStatus.QUEUED -> "Queued in Gopeed"
                    ExtensionDownloadStatus.PAUSED -> "Paused (${(entry.progress * 100).toInt()}%)"
                    ExtensionDownloadStatus.FAILED -> entry.error ?: "Download failed"
                    ExtensionDownloadStatus.COMPLETED -> "Completed"
                }
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (entry.status == ExtensionDownloadStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.totalBytes > 0L) {
                    Text(
                        text = "%.1f / %.1f MB".format(
                            entry.downloadedBytes / (1024.0 * 1024.0),
                            entry.totalBytes / (1024.0 * 1024.0),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadsPermissionGate(
    hasStorage: Boolean,
    hasNotifications: Boolean,
    onRequestStorage: () -> Unit,
    onRequestNotifications: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(60.dp),
            )
            Text(
                text = "Permissions Required",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Grant device storage & notification permissions so the Gopeed engine can save Anime and Manga folders reliably.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (!hasStorage) {
                Button(
                    onClick = onRequestStorage,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Grant Storage Permission")
                }
            }
            if (!hasNotifications) {
                OutlinedButton(
                    onClick = onRequestNotifications,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Grant Notification Permission")
                }
            }
        }
    }
}

@Composable
private fun DownloadsFolderPickerGate(
    defaultPath: String,
    onPickFolder: () -> Unit,
    onUseDefault: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = Icons.Default.CreateNewFolder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(60.dp),
            )
            Text(
                text = "Choose Download Folder",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "AniSync will automatically create separate Anime/ and Manga/ subfolders inside your selected folder.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onPickFolder,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Select Folder")
            }
            OutlinedButton(
                onClick = onUseDefault,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Use Default ($defaultPath)")
            }
        }
    }
}

/**
 * Stadium-pill search field matching ExtensionBrowse/ExtensionSettings: single-line
 * ellipsised placeholder, one leading search icon, clear button when text is present,
 * and IME Search action.
 */
@Composable
private fun DownloadsSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.height(52.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            onSearch()
                            keyboardController?.hide()
                        }
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (value.isNotEmpty()) {
                IconButton(onClick = onClear) {
                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                }
            }
        }
    }
}
