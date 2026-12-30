package com.anisync.android.presentation.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.anisync.android.extension.DualPageMode
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionPage
import com.anisync.android.extension.ExtensionType
import com.anisync.android.extension.ReaderBackgroundTheme
import com.anisync.android.extension.ReaderDirection
import com.anisync.android.extension.ReaderLayoutMode
import com.anisync.android.presentation.components.player.AnymeXExpressiveSlider
import com.anisync.android.presentation.components.player.AnymeXFlowerBadge
import com.anisync.android.presentation.components.player.scallopedFlowerShape
import com.anisync.android.presentation.extensions.ExtensionSettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Built-in Manga Reader combining Yugen's fast `loadPageBitmap` + lookahead preloader engine
 * with AnymeX's HUD & 4-tabbed `ReaderSettingsDrawer` (Screenshots 2 & 3).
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
    val context = LocalContext.current
    val activity = remember(context) { context.findReaderActivity() }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    val config by viewModel.repository.readerSettings.collectAsState()
    var activeChapter by remember(chapterNumber) { mutableIntStateOf(chapterNumber) }
    var activeChapterUrl by remember(chapterUrl) { mutableStateOf(chapterUrl) }
    var currentPage by remember { mutableIntStateOf(1) }
    var hudVisible by remember { mutableStateOf(true) }
    var showSettingsDrawer by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var isAutoScrolling by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var synced by remember(activeChapter, activeChapterUrl) { mutableStateOf(false) }

    var pages by remember { mutableStateOf<List<ExtensionPage>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val chapterSequence = remember(sourceName, activeChapter, activeChapterUrl) {
        viewModel.repository.getChapterSequence(sourceName)
    }
    val currentChapterMeta = remember(chapterSequence, activeChapter, activeChapterUrl) {
        chapterSequence.find {
            (activeChapterUrl.isNotBlank() && it.url == activeChapterUrl) || it.number == activeChapter
        }
    }
    val chapterOrdinal = remember(chapterSequence, activeChapter, activeChapterUrl) {
        val idx = chapterSequence.indexOfFirst {
            (activeChapterUrl.isNotBlank() && it.url == activeChapterUrl) || it.number == activeChapter
        }
        if (idx >= 0) idx + 1 else activeChapter.coerceAtLeast(1)
    }
    val chapterHeaderTitle = if (chapterSequence.isNotEmpty()) {
        "Chapter $chapterOrdinal of ${chapterSequence.size}"
    } else {
        "Chapter $activeChapter"
    }
    val chapterSubTitle = currentChapterMeta?.title?.takeIf { it.isNotBlank() }
        ?: "Chapter $activeChapter"

    val jumpToChapter: (ExtensionMediaItem) -> Unit = { target ->
        activeChapter = target.number
        activeChapterUrl = target.url
        currentPage = 1
        zoomScale = 1f
        isAutoScrolling = false
    }

    val stepChapter: (Int) -> Unit = { delta ->
        val adj = viewModel.repository.findAdjacentChapter(sourceName, activeChapterUrl, activeChapter, delta)
        if (adj != null) {
            jumpToChapter(adj)
        } else if (delta < 0 && activeChapter > 1) {
            activeChapter--
            currentPage = 1
            zoomScale = 1f
            isAutoScrolling = false
        } else if (delta > 0) {
            Toast.makeText(context, "No next chapter available", Toast.LENGTH_SHORT).show()
        }
    }

    // Immersive reader system bars + keepScreenOn + custom brightness
    DisposableEffect(activity, view, config.keepScreenOn, config.customBrightnessEnabled, config.customBrightnessValue) {
        val win = activity?.window
        if (win != null) {
            val controller = WindowCompat.getInsetsController(win, view)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (config.keepScreenOn) {
                win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            if (config.customBrightnessEnabled && config.customBrightnessValue > 0) {
                val lp = win.attributes
                lp.screenBrightness = (config.customBrightnessValue / 100f).coerceIn(0.05f, 1f)
                win.attributes = lp
            }
        }
        onDispose {
            val w = activity?.window ?: return@onDispose
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val lp = w.attributes
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            w.attributes = lp
            WindowCompat.getInsetsController(w, view)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    // Load chapter pages from local download or Mihon source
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
            val source = viewModel.repository.findExtensionByName(sourceName)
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

    // Yugen-style lookahead page preloader
    LaunchedEffect(pages, currentPage, activeChapterUrl, config.preloadPages) {
        if (pages.isEmpty()) return@LaunchedEffect
        val startIdx = (currentPage - 1).coerceAtLeast(0)
        val endIdx = (startIdx + config.preloadPages).coerceAtMost(pages.lastIndex)
        for (i in startIdx..endIdx) {
            launch(Dispatchers.IO) {
                viewModel.repository.loadPageBitmap(pages[i], activeChapterUrl)
            }
        }
    }

    val totalPages = pages.size.coerceAtLeast(1)
    LaunchedEffect(currentPage, activeChapter, pages.size) {
        if (pages.isNotEmpty() && currentPage >= pages.size && !synced) {
            synced = true
            onChapterAutoSync(mediaId, activeChapter)
        }
    }

    val isSystemDark = isSystemInDarkTheme()
    val readerBgColor = when (config.backgroundTheme) {
        ReaderBackgroundTheme.BLACK -> Color(0xFF0A0B0E)
        ReaderBackgroundTheme.GRAY -> Color(0xFF20222A)
        ReaderBackgroundTheme.WHITE -> Color(0xFFF6F6F8)
        ReaderBackgroundTheme.AUTO -> if (isSystemDark) Color(0xFF0A0B0E) else Color(0xFFF6F6F8)
    }

    val pageColorFilter = remember(config.grayscale, config.invertColors, config.enhanceColors) {
        buildReaderColorFilter(
            grayscale = config.grayscale,
            invert = config.invertColors,
            enhanceContrast = config.enhanceColors,
        )
    }
    val bitmapFilterQuality = when (config.imageFilterQuality) {
        0 -> FilterQuality.None
        1 -> FilterQuality.Low
        else -> FilterQuality.High
    }

    val listState = rememberLazyListState()
    val orientationConfig = LocalConfiguration.current
    val isLandscape = orientationConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
    val useDualSpread = config.layout == ReaderLayoutMode.PAGED && (
        config.dualPageMode == DualPageMode.FORCE ||
            (config.dualPageMode == DualPageMode.AUTO && isLandscape)
        )
    val pagedUnits: List<List<ExtensionPage>> = remember(pages, useDualSpread) {
        if (useDualSpread) pages.chunked(2) else pages.map { listOf(it) }
    }
    val pagerState = rememberPagerState(pageCount = { pagedUnits.size.coerceAtLeast(1) })

    // Smooth auto-scroll coroutine for both Continuous and Paged layouts
    LaunchedEffect(isAutoScrolling, config.layout, config.autoScrollSpeedSec, pages.size) {
        if (!isAutoScrolling || pages.isEmpty()) return@LaunchedEffect
        hudVisible = false
        if (config.layout == ReaderLayoutMode.CONTINUOUS) {
            val pxPerTick = (120f / config.autoScrollSpeedSec.coerceAtLeast(1f)).coerceIn(8f, 120f)
            while (isActive && isAutoScrolling) {
                val scrolled = listState.animateScrollBy(pxPerTick)
                if (scrolled == 0f) {
                    isAutoScrolling = false
                    hudVisible = true
                    break
                }
                delay(16L)
            }
        } else {
            val delayMs = (config.autoScrollSpeedSec * 1000L).toLong().coerceAtLeast(800L)
            while (isActive && isAutoScrolling) {
                delay(delayMs)
                if (pagerState.currentPage < pagedUnits.lastIndex) {
                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                } else {
                    isAutoScrolling = false
                    hudVisible = true
                }
            }
        }
    }

    val stepPage: (Int) -> Unit = { delta ->
        if (config.layout == ReaderLayoutMode.CONTINUOUS) {
            val next = (listState.firstVisibleItemIndex + delta).coerceIn(0, (pages.size - 1).coerceAtLeast(0))
            scope.launch { listState.animateScrollToItem(next) }
        } else {
            val next = (pagerState.currentPage + delta).coerceIn(0, (pagedUnits.size - 1).coerceAtLeast(0))
            scope.launch { pagerState.animateScrollToPage(next) }
        }
    }

    val canPrevChapter = remember(chapterSequence, activeChapter, activeChapterUrl) {
        viewModel.repository.findAdjacentChapter(sourceName, activeChapterUrl, activeChapter, -1) != null ||
            activeChapter > 1
    }
    val canNextChapter = remember(chapterSequence, activeChapter, activeChapterUrl) {
        viewModel.repository.findAdjacentChapter(sourceName, activeChapterUrl, activeChapter, 1) != null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(readerBgColor)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (!config.volumeKeysNav || keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val forwardDelta = if (config.invertVolumeKeys) -1 else 1
                when (keyEvent.key) {
                    Key.VolumeDown -> {
                        stepPage(forwardDelta)
                        true
                    }
                    Key.VolumeUp -> {
                        stepPage(-forwardDelta)
                        true
                    }
                    else -> false
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.size >= 2) {
                            val zoomChange = event.calculateZoom()
                            if (zoomChange != 1f) {
                                zoomScale = (zoomScale * zoomChange).coerceIn(1f, 2.8f)
                                event.changes.forEach { it.consume() }
                            }
                        } else if (event.changes.all { !it.pressed }) {
                            break
                        }
                    }
                }
            }
            .pointerInput(config.tapZonesEnabled, config.direction, config.layout) {
                detectTapGestures(
                    onDoubleTap = {
                        zoomScale = if (zoomScale > 1.25f) 1f else 2f
                    },
                    onTap = { tapOffset ->
                        if (showSettingsDrawer) {
                            showSettingsDrawer = false
                            return@detectTapGestures
                        }
                        if (!config.tapZonesEnabled) {
                            hudVisible = !hudVisible
                            return@detectTapGestures
                        }
                        val third = size.width / 3f
                        val isRtl = config.direction == ReaderDirection.RTL
                        when {
                            tapOffset.x < third -> stepPage(if (isRtl) 1 else -1)
                            tapOffset.x > third * 2f -> stepPage(if (isRtl) -1 else 1)
                            else -> hudVisible = !hudVisible
                        }
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                },
        ) {
            when {
                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                errorMessage != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            color = Color.White.copy(alpha = 0.88f),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = { hudVisible = true }) {
                            Text("Show Controls")
                        }
                    }
                }
                config.layout == ReaderLayoutMode.CONTINUOUS -> {
                    LaunchedEffect(listState.firstVisibleItemIndex) {
                        if (pages.isNotEmpty()) {
                            currentPage = (listState.firstVisibleItemIndex + 1).coerceIn(1, totalPages)
                        }
                    }
                    LazyColumn(
                        state = listState,
                        reverseLayout = config.direction == ReaderDirection.BOTTOM_UP,
                        contentPadding = PaddingValues(vertical = 86.dp),
                        verticalArrangement = Arrangement.spacedBy(if (config.spacedPages) 10.dp else 0.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(pages, key = { "${activeChapterUrl}_${it.index}" }) { page ->
                            RealMangaPage(
                                page = page,
                                chapterUrl = activeChapterUrl,
                                fitToWidth = config.fitToWidth,
                                colorFilter = pageColorFilter,
                                filterQuality = bitmapFilterQuality,
                                bgColor = readerBgColor,
                                viewModel = viewModel,
                            )
                        }
                        if (config.overscrollToChapter && pages.isNotEmpty()) {
                            item(key = "chapter_footer") {
                                ChapterOverscrollFooter(
                                    currentChapter = activeChapter,
                                    canGoNext = canNextChapter,
                                    onNextChapter = { stepChapter(1) },
                                )
                            }
                        }
                    }
                }
                else -> {
                    LaunchedEffect(pagerState.currentPage, pagedUnits) {
                        val firstPage = pagedUnits.getOrNull(pagerState.currentPage)?.firstOrNull()
                        if (firstPage != null) {
                            currentPage = (firstPage.index + 1).coerceIn(1, totalPages)
                        }
                    }
                    HorizontalPager(
                        state = pagerState,
                        reverseLayout = config.direction == ReaderDirection.RTL,
                        modifier = Modifier.fillMaxSize(),
                    ) { pageIdx ->
                        val spread = pagedUnits.getOrNull(pageIdx).orEmpty()
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            spread.forEach { pg ->
                                RealMangaPage(
                                    page = pg,
                                    chapterUrl = activeChapterUrl,
                                    fitToWidth = false,
                                    colorFilter = pageColorFilter,
                                    filterQuality = bitmapFilterQuality,
                                    bgColor = readerBgColor,
                                    viewModel = viewModel,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Custom color tint & dim brightness overlays
        if (config.colorFilterEnabled && config.colorFilterA > 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Color(
                            red = config.colorFilterR / 255f,
                            green = config.colorFilterG / 255f,
                            blue = config.colorFilterB / 255f,
                            alpha = (config.colorFilterA / 255f).coerceIn(0f, 0.8f),
                        )
                    )
            )
        }
        if (config.customBrightnessEnabled && config.customBrightnessValue < 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Color.Black.copy(
                            alpha = (-config.customBrightnessValue / 100f).coerceIn(0f, 0.78f)
                        )
                    )
            )
        }

        // AnymeX Top Overlay + Chapter Pill + Persistent Page Indicator (Screenshot 3)
        val chevronTurns by animateFloatAsState(if (showChaptersSheet) 180f else 0f, label = "chChevron")
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AnymeXFlowerBadge(
                    icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    size = 52.dp,
                    iconSize = 26.dp,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    onClick = onBackClick,
                )

                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .clip(RoundedCornerShape(30.dp))
                        .clickable { showChaptersSheet = true },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = chapterHeaderTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = chapterSubTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Chapters",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.rotate(chevronTurns),
                        )
                    }
                }

                AnymeXFlowerBadge(
                    icon = Icons.Default.Tune,
                    size = 52.dp,
                    iconSize = 22.dp,
                    containerColor = if (showSettingsDrawer) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)
                    },
                    contentColor = if (showSettingsDrawer) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    onClick = { showSettingsDrawer = !showSettingsDrawer },
                )
            }
        }

        // Persistent or HUD Page Pill below top bar (Screenshot 3)
        AnimatedVisibility(
            visible = (hudVisible || config.persistentPageIndicator) && pages.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = if (hudVisible) 76.dp else 10.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
            ) {
                Text(
                    text = "Page $currentPage of $totalPages",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }

        // Compact floating Stop Auto-Scroll pill when HUD is hidden
        AnimatedVisibility(
            visible = isAutoScrolling && !hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        isAutoScrolling = false
                        hudVisible = true
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Pause,
                        contentDescription = "Pause auto scroll",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Pause Auto Scroll",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        // AnymeX Bottom Floating Dock (Screenshot 3)
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(34.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                tonalElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (pages.isNotEmpty()) {
                        AnymeXExpressiveSlider(
                            value = currentPage.toFloat(),
                            valueRange = 1f..totalPages.toFloat().coerceAtLeast(1.01f),
                            onValueChange = { target ->
                                val targetPage = target.roundToInt().coerceIn(1, totalPages)
                                currentPage = targetPage
                                val zeroIdx = (targetPage - 1).coerceAtLeast(0)
                                scope.launch {
                                    if (config.layout == ReaderLayoutMode.CONTINUOUS) {
                                        listState.scrollToItem(zeroIdx)
                                    } else {
                                        val spreadIdx = if (useDualSpread) zeroIdx / 2 else zeroIdx
                                        pagerState.scrollToPage(spreadIdx.coerceIn(0, pagedUnits.lastIndex))
                                    }
                                }
                            },
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            thumbColor = MaterialTheme.colorScheme.primary,
                            trackHeight = 10.dp,
                            thumbHeight = 28.dp,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Loading chapter pages…",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Prev Chapter Button
                        Surface(
                            shape = RoundedCornerShape(28.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                                alpha = if (canPrevChapter) 1f else 0.4f
                            ),
                            modifier = Modifier
                                .width(68.dp)
                                .height(54.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .clickable(enabled = canPrevChapter) { stepChapter(-1) },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.SkipPrevious,
                                    contentDescription = "Previous chapter",
                                    tint = MaterialTheme.colorScheme.onSurface.copy(
                                        alpha = if (canPrevChapter) 1f else 0.4f
                                    ),
                                )
                            }
                        }

                        // Auto Scroll Toggle Pill
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (isAutoScrolling) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable(enabled = pages.isNotEmpty()) {
                                    isAutoScrolling = !isAutoScrolling
                                },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (isAutoScrolling) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = if (isAutoScrolling) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (isAutoScrolling) "Scrolling" else "Auto Scroll",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isAutoScrolling) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                )
                            }
                        }

                        // Next Chapter Pastel Accent Button (Screenshot 3)
                        Surface(
                            shape = RoundedCornerShape(28.dp),
                            color = MaterialTheme.colorScheme.primary.copy(
                                alpha = if (canNextChapter) 1f else 0.4f
                            ),
                            modifier = Modifier
                                .width(68.dp)
                                .height(54.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .clickable(enabled = canNextChapter) { stepChapter(1) },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = "Next chapter",
                                    tint = MaterialTheme.colorScheme.onPrimary.copy(
                                        alpha = if (canNextChapter) 1f else 0.45f
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Right-side Slide-In Reader Settings Drawer (Screenshot 2)
        ReaderSettingsDrawer(
            visible = showSettingsDrawer,
            config = config,
            onUpdateConfig = { viewModel.repository.updateReaderSettings(it) },
            onDownloadChapter = {
                val source = viewModel.repository.findExtensionByName(sourceName)
                if (source == null || activeChapterUrl.isBlank()) {
                    Toast.makeText(context, "Chapter unavailable for offline download", Toast.LENGTH_SHORT).show()
                } else {
                    val item = currentChapterMeta ?: ExtensionMediaItem(
                        number = activeChapter,
                        title = chapterSubTitle,
                        subtitle = source.name,
                        url = activeChapterUrl,
                    )
                    viewModel.repository.enqueueDownload(
                        extension = source,
                        mediaKey = if (mediaId > 0) mediaId.toString() else sourceName,
                        mediaTitle = title,
                        item = item,
                        isAnime = false,
                    )
                    Toast.makeText(context, "Downloading Chapter $activeChapter…", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showSettingsDrawer = false },
        )

        if (showChaptersSheet) {
            ReaderChaptersSheet(
                chapters = chapterSequence,
                currentChapterNumber = activeChapter,
                currentChapterUrl = activeChapterUrl,
                onSelectChapter = jumpToChapter,
                onDismiss = { showChaptersSheet = false },
            )
        }
    }
}

@Composable
private fun ChapterOverscrollFooter(
    currentChapter: Int,
    canGoNext: Boolean,
    onNextChapter: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 28.dp),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Finished Chapter $currentChapter",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            if (canGoNext) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onNextChapter),
                ) {
                    Text(
                        text = "Continue to Next Chapter",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RealMangaPage(
    page: ExtensionPage,
    chapterUrl: String,
    fitToWidth: Boolean,
    colorFilter: ColorFilter?,
    filterQuality: FilterQuality,
    bgColor: Color,
    viewModel: ExtensionSettingsViewModel,
    modifier: Modifier = Modifier,
) {
    var tiles by remember(page.imageUrl, page.extensionId, chapterUrl) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var failed by remember(page.imageUrl, page.extensionId, chapterUrl) { mutableStateOf(false) }

    LaunchedEffect(page.imageUrl, page.extensionId, chapterUrl) {
        failed = false
        val loaded = viewModel.repository.loadPageTiles(page = page, chapterUrl = chapterUrl)
        tiles = loaded
        if (loaded.isEmpty()) failed = true
    }

    DisposableEffect(page.imageUrl, page.extensionId, chapterUrl) {
        onDispose {
            tiles = emptyList()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        when {
            tiles.isNotEmpty() -> {
                if (tiles.size == 1) {
                    Image(
                        bitmap = tiles[0].asImageBitmap(),
                        contentDescription = "Page ${page.index}",
                        contentScale = if (fitToWidth) ContentScale.FillWidth else ContentScale.Fit,
                        colorFilter = colorFilter,
                        filterQuality = filterQuality,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        tiles.forEachIndexed { idx, tileBmp ->
                            Image(
                                bitmap = tileBmp.asImageBitmap(),
                                contentDescription = "Page ${page.index} slice ${idx + 1}",
                                contentScale = if (fitToWidth) ContentScale.FillWidth else ContentScale.Fit,
                                colorFilter = colorFilter,
                                filterQuality = filterQuality,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            failed -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Failed to load page ${page.index + 1}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Loading page ${page.index + 1}…",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

private fun buildReaderColorFilter(
    grayscale: Boolean,
    invert: Boolean,
    enhanceContrast: Boolean,
): ColorFilter? {
    if (!grayscale && !invert && !enhanceContrast) return null
    val combined = ColorMatrix()
    if (grayscale) {
        val sat = ColorMatrix().apply { setToSaturation(0f) }
        combined.timesAssign(sat)
    }
    if (enhanceContrast) {
        val c = 1.18f
        val t = (1f - c) * 128f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        combined.timesAssign(contrastMatrix)
    }
    if (invert) {
        val invertMatrix = ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        combined.timesAssign(invertMatrix)
    }
    return ColorFilter.colorMatrix(combined)
}

private tailrec fun Context.findReaderActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findReaderActivity()
    else -> null
}
