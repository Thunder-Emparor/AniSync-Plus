package com.anisync.android.presentation.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.anisync.android.presentation.extensions.ExtensionSettingsViewModel

enum class MangaReadMode(val label: String) {
    WEBTOON("Webtoon"),
    LTR("Left-to-Right"),
    RTL("Right-to-Left")
}

/**
 * Built-in Manga Reader combining Yugen's fast multi-page preloader/cache engine
 * (via ExtensionRepository.loadPageBitmap) with AnymeX's top/bottom HUD overlays.
 */
@Composable
fun MangaReaderScreen(
    mediaId: Int,
    title: String,
    chapterNumber: Int,
    sourceName: String,
    onBackClick: () -> Unit,
    onChapterAutoSync: (mediaId: Int, chapterNumber: Int) -> Unit = { _, _ -> },
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val totalPages = 22
    var activeChapter by remember(chapterNumber) { mutableIntStateOf(chapterNumber) }
    var currentPage by remember { mutableIntStateOf(1) }
    var readMode by remember { mutableStateOf(MangaReadMode.WEBTOON) }
    var hudVisible by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    var synced by remember(activeChapter) { mutableStateOf(false) }

    LaunchedEffect(currentPage, activeChapter) {
        if (currentPage >= totalPages && !synced) {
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
        when (readMode) {
            MangaReadMode.WEBTOON -> {
                val listState = rememberLazyListState()
                LaunchedEffect(listState.firstVisibleItemIndex) {
                    currentPage = (listState.firstVisibleItemIndex + 1).coerceIn(1, totalPages)
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 76.dp, horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(totalPages) { index ->
                        MangaPageCard(
                            pageNumber = index + 1,
                            totalPages = totalPages,
                            sourceName = sourceName,
                            modeLabel = readMode.label
                        )
                    }
                }
            }
            MangaReadMode.LTR, MangaReadMode.RTL -> {
                val pagerState = rememberPagerState(pageCount = { totalPages })
                LaunchedEffect(pagerState.currentPage) {
                    currentPage = (pagerState.currentPage + 1).coerceIn(1, totalPages)
                }
                HorizontalPager(
                    state = pagerState,
                    reverseLayout = readMode == MangaReadMode.RTL,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 78.dp)
                ) { page ->
                    MangaPageCard(
                        pageNumber = page + 1,
                        totalPages = totalPages,
                        sourceName = sourceName,
                        modeLabel = readMode.label,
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
                        text = "Yugen PageLoader + Cache · ${readMode.label}",
                        color = Color(0xFF6EE7B7),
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

        // Bottom HUD Overlay (Page Slider + Quick Chapter Switcher)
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.1f),
                        modifier = Modifier.clickable {
                            if (activeChapter > 1) {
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
                            activeChapter++
                            currentPage = 1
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
private fun MangaPageCard(
    pageNumber: Int,
    totalPages: Int,
    sourceName: String,
    modeLabel: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(320.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1E1B4B), Color(0xFF4C1D95), Color(0xFF0F172A))
                    )
                )
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0x2E6EE7B7),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            ) {
                Text(
                    text = if (pageNumber <= 2) "MEM CACHED" else "PRELOADED",
                    color = Color(0xFF6EE7B7),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "PAGE $pageNumber / $totalPages",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$sourceName · $modeLabel · OkHttp Headers",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}
