package com.anisync.android.presentation.details

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.anisync.android.domain.Result
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionStatus
import com.anisync.android.extension.ExtensionStreamCategory
import com.anisync.android.extension.ExtensionStreamLink
import com.anisync.android.extension.ExtensionType
import com.anisync.android.extension.TrackerProvider
import com.anisync.android.presentation.components.MediaArtworkThemeOverride
import com.anisync.android.presentation.details.components.AnymeXCommentsPanel
import com.anisync.android.presentation.details.components.AnymeXDetailsFloatingBar
import com.anisync.android.presentation.details.components.AnymeXPlayingTabContent
import com.anisync.android.presentation.details.components.DetailsBottomTab
import com.anisync.android.presentation.details.components.ServerSelectorBottomSheet
import com.anisync.android.presentation.extensions.ExtensionSettingsViewModel
import com.anisync.android.tracker.TrackerMediaItem
import com.anisync.android.tracker.TrackerSyntheticRegistry
import com.anisync.android.tracker.TrackerUserEntry
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full AnymeX-style Details & Watching/Reading screen powered by Yugen's tracker engines
 * (Kitsu, MyAnimeList, MangaBaka, Shikimori), complete with dynamic banner color extraction,
 * library progress syncing, and CloudStream / Mihon / LNReader extension playback.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackerDetailsScreen(
    providerName: String,
    externalId: String,
    mediaKindName: String,
    onBackClick: () -> Unit,
    onOpenExtensionSettings: () -> Unit,
    onPlayEpisode: (
        mediaId: Int,
        title: String,
        episodeNumber: Int,
        streamUrl: String,
        referer: String,
        origin: String,
        userAgent: String,
    ) -> Unit,
    onReadChapter: (
        mediaId: Int,
        title: String,
        chapterNumber: Int,
        sourceName: String,
        chapterUrl: String,
    ) -> Unit,
    onReadNovel: (
        mediaId: Int,
        title: String,
        chapterNumber: Int,
        sourceName: String,
        chapterUrl: String,
    ) -> Unit,
    viewModel: ExtensionSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val hub = viewModel.trackerHubRepository

    val provider = remember(providerName) {
        TrackerProvider.entries.firstOrNull { it.name == providerName } ?: TrackerProvider.MAL
    }
    val initialMode = remember(mediaKindName) {
        AppContentMode.entries.firstOrNull { it.name == mediaKindName } ?: AppContentMode.ANIME
    }

    val allExtensions by viewModel.repository.extensions.collectAsState()
    val downloadsMap by viewModel.repository.downloads.collectAsState()
    val showNsfw by viewModel.repository.showNsfwExtensions.collectAsState()
    val librariesMap by hub.librariesMap.collectAsState()

    var selectedTab by rememberSaveable { mutableStateOf(DetailsBottomTab.INFO) }
    var media by remember { mutableStateOf<TrackerMediaItem?>(null) }
    var isLoadingDetails by remember { mutableStateOf(true) }
    var detailsError by remember { mutableStateOf<String?>(null) }
    var extractedColorHex by rememberSaveable(providerName, externalId, mediaKindName) {
        mutableStateOf<String?>(null)
    }
    var showTrackSheet by remember { mutableStateOf(false) }

    val effectiveMode = media?.mediaKind ?: initialMode
    val isAnime = effectiveMode == AppContentMode.ANIME || effectiveMode == AppContentMode.TV_MOVIE
    val isNovel = effectiveMode == AppContentMode.NOVEL

    val syntheticMediaId = remember(provider, externalId, effectiveMode) {
        TrackerSyntheticRegistry.register(provider, externalId, effectiveMode)
    }
    val mediaKey = remember(provider, externalId, effectiveMode) {
        "trk_${provider.name}_${effectiveMode.name}_$externalId"
    }

    val trackedEntry = remember(librariesMap, provider, externalId, effectiveMode) {
        val list = librariesMap[provider].orEmpty()
        list.firstOrNull { it.externalId == externalId && it.mediaKind == effectiveMode }
            ?: list.firstOrNull { it.externalId == externalId }
    }

    LaunchedEffect(provider, externalId, initialMode) {
        isLoadingDetails = true
        detailsError = null
        when (val res = hub.fetchDetails(provider, externalId, initialMode)) {
            is Result.Success -> media = res.data
            is Result.Error -> detailsError = res.message
        }
        isLoadingDetails = false
    }

    val artworkForPalette = media?.coverUrl ?: media?.posterUrl
    LaunchedEffect(artworkForPalette) {
        val url = artworkForPalette ?: return@LaunchedEffect
        val hex = extractTrackerDominantHex(context, url)
        if (hex != null) extractedColorHex = hex
    }

    val installedSources = remember(allExtensions, isAnime, isNovel, showNsfw, effectiveMode) {
        val wantType = when {
            isAnime -> ExtensionType.ANIME
            isNovel -> ExtensionType.NOVEL
            else -> ExtensionType.MANGA
        }
        allExtensions
            .filter {
                it.type == wantType &&
                    it.status != ExtensionStatus.AVAILABLE &&
                    (showNsfw || !it.isNsfw) &&
                    (!isAnime || it.engine != ExtensionEngine.CLOUDSTREAM ||
                        it.streamCategory == if (effectiveMode == AppContentMode.TV_MOVIE) {
                            ExtensionStreamCategory.TV_MOVIE
                        } else {
                            ExtensionStreamCategory.ANIME
                        })
            }
            .sortedWith(
                compareByDescending<ExtensionItem> { it.recommended }
                    .thenBy { it.name }
            )
    }

    var autoSelectSource by rememberSaveable { mutableStateOf(true) }
    var selectedSourceId by rememberSaveable { mutableStateOf<String?>(null) }
    val activeSource = remember(installedSources, selectedSourceId, autoSelectSource) {
        installedSources.firstOrNull { it.id == selectedSourceId }
            ?: installedSources.firstOrNull()
    }

    var matchedCatalogTitle by remember { mutableStateOf<String?>(null) }
    var matchedCatalogUrl by remember { mutableStateOf<String?>(null) }
    var isSearchingSource by remember { mutableStateOf(false) }
    var sourceError by remember { mutableStateOf<String?>(null) }
    var onlineItems by remember { mutableStateOf<List<ExtensionMediaItem>>(emptyList()) }

    val titleVariants = remember(media) {
        val m = media ?: return@remember emptyList()
        buildList {
            add(m.title)
            m.altTitle?.takeIf { it.isNotBlank() && it != m.title }?.let(::add)
            addAll(m.synonyms)
        }.distinct()
    }

    LaunchedEffect(activeSource?.id, media?.externalId, matchedCatalogUrl) {
        val source = activeSource
        val m = media
        if (source == null || m == null) {
            onlineItems = emptyList()
            matchedCatalogTitle = null
            return@LaunchedEffect
        }
        isSearchingSource = true
        sourceError = null
        val targetUrl = matchedCatalogUrl ?: run {
            viewModel.repository.getSavedShowUrl(source.id, syntheticMediaId)
                ?: viewModel.repository.findBestCatalogMatchUrl(source, syntheticMediaId, titleVariants).getOrNull()
        }
        if (targetUrl.isNullOrBlank()) {
            onlineItems = emptyList()
            matchedCatalogTitle = null
            sourceError = "No match for \"${m.title}\" in ${source.name}. Tap 'Wrong Title?' to search manually."
            isSearchingSource = false
            return@LaunchedEffect
        }

        viewModel.repository.getDetailsFromExtension(
            extension = source,
            itemUrl = targetUrl,
            fallbackTitle = matchedCatalogTitle ?: m.title,
            fallbackCover = m.posterUrl,
        ).onSuccess { detail ->
            matchedCatalogTitle = detail.title
            onlineItems = if (isAnime) {
                detail.items.map { ep ->
                    ep.copy(thumbnailUrl = ep.thumbnailUrl ?: m.coverUrl ?: m.posterUrl)
                }
            } else detail.items
            if (!isAnime) {
                viewModel.repository.rememberChapterSequence(source.name, detail.items)
            }
        }.onFailure { err ->
            onlineItems = emptyList()
            sourceError = "${source.name}: ${err.message}"
        }
        isSearchingSource = false
    }

    var serverSheetItem by remember { mutableStateOf<ExtensionMediaItem?>(null) }
    var serverSheetLinks by remember { mutableStateOf<List<ExtensionStreamLink>>(emptyList()) }
    var serverFetchBusy by remember { mutableStateOf(false) }

    val launchItem: (ExtensionMediaItem, Boolean) -> Unit = { item, bypassRemembered ->
        val src = activeSource
        val mTitle = media?.title ?: provider.label
        val dlKey = src?.let {
            viewModel.repository.buildDownloadKey(
                extensionId = it.id,
                mediaKey = mediaKey,
                isAnime = isAnime,
                itemUrl = item.url,
                number = item.number,
            )
        }
        val completedDl = dlKey?.let { downloadsMap[it] }?.takeIf {
            it.status == com.anisync.android.extension.ExtensionDownloadStatus.COMPLETED &&
                it.localPath.isNotBlank()
        }
        if (isAnime) {
            if (completedDl != null) {
                onPlayEpisode(
                    syntheticMediaId,
                    mTitle,
                    item.number,
                    android.net.Uri.fromFile(File(completedDl.localPath)).toString(),
                    "",
                    "",
                    "",
                )
            } else if (src != null) {
                serverFetchBusy = true
                val handler = CoroutineExceptionHandler { _, t ->
                    serverFetchBusy = false
                    Toast.makeText(context, "Stream error: ${t.message}", Toast.LENGTH_LONG).show()
                }
                scope.launch(handler) {
                    viewModel.repository.loadStreamLinks(src, item.url)
                        .onSuccess { links ->
                            serverFetchBusy = false
                            if (links.isEmpty()) {
                                Toast.makeText(context, "No playable streams extracted", Toast.LENGTH_SHORT).show()
                            } else {
                                val remembered = if (!bypassRemembered) {
                                    viewModel.repository.getRememberedServer(src.id, mediaKey)
                                } else null
                                val autoMatched = remembered?.let { saved ->
                                    links.firstOrNull { it.name.equals(saved, ignoreCase = true) }
                                }
                                if (autoMatched != null) {
                                    viewModel.repository.markActivePlayback(src, mTitle, item, links)
                                    onPlayEpisode(
                                        syntheticMediaId,
                                        mTitle,
                                        item.number,
                                        autoMatched.url,
                                        autoMatched.referer,
                                        autoMatched.origin,
                                        autoMatched.userAgent,
                                    )
                                } else {
                                    serverSheetItem = item
                                    serverSheetLinks = links
                                }
                            }
                        }
                        .onFailure { err ->
                            serverFetchBusy = false
                            Toast.makeText(context, "Stream error: ${err.message}", Toast.LENGTH_LONG).show()
                        }
                }
            }
        } else if (src != null) {
            viewModel.repository.rememberChapterSequence(src.name, onlineItems)
            if (isNovel) {
                val targetUrl = completedDl?.let { "local_novel://${it.localPath}" } ?: item.url
                onReadNovel(syntheticMediaId, mTitle, item.number, src.name, targetUrl)
            } else {
                val targetUrl = completedDl?.let { "local_chapter://${it.localPath}" } ?: item.url
                onReadChapter(syntheticMediaId, mTitle, item.number, src.name, targetUrl)
            }
        }
    }

    MediaArtworkThemeOverride(coverColor = extractedColorHex) {
        if (serverSheetItem != null && serverSheetLinks.isNotEmpty() && activeSource != null) {
            val ep = serverSheetItem!!
            val src = activeSource
            ServerSelectorBottomSheet(
                episodeNumber = ep.number,
                episodeTitle = ep.title,
                links = serverSheetLinks,
                initialRemember = viewModel.repository.getRememberedServer(src.id, mediaKey) != null,
                onSelectServer = { link, rememberChoice ->
                    if (rememberChoice) viewModel.repository.setRememberedServer(src.id, mediaKey, link.name)
                    else viewModel.repository.setRememberedServer(src.id, mediaKey, null)
                    val currentLinks = serverSheetLinks
                    serverSheetItem = null
                    serverSheetLinks = emptyList()
                    viewModel.repository.markActivePlayback(src, media?.title ?: provider.label, ep, currentLinks)
                    onPlayEpisode(
                        syntheticMediaId,
                        media?.title ?: provider.label,
                        ep.number,
                        link.url,
                        link.referer,
                        link.origin,
                        link.userAgent,
                    )
                },
                onDismiss = {
                    serverSheetItem = null
                    serverSheetLinks = emptyList()
                },
            )
        }

        if (showTrackSheet && media != null) {
            GenericTrackerSheet(
                provider = provider,
                media = media!!,
                trackedEntry = trackedEntry,
                defaultStatus = hub.options(provider).defaultStatus,
                onSave = { status, progress, score10 ->
                    scope.launch {
                        when (val res = hub.updateEntry(provider, media!!, status, progress, score10)) {
                            is Result.Success -> Toast.makeText(context, "Saved to ${provider.label}", Toast.LENGTH_SHORT).show()
                            is Result.Error -> Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                        }
                    }
                    showTrackSheet = false
                },
                onRemove = {
                    scope.launch {
                        when (val res = hub.removeEntry(provider, externalId, effectiveMode)) {
                            is Result.Success -> Toast.makeText(context, "Removed from ${provider.label}", Toast.LENGTH_SHORT).show()
                            is Result.Error -> Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                        }
                    }
                    showTrackSheet = false
                },
                onDismiss = { showTrackSheet = false },
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            when (selectedTab) {
                DetailsBottomTab.MEDIA -> {
                    AnymeXPlayingTabContent(
                        isAnime = isAnime,
                        mediaKind = when (effectiveMode) {
                            AppContentMode.TV_MOVIE -> "TV"
                            AppContentMode.ANIME -> "ANIME"
                            AppContentMode.NOVEL -> "NOVEL"
                            AppContentMode.MANGA -> "MANGA"
                        },
                        mediaTitle = media?.title ?: provider.label,
                        posterUrl = media?.posterUrl,
                        fallbackBackdropUrl = media?.coverUrl ?: media?.posterUrl,
                        statusLabel = media?.status ?: provider.label,
                        trackLabel = trackedEntry?.let { formatGenericTrackedLabel(it.status, it.progress, isAnime) } ?: "Track",
                        trackActive = trackedEntry != null,
                        customListLabel = "Info",
                        inCustomList = false,
                        currentProgress = trackedEntry?.progress ?: 0,
                        sources = installedSources,
                        activeSource = activeSource,
                        autoSelect = autoSelectSource,
                        matchedShowTitle = matchedCatalogTitle,
                        isSearchingSource = isSearchingSource || serverFetchBusy,
                        loadError = sourceError,
                        onlineItems = onlineItems,
                        downloadsMap = downloadsMap,
                        mediaKey = mediaKey,
                        repository = viewModel.repository,
                        topContentSpacer = true,
                        posterExtensionId = null,
                        onCoverClick = { selectedTab = DetailsBottomTab.INFO },
                        onTrackClick = {
                            if (hub.isLoggedIn(provider)) showTrackSheet = true
                            else Toast.makeText(context, "Sign in to ${provider.label} in Settings first", Toast.LENGTH_SHORT).show()
                        },
                        onCustomListClick = { selectedTab = DetailsBottomTab.INFO },
                        onToggleAutoSelect = { autoSelectSource = it },
                        onSelectSource = { src ->
                            autoSelectSource = false
                            selectedSourceId = src.id
                            matchedCatalogUrl = null
                        },
                        onShieldClick = {
                            val srcUrl = activeSource?.let { viewModel.repository.getSourceBaseUrl(it) }
                            val fallbackUrl = media?.webUrl?.takeIf { it.isNotBlank() }
                            (srcUrl ?: fallbackUrl)?.let { runCatching { uriHandler.openUri(it) } }
                        },
                        onManageReposClick = onOpenExtensionSettings,
                        onWrongTitlePicked = { card ->
                            activeSource?.let {
                                viewModel.repository.rememberShowUrl(it.id, syntheticMediaId, card.url, card.title)
                            }
                            matchedCatalogUrl = card.url
                            matchedCatalogTitle = card.title
                        },
                        onOnlineItemClick = { item, _ -> launchItem(item, false) },
                        onOnlineItemLongClick = { item, _ -> launchItem(item, true) },
                        onDownloadedItemClick = { dl ->
                            val mTitle = media?.title ?: provider.label
                            if (isAnime) {
                                onPlayEpisode(
                                    syntheticMediaId,
                                    mTitle,
                                    dl.itemNumber,
                                    android.net.Uri.fromFile(File(dl.localPath)).toString(),
                                    "",
                                    "",
                                    "",
                                )
                            } else if (isNovel || dl.resolvedKind == "NOVEL") {
                                onReadNovel(syntheticMediaId, mTitle, dl.itemNumber, activeSource?.name ?: "Offline", "local_novel://${dl.localPath}")
                            } else {
                                onReadChapter(syntheticMediaId, mTitle, dl.itemNumber, activeSource?.name ?: "Offline", "local_chapter://${dl.localPath}")
                            }
                        },
                    )
                }

                DetailsBottomTab.COMMENTS -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding(),
                        contentPadding = PaddingValues(top = 64.dp, bottom = 110.dp),
                    ) {
                        item { AnymeXCommentsPanel(mediaTitle = media?.title ?: provider.label) }
                    }
                }

                DetailsBottomTab.INFO -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 116.dp),
                    ) {
                        item {
                            val heroUrl = media?.coverUrl ?: media?.posterUrl
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(290.dp)
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                            ) {
                                if (!heroUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = heroUrl,
                                        contentDescription = media?.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color.Black.copy(alpha = 0.25f),
                                                    MaterialTheme.colorScheme.background.copy(alpha = 0.45f),
                                                    MaterialTheme.colorScheme.background,
                                                )
                                            )
                                        )
                                )
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        shadowElevation = 6.dp,
                                        modifier = Modifier
                                            .width(106.dp)
                                            .height(152.dp),
                                    ) {
                                        if (!media?.posterUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = media?.posterUrl,
                                                contentDescription = media?.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = when {
                                                            isAnime -> Icons.Default.Tv
                                                            isNovel -> Icons.Default.Bookmark
                                                            else -> Icons.AutoMirrored.Filled.MenuBook
                                                        },
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                    Text(
                                                        text = "${provider.label} · ${effectiveMode.label}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    )
                                                }
                                            }
                                            media?.score100?.let { s100 ->
                                                Surface(
                                                    shape = RoundedCornerShape(50),
                                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Star,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                                            modifier = Modifier.size(12.dp),
                                                        )
                                                        Text(
                                                            text = "%.1f".format(s100 / 10f),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Text(
                                            text = media?.title ?: if (isLoadingDetails) "Loading..." else provider.label,
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val unitLabel = if (isAnime) "ep" else "ch"
                                        val metaLine = listOfNotNull(
                                            media?.year?.toString(),
                                            media?.status?.takeIf { it.isNotBlank() },
                                            media?.totalUnits?.let { "$it $unitLabel" },
                                        ).joinToString(" · ")
                                        if (metaLine.isNotBlank()) {
                                            Text(
                                                text = metaLine,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (isLoadingDetails) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(28.dp),
                                    contentAlignment = Alignment.Center,
                                ) { CircularProgressIndicator() }
                            }
                        } else if (detailsError != null) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                ) {
                                    Text(
                                        text = detailsError.orEmpty(),
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(14.dp),
                                    )
                                }
                            }
                        }

                        media?.let { m ->
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = { selectedTab = DetailsBottomTab.MEDIA },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1.3f),
                                    ) {
                                        Icon(
                                            imageVector = if (isAnime) Icons.Default.PlayArrow else Icons.AutoMirrored.Filled.MenuBook,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (isAnime) "Watch" else "Read")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (hub.isLoggedIn(provider)) showTrackSheet = true
                                            else Toast.makeText(context, "Sign in to ${provider.label} in Settings first", Toast.LENGTH_SHORT).show()
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            if (trackedEntry != null) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant,
                                        ),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = if (trackedEntry != null) Icons.Default.Edit else Icons.Default.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = trackedEntry?.let { "${it.progress}/${m.totalUnits ?: "?"}" } ?: "Track",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            if (m.genres.isNotEmpty()) {
                                item {
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        m.genres.forEach { genre ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                            ) {
                                                Text(
                                                    text = genre,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Synopsis",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = m.overview.ifBlank { "No overview provided by ${provider.label}." },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                        val alt = m.altTitle?.takeIf { it.isNotBlank() && it != m.title }
                                        if (alt != null) {
                                            Text(
                                                text = "Original Title: $alt",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = "${provider.label} ID: ${m.externalId}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (m.webUrl.isNotBlank()) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { runCatching { uriHandler.openUri(m.webUrl) } }
                                                    .padding(vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.OpenInNew,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Text(
                                                    text = "Open on ${provider.label}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.SemiBold,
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

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.86f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .size(40.dp),
            ) {
                IconButton(onClick = onBackClick) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }

            val continueItem = remember(onlineItems, trackedEntry) {
                val nextNum = (trackedEntry?.progress ?: 0) + 1
                onlineItems.firstOrNull { it.number >= nextNum } ?: onlineItems.firstOrNull()
            }
            AnymeXDetailsFloatingBar(
                selectedTab = selectedTab,
                isAnime = isAnime,
                onSelectTab = { selectedTab = it },
                continueItem = continueItem,
                continueSeriesTitle = media?.title ?: provider.label,
                continueThumbnailUrl = media?.coverUrl ?: media?.posterUrl,
                onContinueClick = continueItem?.let { item -> { launchItem(item, false) } },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun GenericTrackerSheet(
    provider: TrackerProvider,
    media: TrackerMediaItem,
    trackedEntry: TrackerUserEntry?,
    defaultStatus: String,
    onSave: (status: String, progress: Int, score10: Int?) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isAnime = media.mediaKind == AppContentMode.ANIME || media.mediaKind == AppContentMode.TV_MOVIE
    var status by remember { mutableStateOf(trackedEntry?.status ?: defaultStatus) }
    var progress by remember { mutableIntStateOf(trackedEntry?.progress ?: 0) }
    var scoreSlider by remember { mutableFloatStateOf(trackedEntry?.score10 ?: 0f) }

    val statuses = remember(isAnime) {
        listOf(
            "CURRENT" to if (isAnime) "Watching" else "Reading",
            "PLANNING" to if (isAnime) "Plan to Watch" else "Plan to Read",
            "COMPLETED" to "Completed",
            "PAUSED" to "On Hold",
            "DROPPED" to "Dropped",
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Update ${provider.label} Entry",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = media.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                statuses.forEach { (code, label) ->
                    FilterChip(
                        selected = status.equals(code, ignoreCase = true),
                        onClick = { status = code },
                        label = { Text(label) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isAnime) "Episode Progress" else "Chapter Progress",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { progress = (progress - 1).coerceAtLeast(0) }) {
                        Icon(Icons.Default.Remove, contentDescription = "Decrease")
                    }
                    val maxUnit = media.totalUnits ?: 9999
                    Text(
                        text = "$progress / ${media.totalUnits ?: "?"}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(onClick = { progress = (progress + 1).coerceAtMost(maxUnit) }) {
                        Icon(Icons.Default.Add, contentDescription = "Increase")
                    }
                }
            }

            Column {
                val rounded10 = scoreSlider.roundToInt()
                Text(
                    text = if (rounded10 > 0) "Score: $rounded10 / 10" else "Score: Unrated",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = scoreSlider,
                    onValueChange = { scoreSlider = it },
                    valueRange = 0f..10f,
                    steps = 9,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (trackedEntry != null) {
                    OutlinedButton(
                        onClick = onRemove,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
                Button(
                    onClick = {
                        val s10 = scoreSlider.roundToInt().takeIf { it > 0 }
                        onSave(status, progress, s10)
                    },
                    modifier = Modifier.weight(1.4f),
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save")
                }
            }
        }
    }
}

private fun formatGenericTrackedLabel(status: String, progress: Int, isAnime: Boolean): String = when (status.uppercase()) {
    "CURRENT" -> "${if (isAnime) "Watching" else "Reading"} ($progress)"
    "COMPLETED" -> "Completed"
    "PAUSED" -> "On Hold ($progress)"
    "DROPPED" -> "Dropped ($progress)"
    "PLANNING" -> if (isAnime) "Plan to Watch" else "Plan to Read"
    else -> "Tracked"
}

private suspend fun extractTrackerDominantHex(context: Context, imageUrl: String): String? =
    withContext(Dispatchers.IO) {
        runCatching {
            val loader = coil3.SingletonImageLoader.get(context.applicationContext)
            val req = ImageRequest.Builder(context.applicationContext)
                .data(imageUrl)
                .allowHardware(false)
                .size(48)
                .build()
            val bmp = (loader.execute(req) as? SuccessResult)?.image?.toBitmap() ?: return@withContext null
            var bestScore = -1f
            var bestColor = 0
            val stepX = (bmp.width / 16).coerceAtLeast(1)
            val stepY = (bmp.height / 16).coerceAtLeast(1)
            for (y in 0 until bmp.height step stepY) {
                for (x in 0 until bmp.width step stepX) {
                    val pixel = bmp.getPixel(x, y)
                    val r = ((pixel ushr 16) and 0xFF) / 255f
                    val g = ((pixel ushr 8) and 0xFF) / 255f
                    val b = (pixel and 0xFF) / 255f
                    val mx = max(r, max(g, b))
                    val mn = min(r, min(g, b))
                    val luma = (mx + mn) * 0.5f
                    val sat = if (mx == mn) 0f else (mx - mn) / (1f - kotlin.math.abs(2f * luma - 1f))
                    if (luma < 0.14f || luma > 0.88f) continue
                    val weight = sat * (1f - kotlin.math.abs(luma - 0.52f))
                    if (weight > bestScore) {
                        bestScore = weight
                        bestColor = pixel
                    }
                }
            }
            if (bestScore > 0.08f) String.format("#%06X", 0xFFFFFF and bestColor) else null
        }.getOrNull()
    }
