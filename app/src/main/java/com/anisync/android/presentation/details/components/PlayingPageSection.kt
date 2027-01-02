package com.anisync.android.presentation.details.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.anisync.android.extension.ExtensionCatalogCard
import com.anisync.android.extension.ExtensionDownloadEntry
import com.anisync.android.extension.ExtensionDownloadStatus
import com.anisync.android.extension.ExtensionFilterMode
import com.anisync.android.extension.ExtensionImageRequest
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionRepository
import com.anisync.android.extension.ExtensionStreamLink
import kotlinx.coroutines.launch

enum class EntryTileDensity(val label: String) {
    DETAILED("Detailed"),
    SIMPLE("Simple"),
    MINIMAL("Minimal")
}

/** Sub/dub episode filter. CloudStream flattens DubStatus into ExtensionMediaItem.subtitle
 *  verbatim ("Subbed"/"Dubbed"), so classification is an exact subtitle match; anything
 *  else (source/scanlator names, DubStatus.None) is unclassified and only shows under All. */
enum class SubDubFilter(val label: String) {
    ALL("All"),
    SUBBED("Sub"),
    DUBBED("Dub")
}

private fun ExtensionMediaItem.subDubClass(): SubDubFilter? = when {
    subtitle.trim().equals("Subbed", ignoreCase = true) -> SubDubFilter.SUBBED
    subtitle.trim().equals("Dubbed", ignoreCase = true) -> SubDubFilter.DUBBED
    else -> null
}

