package com.anisync.android.presentation.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionType
import com.anisync.android.extension.NovelReplacementRule
import com.anisync.android.extension.NovelTextBookmark
import com.anisync.android.presentation.extensions.ExtensionSettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full AnymeX-style Novel Reader backed by Yugen's LNReader JS host & offline cache.
 * Supports Continuous Scroll + Paginated Book mode, Overscroll chapter switching, Bookmarks &
 * Highlights, Dictionary Lookup, Find/Replace rules, Auto-Scroll, Volume-key scroll, TTS Floating
 * Bar, Focus Footer, and active tracker sync.
 */
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
    ExperimentalFoundationApi::class,
)
@Composable
fun NovelReaderScreen(
    mediaId: Int,
    title: String,
    chapterNumber: Int,
    sourceName: String,
    chapterUrl: String,
    onBackClick: () -> Unit,
    onChapterAutoSync: (mediaId: Int, chapterNumber: Int) -> Unit = { _, _ -> },
    viewModel: ExtensionSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val repository = viewModel.repository
    val config by repository.novelSettings.collectAsState()
    val downloadsMap by repository.downloads.collectAsState()

    val allExtensions by repository.extensions.collectAsState()
    val sourceExt = remember(sourceName, allExtensions) { repository.findNovelExtension(sourceName) }

    val bookKey = remember(mediaId, title, sourceName) {
        if (mediaId != 0) "m_$mediaId" else "s_${sourceName}_${title.lowercase().hashCode()}"
    }
    var bookmarks by remember(bookKey) { mutableStateOf(repository.getNovelBookmarks(bookKey)) }

    var activeChapterUrl by remember(chapterUrl) { mutableStateOf(chapterUrl) }
    var activeChapterNumber by remember(chapterNumber) { mutableIntStateOf(chapterNumber) }
    val allChapters = remember(sourceName, activeChapterUrl) { repository.getChapterSequence(sourceName) }
    var activeChapterTitle by remember(chapterNumber, chapterUrl, allChapters) {
        mutableStateOf(
            allChapters.find { it.url == chapterUrl || it.number == chapterNumber }?.title
                ?: "Chapter $chapterNumber"
        )
    }

    var blocks by remember { mutableStateOf<List<NovelBlock>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    var showControls by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var selectedParagraph by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var settingsTab by remember { mutableIntStateOf(0) } // 0=Display, 1=Theme, 2=Navigation, 3=TTS

    var isAutoScrolling by remember { mutableStateOf(false) }
    var autoSynced by remember(activeChapterNumber, activeChapterUrl) { mutableStateOf(false) }

    // Overscroll chapter switch feedback state
    var overscrollPullPx by remember { mutableFloatStateOf(0f) } // negative = bottom (next), positive = top (prev)
    val overscrollThresholdPx = 150f

    // Clock & Battery % live status for Bottom Bar / Focus Footer
    var timeText by remember { mutableStateOf("--:--") }
    var batteryPct by remember { mutableIntStateOf(100) }
    LaunchedEffect(config.showBatteryAndTime) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            timeText = fmt.format(Date())
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (pct in 0..100) {
                batteryPct = pct
            } else {
                val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val lvl = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                if (lvl >= 0 && scale > 0) batteryPct = ((lvl * 100f) / scale).roundToInt()
            }
            delay(15_000L)
        }
    }

    // Auto-hide controls after inactivity if enabled
    LaunchedEffect(showControls, config.autoHideControls, showSettingsSheet, showChaptersSheet) {
        if (showControls && config.autoHideControls && !showSettingsSheet && !showChaptersSheet) {
            delay(4500L)
            showControls = false
        }
    }

    // TTS Engine state
    var ttsReady by remember { mutableStateOf(false) }
    var isTtsPlaying by remember { mutableStateOf(false) }
    var showTtsBar by remember { mutableStateOf(false) }
    var ttsBlockIndex by remember { mutableIntStateOf(-1) }
    var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }

    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    var viewportWidthPx by remember { mutableIntStateOf(0) }

    val paginatedPages = remember(blocks, config.paginatedMode, config.fontSizeSp, config.lineHeightMultiplier) {
        if (config.paginatedMode) resolveNovelPages(blocks, config) else emptyList()
    }
    val pagerState = rememberPagerState(pageCount = { paginatedPages.size.coerceAtLeast(1) })

    val baseBg = MaterialTheme.colorScheme.background
    val themePalette = remember(config.themePreset, config.backgroundOpacity, baseBg) {
        val raw = when (config.themePreset) {
            "Sepia" -> NovelThemeColors("Sepia", Color(0xFFF6EEDF), Color(0xFFEDE0C8), Color(0xFF3E2F1E), Color(0xFF6B5842))
            "Paper" -> NovelThemeColors("Paper", Color(0xFFFAF9F5), Color(0xFFF0EEE9), Color(0xFF1F1E1C), Color(0xFF5D5B55))
            "Dark" -> NovelThemeColors("Dark", Color(0xFF18191D), Color(0xFF23252C), Color(0xFFE6E6EC), Color(0xFFA0A4B0))
            "AMOLED Black" -> NovelThemeColors("AMOLED Black", Color.Black, Color(0xFF0E0F12), Color(0xFFEAEAEA), Color(0xFF9A9A9A))
            else -> {
                val dark = (baseBg.red * 0.299f + baseBg.green * 0.587f + baseBg.blue * 0.114f) < 0.5f
                if (dark) NovelThemeColors("App Theme", baseBg, Color(0xFF1E2027), Color(0xFFEDEDEF), Color(0xFF9FA5B2))
                else NovelThemeColors("App Theme", baseBg, Color(0xFFF3F3F5), Color(0xFF1C1C1E), Color(0xFF5A5A60))
            }
        }
        val op = config.backgroundOpacity.coerceIn(0.65f, 1.0f)
        if (op < 0.99f) raw.copy(background = raw.background.copy(alpha = op)) else raw
    }

    val chosenFontFamily = remember(config.fontFamily) {
        when (config.fontFamily) {
            "Serif" -> FontFamily.Serif
            "Sans" -> FontFamily.SansSerif
            "Monospace" -> FontFamily.Monospace
            else -> FontFamily.Default
        }
    }
    val chosenTextAlign = remember(config.textAlign) {
        when (config.textAlign) {
            "Justify" -> TextAlign.Justify
            "Center" -> TextAlign.Center
            else -> TextAlign.Start
        }
    }

    // Keep screen awake
    DisposableEffect(config.keepScreenOn) {
        val activity = context.findNovelActivity()
        if (config.keepScreenOn) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    val stepChapter: (Int) -> Unit = { delta ->
        val idx = allChapters.indexOfFirst { it.url == activeChapterUrl || it.number == activeChapterNumber }
        val target = if (idx >= 0) allChapters.getOrNull(idx + delta)
        else repository.findAdjacentChapter(sourceName, activeChapterUrl, activeChapterNumber, delta)
        if (target != null) {
            activeChapterUrl = target.url
            activeChapterNumber = target.number
            activeChapterTitle = target.title
        } else {
            Toast.makeText(
                context,
                if (delta < 0) "Already at first chapter" else "Already at latest chapter",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    // Initialize Android Text-to-Speech
    DisposableEffect(context) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            val idx = utteranceId?.split('_')?.getOrNull(1)?.toIntOrNull()
                            if (idx != null) ttsBlockIndex = idx
                        }
                        override fun onDone(utteranceId: String?) {
                            val parts = utteranceId?.split('_').orEmpty()
                            val idx = parts.getOrNull(1)?.toIntOrNull()
                            val chunk = parts.getOrNull(2)?.toIntOrNull() ?: 0
                            val totalChunks = parts.getOrNull(3)?.toIntOrNull() ?: 1
                            if (idx != null && idx >= blocks.lastIndex && chunk >= totalChunks - 1) {
                                isTtsPlaying = false
                                ttsBlockIndex = -1
                                if (config.ttsAutoAdvance) {
                                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                                        stepChapter(+1)
                                    }
                                }
                            }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            isTtsPlaying = false
                        }
                    }
                )
                ttsReady = true
            }
        }
        ttsEngine = engine
        onDispose {
            engine.stop()
            engine.shutdown()
            ttsEngine = null
        }
    }

    LaunchedEffect(config.ttsSpeechRate, config.ttsPitch) {
        ttsEngine?.setSpeechRate(config.ttsSpeechRate.coerceIn(0.5f, 2.5f))
        ttsEngine?.setPitch(config.ttsPitch.coerceIn(0.5f, 1.8f))
    }

    val startTtsAt: (Int) -> Unit = { startFrom ->
        val tts = ttsEngine
        if (tts == null || !ttsReady) {
            Toast.makeText(context, "Text-to-Speech initializing…", Toast.LENGTH_SHORT).show()
        } else {
            tts.stop()
            tts.setSpeechRate(config.ttsSpeechRate.coerceIn(0.5f, 2.5f))
            tts.setPitch(config.ttsPitch.coerceIn(0.5f, 1.8f))
            val safeStart = startFrom.coerceIn(0, (blocks.size - 1).coerceAtLeast(0))
            var queued = 0
            for (i in safeStart until blocks.size) {
                val blk = blocks[i]
                if (blk is NovelBlock.TextBlock && blk.plainText.isNotBlank()) {
                    val chunks = chunkNovelTextForTts(blk.plainText)
                    chunks.forEachIndexed { chunkIdx, chunkText ->
                        val mode = if (queued == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                        tts.speak(chunkText, mode, null, "blk_${i}_${chunkIdx}_${chunks.size}")
                        queued++
                    }
                }
            }
            isTtsPlaying = queued > 0
            showTtsBar = queued > 0 || showTtsBar
            if (queued > 0) ttsBlockIndex = safeStart
        }
    }

    val stopTts: () -> Unit = {
        ttsEngine?.stop()
        isTtsPlaying = false
        ttsBlockIndex = -1
    }

    LaunchedEffect(config.ttsEnabled) {
        if (config.ttsEnabled) showTtsBar = true
    }

    // Load chapter HTML from offline save or Yugen LNReader JS host
    LaunchedEffect(activeChapterUrl, config.cleanText, config.replacementRules, reloadNonce, sourceExt?.id) {
        isLoading = true
        errorMessage = null
        stopTts()
        val ext = sourceExt
        val isLocal = activeChapterUrl.startsWith("local_novel://") ||
            activeChapterUrl.startsWith("file://") ||
            activeChapterUrl.startsWith("/")
        if (ext == null && !isLocal) {
            errorMessage = "Novel extension ($sourceName) not found or disabled."
            isLoading = false
            return@LaunchedEffect
        }
        val dummyExt = ext ?: ExtensionItem(
            id = "offline_novel",
            name = sourceName,
            type = ExtensionType.NOVEL,
            engine = com.anisync.android.extension.ExtensionEngine.LNREADER,
            language = "en",
            version = "1",
        )
        try {
            repository.getNovelChapterHtml(dummyExt, activeChapterUrl)
                .onSuccess { html ->
                    val baseUrl = repository.getSourceBaseUrl(dummyExt).orEmpty()
                    // HTML parsing is CPU work and must not block the UI;
                    // a parser failure falls back to raw text, never blank.
                    val parsed = withContext(Dispatchers.Default) {
                        runCatching {
                            parseNovelHtmlBlocks(html, baseUrl, config.cleanText, config.replacementRules)
                        }.getOrDefault(emptyList())
                            .ifEmpty {
                                runCatching {
                                    novelRawTextBlocks(html, config.cleanText, config.replacementRules)
                                }.getOrDefault(emptyList())
                            }
                    }
                    blocks = parsed
                    if (parsed.isEmpty()) {
                        errorMessage = "This source returned no readable text for " +
                            "the chapter. Tap Retry, or try another source."
                    } else {
                        isLoading = false
                        listState.scrollToItem(0)
                        if (config.paginatedMode) pagerState.scrollToPage(0)
                    }
                }
                .onFailure { err ->
                    errorMessage = err.message ?: "Failed loading chapter"
                    blocks = emptyList()
                }
        } finally {
            isLoading = false
        }
    }

    val scrollFraction by remember(config.paginatedMode, paginatedPages.size) {
        derivedStateOf {
            if (config.paginatedMode) {
                val pCount = paginatedPages.size
                if (pCount <= 1) 1f else (pagerState.currentPage + 1).toFloat() / pCount.toFloat()
            } else {
                val total = blocks.size
                if (total <= 1) 1f
                else {
                    val lastIdx = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: listState.firstVisibleItemIndex
                    ((lastIdx + 1).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                }
            }
        }
    }

    LaunchedEffect(scrollFraction, blocks.size, mediaId, activeChapterNumber) {
        if (!isLoading && blocks.isNotEmpty() && mediaId != 0 && !autoSynced && scrollFraction >= 0.82f) {
            autoSynced = true
            onChapterAutoSync(mediaId, activeChapterNumber)
        }
    }

    LaunchedEffect(isAutoScrolling, config.autoScrollSpeed) {
        while (isAutoScrolling) {
            if (!config.paginatedMode) {
                listState.animateScrollBy(config.autoScrollSpeed * 2.2f)
            }
            delay(30L)
        }
    }

    LaunchedEffect(config.volumeKeysScroll) {
        if (config.volumeKeysScroll) runCatching { focusRequester.requestFocus() }
    }

    // Overscroll chapter switch connection
    val overscrollConnection = remember(config.overscrollToChapter, allChapters) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!config.overscrollToChapter || config.paginatedMode || source != NestedScrollSource.UserInput) {
                    return Offset.Zero
                }
                if (abs(available.y) > 0.5f) {
                    val atTop = !listState.canScrollBackward && available.y > 0f
                    val atBottom = !listState.canScrollForward && available.y < 0f
                    if (atTop || atBottom) {
                        overscrollPullPx = (overscrollPullPx + available.y * 0.45f).coerceIn(-overscrollThresholdPx * 1.4f, overscrollThresholdPx * 1.4f)
                        return Offset(0f, available.y)
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (overscrollPullPx <= -overscrollThresholdPx) {
                    overscrollPullPx = 0f
                    stepChapter(+1)
                } else if (overscrollPullPx >= overscrollThresholdPx) {
                    overscrollPullPx = 0f
                    stepChapter(-1)
                } else {
                    overscrollPullPx = 0f
                }
                return Velocity.Zero
            }
        }
    }

    val currentDownload = remember(downloadsMap, activeChapterUrl, sourceExt?.id, activeChapterNumber) {
        downloadsMap.values.firstOrNull {
            it.itemNumber == activeChapterNumber &&
                (it.itemUrl == activeChapterUrl || it.localPath == activeChapterUrl.removePrefix("local_novel://"))
        }
    }

    val activeHighlightMap = remember(bookmarks, activeChapterUrl, activeChapterNumber) {
        bookmarks
            .filter { it.chapterUrl == activeChapterUrl || it.chapterNumber == activeChapterNumber }
            .associateBy { it.blockIndex }
    }

    val prevTitle = remember(allChapters, activeChapterUrl, activeChapterNumber) {
        val i = allChapters.indexOfFirst { it.url == activeChapterUrl || it.number == activeChapterNumber }
        if (i > 0) allChapters[i - 1].title else null
    }
    val nextTitle = remember(allChapters, activeChapterUrl, activeChapterNumber) {
        val i = allChapters.indexOfFirst { it.url == activeChapterUrl || it.number == activeChapterNumber }
        if (i >= 0 && i + 1 < allChapters.size) allChapters[i + 1].title else null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(themePalette.background)
            .onSizeChanged { sz ->
                viewportWidthPx = sz.width
            }
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (!config.volumeKeysScroll || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.VolumeDown -> {
                        scope.launch {
                            if (config.paginatedMode && pagerState.currentPage < paginatedPages.lastIndex) {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            } else {
                                listState.animateScrollBy(480f)
                            }
                        }
                        true
                    }
                    Key.VolumeUp -> {
                        scope.launch {
                            if (config.paginatedMode && pagerState.currentPage > 0) {
                                pagerState.animateScrollToPage(pagerState.currentPage - 1)
                            } else {
                                listState.animateScrollBy(-480f)
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                showControls = !showControls
            },
    ) {
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text("Loading Chapter $activeChapterNumber…", style = MaterialTheme.typography.bodyMedium, color = themePalette.secondaryInk)
                }
            }
        } else if (errorMessage != null) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Surface(shape = RoundedCornerShape(24.dp), color = themePalette.surface) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Could not open chapter", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = themePalette.ink)
                        Text(errorMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = themePalette.secondaryInk)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = onBackClick) { Text("Back") }
                            Button(onClick = { reloadNonce++ }) { Text("Retry") }
                        }
                    }
                }
            }
        } else if (config.paginatedMode && paginatedPages.isNotEmpty()) {
            // Paginated Book Mode (AnymeX Page Mode)
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(config.tapToScroll, viewportWidthPx) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val up = event.changes.firstOrNull { !it.pressed && it.previousPressed } ?: continue
                                val x = up.position.x
                                if (config.tapToScroll && viewportWidthPx > 0) {
                                    when {
                                        x < viewportWidthPx * 0.25f -> {
                                            if (pagerState.currentPage > 0) scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                            else stepChapter(-1)
                                        }
                                        x > viewportWidthPx * 0.75f -> {
                                            if (pagerState.currentPage < paginatedPages.lastIndex) scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                            else stepChapter(+1)
                                        }
                                        else -> showControls = !showControls
                                    }
                                }
                            }
                        }
                    },
            ) { pageIdx ->
                val pageBlocks = paginatedPages.getOrNull(pageIdx).orEmpty()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(
                            horizontal = config.horizontalPaddingDp.dp,
                            vertical = config.verticalPaddingDp.dp + 36.dp,
                        )
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(config.paragraphSpacingDp.dp),
                ) {
                    pageBlocks.forEach { ib ->
                        NovelBlockItemView(
                            block = ib.block,
                            config = config,
                            palette = themePalette,
                            fontFamily = chosenFontFamily,
                            textAlign = chosenTextAlign,
                            isTtsActive = ib.globalIndex == ttsBlockIndex && isTtsPlaying,
                            highlight = activeHighlightMap[ib.globalIndex],
                            onLongPressText = { plain -> selectedParagraph = ib.globalIndex to plain },
                            onOpenLink = { url -> runCatching { uriHandler.openUri(url) } },
                        )
                    }
                }
            }
        } else {
            // Vertical Continuous Scroll Mode (default AnymeX mode)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(overscrollConnection),
                contentPadding = PaddingValues(
                    start = config.horizontalPaddingDp.dp,
                    end = config.horizontalPaddingDp.dp,
                    top = config.verticalPaddingDp.dp + 54.dp,
                    bottom = config.verticalPaddingDp.dp + 120.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(config.paragraphSpacingDp.dp),
            ) {
                item(key = "chapter_header_$activeChapterUrl") {
                    Column(modifier = Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge,
                            color = themePalette.secondaryInk,
                        )
                        Text(
                            text = activeChapterTitle,
                            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = chosenFontFamily),
                            fontWeight = FontWeight.Bold,
                            color = themePalette.ink,
                        )
                        HorizontalDivider(color = themePalette.secondaryInk.copy(alpha = 0.25f), modifier = Modifier.padding(top = 6.dp))
                    }
                }

                itemsIndexed(blocks, key = { idx, _ -> "blk_$idx" }) { index, block ->
                    NovelBlockItemView(
                        block = block,
                        config = config,
                        palette = themePalette,
                        fontFamily = chosenFontFamily,
                        textAlign = chosenTextAlign,
                        isTtsActive = index == ttsBlockIndex && isTtsPlaying,
                        highlight = activeHighlightMap[index],
                        onLongPressText = { plain -> selectedParagraph = index to plain },
                        onOpenLink = { url -> runCatching { uriHandler.openUri(url) } },
                    )
                }

                item(key = "chapter_footer_$activeChapterUrl") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(onClick = { stepChapter(-1) }, modifier = Modifier.weight(1f)) {
                            Text("Previous Chapter")
                        }
                        Button(onClick = { stepChapter(+1) }, modifier = Modifier.weight(1f)) {
                            Text("Next Chapter")
                        }
                    }
                }
            }
        }

        // Top & Bottom Overscroll Pull Rings
        if (overscrollPullPx > 4f) {
            NovelOverscrollIndicator(
                isNextChapter = false,
                progress = overscrollPullPx / overscrollThresholdPx,
                chapterLabel = prevTitle,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding(),
            )
        } else if (overscrollPullPx < -4f) {
            NovelOverscrollIndicator(
                isNextChapter = true,
                progress = -overscrollPullPx / overscrollThresholdPx,
                chapterLabel = nextTitle,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 26.dp),
            )
        }

        // Sleek Always-Visible Focus Footer when HUD is hidden
        if (!showControls && config.showFocusFooter && !isLoading && blocks.isNotEmpty()) {
            NovelFocusFooterBar(
                timeText = timeText,
                batteryPercent = batteryPct,
                showBatteryAndTime = config.showBatteryAndTime,
                chapterNumber = activeChapterNumber,
                totalChapters = allChapters.size,
                progressFraction = scrollFraction,
                pageLabel = if (config.paginatedMode && paginatedPages.isNotEmpty()) "Page ${pagerState.currentPage + 1}/${paginatedPages.size}" else null,
                inkColor = themePalette.ink,
                secondaryInk = themePalette.secondaryInk,
                surfaceColor = themePalette.surface,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // Floating TTS Capsule Bar when active or toggled on
        NovelTtsFloatingBar(
            visible = showTtsBar && !showControls,
            isPlaying = isTtsPlaying,
            speechRate = config.ttsSpeechRate,
            onPrevBlock = { startTtsAt((ttsBlockIndex - 1).coerceAtLeast(0)) },
            onPlayPause = {
                if (isTtsPlaying) {
                    ttsEngine?.stop()
                    isTtsPlaying = false
                } else {
                    startTtsAt(if (ttsBlockIndex >= 0) ttsBlockIndex else listState.firstVisibleItemIndex)
                }
            },
            onNextBlock = { startTtsAt((ttsBlockIndex + 1).coerceAtMost(blocks.lastIndex.coerceAtLeast(0))) },
            onChangeRate = { r -> repository.updateNovelSettings { it.copy(ttsSpeechRate = r) } },
            onStop = {
                stopTts()
                showTtsBar = false
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (config.showFocusFooter) 40.dp else 12.dp),
        )

        // AnymeX Top Controls Bar
        NovelTopControlsBar(
            visible = showControls,
            chapterNumber = activeChapterNumber,
            totalChapters = allChapters.size,
            chapterTitle = activeChapterTitle,
            novelTitle = title,
            bookmarkCount = bookmarks.size,
            onBack = onBackClick,
            onOpenChapters = { showChaptersSheet = true },
            onOpenSettings = { showSettingsSheet = true },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // AnymeX Bottom Controls Card (36.dp radius, segmented A-/size/A+, slider, TTS, Offline Save)
        val pageLabel = if (config.paginatedMode && paginatedPages.isNotEmpty()) {
            "P ${pagerState.currentPage + 1}/${paginatedPages.size}"
        } else null

        NovelBottomControlsBar(
            visible = showControls,
            timeText = timeText,
            batteryPercent = batteryPct,
            showBatteryAndTime = config.showBatteryAndTime,
            chapterNumber = activeChapterNumber,
            progressFraction = scrollFraction,
            pageLabel = pageLabel,
            fontSizeSp = config.fontSizeSp,
            isTtsPlaying = isTtsPlaying,
            canDownload = sourceExt != null,
            isDownloaded = currentDownload?.status == com.anisync.android.extension.ExtensionDownloadStatus.COMPLETED,
            onSliderChange = { frac ->
                scope.launch {
                    if (config.paginatedMode && paginatedPages.isNotEmpty()) {
                        val targetP = ((paginatedPages.size - 1) * frac).roundToInt().coerceIn(0, paginatedPages.lastIndex)
                        pagerState.scrollToPage(targetP)
                    } else if (blocks.isNotEmpty()) {
                        val targetIdx = ((blocks.size - 1) * frac).roundToInt().coerceIn(0, blocks.lastIndex)
                        listState.scrollToItem(targetIdx)
                    }
                }
            },
            onPrevChapter = { stepChapter(-1) },
            onNextChapter = { stepChapter(+1) },
            onDecreaseFont = {
                repository.updateNovelSettings { it.copy(fontSizeSp = (it.fontSizeSp - 1f).coerceAtLeast(12f)) }
            },
            onIncreaseFont = {
                repository.updateNovelSettings { it.copy(fontSizeSp = (it.fontSizeSp + 1f).coerceAtMost(32f)) }
            },
            onToggleTts = {
                if (isTtsPlaying) {
                    stopTts()
                    showTtsBar = false
                } else {
                    showControls = false
                    showTtsBar = true
                    startTtsAt(listState.firstVisibleItemIndex)
                }
            },
            onDownloadChapter = {
                val ext = sourceExt ?: return@NovelBottomControlsBar
                val item = allChapters.find { it.url == activeChapterUrl || it.number == activeChapterNumber }
                    ?: ExtensionMediaItem(activeChapterNumber, activeChapterTitle, ext.name, activeChapterUrl)
                repository.enqueueDownload(
                    extension = ext,
                    mediaKey = bookKey,
                    isAnime = false,
                    mediaTitle = title,
                    item = item,
                )
                Toast.makeText(context, "Downloading $activeChapterTitle…", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    // Chapters & Bookmarks Sheet
    if (showChaptersSheet) {
        NovelChaptersAndBookmarksSheet(
            chapters = allChapters,
            bookmarks = bookmarks,
            activeChapterUrl = activeChapterUrl,
            activeChapterNumber = activeChapterNumber,
            onSelectChapter = { ch ->
                activeChapterUrl = ch.url
                activeChapterNumber = ch.number
                activeChapterTitle = ch.title
                showChaptersSheet = false
            },
            onBookmarkCurrentSpot = {
                val curIdx = if (config.paginatedMode) {
                    paginatedPages.getOrNull(pagerState.currentPage)?.firstOrNull()?.globalIndex ?: 0
                } else {
                    listState.firstVisibleItemIndex
                }
                val snippet = (blocks.getOrNull(curIdx) as? NovelBlock.TextBlock)?.plainText?.take(140) ?: activeChapterTitle
                val bm = NovelTextBookmark(
                    id = "${activeChapterNumber}_${curIdx}_${System.currentTimeMillis()}",
                    chapterUrl = activeChapterUrl,
                    chapterNumber = activeChapterNumber,
                    chapterTitle = activeChapterTitle,
                    blockIndex = curIdx,
                    snippet = snippet,
                    createdAtMs = System.currentTimeMillis(),
                )
                bookmarks = repository.saveNovelBookmark(bookKey, bm)
                Toast.makeText(context, "Bookmark saved", Toast.LENGTH_SHORT).show()
            },
            onJumpToBookmark = { bm ->
                showChaptersSheet = false
                if (bm.chapterUrl != activeChapterUrl && bm.chapterUrl.isNotBlank()) {
                    activeChapterUrl = bm.chapterUrl
                    activeChapterNumber = bm.chapterNumber
                    activeChapterTitle = bm.chapterTitle
                } else {
                    scope.launch {
                        if (config.paginatedMode) {
                            val pageIdx = paginatedPages.indexOfFirst { p -> p.any { it.globalIndex == bm.blockIndex } }.coerceAtLeast(0)
                            pagerState.scrollToPage(pageIdx)
                        } else {
                            listState.scrollToItem(bm.blockIndex.coerceIn(0, (blocks.size - 1).coerceAtLeast(0)))
                        }
                    }
                }
            },
            onDeleteBookmark = { bm ->
                bookmarks = repository.removeNovelBookmark(bookKey, bm.id)
            },
            onDismiss = { showChaptersSheet = false },
        )
    }

    // Long-press Passage Highlight + Bookmark + Dictionary Sheet
    selectedParagraph?.let { (idx, plain) ->
        NovelParagraphActionSheet(
            blockText = plain,
            existingHighlightHex = activeHighlightMap[idx]?.highlightColorHex,
            onBookmark = { note, hex ->
                val bm = NovelTextBookmark(
                    id = "mark_${activeChapterNumber}_$idx",
                    chapterUrl = activeChapterUrl,
                    chapterNumber = activeChapterNumber,
                    chapterTitle = activeChapterTitle,
                    blockIndex = idx,
                    snippet = plain.take(180),
                    note = note,
                    highlightColorHex = hex,
                    createdAtMs = System.currentTimeMillis(),
                )
                bookmarks = repository.saveNovelBookmark(bookKey, bm)
            },
            onRemoveBookmark = {
                activeHighlightMap[idx]?.id?.let { id ->
                    bookmarks = repository.removeNovelBookmark(bookKey, id)
                }
            },
            onDismiss = { selectedParagraph = null },
        )
    }

    // 4-Tab Novel Settings Sheet (Display, Theme, Navigation, TTS)
    if (showSettingsSheet) {
        NovelFullSettingsSheet(
            settingsTab = settingsTab,
            onSelectTab = { settingsTab = it },
            config = config,
            repository = repository,
            isTtsPlaying = isTtsPlaying,
            onStartTts = { startTtsAt(listState.firstVisibleItemIndex) },
            onStopTts = stopTts,
            onDismiss = { showSettingsSheet = false },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NovelBlockItemView(
    block: NovelBlock,
    config: com.anisync.android.extension.NovelSettingsConfig,
    palette: NovelThemeColors,
    fontFamily: FontFamily,
    textAlign: TextAlign,
    isTtsActive: Boolean,
    highlight: NovelTextBookmark?,
    onLongPressText: (String) -> Unit,
    onOpenLink: (String) -> Unit,
) {
    when (block) {
        is NovelBlock.TextBlock -> {
            val scaleFactor = when (block.headingLevel) {
                1 -> 1.45f
                2 -> 1.3f
                3 -> 1.18f
                in 4..6 -> 1.08f
                else -> 1f
            }
            val effectiveSize = (config.fontSizeSp * scaleFactor).sp
            val effectiveLineHeight = (config.fontSizeSp * scaleFactor * config.lineHeightMultiplier).sp
            val bgColor = when {
                isTtsActive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                highlight?.highlightColorHex != null -> Color(android.graphics.Color.parseColor(highlight.highlightColorHex)).copy(alpha = 0.28f)
                block.isCodeBlock || block.isBlockquote -> palette.surface.copy(alpha = 0.72f)
                else -> Color.Transparent
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(if (bgColor != Color.Transparent) 10.dp else 0.dp))
                    .background(bgColor)
                    .combinedClickable(
                        onClick = {},
                        onLongClick = { onLongPressText(block.plainText) },
                    )
                    .padding(
                        horizontal = if (bgColor != Color.Transparent) 10.dp else 0.dp,
                        vertical = if (bgColor != Color.Transparent) 6.dp else 0.dp,
                    ),
            ) {
                Text(
                    text = block.text,
                    fontSize = effectiveSize,
                    lineHeight = effectiveLineHeight,
                    letterSpacing = config.letterSpacingEm.sp,
                    fontFamily = if (block.isCodeBlock) FontFamily.Monospace else fontFamily,
                    fontWeight = if (block.headingLevel in 1..4) FontWeight.Bold else FontWeight.Normal,
                    textAlign = if (block.headingLevel > 0) TextAlign.Start else textAlign,
                    color = palette.ink,
                )
                if (block.links.isNotEmpty()) {
                    block.links.forEach { (label, url) ->
                        Text(
                            text = "↗ $label",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .clickable { onOpenLink(url) },
                        )
                    }
                }
            }
        }
        is NovelBlock.ImageBlock -> {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(block.src)
                    .crossfade(true)
                    .build(),
                contentDescription = block.alt,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clip(RoundedCornerShape(12.dp)),
            )
        }
        NovelBlock.DividerBlock -> {
            HorizontalDivider(
                color = palette.secondaryInk.copy(alpha = 0.3f),
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun NovelFullSettingsSheet(
    settingsTab: Int,
    onSelectTab: (Int) -> Unit,
    config: com.anisync.android.extension.NovelSettingsConfig,
    repository: com.anisync.android.extension.ExtensionRepository,
    isTtsPlaying: Boolean,
    onStartTts: () -> Unit,
    onStopTts: () -> Unit,
    onDismiss: () -> Unit,
) {
    var findInput by remember { mutableStateOf("") }
    var replaceInput by remember { mutableStateOf("") }
    var ruleRegex by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = "Novel Reader Settings",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            PrimaryTabRow(selectedTabIndex = settingsTab) {
                Tab(selected = settingsTab == 0, onClick = { onSelectTab(0) }, text = { Text("Display") })
                Tab(selected = settingsTab == 1, onClick = { onSelectTab(1) }, text = { Text("Theme") })
                Tab(selected = settingsTab == 2, onClick = { onSelectTab(2) }, text = { Text("Navigation") })
                Tab(selected = settingsTab == 3, onClick = { onSelectTab(3) }, text = { Text("TTS") })
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (settingsTab) {
                    0 -> {
                        NovelSliderSetting("Font Size (${config.fontSizeSp.roundToInt()} sp)", config.fontSizeSp, 12f..32f) { v ->
                            repository.updateNovelSettings { it.copy(fontSizeSp = v) }
                        }
                        NovelSliderSetting("Line Spacing (${"%.2f".format(config.lineHeightMultiplier)}x)", config.lineHeightMultiplier, 1.15f..2.3f) { v ->
                            repository.updateNovelSettings { it.copy(lineHeightMultiplier = v) }
                        }
                        NovelSliderSetting("Letter Spacing (${"%.2f".format(config.letterSpacingEm)})", config.letterSpacingEm, -0.05f..0.25f) { v ->
                            repository.updateNovelSettings { it.copy(letterSpacingEm = v) }
                        }
                        NovelSliderSetting("Paragraph Spacing (${config.paragraphSpacingDp.roundToInt()} dp)", config.paragraphSpacingDp, 4f..32f) { v ->
                            repository.updateNovelSettings { it.copy(paragraphSpacingDp = v) }
                        }
                        NovelSliderSetting("Horizontal Margin (${config.horizontalPaddingDp.roundToInt()} dp)", config.horizontalPaddingDp, 8f..42f) { v ->
                            repository.updateNovelSettings { it.copy(horizontalPaddingDp = v) }
                        }
                        NovelSliderSetting("Vertical Margin (${config.verticalPaddingDp.roundToInt()} dp)", config.verticalPaddingDp, 8f..40f) { v ->
                            repository.updateNovelSettings { it.copy(verticalPaddingDp = v) }
                        }

                        Text("Font Family", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Serif", "Sans", "Monospace", "System").forEach { fam ->
                                FilterChip(
                                    selected = config.fontFamily == fam,
                                    onClick = { repository.updateNovelSettings { it.copy(fontFamily = fam) } },
                                    label = { Text(fam) },
                                )
                            }
                        }

                        Text("Text Alignment", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Left", "Justify", "Center").forEach { align ->
                                FilterChip(
                                    selected = config.textAlign == align,
                                    onClick = { repository.updateNovelSettings { it.copy(textAlign = align) } },
                                    label = { Text(align) },
                                )
                            }
                        }

                        NovelSwitchRow("Clean Text & Smart Quotes", config.cleanText) { v ->
                            repository.updateNovelSettings { it.copy(cleanText = v) }
                        }

                        HorizontalDivider()
                        Text("Find & Replace Rules", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = findInput,
                                onValueChange = { findInput = it },
                                label = { Text("Find") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = replaceInput,
                                onValueChange = { replaceInput = it },
                                label = { Text("Replace") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                enabled = findInput.isNotBlank(),
                                onClick = {
                                    val newRule = NovelReplacementRule(findInput, replaceInput, ruleRegex)
                                    repository.updateNovelSettings { it.copy(replacementRules = it.replacementRules + newRule) }
                                    findInput = ""
                                    replaceInput = ""
                                }
                            ) { Icon(Icons.Default.Add, contentDescription = "Add Rule") }
                        }
                        NovelSwitchRow("Use Regex for New Rule", ruleRegex) { ruleRegex = it }
                        config.replacementRules.forEachIndexed { idx, rule ->
                            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${if (rule.isRegex) "[Regex] " else ""}\"${rule.pattern}\" -> \"${rule.replacement}\"",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = {
                                            repository.updateNovelSettings {
                                                it.copy(replacementRules = it.replacementRules.filterIndexed { i, _ -> i != idx })
                                            }
                                        },
                                        modifier = Modifier.size(28.dp),
                                    ) { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp)) }
                                }
                            }
                        }
                    }

                    1 -> {
                        Text("Paper & Theme Preset", style = MaterialTheme.typography.labelLarge)
                        val presets = listOf(
                            Triple("App Theme", MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.onBackground),
                            Triple("Paper", Color(0xFFFAF9F5), Color(0xFF1F1E1C)),
                            Triple("Sepia", Color(0xFFF6EEDF), Color(0xFF3E2F1E)),
                            Triple("Dark", Color(0xFF18191D), Color(0xFFE6E6EC)),
                            Triple("AMOLED Black", Color.Black, Color(0xFFEAEAEA)),
                        )
                        presets.forEach { (presetName, bgColor, inkColor) ->
                            val selected = config.themePreset == presetName
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = bgColor,
                                border = BorderStroke(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { repository.updateNovelSettings { it.copy(themePreset = presetName) } },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("$presetName · Sample Novel Typography", style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = inkColor)
                                    if (selected) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        NovelSliderSetting("Background Opacity (${(config.backgroundOpacity * 100).roundToInt()}%)", config.backgroundOpacity, 0.70f..1.0f) { v ->
                            repository.updateNovelSettings { it.copy(backgroundOpacity = v) }
                        }
                    }

                    2 -> {
                        NovelSwitchRow("Paginated Book Mode", config.paginatedMode) { v ->
                            repository.updateNovelSettings { it.copy(paginatedMode = v) }
                        }
                        NovelSwitchRow("Tap Edges to Turn Pages / Scroll", config.tapToScroll) { v ->
                            repository.updateNovelSettings { it.copy(tapToScroll = v) }
                        }
                        NovelSwitchRow("Pull / Overscroll Next & Prev Chapter", config.overscrollToChapter) { v ->
                            repository.updateNovelSettings { it.copy(overscrollToChapter = v) }
                        }
                        NovelSwitchRow("Keep Screen Awake", config.keepScreenOn) { v ->
                            repository.updateNovelSettings { it.copy(keepScreenOn = v) }
                        }
                        NovelSwitchRow("Volume Keys Scroll / Page", config.volumeKeysScroll) { v ->
                            repository.updateNovelSettings { it.copy(volumeKeysScroll = v) }
                        }
                        NovelSwitchRow("Show Focus Progress Footer", config.showFocusFooter) { v ->
                            repository.updateNovelSettings { it.copy(showFocusFooter = v) }
                        }
                        NovelSwitchRow("Show Time & Battery %", config.showBatteryAndTime) { v ->
                            repository.updateNovelSettings { it.copy(showBatteryAndTime = v) }
                        }
                        NovelSwitchRow("Auto-Hide Controls Bar", config.autoHideControls) { v ->
                            repository.updateNovelSettings { it.copy(autoHideControls = v) }
                        }
                        NovelSliderSetting("Auto-Scroll Speed (${"%.1f".format(config.autoScrollSpeed)}x)", config.autoScrollSpeed, 0.5f..8.0f) { v ->
                            repository.updateNovelSettings { it.copy(autoScrollSpeed = v) }
                        }
                    }

                    3 -> {
                        Text("Voice Narration (Android TTS)", style = MaterialTheme.typography.labelLarge)
                        NovelSwitchRow("Keep Floating TTS Capsule Ready", config.ttsEnabled) { v ->
                            repository.updateNovelSettings { it.copy(ttsEnabled = v) }
                        }
                        NovelSwitchRow("Auto-Advance Next Chapter on Finish", config.ttsAutoAdvance) { v ->
                            repository.updateNovelSettings { it.copy(ttsAutoAdvance = v) }
                        }
                        NovelSliderSetting("Speech Rate (${"%.2f".format(config.ttsSpeechRate)}x)", config.ttsSpeechRate, 0.5f..2.2f) { v ->
                            repository.updateNovelSettings { it.copy(ttsSpeechRate = v) }
                        }
                        NovelSliderSetting("Voice Pitch (${"%.2f".format(config.ttsPitch)}x)", config.ttsPitch, 0.6f..1.6f) { v ->
                            repository.updateNovelSettings { it.copy(ttsPitch = v) }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onStartTts, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isTtsPlaying) "Restart Here" else "Read From Here")
                            }
                            if (isTtsPlaying) {
                                OutlinedButton(onClick = onStopTts, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Stop, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Stop TTS")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelSliderSetting(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelLarge)
        Slider(value = value, onValueChange = onValueChange, valueRange = valueRange, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun NovelSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private tailrec fun Context.findNovelActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findNovelActivity()
    else -> null
}

/**
 * Splits a block's parsed plain text into TTS-sized chunks at sentence
 * boundaries. Android TTS engines truncate very long utterances, which
 * mattered when a whole chapter arrived as one block.
 */
private fun chunkNovelTextForTts(text: String, maxChars: Int = 900): List<String> {
    val clean = text.replace(Regex("""\s+"""), " ").trim()
    if (clean.length <= maxChars) return listOf(clean)
    val chunks = mutableListOf<String>()
    val current = StringBuilder()
    for (sentence in clean.split(Regex("""(?<=[.!?…。！？])\s+"""))) {
        var rest = sentence
        while (rest.length > maxChars) {
            val cut = rest.lastIndexOf(' ', maxChars).takeIf { it > maxChars / 2 } ?: maxChars
            if (current.isNotEmpty()) {
                chunks += current.toString().trim()
                current.clear()
            }
            chunks += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (current.isNotEmpty() && current.length + rest.length + 1 > maxChars) {
            chunks += current.toString().trim()
            current.clear()
        }
        if (current.isNotEmpty()) current.append(' ')
        current.append(rest)
    }
    if (current.isNotBlank()) chunks += current.toString().trim()
    return chunks.filter { it.isNotEmpty() }
}
