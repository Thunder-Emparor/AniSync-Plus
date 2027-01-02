package com.anisync.android.presentation.details

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.anisync.android.extension.AppModeSync
import com.anisync.android.extension.ExtensionDownloadStatus
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionStatus
import com.anisync.android.extension.ExtensionStreamCategory
import com.anisync.android.extension.ExtensionStreamLink
import com.anisync.android.extension.ExtensionType
import com.anisync.android.presentation.components.MediaArtworkThemeOverride
import com.anisync.android.presentation.details.components.AnymeXCommentsPanel
import com.anisync.android.presentation.details.components.AnymeXDetailsFloatingBar
import com.anisync.android.presentation.details.components.AnymeXPlayingTabContent
import com.anisync.android.presentation.details.components.DetailsBottomTab
import com.anisync.android.presentation.details.components.ServerSelectorBottomSheet
import com.anisync.android.presentation.extensions.ExtensionSettingsViewModel
import com.anisync.android.simkl.SimklMediaItem
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full AnymeX-style Details & Watching screen powered by Simkl metadata, watchlist sync,
 * dynamic banner color extraction, and CloudStream TV/Movie/Anime extensions.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SimklDetailsScreen(
    simklId: String,
    isMovie: Boolean,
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
    viewModel: ExtensionSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val simklRepo = viewModel.simklRepository

    val allExtensions by viewModel.repository.extensions.collectAsState()
    val downloadsMap by viewModel.repository.downloads.collectAsState()
    val showNsfw by viewModel.repository.showNsfwExtensions.collectAsState()
    val simklMovies by simklRepo.movieList.collectAsState()
    val simklSeries by simklRepo.seriesList.collectAsState()
    val simklAnime by simklRepo.animeList.collectAsState()
    val simklOptions by simklRepo.options.collectAsState()

    val syntheticMediaId = remember(simklId, isMovie) {
        SimklMediaItem.syntheticMediaId(simklId, isMovie)
    }
    val mediaKey = remember(simklId, isMovie) {
        "simkl_${simklId}_${if (isMovie) "m" else "s"}"
    }

    var selectedTab by rememberSaveable { mutableStateOf(DetailsBottomTab.INFO) }
    var media by remember { mutableStateOf<SimklMediaItem?>(null) }
    var isLoadingDetails by remember { mutableStateOf(true) }
    var detailsError by remember { mutableStateOf<String?>(null) }
    var extractedColorHex by rememberSaveable(simklId, isMovie) { mutableStateOf<String?>(null) }
    var showTrackSheet by remember { mutableStateOf(false) }

    val trackedEntry = remember(simklMovies, simklSeries, simklAnime, simklId, isMovie) {
        if (isMovie) simklMovies.firstOrNull { it.simklId == simklId }
        else (simklSeries + simklAnime).firstOrNull { it.simklId == simklId }
    }

    LaunchedEffect(simklId, isMovie) {
        isLoadingDetails = true
        detailsError = null
        when (val res = simklRepo.fetchDetails(simklId, isMovie)) {
            is Result.Success -> media = res.data
            is Result.Error -> detailsError = res.message
        }
        isLoadingDetails = false
    }

    // Dynamic color extraction from banner / fanart / poster (only applied inside details page).
    val artworkForPalette = media?.coverUrl ?: media?.posterUrl
    LaunchedEffect(artworkForPalette) {
        val url = artworkForPalette ?: return@LaunchedEffect
        val hex = extractDominantHexFromUrl(context, url)
        if (hex != null) extractedColorHex = hex
    }

    // CloudStream source selection ordered strictly by active TV/Movie vs Anime mode
    val installedVideoSources = remember(allExtensions, showNsfw, media?.isAnimeType) {
        val preferTvMovie = AppModeSync.isTvMovieMode || (media?.isAnimeType == false)
        allExtensions
            .filter {
                it.type == ExtensionType.ANIME &&
                    it.status != ExtensionStatus.AVAILABLE &&
                    (showNsfw || !it.isNsfw)
            }
            .sortedWith(
                compareByDescending<ExtensionItem> { ext ->
                    val wantCat = if (preferTvMovie) ExtensionStreamCategory.TV_MOVIE else ExtensionStreamCategory.ANIME
                    ext.streamCategory == wantCat
                }
                    .thenByDescending { it.recommended }
                    .thenBy { it.name }
            )
    }

    var autoSelectSource by rememberSaveable { mutableStateOf(true) }
    var selectedSourceId by rememberSaveable { mutableStateOf<String?>(null) }
    val activeSource = remember(installedVideoSources, selectedSourceId, autoSelectSource) {
        installedVideoSources.firstOrNull { it.id == selectedSourceId }
            ?: installedVideoSources.firstOrNull()
    }

    var matchedCatalogTitle by remember { mutableStateOf<String?>(null) }
    var matchedCatalogUrl by remember { mutableStateOf<String?>(null) }
    var isSearchingSource by remember { mutableStateOf(false) }
    var sourceError by remember { mutableStateOf<String?>(null) }
    var onlineEpisodes by remember { mutableStateOf<List<ExtensionMediaItem>>(emptyList()) }

    val titleVariants = remember(media) {
        val m = media ?: return@remember emptyList()
        buildList {
            add(m.title)
            m.romajiTitle?.takeIf { it.isNotBlank() && it != m.title }?.let(::add)
            addAll(m.synonyms)
        }.distinct()
    }

    // Resolve catalog match + episodes from selected CloudStream source
    LaunchedEffect(activeSource?.id, media?.simklId, matchedCatalogUrl) {
        val source = activeSource
        val m = media
        if (source == null || m == null) {
            onlineEpisodes = emptyList()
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
            onlineEpisodes = emptyList()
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
            val simklEpMap = m.episodes.associateBy { it.season to it.number }
            val simklByNum = m.episodes.associateBy { it.number }
            onlineEpisodes = detail.items.map { ep ->
                val epMeta = simklEpMap[(ep.season ?: 1) to ep.number] ?: simklByNum[ep.number]
                if (epMeta != null) {
                    ep.copy(
                        title = epMeta.title.ifBlank { ep.title },
                        description = epMeta.description.ifBlank { ep.description },
                        thumbnailUrl = epMeta.thumbnailUrl ?: ep.thumbnailUrl,
                        airDate = epMeta.airDate ?: ep.airDate,
                        season = ep.season ?: epMeta.season,
                    )
                } else {
                    ep.copy(thumbnailUrl = ep.thumbnailUrl ?: m.coverUrl ?: m.posterUrl)
                }
            }
        }.onFailure { err ->
            onlineEpisodes = emptyList()
            sourceError = "${source.name}: ${err.message}"
        }
        isSearchingSource = false
    }

    var serverSheetItem by remember { mutableStateOf<ExtensionMediaItem?>(null) }
    var serverSheetLinks by remember { mutableStateOf<List<ExtensionStreamLink>>(emptyList()) }
    var serverFetchBusy by remember { mutableStateOf(false) }

    val launchEpisode: (ExtensionMediaItem, Boolean) -> Unit = { ep, bypassRemembered ->
        val src = activeSource
        val mTitle = media?.title ?: "Simkl"
        val dlKey = src?.let {
            viewModel.repository.buildDownloadKey(
                extensionId = it.id,
                mediaKey = mediaKey,
                isAnime = true,
                itemUrl = ep.url,
                number = ep.number,
            )
        }
        val completedDl = dlKey?.let { downloadsMap[it] }?.takeIf {
            it.status == ExtensionDownloadStatus.COMPLETED && it.localPath.isNotBlank()
        }
        if (completedDl != null) {
            onPlayEpisode(
                syntheticMediaId,
                mTitle,
                ep.number,
                Uri.fromFile(File(completedDl.localPath)).toString(),
                "",
                "",
                "",
            )
        } else if (src != null) {
            val handler = CoroutineExceptionHandler { _, t ->
                serverFetchBusy = false
                Toast.makeText(context, "Stream error: ${t.message}", Toast.LENGTH_SHORT).show()
            }
            serverFetchBusy = true
            scope.launch(handler) {
                viewModel.repository.loadStreamLinks(src, ep.url)
                    .onSuccess { links ->
                        serverFetchBusy = false
                        if (links.isEmpty()) {
                            Toast.makeText(context, "No playable streams found", Toast.LENGTH_SHORT).show()
                        } else {
                            val remembered = if (!bypassRemembered) {
                                viewModel.repository.getRememberedServer(src.id, mediaKey)
                            } else null
                            val autoMatched = remembered?.let { saved ->
                                links.firstOrNull { it.name.equals(saved, ignoreCase = true) }
                            }
                            if (autoMatched != null) {
                                viewModel.repository.markActivePlayback(src, mTitle, ep, links)
                                onPlayEpisode(
                                    syntheticMediaId,
                                    mTitle,
                                    ep.number,
                                    autoMatched.url,
                                    autoMatched.referer,
                                    autoMatched.origin,
                                    autoMatched.userAgent,
                                )
                            } else {
                                serverSheetItem = ep
                                serverSheetLinks = links
                            }
                        }
                    }
                    .onFailure { err ->
                        serverFetchBusy = false
                        Toast.makeText(context, err.message ?: "Stream extraction failed", Toast.LENGTH_SHORT).show()
                    }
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
                    if (rememberChoice) {
                        viewModel.repository.setRememberedServer(src.id, mediaKey, link.name)
                    } else {
                        viewModel.repository.setRememberedServer(src.id, mediaKey, null)
                    }
                    val currentLinks = serverSheetLinks
                    serverSheetItem = null
                    serverSheetLinks = emptyList()
                    viewModel.repository.markActivePlayback(src, media?.title ?: "Simkl", ep, currentLinks)
                    onPlayEpisode(
                        syntheticMediaId,
                        media?.title ?: "Simkl",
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
            SimklTrackingSheet(
                media = media!!,
                trackedEntry = trackedEntry,
                defaultStatus = simklOptions.defaultWatchlistStatus,
                onSave = { status, progress, score ->
                    scope.launch {
                        when (
                            val res = simklRepo.updateListEntry(
                                simklId = simklId,
                                isMovie = isMovie,
                                status = status,
                                progress = progress,
                                score = score,
                                mediaMeta = media,
                            )
                        ) {
                            is Result.Success -> Toast.makeText(context, "Saved to Simkl", Toast.LENGTH_SHORT).show()
                            is Result.Error -> Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                        }
                    }
                    showTrackSheet = false
                },
                onRemove = {
                    scope.launch {
                        when (val res = simklRepo.removeListEntry(simklId, isMovie)) {
                            is Result.Success -> Toast.makeText(context, "Removed from Simkl", Toast.LENGTH_SHORT).show()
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
                        isAnime = true,
                        mediaKind = if (media?.isAnimeType == true) "ANIME" else "TV",
                        mediaTitle = media?.title ?: "Simkl",
                        posterUrl = media?.posterUrl,
                        fallbackBackdropUrl = media?.coverUrl ?: media?.posterUrl,
                        statusLabel = media?.status ?: "Simkl",
                        trackLabel = trackedEntry?.let { formatTrackedLabel(it.status, it.progress) } ?: "Track",
                        trackActive = trackedEntry != null,
                        customListLabel = "Info",
                        inCustomList = false,
                        currentProgress = trackedEntry?.progress ?: 0,
                        sources = installedVideoSources,
                        activeSource = activeSource,
                        autoSelect = autoSelectSource,
                        matchedShowTitle = matchedCatalogTitle,
                        isSearchingSource = isSearchingSource || serverFetchBusy,
                        loadError = sourceError,
                        onlineItems = onlineEpisodes,
                        downloadsMap = downloadsMap,
                        mediaKey = mediaKey,
                        repository = viewModel.repository,
                        topContentSpacer = true,
                        posterExtensionId = null,
                        onCoverClick = { selectedTab = DetailsBottomTab.INFO },
                        onTrackClick = { showTrackSheet = true },
                        onCustomListClick = { selectedTab = DetailsBottomTab.INFO },
                        onToggleAutoSelect = { autoSelectSource = it },
                        onSelectSource = { ext ->
                            selectedSourceId = ext.id
                            matchedCatalogUrl = null
                        },
                        onShieldClick = {
                            val srcUrl = activeSource?.let { viewModel.repository.getSourceBaseUrl(it) }
                            if (!srcUrl.isNullOrBlank()) runCatching { uriHandler.openUri(srcUrl) }
                        },
                        onManageReposClick = onOpenExtensionSettings,
                        onWrongTitlePicked = { card ->
                            val src = activeSource ?: return@AnymeXPlayingTabContent
                            viewModel.repository.rememberShowUrl(src.id, syntheticMediaId, card.url, card.title)
                            matchedCatalogTitle = card.title
                            matchedCatalogUrl = card.url
                        },
                        onOnlineItemClick = { item, _ -> launchEpisode(item, false) },
                        onOnlineItemLongClick = { item, _ -> launchEpisode(item, true) },
                        onDownloadedItemClick = { dl ->
                            onPlayEpisode(
                                syntheticMediaId,
                                media?.title ?: "Simkl",
                                dl.itemNumber,
                                Uri.fromFile(File(dl.localPath)).toString(),
                                "",
                                "",
                                "",
                            )
                        },
                    )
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
                                                        imageVector = if (isMovie) Icons.Default.Movie else Icons.Default.Tv,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                    Text(
                                                        text = "Simkl · ${if (isMovie) "Movie" else "Series"}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    )
                                                }
                                            }
                                            if (!media?.rating.isNullOrBlank()) {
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
                                                            text = media?.rating.orEmpty(),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Text(
                                            text = media?.title ?: if (isLoadingDetails) "Loading..." else "Simkl Title",
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val metaLine = listOfNotNull(
                                            media?.year?.toString(),
                                            media?.status?.takeIf { it.isNotBlank() },
                                            media?.duration?.takeIf { it.isNotBlank() },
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

                        media?.let { itemData ->
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = { selectedTab = DetailsBottomTab.MEDIA },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp),
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (isMovie) "Watch Movie" else "Watch Episodes")
                                    }
                                    FilledTonalButton(
                                        onClick = { showTrackSheet = true },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (trackedEntry != null) Icons.Default.BookmarkAdded else Icons.Default.BookmarkBorder,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            trackedEntry?.let { formatTrackedLabel(it.status, it.progress) }
                                                ?: "Track on Simkl",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            if (itemData.genres.isNotEmpty()) {
                                item {
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        itemData.genres.forEach { genre ->
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                            ) {
                                                Text(
                                                    text = genre,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Overview",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = itemData.overview.ifBlank { "No overview available from Simkl." },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            item {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Details",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        InfoPairRow("Format", itemData.format)
                                        itemData.totalEpisodes?.let { eps ->
                                            InfoPairRow("Episodes", eps.toString())
                                        }
                                        if (itemData.networkOrDirector.isNotBlank()) {
                                            InfoPairRow(if (isMovie) "Director" else "Network", itemData.networkOrDirector)
                                        }
                                        if (itemData.releasedDate.isNotBlank()) {
                                            InfoPairRow("Released", itemData.releasedDate.take(10))
                                        }
                                        itemData.rank?.let { InfoPairRow("Simkl Rank", "#$it") }
                                    }
                                }
                            }
                        }
                    }
                }

                DetailsBottomTab.COMMENTS -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 72.dp, bottom = 116.dp),
                    ) {
                        item {
                            AnymeXCommentsPanel(mediaTitle = media?.title ?: "Simkl")
                        }
                    }
                }
            }

            IconButton(
                onClick = onBackClick,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.78f)),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }

            val continueItem = remember(onlineEpisodes, trackedEntry) {
                val nextEp = (trackedEntry?.progress ?: 0) + 1
                onlineEpisodes.firstOrNull { it.number >= nextEp } ?: onlineEpisodes.firstOrNull()
            }
            AnymeXDetailsFloatingBar(
                selectedTab = selectedTab,
                isAnime = true,
                onSelectTab = { selectedTab = it },
                continueItem = continueItem,
                continueSeriesTitle = media?.title ?: "Simkl",
                continueThumbnailUrl = media?.coverUrl ?: media?.posterUrl,
                onContinueClick = continueItem?.let { item -> { launchEpisode(item, false) } },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }
    }
}