/**
 * Full AnymeX-style Playing / Reading tab body matching the compact poster + quick actions +
 * Unified Source card ("Found: ..." + "Wrong Title?") + Online/Downloaded toggle +
 * Season/Range/Sort pills + Expressive episode/chapter thumbnail cards.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnymeXPlayingTabContent(
    isAnime: Boolean,
    /** ANIME/TV/MANGA/NOVEL download category; null derives from source. */
    mediaKind: String? = null,
    mediaTitle: String,
    posterUrl: String?,
    fallbackBackdropUrl: String?,
    statusLabel: String,
    trackLabel: String,
    trackActive: Boolean,
    customListLabel: String,
    inCustomList: Boolean,
    currentProgress: Int,
    sources: List<ExtensionItem>,
    activeSource: ExtensionItem?,
    autoSelect: Boolean,
    matchedShowTitle: String?,
    isSearchingSource: Boolean,
    loadError: String?,
    onlineItems: List<ExtensionMediaItem>,
    downloadsMap: Map<String, ExtensionDownloadEntry>,
    mediaKey: String,
    repository: ExtensionRepository,
    topContentSpacer: Boolean = true,
    posterExtensionId: String? = null,
    onCoverClick: () -> Unit,
    onTrackClick: () -> Unit,
    onCustomListClick: () -> Unit,
    onToggleAutoSelect: (Boolean) -> Unit,
    onSelectSource: (ExtensionItem) -> Unit,
    onShieldClick: () -> Unit,
    onManageReposClick: () -> Unit,
    onWrongTitlePicked: (ExtensionCatalogCard) -> Unit,
    onOnlineItemClick: (ExtensionMediaItem, sourceName: String) -> Unit,
    onOnlineItemLongClick: (ExtensionMediaItem, sourceName: String) -> Unit = { _, _ -> },
    onDownloadedItemClick: (ExtensionDownloadEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSegment by rememberSaveable { mutableIntStateOf(0) } // 0 = Online, 1 = Downloaded
    var selectedSeason by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedChunkIdx by rememberSaveable { mutableIntStateOf(0) }
    var isDescending by rememberSaveable { mutableStateOf(false) }
    var subDubFilter by rememberSaveable { mutableStateOf(SubDubFilter.ALL) }
    var tileDensity by rememberSaveable { mutableStateOf(EntryTileDensity.DETAILED) }
    var showSourceSheet by remember { mutableStateOf(false) }
    var showWrongTitleSheet by remember { mutableStateOf(false) }
    var showLayoutSheet by remember { mutableStateOf(false) }
    var showBatchDownloadDialog by remember { mutableStateOf(false) }
    var showRemoveAllDownloadsDialog by remember { mutableStateOf(false) }
    val playingScope = rememberCoroutineScope()
    var isFetchingDlServers by remember { mutableStateOf(false) }
    var dlServerPromptError by remember { mutableStateOf<String?>(null) }
    var dlTargetItems by remember { mutableStateOf<List<ExtensionMediaItem>>(emptyList()) }
    var dlTargetLinks by remember { mutableStateOf<List<ExtensionStreamLink>>(emptyList()) }
    var dlTargetIsBatch by remember { mutableStateOf(false) }

    // Sub/dub filter applies before season/chunking so seasons, ranges, counts and
    // batch-download scope all reflect it. Chips only appear when both classes exist;
    // if the selected class disappears (source/show change) fall back to All.
    val hasSubbed = remember(onlineItems) { onlineItems.any { it.subDubClass() == SubDubFilter.SUBBED } }
    val hasDubbed = remember(onlineItems) { onlineItems.any { it.subDubClass() == SubDubFilter.DUBBED } }
    val showSubDubFilter = isAnime && hasSubbed && hasDubbed
    val effectiveSubDubFilter = when {
        !showSubDubFilter -> SubDubFilter.ALL
        subDubFilter == SubDubFilter.SUBBED && !hasSubbed -> SubDubFilter.ALL
        subDubFilter == SubDubFilter.DUBBED && !hasDubbed -> SubDubFilter.ALL
        else -> subDubFilter
    }
    val subDubFiltered = remember(onlineItems, effectiveSubDubFilter) {
        if (effectiveSubDubFilter == SubDubFilter.ALL) onlineItems
        else onlineItems.filter { it.subDubClass() == effectiveSubDubFilter }
    }

    val distinctSeasons = remember(subDubFiltered) {
        subDubFiltered.mapNotNull { it.season }.distinct().sorted()
    }
    val effectiveSeason = remember(distinctSeasons, selectedSeason) {
        when {
            distinctSeasons.size <= 1 -> null
            selectedSeason != null && selectedSeason in distinctSeasons -> selectedSeason
            else -> distinctSeasons.firstOrNull()
        }
    }
    val seasonFiltered = remember(subDubFiltered, effectiveSeason) {
        if (effectiveSeason == null) subDubFiltered
        else subDubFiltered.filter { it.season == effectiveSeason }
    }
    val orderedItems = remember(seasonFiltered, isDescending) {
        if (isDescending) seasonFiltered.reversed() else seasonFiltered
    }
    val chunkSize = if (isAnime) 12 else 50
    val chunks = remember(orderedItems, chunkSize) {
        if (orderedItems.isEmpty()) emptyList() else orderedItems.chunked(chunkSize)
    }
    val safeChunkIdx = selectedChunkIdx.coerceIn(0, (chunks.size - 1).coerceAtLeast(0))
    val visibleOnline = chunks.getOrNull(safeChunkIdx).orEmpty()

    val mediaDownloads = remember(downloadsMap, mediaKey, isAnime) {
        downloadsMap.values
            .filter {
                it.mediaKey == mediaKey &&
                    it.isAnime == isAnime &&
                    it.status == ExtensionDownloadStatus.COMPLETED
            }
            .sortedBy { it.itemNumber }
    }

    if (showSourceSheet) {
        SourcePickerBottomSheet(
            isAnime = isAnime,
            sources = sources,
            activeSource = activeSource,
            autoSelect = autoSelect,
            onToggleAutoSelect = onToggleAutoSelect,
            onSelectSource = { src ->
                showSourceSheet = false
                onSelectSource(src)
            },
            onManageReposClick = {
                showSourceSheet = false
                onManageReposClick()
            },
            onDismiss = { showSourceSheet = false }
        )
    }

    if (showWrongTitleSheet && activeSource != null) {
        WrongTitleBottomSheet(
            initialQuery = mediaTitle,
            source = activeSource,
            repository = repository,
            onPickCard = { card ->
                showWrongTitleSheet = false
                onWrongTitlePicked(card)
            },
            onDismiss = { showWrongTitleSheet = false }
        )
    }

    if (showLayoutSheet) {
        TileLayoutSettingsSheet(
            selectedDensity = tileDensity,
            onSelectDensity = {
                tileDensity = it
                showLayoutSheet = false
            },
            onDismiss = { showLayoutSheet = false }
        )
    }

    if (showRemoveAllDownloadsDialog && mediaDownloads.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showRemoveAllDownloadsDialog = false },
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
                    "Delete all ${mediaDownloads.size} downloaded " +
                        "${if (isAnime) "episodes" else "chapters"} of \"$mediaTitle\" " +
                        "from storage? This cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        repository.deleteDownloads(mediaDownloads.map { it.key })
                        showRemoveAllDownloadsDialog = false
                    }
                ) { Text("Remove all") }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveAllDownloadsDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showBatchDownloadDialog && activeSource != null) {
        AlertDialog(
            onDismissRequest = { showBatchDownloadDialog = false },
            title = { Text(if (isAnime) "Download Episodes" else "Download Chapters") },
            text = {
                Text(
                    "Queue ${visibleOnline.size} ${if (isAnime) "episodes" else "chapters"} in this range from ${activeSource.name}?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBatchDownloadDialog = false
                        if (!isAnime) {
                            visibleOnline.forEach { item ->
                                repository.enqueueDownload(
                                    extension = activeSource,
                                    mediaKey = mediaKey,
                                    mediaTitle = mediaTitle,
                                    item = item,
                                    isAnime = false,
                                    posterUrl = posterUrl,
                                    mediaKind = mediaKind,
                                )
                            }
                        } else {
                            val firstEp = visibleOnline.firstOrNull() ?: return@Button
                            val snapshotBatch = visibleOnline.toList()
                            playingScope.launch {
                                isFetchingDlServers = true
                                dlServerPromptError = null
                                repository.loadStreamLinks(activeSource, firstEp.url)
                                    .onSuccess { links ->
                                        if (links.isEmpty()) {
                                            dlServerPromptError = "No downloadable servers found for Ep ${firstEp.number}."
                                        } else {
                                            dlTargetItems = snapshotBatch
                                            dlTargetLinks = links
                                            dlTargetIsBatch = true
                                        }
                                    }
                                    .onFailure { err ->
                                        dlServerPromptError = err.message ?: "Failed loading download servers."
                                    }
                                isFetchingDlServers = false
                            }
                        }
                    }
                ) {
                    Text(if (isAnime) "Select Server (${visibleOnline.size})" else "Download All (${visibleOnline.size})")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDownloadDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (isFetchingDlServers) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Fetching Download Servers") },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Text("Extracting servers & quality links…")
                }
            }
        )
    }

    dlServerPromptError?.let { msg ->
        AlertDialog(
            onDismissRequest = { dlServerPromptError = null },
            title = { Text("Download Server Error") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { dlServerPromptError = null }) { Text("OK") }
            }
        )
    }

    if (activeSource != null && dlTargetItems.isNotEmpty() && dlTargetLinks.isNotEmpty()) {
        val firstEp = dlTargetItems.first()
        ServerSelectorBottomSheet(
            episodeNumber = firstEp.number,
            episodeTitle = firstEp.title,
            links = dlTargetLinks,
            initialRemember = repository.getRememberedDownloadServer(activeSource.id, mediaKey) != null,
            headerLabel = if (dlTargetIsBatch) {
                "Download All (${dlTargetItems.size} eps)"
            } else {
                "Download · Episode ${firstEp.number}"
            },
            isDownloadMode = true,
            onSelectServer = { chosenLink, rememberChoice ->
                if (rememberChoice) {
                    repository.setRememberedDownloadServer(activeSource.id, mediaKey, chosenLink.name)
                } else {
                    repository.setRememberedDownloadServer(activeSource.id, mediaKey, null)
                }
                val batch = dlTargetItems
                dlTargetItems = emptyList()
                dlTargetLinks = emptyList()
                batch.forEachIndexed { idx, epItem ->
                    repository.enqueueDownload(
                        extension = activeSource,
                        mediaKey = mediaKey,
                        mediaTitle = mediaTitle,
                        item = epItem,
                        isAnime = true,
                        posterUrl = posterUrl,
                        preferredLink = if (idx == 0) chosenLink else null,
                        preferredServerName = chosenLink.name,
                        mediaKind = mediaKind,
                    )
                }
            },
            onDismiss = {
                dlTargetItems = emptyList()
                dlTargetLinks = emptyList()
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Blurred header + compact poster + status pill + title + Track/Custom List
        item(key = "playing_header") {
            PlayingHeaderSection(
                mediaTitle = mediaTitle,
                posterUrl = posterUrl,
                backdropUrl = fallbackBackdropUrl ?: posterUrl,
                posterExtensionId = posterExtensionId,
                statusLabel = statusLabel,
                trackLabel = trackLabel,
                trackActive = trackActive,
                customListLabel = customListLabel,
                inCustomList = inCustomList,
                topStatusPadding = topContentSpacer,
                onCoverClick = onCoverClick,
                onTrackClick = onTrackClick,
                onCustomListClick = onCustomListClick
            )
        }

        // Source selector card ("Found: ..." + "Wrong Title?")
        item(key = "source_selector") {
            UnifiedSourceSelectorCard(
                isAnime = isAnime,
                activeSource = activeSource,
                hasSources = sources.isNotEmpty(),
                matchedShowTitle = matchedShowTitle,
                isSearching = isSearchingSource,
                errorText = loadError,
                onOpenSourcePicker = { showSourceSheet = true },
                onShieldClick = onShieldClick,
                onTuneClick = onManageReposClick,
                onWrongTitleClick = { if (activeSource != null) showWrongTitleSheet = true },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // Online N | Downloaded N + batch download + tile settings
        if (activeSource != null) {
            item(key = "controls_bar") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OnlineDownloadedSegment(
                            onlineCount = onlineItems.size,
                            downloadedCount = mediaDownloads.size,
                            selectedSegment = selectedSegment,
                            onSelect = { selectedSegment = it },
                            modifier = Modifier.weight(1f)
                        )
                        RoundedIconActionSquare(
                            icon = Icons.Outlined.FileDownload,
                            contentDescription = "Batch download",
                            onClick = { if (visibleOnline.isNotEmpty()) showBatchDownloadDialog = true }
                        )
                        RoundedIconActionSquare(
                            icon = Icons.Default.Tune,
                            contentDescription = "Display settings",
                            onClick = { showLayoutSheet = true }
                        )
                    }

                    if (selectedSegment == 0 && onlineItems.isNotEmpty()) {
                        SeasonRangeSortBar(
                            isAnime = isAnime,
                            seasons = distinctSeasons,
                            selectedSeason = effectiveSeason,
                            onSelectSeason = {
                                selectedSeason = it
                                selectedChunkIdx = 0
                            },
                            chunks = chunks,
                            selectedChunkIdx = safeChunkIdx,
                            onSelectChunk = { selectedChunkIdx = it },
                            isDescending = isDescending,
                            onToggleSort = {
                                isDescending = !isDescending
                                selectedChunkIdx = 0
                            },
                            showSubDubFilter = showSubDubFilter,
                            subDubFilter = effectiveSubDubFilter,
                            onSelectSubDub = {
                                subDubFilter = it
                                selectedChunkIdx = 0
                            },
                            totalCount = seasonFiltered.size
                        )
                    }
                }
            }
        }

        if (selectedSegment == 1) {
            if (mediaDownloads.isEmpty()) {
                item(key = "empty_downloads") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDownload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "No downloaded ${if (isAnime) "episodes" else "chapters"} yet",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Button(onClick = { selectedSegment = 0 }) {
                                Text("Switch to Online")
                            }
                        }
                    }
                }
            } else {
                item(key = "remove_all_downloads") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${mediaDownloads.size} downloaded",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showRemoveAllDownloadsDialog = true }) {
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
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                items(mediaDownloads, key = { "dl_${it.key}" }) { dl ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onDownloadedItemClick(dl) }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dl.itemNumber.toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dl.itemTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Saved offline · Ready to ${if (isAnime) "watch" else "read"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = { repository.deleteDownload(dl.key) }) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Delete download",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        } else if (activeSource != null) {
            if (isSearchingSource && onlineItems.isEmpty()) {
                item(key = "loading_items") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                items(
                    items = visibleOnline,
                    key = { "${it.number}_${it.url.hashCode()}" }
                ) { item ->
                    val dlKey = repository.buildDownloadKey(
                        extensionId = activeSource.id,
                        mediaKey = mediaKey,
                        isAnime = isAnime,
                        itemUrl = item.url,
                        number = item.number
                    )
                    val dlEntry = downloadsMap[dlKey]
                    val nextNum = if (currentProgress > 0) currentProgress + 1 else 1
                    val isWatchingNow = item.number == nextNum
                    val isCompleted = currentProgress > 0 && item.number <= currentProgress

                    ExpressiveMediaEntryCard(
                        item = item,
                        isAnime = isAnime,
                        sourceName = activeSource.name,
                        fallbackThumbnailUrl = fallbackBackdropUrl ?: posterUrl,
                        posterExtensionId = posterExtensionId,
                        density = tileDensity,
                        isCurrent = isWatchingNow,
                        isCompleted = isCompleted,
                        downloadEntry = dlEntry,
                        onClick = { onOnlineItemClick(item, activeSource.name) },
                        onLongClick = { onOnlineItemLongClick(item, activeSource.name) },
                        onDownloadClick = {
                            if (dlEntry?.status == ExtensionDownloadStatus.COMPLETED) {
                                repository.deleteDownload(dlKey)
                            } else if (!isAnime) {
                                repository.enqueueDownload(
                                    extension = activeSource,
                                    mediaKey = mediaKey,
                                    mediaTitle = mediaTitle,
                                    item = item,
                                    isAnime = false,
                                    posterUrl = posterUrl,
                                    mediaKind = mediaKind,
                                )
                            } else {
                                playingScope.launch {
                                    isFetchingDlServers = true
                                    dlServerPromptError = null
                                    repository.loadStreamLinks(activeSource, item.url)
                                        .onSuccess { links ->
                                            if (links.isEmpty()) {
                                                dlServerPromptError = "No downloadable servers found for Ep ${item.number}."
                                            } else {
                                                dlTargetItems = listOf(item)
                                                dlTargetLinks = links
                                                dlTargetIsBatch = false
                                            }
                                        }
                                        .onFailure { err ->
                                            dlServerPromptError = err.message ?: "Failed loading download servers."
                                        }
                                    isFetchingDlServers = false
                                }
                            }
                        },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayingHeaderSection(
    mediaTitle: String,
    posterUrl: String?,
    backdropUrl: String?,
    posterExtensionId: String?,
    statusLabel: String,
    trackLabel: String,
    trackActive: Boolean,
    customListLabel: String,
    inCustomList: Boolean,
    topStatusPadding: Boolean,
    onCoverClick: () -> Unit,
    onTrackClick: () -> Unit,
    onCustomListClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.35f),
                        Color.Transparent
                    )
                )
            )
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = posterExtensionId?.let { ExtensionImageRequest(backdropUrl, it) } ?: backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.18f)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.background.copy(alpha = 0.25f),
                                MaterialTheme.colorScheme.background.copy(alpha = 0.85f),
                                MaterialTheme.colorScheme.background
                            )
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (topStatusPadding) Modifier.statusBarsPadding().padding(top = 56.dp) else Modifier.padding(top = 12.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    shadowElevation = 8.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .width(114.dp)
                        .height(162.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(onClick = onCoverClick)
                ) {
                    if (!posterUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = posterExtensionId?.let { ExtensionImageRequest(posterUrl, it) } ?: posterUrl,
                            contentDescription = mediaTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (statusLabel.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f),
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Text(
                        text = mediaTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Track + Custom List action pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PlayingQuickActionButton(
                    icon = if (trackActive) Icons.Default.CheckCircle else Icons.Default.TrackChanges,
                    label = trackLabel,
                    active = trackActive,
                    onClick = onTrackClick,
                    modifier = Modifier.weight(1f)
                )
                PlayingQuickActionButton(
                    icon = if (inCustomList) Icons.Default.BookmarkAdded else Icons.Outlined.BookmarkAdd,
                    label = customListLabel,
                    active = inCustomList,
                    onClick = onCustomListClick,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PlayingQuickActionButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.52f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (active) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
            }
        ),
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun UnifiedSourceSelectorCard(
    isAnime: Boolean,
    activeSource: ExtensionItem?,
    hasSources: Boolean,
    matchedShowTitle: String?,
    isSearching: Boolean,
    errorText: String?,
    onOpenSourcePicker: () -> Unit,
    onShieldClick: () -> Unit,
    onTuneClick: () -> Unit,
    onWrongTitleClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenSourcePicker),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.size(38.dp)
                ) {
                    if (!activeSource?.iconUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = activeSource?.iconUrl,
                            contentDescription = activeSource?.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Extension,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = activeSource?.name?.uppercase()
                            ?: if (hasSources) "SELECT SOURCE" else "NO ${if (isAnime) "ANIME" else "MANGA"} SOURCE INSTALLED",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (activeSource != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                            ) {
                                Text(
                                    text = activeSource.engine.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = activeSource.language,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (activeSource.isNsfw) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        text = "18+",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = if (hasSources) "Tap to choose source" else "Tap to install extensions & repos",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Icon(
                    imageVector = Icons.Default.UnfoldMore,
                    contentDescription = "Switch source",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                if (activeSource != null) {
                    IconButton(onClick = onShieldClick, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = "Open source website",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onTuneClick, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Extension settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (activeSource != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val statusText = when {
                        errorText != null -> errorText
                        isSearching && matchedShowTitle.isNullOrBlank() -> "Searching ${activeSource.name}…"
                        !matchedShowTitle.isNullOrBlank() -> "Found: $matchedShowTitle"
                        else -> "Tap Wrong Title to search manually"
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (errorText != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onWrongTitleClick)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Wrong Title?",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineDownloadedSegment(
    onlineCount: Int,
    downloadedCount: Int,
    selectedSegment: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
        modifier = modifier.height(40.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            listOf(
                0 to "Online $onlineCount",
                1 to "Downloaded $downloadedCount"
            ).forEach { (idx, label) ->
                val selected = selectedSegment == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.90f)
                            else Color.Transparent
                        )
                        .clickable { onSelect(idx) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun RoundedIconActionSquare(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SeasonRangeSortBar(
    isAnime: Boolean,
    seasons: List<Int>,
    selectedSeason: Int?,
    onSelectSeason: (Int?) -> Unit,
    chunks: List<List<ExtensionMediaItem>>,
    selectedChunkIdx: Int,
    onSelectChunk: (Int) -> Unit,
    isDescending: Boolean,
    onToggleSort: () -> Unit,
    showSubDubFilter: Boolean = false,
    subDubFilter: SubDubFilter = SubDubFilter.ALL,
    onSelectSubDub: (SubDubFilter) -> Unit = {},
    totalCount: Int
) {
    var showSeasonMenu by remember { mutableStateOf(false) }
    var showRangeMenu by remember { mutableStateOf(false) }
    val unitPrefix = if (isAnime) "Ep" else "Ch"

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (seasons.size > 1 || selectedSeason != null) {
                Box {
                    FilterDropdownPill(
                        label = selectedSeason?.let { "Season $it" } ?: "All Seasons",
                        showArrow = true,
                        onClick = { showSeasonMenu = true }
                    )
                    DropdownMenu(expanded = showSeasonMenu, onDismissRequest = { showSeasonMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("All Seasons") },
                            onClick = { showSeasonMenu = false; onSelectSeason(null) }
                        )
                        seasons.forEach { s ->
                            DropdownMenuItem(
                                text = { Text("Season $s") },
                                trailingIcon = if (s == selectedSeason) { { Icon(Icons.Default.Check, null) } } else null,
                                onClick = { showSeasonMenu = false; onSelectSeason(s) }
                            )
                        }
                    }
                }
            }

            if (chunks.isNotEmpty()) {
                val activeChunk = chunks.getOrElse(selectedChunkIdx) { chunks.first() }
                val firstNum = activeChunk.firstOrNull()?.number ?: 1
                val lastNum = activeChunk.lastOrNull()?.number ?: activeChunk.size
                Box {
                    FilterDropdownPill(
                        label = "$unitPrefix $firstNum–$lastNum",
                        showArrow = chunks.size > 1,
                        onClick = { if (chunks.size > 1) showRangeMenu = true }
                    )
                    DropdownMenu(expanded = showRangeMenu, onDismissRequest = { showRangeMenu = false }) {
                        chunks.forEachIndexed { idx, chunk ->
                            val a = chunk.firstOrNull()?.number ?: (idx + 1)
                            val b = chunk.lastOrNull()?.number ?: a
                            DropdownMenuItem(
                                text = { Text("$unitPrefix $a–$b") },
                                trailingIcon = if (idx == selectedChunkIdx) { { Icon(Icons.Default.Check, null) } } else null,
                                onClick = { showRangeMenu = false; onSelectChunk(idx) }
                            )
                        }
                    }
                }
            }

            FilterDropdownPill(
                label = if (isDescending) "Descending" else "Ascending",
                showArrow = false,
                onClick = onToggleSort
            )

            if (showSubDubFilter) {
                SubDubSegmentedPill(
                    selected = subDubFilter,
                    onSelect = onSelectSubDub,
                )
            }
        }

        Text(
            text = "$totalCount ${if (isAnime) "episodes" else "chapters"}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/**
 * All/Sub/Dub as ONE connected segmented pill (same outer pill styling
 * as the Ascending/Descending toggle beside it): a single stadium
 * container, the selected segment filled.
 */
@Composable
private fun SubDubSegmentedPill(
    selected: SubDubFilter,
    onSelect: (SubDubFilter) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.48f),
        border = BorderStroke(
            0.8.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
        ),
        modifier = Modifier.height(34.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SubDubFilter.entries.forEach { filter ->
                val isSelected = selected == filter
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(17.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary
                            else Color.Transparent
                        )
                        .clickable { onSelect(filter) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = filter.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterDropdownPill(
    label: String,
    showArrow: Boolean,
    onClick: () -> Unit,
    selected: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.48f)
        },
        border = BorderStroke(
            0.8.dp,
            if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
            }
        ),
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            if (showArrow) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ExpressiveMediaEntryCard(
    item: ExtensionMediaItem,
    isAnime: Boolean,
    sourceName: String,
    fallbackThumbnailUrl: String?,
    posterExtensionId: String?,
    density: EntryTileDensity,
    isCurrent: Boolean,
    isCompleted: Boolean,
    downloadEntry: ExtensionDownloadEntry?,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onDownloadClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val unit = if (isAnime) "EP" else "CH"
    val accentBg = if (isCurrent) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val accentFg = if (isCurrent) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary
    val thumbUrl = item.thumbnailUrl ?: if (isAnime) fallbackThumbnailUrl else null
    val thumbModel: Any? = if (thumbUrl != null && item.thumbnailUrl == null && posterExtensionId != null) {
        ExtensionImageRequest(thumbUrl, posterExtensionId)
    } else {
        thumbUrl
    }
    val showThumb = density != EntryTileDensity.MINIMAL && thumbModel != null
    val showDesc = density == EntryTileDensity.DETAILED && item.description.isNotBlank()

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isCompleted && !isCurrent) 0.35f else 0.52f),
        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (isCompleted && !isCurrent) 0.68f else 1f)
            .clip(RoundedCornerShape(22.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (showThumb) {
                    Box(
                        modifier = Modifier
                            .width(118.dp)
                            .height(74.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    ) {
                        AsyncImage(
                            model = thumbModel,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = accentBg,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                        ) {
                            Text(
                                text = "$unit ${item.number}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = accentFg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isCurrent) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.primaryContainer
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = item.number.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.onTertiary
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            }
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (density == EntryTileDensity.MINIMAL) 1 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (showDesc) {
                        Text(
                            text = item.description.trim(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                    border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDownloadClick)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        when (downloadEntry?.status) {
                            ExtensionDownloadStatus.QUEUED,
                            ExtensionDownloadStatus.DOWNLOADING -> {
                                CircularProgressIndicator(
                                    progress = { downloadEntry.progress.coerceIn(0.05f, 1f) },
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            ExtensionDownloadStatus.COMPLETED -> {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Downloaded",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = Icons.Outlined.FileDownload,
                                    contentDescription = "Download",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (density != EntryTileDensity.MINIMAL) {
                val pills = buildList {
                    if (isCurrent) {
                        add(Triple(if (isAnime) "Watching" else "Reading", null, MaterialTheme.colorScheme.tertiary to MaterialTheme.colorScheme.onTertiary))
                    } else if (isCompleted) {
                        add(Triple(if (isAnime) "Watched" else "Read", null, MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer))
                    }
                    val sub = item.subtitle.takeIf { it.isNotBlank() && !it.equals(sourceName, ignoreCase = true) }
                    if (sub != null) {
                        add(Triple(sub, null, MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer))
                    }
                    item.runtimeMinutes?.takeIf { it > 0 }?.let { mins ->
                        add(Triple("${mins}m", null, MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer))
                    }
                    item.airDate?.takeIf { it.isNotBlank() }?.let { date ->
                        add(Triple(date, Icons.Default.CalendarToday, MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer))
                    }
                }
                if (pills.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        pills.forEachIndexed { idx, (label, icon, colorsPair) ->
                            val startRadius = if (idx == 0) 14.dp else 4.dp
                            val endRadius = if (idx == pills.lastIndex) 14.dp else 4.dp
                            Surface(
                                shape = RoundedCornerShape(
                                    topStart = startRadius,
                                    bottomStart = startRadius,
                                    topEnd = endRadius,
                                    bottomEnd = endRadius
                                ),
                                color = colorsPair.first
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (icon != null) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = colorsPair.second,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = colorsPair.second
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourcePickerBottomSheet(
    isAnime: Boolean,
    sources: List<ExtensionItem>,
    activeSource: ExtensionItem?,
    autoSelect: Boolean,
    onToggleAutoSelect: (Boolean) -> Unit,
    onSelectSource: (ExtensionItem) -> Unit,
    onManageReposClick: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isAnime) "Select Anime Source" else "Select Manga Source",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Recommended sources appear first",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(6.dp))
                    Switch(checked = autoSelect, onCheckedChange = onToggleAutoSelect)
                }
            }

            if (sources.isEmpty()) {
                Text(
                    text = "No ${if (isAnime) "anime" else "manga"} extensions installed yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                sources.forEach { src ->
                    val selected = activeSource?.id == src.id
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectSource(src) }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.size(36.dp)
                            ) {
                                if (!src.iconUrl.isNullOrBlank()) {
                                    AsyncImage(model = src.iconUrl, contentDescription = src.name, contentScale = ContentScale.Crop)
                                } else {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Extension, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(src.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                    if (src.recommended) {
                                        Icon(Icons.Default.Star, contentDescription = "Recommended", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                                    }
                                }
                                Text("${src.engine.displayName} · ${src.language} · ${src.version}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (selected) {
                                Icon(Icons.Default.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            HorizontalDivider()
            Button(onClick = onManageReposClick, modifier = Modifier.fillMaxWidth()) {
                Text("Open Extension & Repository Settings")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WrongTitleBottomSheet(
    initialQuery: String,
    source: ExtensionItem,
    repository: ExtensionRepository,
    onPickCard: (ExtensionCatalogCard) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var searchTrigger by remember { mutableIntStateOf(0) }
    var isGridView by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<ExtensionCatalogCard>>(emptyList()) }
    val scope = rememberCoroutineScope()

    fun runSearch() {
        val clean = query.trim()
        if (clean.isEmpty()) return
        scope.launch {
            isLoading = true
            errorMsg = null
            repository.getCatalog(source, ExtensionFilterMode.CUSTOM, query = clean)
                .onSuccess { results = it }
                .onFailure { err -> errorMsg = "${source.name}: ${err.message}" }
            isLoading = false
        }
    }

    LaunchedEffect(source.id, searchTrigger) {
        runSearch()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(480.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Wrong Title? Search ${source.name}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                    OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Enter alternate title…") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { searchTrigger++ }),
                    trailingIcon = {
                        IconButton(onClick = { searchTrigger++ }) {
                            Icon(Icons.Default.Search, contentDescription = "Search")
                        }
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f)
                )
                RoundedIconActionSquare(
                    icon = if (isGridView) Icons.Default.ViewList else Icons.Default.GridView,
                    contentDescription = "Toggle grid/list",
                    onClick = { isGridView = !isGridView }
                )
            }

            when {
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                errorMsg != null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(errorMsg.orEmpty(), color = MaterialTheme.colorScheme.error)
                    }
                }
                results.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No matches returned by ${source.name}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                isGridView -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(results, key = { it.id }) { card ->
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onPickCard(card) },
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(132.dp)
                                ) {
                                    if (!card.coverUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = ExtensionImageRequest(card.coverUrl, source.id),
                                            contentDescription = card.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Text(
                                    text = card.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(results, key = { it.id }) { card ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onPickCard(card) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier
                                            .width(46.dp)
                                            .height(64.dp)
                                    ) {
                                        if (!card.coverUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = ExtensionImageRequest(card.coverUrl, source.id),
                                                contentDescription = card.title,
                                                contentScale = ContentScale.Crop
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(card.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(card.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TileLayoutSettingsSheet(
    selectedDensity: EntryTileDensity,
    onSelectDensity: (EntryTileDensity) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Episode / Chapter Card Style",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            EntryTileDensity.entries.forEach { density ->
                val selected = density == selectedDensity
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelectDensity(density) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(density.label, fontWeight = FontWeight.Bold)
                            Text(
                                text = when (density) {
                                    EntryTileDensity.DETAILED -> "16:9 thumbnails, description & status pills"
                                    EntryTileDensity.SIMPLE -> "Thumbnails & status pills without overview"
                                    EntryTileDensity.MINIMAL -> "Compact numbered tiles"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selected) Icon(Icons.Default.Check, contentDescription = null)
                    }
                }
            }
        }
    }
}

/**
 * AnymeX-style Server / Quality selector sheet shown before launching the built-in VideoPlayer
 * when multiple extracted stream links exist or no remembered server matches.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerSelectorBottomSheet(
    episodeNumber: Int,
    episodeTitle: String,
    links: List<ExtensionStreamLink>,
    initialRemember: Boolean,
    onSelectServer: (link: ExtensionStreamLink, rememberServer: Boolean) -> Unit,
    onDismiss: () -> Unit,
    headerLabel: String = "Episode $episodeNumber",
    isDownloadMode: Boolean = false,
) {
    var rememberChoice by remember(episodeNumber, isDownloadMode) { mutableStateOf(initialRemember) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isDownloadMode) Icons.Outlined.FileDownload else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = headerLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                if (episodeTitle.isNotBlank()) {
                    Text(
                        text = episodeTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { rememberChoice = !rememberChoice }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.BookmarkBorder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Remember Server",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Auto-select this server quality for this anime",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Checkbox(
                        checked = rememberChoice,
                        onCheckedChange = { rememberChoice = it }
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(links) { link ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectServer(link, rememberChoice) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val label = buildString {
                                    append("[${link.name.uppercase()}]")
                                    if (link.quality.isNotBlank() && link.quality != "0p") {
                                        append(" (${link.quality})")
                                    }
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ClosedCaption,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = link.subtitleCount.toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }

                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
