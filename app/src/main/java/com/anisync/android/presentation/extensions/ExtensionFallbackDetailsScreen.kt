package com.anisync.android.presentation.extensions

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.anisync.android.extension.ExtensionDownloadStatus
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionFallbackDetail
import com.anisync.android.extension.ExtensionImageRequest
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionStreamLink
import com.anisync.android.extension.ExtensionType
import com.anisync.android.extension.friendlyExtensionError
import com.anisync.android.presentation.details.components.AnymeXCommentsPanel
import com.anisync.android.presentation.details.components.AnymeXDetailsFloatingBar
import com.anisync.android.presentation.details.components.AnymeXPlayingTabContent
import com.anisync.android.presentation.details.components.DetailsBottomTab
import com.anisync.android.presentation.details.components.ServerSelectorBottomSheet
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.launch

/**
 * Fallback AnymeX-style Details screen powered directly by an installed extension
 * when a title has no AniList entry (or the user opts to open straight from the source).
 */
@Composable
fun ExtensionFallbackDetailsScreen(
    extensionId: String,
    extensionName: String,
    isAnime: Boolean,
    itemUrl: String,
    initialTitle: String,
    initialCoverUrl: String,
    onBackClick: () -> Unit,
    onOpenExtensionSettings: () -> Unit,
    onPlayEpisode: (mediaId: Int, title: String, episodeNumber: Int, streamUrl: String, referer: String, origin: String, userAgent: String) -> Unit,
    onReadChapter: (mediaId: Int, title: String, chapterNumber: Int, sourceName: String, chapterUrl: String) -> Unit,
    onReadNovel: (mediaId: Int, title: String, chapterNumber: Int, sourceName: String, chapterUrl: String) -> Unit = { _, _, _, _, _ -> },
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val allExtensions by viewModel.repository.extensions.collectAsState()
    val downloadsMap by viewModel.repository.downloads.collectAsState()
    val uriHandler = LocalUriHandler.current

    val fallbackExt = remember(allExtensions, extensionId, extensionName, isAnime) {
        // Offline/dummy fallback (extension uninstalled or not yet loaded):
        // the id prefix identifies the engine — an_ Aniyomi, ts_ Tsundoku,
        // lnreader_ LNReader, cs_ CloudStream, otherwise Mihon manga.
        allExtensions.find { it.id == extensionId } ?: ExtensionItem(
            id = extensionId,
            name = extensionName,
            type = when {
                extensionId.startsWith("an_") -> ExtensionType.ANIME
                extensionId.startsWith("ts_") -> ExtensionType.NOVEL
                extensionId.startsWith("lnreader_") -> ExtensionType.NOVEL
                extensionId.startsWith("cs_") -> ExtensionType.ANIME
                isAnime -> ExtensionType.ANIME
                else -> ExtensionType.MANGA
            },
            engine = when {
                extensionId.startsWith("an_") -> ExtensionEngine.ANIYOMI
                extensionId.startsWith("ts_") -> ExtensionEngine.TSUNDOKU
                extensionId.startsWith("lnreader_") -> ExtensionEngine.LNREADER
                extensionId.startsWith("cs_") -> ExtensionEngine.CLOUDSTREAM
                isAnime -> ExtensionEngine.CLOUDSTREAM
                else -> ExtensionEngine.MIHON
            },
            language = "EN",
            version = "v1"
        )
    }

    // Route by the resolved extension, not just the nav flag: Aniyomi is
    // anime (player via loadStreamLinks), Tsundoku is novel (novel reader).
    val effectiveIsAnime = fallbackExt.type == ExtensionType.ANIME ||
        fallbackExt.engine == ExtensionEngine.ANIYOMI ||
        fallbackExt.engine == ExtensionEngine.CLOUDSTREAM
    val isNovelExt = fallbackExt.type == ExtensionType.NOVEL ||
        fallbackExt.engine == ExtensionEngine.LNREADER ||
        fallbackExt.engine == ExtensionEngine.TSUNDOKU

    var activeItemUrl by rememberSaveable(itemUrl) { mutableStateOf(itemUrl) }
    var activeMatchedTitle by rememberSaveable(initialTitle) { mutableStateOf(initialTitle) }
    var selectedTab by rememberSaveable { mutableStateOf(DetailsBottomTab.MEDIA) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var detail by remember {
        mutableStateOf(
            ExtensionFallbackDetail(
                title = initialTitle,
                coverUrl = initialCoverUrl.takeIf { it.isNotBlank() }
            )
        )
    }
    val scope = rememberCoroutineScope()
    val mediaKey = remember(fallbackExt.id, activeItemUrl) {
        "fb_${fallbackExt.id}_${activeItemUrl.hashCode()}"
    }

    LaunchedEffect(fallbackExt.id, activeItemUrl) {
        isLoading = true
        errorMessage = null
        viewModel.repository.getDetailsFromExtension(
            extension = fallbackExt,
            itemUrl = activeItemUrl,
            fallbackTitle = activeMatchedTitle,
            fallbackCover = initialCoverUrl.takeIf { it.isNotBlank() }
        ).onSuccess { loaded ->
            detail = loaded
        }.onFailure { err ->
            errorMessage = friendlyExtensionError(err, "load from ${fallbackExt.name}")
        }
        isLoading = false
    }

    var serverSheetItem by remember { mutableStateOf<ExtensionMediaItem?>(null) }
    var serverSheetLinks by remember { mutableStateOf<List<ExtensionStreamLink>>(emptyList()) }
    val launchItem: (ExtensionMediaItem, Boolean) -> Unit = { item, bypassRemembered ->
        val dlKey = viewModel.repository.buildDownloadKey(
            extensionId = fallbackExt.id,
            mediaKey = mediaKey,
            isAnime = effectiveIsAnime,
            itemUrl = item.url,
            number = item.number
        )
        val completedDl = downloadsMap[dlKey]?.takeIf {
            it.status == ExtensionDownloadStatus.COMPLETED && it.localPath.isNotBlank()
        }
        if (effectiveIsAnime) {
            if (completedDl != null) {
                onPlayEpisode(
                    0,
                    detail.title,
                    item.number,
                    android.net.Uri.fromFile(java.io.File(completedDl.localPath)).toString(),
                    "",
                    "",
                    ""
                )
            } else {
                val handler = CoroutineExceptionHandler { _, t ->
                    errorMessage = friendlyExtensionError(t, "extract stream links")
                }
                scope.launch(handler) {
                    viewModel.repository.loadStreamLinks(fallbackExt, item.url)
                        .onSuccess { links ->
                            if (links.isEmpty()) {
                                errorMessage = "No playable links extracted"
                            } else {
                                val remembered = if (!bypassRemembered) {
                                    viewModel.repository.getRememberedServer(fallbackExt.id, mediaKey)
                                } else null
                                val autoMatched = remembered?.let { saved ->
                                    links.firstOrNull { it.name.equals(saved, ignoreCase = true) }
                                }
                                if (autoMatched != null) {
                                    viewModel.repository.markActivePlayback(fallbackExt, detail.title, item, links)
                                    onPlayEpisode(
                                        0,
                                        detail.title,
                                        item.number,
                                        autoMatched.url,
                                        autoMatched.referer,
                                        autoMatched.origin,
                                        autoMatched.userAgent
                                    )
                                } else {
                                    serverSheetItem = item
                                    serverSheetLinks = links
                                }
                            }
                        }
                        .onFailure { err ->
                            errorMessage = friendlyExtensionError(err, "extract stream links")
                        }
                }
            }
        } else if (isNovelExt) {
            viewModel.repository.rememberChapterSequence(fallbackExt.name, detail.items)
            val targetUrl = completedDl?.let { "local_novel://${it.localPath}" } ?: item.url
            onReadNovel(0, detail.title, item.number, fallbackExt.name, targetUrl)
        } else {
            viewModel.repository.rememberChapterSequence(fallbackExt.name, detail.items)
            val targetUrl = completedDl?.let { "local_chapter://${it.localPath}" } ?: item.url
            onReadChapter(0, detail.title, item.number, fallbackExt.name, targetUrl)
        }
    }

    if (serverSheetItem != null && serverSheetLinks.isNotEmpty()) {
        val ep = serverSheetItem!!
        ServerSelectorBottomSheet(
            episodeNumber = ep.number,
            episodeTitle = ep.title,
            links = serverSheetLinks,
            initialRemember = viewModel.repository.getRememberedServer(fallbackExt.id, mediaKey) != null,
            onSelectServer = { link, rememberChoice ->
                if (rememberChoice) {
                    viewModel.repository.setRememberedServer(fallbackExt.id, mediaKey, link.name)
                } else {
                    viewModel.repository.setRememberedServer(fallbackExt.id, mediaKey, null)
                }
                serverSheetItem = null
                val currentLinks = serverSheetLinks
                serverSheetLinks = emptyList()
                viewModel.repository.markActivePlayback(fallbackExt, detail.title, ep, currentLinks)
                onPlayEpisode(0, detail.title, ep.number, link.url, link.referer, link.origin, link.userAgent)
            },
            onDismiss = {
                serverSheetItem = null
                serverSheetLinks = emptyList()
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        when (selectedTab) {
            DetailsBottomTab.MEDIA -> {
                AnymeXPlayingTabContent(
                    isAnime = effectiveIsAnime,
                    mediaTitle = detail.title,
                    posterUrl = detail.coverUrl,
                    fallbackBackdropUrl = detail.coverUrl,
                    statusLabel = detail.status.ifBlank { fallbackExt.name },
                    trackLabel = "Source Only",
                    trackActive = false,
                    customListLabel = "Overview",
                    inCustomList = false,
                    currentProgress = 0,
                    sources = listOf(fallbackExt),
                    activeSource = fallbackExt,
                    autoSelect = false,
                    matchedShowTitle = activeMatchedTitle,
                    isSearchingSource = isLoading,
                    loadError = errorMessage,
                    onlineItems = detail.items,
                    downloadsMap = downloadsMap,
                    mediaKey = mediaKey,
                    repository = viewModel.repository,
                    topContentSpacer = true,
                    posterExtensionId = fallbackExt.id,
                    onCoverClick = { selectedTab = DetailsBottomTab.INFO },
                    onTrackClick = { selectedTab = DetailsBottomTab.INFO },
                    onCustomListClick = { selectedTab = DetailsBottomTab.INFO },
                    onToggleAutoSelect = {},
                    onSelectSource = {},
                    onShieldClick = {
                        val url = viewModel.repository.getSourceBaseUrl(fallbackExt)
                        if (!url.isNullOrBlank()) runCatching { uriHandler.openUri(url) }
                    },
                    onManageReposClick = onOpenExtensionSettings,
                    onWrongTitlePicked = { card ->
                        activeItemUrl = card.url
                        activeMatchedTitle = card.title
                    },
                    onOnlineItemClick = { item, _ -> launchItem(item, false) },
                    onOnlineItemLongClick = { item, _ -> launchItem(item, true) },
                    onDownloadedItemClick = { dl ->
                        if (effectiveIsAnime) {
                            onPlayEpisode(
                                0,
                                detail.title,
                                dl.itemNumber,
                                android.net.Uri.fromFile(java.io.File(dl.localPath)).toString(),
                                "",
                                "",
                                ""
                            )
                        } else if (dl.resolvedKind == "NOVEL" || isNovelExt) {
                            onReadNovel(0, detail.title, dl.itemNumber, fallbackExt.name, "local_novel://${dl.localPath}")
                        } else {
                            onReadChapter(0, detail.title, dl.itemNumber, fallbackExt.name, "local_chapter://${dl.localPath}")
                        }
                    }
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 110.dp)
                ) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                            MaterialTheme.colorScheme.background
                                        )
                                    )
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .statusBarsPadding()
                                    .padding(top = 56.dp, start = 16.dp, end = 16.dp, bottom = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier
                                        .width(106.dp)
                                        .height(150.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(MaterialTheme.colorScheme.secondaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = detail.title.firstOrNull { it.isLetterOrDigit() }
                                                ?.uppercaseChar()?.toString() ?: "?",
                                            style = MaterialTheme.typography.displayMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                                .copy(alpha = 0.75f)
                                        )
                                        if (!detail.coverUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = ExtensionImageRequest(
                                                    url = detail.coverUrl!!,
                                                    extensionId = fallbackExt.id,
                                                    headers = detail.coverHeaders,
                                                    baseUrl = detail.coverBaseUrl
                                                ),
                                                contentDescription = detail.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = "${fallbackExt.name} · Source Only",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                    if (detail.status.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                                        ) {
                                            Text(
                                                text = detail.status,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = detail.title,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }

                    if (isLoading) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    } else if (errorMessage != null) {
                        item {
                            Text(
                                text = errorMessage.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }

                    if (selectedTab == DetailsBottomTab.INFO) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Synopsis",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = detail.description.ifBlank { "No description provided by ${fallbackExt.name}." },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (detail.genres.isNotEmpty()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = detail.genres.joinToString(" · "),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        item {
                            AnymeXCommentsPanel(mediaTitle = detail.title)
                        }
                    }
                }
            }
        }

        // Top floating Back button
        IconButton(
            onClick = onBackClick,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f))
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }

        val continueItem = remember(detail.items) { detail.items.firstOrNull() }
        AnymeXDetailsFloatingBar(
            selectedTab = selectedTab,
            isAnime = effectiveIsAnime,
            onSelectTab = { selectedTab = it },
            continueItem = continueItem,
            continueSeriesTitle = detail.title,
            continueThumbnailUrl = detail.coverUrl,
            onContinueClick = continueItem?.let { item -> { launchItem(item, false) } },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )
    }
}