@Composable
private fun InfoPairRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SimklTrackingSheet(
    media: SimklMediaItem,
    trackedEntry: com.anisync.android.simkl.SimklTrackedEntry?,
    defaultStatus: String,
    onSave: (status: String, progress: Int, score: Int?) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var status by remember(trackedEntry) { mutableStateOf(trackedEntry?.status ?: defaultStatus) }
    var progress by remember(trackedEntry) { mutableIntStateOf(trackedEntry?.progress ?: 0) }
    var scoreSlider by remember(trackedEntry) {
        mutableFloatStateOf(((trackedEntry?.score ?: 0) / 10f).coerceIn(0f, 10f))
    }
    val maxEp = media.totalEpisodes ?: if (media.isMovie) 1 else 999

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Track on Simkl · ${media.title}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val statuses = listOf(
                    "CURRENT" to "Watching",
                    "PLANNING" to "Plan to Watch",
                    "COMPLETED" to "Completed",
                    "PAUSED" to "On Hold",
                    "DROPPED" to "Dropped",
                )
                statuses.forEach { (code, label) ->
                    FilterChip(
                        selected = status == code,
                        onClick = {
                            status = code
                            if (code == "COMPLETED" && media.isMovie) progress = 1
                        },
                        label = { Text(label) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (media.isMovie) "Watched" else "Episode Progress",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = { progress = (progress - 1).coerceAtLeast(0) }) {
                        Icon(Icons.Default.Remove, contentDescription = "Decrease")
                    }
                    Text(
                        text = if (media.isMovie) "${progress.coerceIn(0, 1)} / 1"
                        else "$progress${media.totalEpisodes?.let { " / $it" } ?: ""}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(onClick = { progress = (progress + 1).coerceAtMost(maxEp) }) {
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
                        val score100 = scoreSlider.roundToInt().takeIf { it > 0 }?.times(10)
                        onSave(status, progress, score100)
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

private fun formatTrackedLabel(status: String, progress: Int): String = when (status.uppercase()) {
    "CURRENT" -> "Watching ($progress)"
    "COMPLETED" -> "Completed"
    "PAUSED" -> "On Hold ($progress)"
    "DROPPED" -> "Dropped ($progress)"
    "PLANNING" -> "Plan to Watch"
    else -> "Tracked"
}

private suspend fun extractDominantHexFromUrl(context: Context, imageUrl: String): String? =
    withContext(Dispatchers.IO) {
        runCatching {
            val loader = coil3.SingletonImageLoader.get(context.applicationContext)
            val req = ImageRequest.Builder(context.applicationContext)
                .data(imageUrl)
                .allowHardware(false)
                .size(48)
                .build()
            val bmp = (loader.execute(req) as? SuccessResult)?.image?.toBitmap() ?: return@withContext null
            extractVibrantSeedHex(bmp)
        }.getOrNull()
    }

private fun extractVibrantSeedHex(bitmap: Bitmap): String? {
    var bestScore = -1f
    var bestColor = 0
    val stepX = (bitmap.width / 16).coerceAtLeast(1)
    val stepY = (bitmap.height / 16).coerceAtLeast(1)
    for (y in 0 until bitmap.height step stepY) {
        for (x in 0 until bitmap.width step stepX) {
            val pixel = bitmap.getPixel(x, y)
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
    return if (bestScore > 0.08f) {
        String.format("#%06X", 0xFFFFFF and bestColor)
    } else null
}
