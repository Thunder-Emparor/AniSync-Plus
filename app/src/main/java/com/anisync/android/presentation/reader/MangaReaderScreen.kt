package com.anisync.android.presentation.reader

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.anisync.android.extension.ExtensionPage
import com.anisync.android.extension.ExtensionType
import com.anisync.android.presentation.extensions.ExtensionSettingsViewModel

enum class MangaReadMode(val label: String) {
    WEBTOON("Webtoon"),
    LTR("Left-to-Right"),
    RTL("Right-to-Left")
}

/**
 * Built-in Manga Reader combining Yugen's fast multi-page preloader/cache engine
 * (ExtensionRepository.loadPageBitmap) with AnymeX's top/bottom HUD overlays.
 * Zero mock pages or placeholder gradients.
 */
@Composable
fun MangaReaderScreen(
    mediaId: Int,
    title: String,
    chapterNumber: Int,
    sourceName: String,
    chapterUrl: String = "",
    onBackClick: () -> Unit,
    onChapterAutoSync: (mediaId: Int, chapterNumber: Int) -> Unit = { _, _ -> },
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    var activeChapter by remember(chapterNumber) { mutableIntStateOf(chapterNumber) }
    var activeChapterUrl by remember(chapterUrl) { mutableStateOf(chapterUrl) }
    var currentPage by remember { mutableIntStateOf(1) }
    var readMode by remember { mutableStateOf(MangaReadMode.WEBTOON) }
    var hudVisible by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    var synced by remember(activeChapter, activeChapterUrl) { mutableStateOf(false) }

    var pages by remember { mutableStateOf<List<ExtensionPage>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(activeChapter, sourceName, activeChapterUrl) {
        isLoading = true
        errorMessage = null
        val targetUrl = activeChapterUrl
        if (targetUrl.startsWith("local_chapter://")) {
            val localDir = targetUrl.removePrefix("local_chapter://")
            val localPages = viewModel.repository.getLocalChapterPages(localDir)
            pages = localPages
            if (localPages.isEmpty()) errorMessage = "Downloaded pages missing on disk."
        } else {
            val source = viewModel.repository.getInstalledFor(ExtensionType.MANGA)
                .find { it.name == sourceName }
                ?: viewModel.repository.getInstalledFor(ExtensionType.MANGA).firstOrNull()
            if (source == null) {
                errorMessage = "No installed Mihon manga extension found."
                pages = emptyList()
            } else if (targetUrl.isBlank()) {
                errorMessage = "No chapter URL provided by $sourceName."
                pages = emptyList()
            } else {
                viewModel.repository.getPagesForChapter(source, targetUrl)
                    .onSuccess { list ->
                        pages = list
                        if (list.isEmpty()) errorMessage = "No pages returned for this chapter."
                    }
                    .onFailure { err ->
                        pages = emptyList()
                        errorMessage = err.message ?: "Failed to load chapter pages."
                    }
            }
        }
        isLoading = false
    }

    val totalPages = pages.size.coerceAtLeast(1)
    LaunchedEffect(currentPage, activeChapter, pages.size) {
        if (pages.isNotEmpty() && currentPage >= pages.size && !synced) {
            synced = true
            onChapterAutoSync(mediaId, activeChapter)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0C0D10))
            .clickable { hudVisible = !hudVisible }
    ) {
        when {
            isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            }
            errorMessage != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        color = Color.White.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center
                    )
                }
            }
            readMode == MangaReadMode.WEBTOON -> {
                val listState = rememberLazyListState()
                LaunchedEffect(listState.firstVisibleItemIndex) {
                    currentPage = (listState.firstVisibleItemIndex + 1).coerceIn(1, totalPages)
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 76.dp, horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(pages, key = { it.index }) { page ->
                        RealMangaPage(
                            page = page,
                            chapterUrl = activeChapterUrl,
                            viewModel = viewModel
                        )
                    }
                }
            }
            else -> {
                val pagerState = rememberPagerState(pageCount = { pages.size })
                LaunchedEffect(pagerState.currentPage) {
                    currentPage = (pagerState.currentPage + 1).coerceIn(1, totalPages)
                }
                HorizontalPager(
                    state = pagerState,
                    reverseLayout = readMode == MangaReadMode.RTL,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 76.dp)
                ) { index ->
                    RealMangaPage(
                        page = pages[index],
                        chapterUrl = activeChapterUrl,
                        viewModel = viewModel,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Top HUD Overlay
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xE60E1016))
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBackClick) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "$title · Ch $activeChapter",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$sourceName · ${readMode.label}",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                IconButton(onClick = { showSettings = !showSettings }) {
                    Icon(Icons.Default.Settings, contentDescription = "Reader settings", tint = Color.White)
                }
            }
        }

        // Reader Settings Sheet
        AnimatedVisibility(
            visible = hudVisible && showSettings,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 14.dp, end = 14.dp, bottom = 108.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xF2141720),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Reading Mode",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MangaReadMode.entries.forEach { mode ->
                            FilterChip(
                                selected = readMode == mode,
                                onClick = { readMode = mode },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }
            }
        }

        // Bottom HUD Overlay
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xEB0E1016))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                if (pages.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("$currentPage", color = Color.White, style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = currentPage.toFloat(),
                            onValueChange = { currentPage = it.toInt().coerceIn(1, totalPages) },
                            valueRange = 1f..totalPages.toFloat(),
                            modifier = Modifier.weight(1f)
                        )
                        Text("$totalPages", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.1f),
                        modifier = Modifier.clickable {
                            val adj = viewModel.repository.findAdjacentChapter(sourceName, activeChapterUrl, activeChapter, -1)
                            if (adj != null) {
                                activeChapter = adj.number
                                activeChapterUrl = adj.url
                                currentPage = 1
                            } else if (activeChapter > 1) {
                                activeChapter--
                                currentPage = 1
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = Color.White)
                            Text("Prev Ch", color = Color.White, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text(
                        text = if (synced) "Ch $activeChapter synced to AniList" else "Auto-sync on last page",
                        color = if (synced) Color(0xFF6EE7B7) else Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.1f),
                        modifier = Modifier.clickable {
                            val adj = viewModel.repository.findAdjacentChapter(sourceName, activeChapterUrl, activeChapter, 1)
                            if (adj != null) {
                                activeChapter = adj.number
                                activeChapterUrl = adj.url
                                currentPage = 1
                            } else {
                                activeChapter++
                                currentPage = 1
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Next Ch", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RealMangaPage(
    page: ExtensionPage,
    chapterUrl: String,
    viewModel: ExtensionSettingsViewModel,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(page.imageUrl, page.extensionId, chapterUrl) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(page.imageUrl, page.extensionId, chapterUrl) { mutableStateOf(false) }

    LaunchedEffect(page.imageUrl, page.extensionId, chapterUrl) {
        failed = false
        val loaded = viewModel.repository.loadPageBitmap(page = page, chapterUrl = chapterUrl)
        bitmap = loaded
        if (loaded == null) failed = true
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF0C0D10)),
        contentAlignment = Alignment.Center
    ) {
        when {
            bitmap != null -> {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = "Page ${page.index}",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            failed -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Failed to load page ${page.index}",
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.White)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Loading page ${page.index}…",
                            color = Color.White.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}
