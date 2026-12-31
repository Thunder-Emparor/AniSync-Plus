package com.anisync.android.presentation.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.anisync.android.extension.ExtensionDownloadStatus
import com.anisync.android.extension.ExtensionImageRequest
import com.anisync.android.extension.NovelSettingsConfig
import com.anisync.android.presentation.extensions.ExtensionSettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.util.Locale
import kotlin.math.roundToInt

private sealed interface NovelBlock {
    data class TextBlock(
        val annotated: AnnotatedString,
        val plainText: String,
        val headingLevel: Int = 0,
        val isBlockquote: Boolean = false,
        val isCodeBlock: Boolean = false,
    ) : NovelBlock

    data class ImageBlock(
        val src: String,
        val alt: String = "",
    ) : NovelBlock

    data object DividerBlock : NovelBlock
}

private data class NovelThemeColors(
    val name: String,
    val background: Color,
    val surface: Color,
    val ink: Color,
    val secondaryInk: Color,
)

/**
 * AnymeX-style Built-in Novel Reader backed by Yugen's LNReader JS Engine & AniList auto-sync.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val scope = rememberCoroutineScope()
    val repository = viewModel.repository
    val config by repository.novelSettings.collectAsState()
    val downloadsMap by repository.downloads.collectAsState()

    val sourceExt = remember(sourceName) { repository.findExtensionByName(sourceName) }
    val allChapters = remember(sourceName) { repository.getChapterSequence(sourceName) }

    var activeChapterUrl by remember(chapterUrl) { mutableStateOf(chapterUrl) }
    var activeChapterNumber by remember(chapterNumber) { mutableIntStateOf(chapterNumber) }
    var activeChapterTitle by remember(chapterNumber, chapterUrl) {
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
    var chapterFilterQuery by remember { mutableStateOf("") }
    var settingsTab by remember { mutableIntStateOf(0) } // 0=Display, 1=Theme, 2=Navigation, 3=TTS

    var isAutoScrolling by remember { mutableStateOf(false) }
    var autoSynced by remember(activeChapterNumber, activeChapterUrl) { mutableStateOf(false) }

    // Text-to-Speech (TTS) State
    var ttsReady by remember { mutableStateOf(false) }
    var isTtsPlaying by remember { mutableStateOf(false) }
    var ttsBlockIndex by remember { mutableIntStateOf(-1) }
    var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }

    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }

    val themePalette = remember(config.themePreset, MaterialTheme.colorScheme.background) {
        when (config.themePreset) {
            "Sepia" -> NovelThemeColors(
                name = "Sepia",
                background = Color(0xFFF6EEDF),
                surface = Color(0xFFEDE0C8),
                ink = Color(0xFF3E2F1E),
                secondaryInk = Color(0xFF6B5842),
            )
            "Paper" -> NovelThemeColors(
                name = "Paper",
                background = Color(0xFFFAF9F5),
                surface = Color(0xFFF0EEE9),
                ink = Color(0xFF1F1E1C),
                secondaryInk = Color(0xFF5D5B55),
            )
            "Dark" -> NovelThemeColors(
                name = "Dark",
                background = Color(0xFF18191D),
                surface = Color(0xFF23252C),
                ink = Color(0xFFE6E6EC),
                secondaryInk = Color(0xFFA0A4B0),
            )
            "AMOLED" -> NovelThemeColors(
                name = "AMOLED",
                background = Color(0xFF000000),
                surface = Color(0xFF121214),
                ink = Color(0xFFE8E8EE),
                secondaryInk = Color(0xFF9B9BA6),
            )
            else -> null
        }
    }

    val canvasBg = themePalette?.background ?: MaterialTheme.colorScheme.background
    val canvasSurface = themePalette?.surface ?: MaterialTheme.colorScheme.surfaceContainerHigh
    val canvasInk = themePalette?.ink ?: MaterialTheme.colorScheme.onBackground
    val canvasSecondaryInk = themePalette?.secondaryInk ?: MaterialTheme.colorScheme.onSurfaceVariant

    val fontFamily = remember(config.fontFamily) {
        when (config.fontFamily) {
            "Sans" -> FontFamily.SansSerif
            "Mono" -> FontFamily.Monospace
            else -> FontFamily.Serif
        }
    }
    val textAlign = remember(config.textAlign) {
        when (config.textAlign) {
            "Center" -> TextAlign.Center
            "Justify" -> TextAlign.Justify
            "Right" -> TextAlign.Right
            else -> TextAlign.Start
        }
    }

    // Keep screen awake if enabled
    DisposableEffect(config.keepScreenOn) {
        val activity = context.findNovelActivity()
        if (config.keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // TTS Engine setup & teardown
    DisposableEffect(context) {
        lateinit var tts: TextToSpeech
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                runCatching { tts.language = Locale.getDefault() }
                ttsReady = true
            }
        }
        tts.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    val idx = utteranceId?.removePrefix("blk_")?.toIntOrNull()
                    if (idx != null) ttsBlockIndex = idx
                }

                override fun onDone(utteranceId: String?) {
                    val idx = utteranceId?.removePrefix("blk_")?.toIntOrNull() ?: return
                    if (idx + 1 >= blocks.size) {
                        isTtsPlaying = false
                        ttsBlockIndex = -1
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    isTtsPlaying = false
                }
            }
        )
        ttsEngine = tts
        onDispose {
            runCatching {
                tts.stop()
                tts.shutdown()
            }
            ttsEngine = null
        }
    }

    LaunchedEffect(config.ttsSpeechRate, ttsEngine) {
        ttsEngine?.setSpeechRate(config.ttsSpeechRate.coerceIn(0.5f, 2.5f))
    }

    val startTtsFromCurrent: () -> Unit = {
        val tts = ttsEngine
        if (tts == null || !ttsReady) {
            Toast.makeText(context, "Text-to-Speech initializing…", Toast.LENGTH_SHORT).show()
        } else {
            tts.stop()
            tts.setSpeechRate(config.ttsSpeechRate.coerceIn(0.5f, 2.5f))
            val startIdx = listState.firstVisibleItemIndex.coerceIn(0, (blocks.size - 1).coerceAtLeast(0))
            var queued = 0
            for (i in startIdx until blocks.size) {
                val blk = blocks[i]
                if (blk is NovelBlock.TextBlock && blk.plainText.isNotBlank()) {
                    val mode = if (queued == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                    tts.speak(blk.plainText, mode, null, "blk_$i")
                    queued++
                }
            }
            isTtsPlaying = queued > 0
            if (queued > 0) ttsBlockIndex = startIdx
        }
    }

    val stopTts: () -> Unit = {
        ttsEngine?.stop()
        isTtsPlaying = false
        ttsBlockIndex = -1
    }

    // Load chapter HTML from local offline save OR Yugen LNReader JS host
    LaunchedEffect(activeChapterUrl, config.cleanText, reloadNonce) {
        isLoading = true
        errorMessage = null
        stopTts()
        val ext = sourceExt
        if (ext == null && !activeChapterUrl.startsWith("local_novel://")) {
            errorMessage = "Novel extension ($sourceName) not found or disabled."
            isLoading = false
            return@LaunchedEffect
        }
        val dummyExt = ext ?: com.anisync.android.extension.ExtensionItem(
            id = "offline_novel",
            name = sourceName,
            type = com.anisync.android.extension.ExtensionType.NOVEL,
            engine = com.anisync.android.extension.ExtensionEngine.LNREADER,
            language = "en",
            version = "1",
        )
        repository.getNovelChapterHtml(dummyExt, activeChapterUrl)
            .onSuccess { html ->
                val baseUrl = repository.getSourceBaseUrl(dummyExt).orEmpty()
                blocks = parseNovelHtmlBlocks(html, baseUrl, config.cleanText)
                if (blocks.isEmpty()) {
                    errorMessage = "Chapter parsed with no readable text."
                } else {
                    listState.scrollToItem(0)
                }
            }
            .onFailure { err ->
                errorMessage = err.message ?: "Failed loading chapter"
                blocks = emptyList()
            }
        isLoading = false
    }

    // Reading progress fraction & AniList auto-sync near chapter end (>= 82%)
    val scrollFraction by remember {
        derivedStateOf {
            val total = blocks.size
            if (total <= 1) return@derivedStateOf 1f
            val visible = listState.layoutInfo.visibleItemsInfo
            val lastIdx = visible.lastOrNull()?.index ?: listState.firstVisibleItemIndex
            ((lastIdx + 1).toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
    }

    LaunchedEffect(scrollFraction, blocks.size, mediaId, activeChapterNumber) {
        if (!isLoading && blocks.isNotEmpty() && mediaId > 0 && !autoSynced && scrollFraction >= 0.82f) {
            autoSynced = true
            onChapterAutoSync(mediaId, activeChapterNumber)
        }
    }

    // Continuous smooth auto-scroll loop
    LaunchedEffect(isAutoScrolling, config.autoScrollSpeed) {
        while (isAutoScrolling) {
            listState.animateScrollBy(config.autoScrollSpeed * 2.2f)
            delay(30L)
        }
    }

    LaunchedEffect(config.volumeKeysScroll) {
        if (config.volumeKeysScroll) runCatching { focusRequester.requestFocus() }
    }

    val stepChapter: (Int) -> Unit = { delta ->
        val idx = allChapters.indexOfFirst {
            it.url == activeChapterUrl || it.number == activeChapterNumber
        }
        val next = when {
            idx >= 0 -> allChapters.getOrNull(idx + delta)
            else -> allChapters.find { it.number == activeChapterNumber + delta }
        }
        if (next != null) {
            activeChapterUrl = next.url
            activeChapterNumber = next.number
            activeChapterTitle = next.title.ifBlank { "Chapter ${next.number}" }
            autoSynced = false
        } else {
            Toast.makeText(
                context,
                if (delta < 0) "Already at first chapter" else "Already at latest chapter",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val dlKey = sourceExt?.let {
        repository.buildDownloadKey(
            extensionId = it.id,
            mediaKey = if (mediaId > 0) mediaId.toString() else title,
            isAnime = false,
            itemUrl = activeChapterUrl,
            number = activeChapterNumber,
        )
    }
    val dlEntry = dlKey?.let { downloadsMap[it] }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBg)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (!config.volumeKeysScroll || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.VolumeDown -> {
                        scope.launch { listState.animateScrollBy(720f) }
                        true
                    }
                    Key.VolumeUp -> {
                        scope.launch { listState.animateScrollBy(-720f) }
                        true
                    }
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { showControls = !showControls },
            ),
    ) {
        when {
            isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "Loading Chapter $activeChapterNumber…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = canvasSecondaryInk,
                        )
                    }
                }
            }

            errorMessage != null -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Unable to open chapter",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = canvasInk,
                        )
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = canvasSecondaryInk,
                            textAlign = TextAlign.Center,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = onBackClick) { Text("Back") }
                            Button(onClick = { reloadNonce++ }) { Text("Retry") }
                        }
                    }
                }
            }

            else -> {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = config.horizontalPaddingDp.dp,
                        end = config.horizontalPaddingDp.dp,
                        top = 76.dp,
                        bottom = 110.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(config.paragraphSpacingDp.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(key = "chapter_header") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = activeChapterTitle,
                                style = MaterialTheme.typography.headlineSmall,
                                fontFamily = fontFamily,
                                fontWeight = FontWeight.Bold,
                                color = canvasInk,
                            )
                            HorizontalDivider(
                                color = canvasSecondaryInk.copy(alpha = 0.22f),
                                modifier = Modifier.padding(top = 10.dp),
                            )
                        }
                    }

                    itemsIndexed(blocks) { idx, block ->
                        val isSpoken = isTtsPlaying && ttsBlockIndex == idx
                        when (block) {
                            is NovelBlock.DividerBlock -> {
                                HorizontalDivider(
                                    color = canvasSecondaryInk.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }

                            is NovelBlock.ImageBlock -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp)
                                        .clip(RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AsyncImage(
                                        model = sourceExt?.let {
                                            ExtensionImageRequest(block.src, it.id)
                                        } ?: block.src,
                                        contentDescription = block.alt,
                                        contentScale = ContentScale.FillWidth,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }

                            is NovelBlock.TextBlock -> {
                                val sizeBoost = when (block.headingLevel) {
                                    1 -> 6f
                                    2 -> 4f
                                    3 -> 2f
                                    else -> 0f
                                }
                                val finalSize = (config.fontSizeSp + sizeBoost).sp
                                val finalLineHeight =
                                    ((config.fontSizeSp + sizeBoost) * config.lineHeightMultiplier).sp

                                val containerMod = when {
                                    isSpoken -> Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                    block.isBlockquote -> Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(canvasSurface.copy(alpha = 0.7f))
                                        .padding(12.dp)
                                    block.isCodeBlock -> Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(canvasSurface)
                                        .padding(12.dp)
                                    else -> Modifier.fillMaxWidth()
                                }

                                Box(modifier = containerMod) {
                                    Text(
                                        text = block.annotated,
                                        fontSize = finalSize,
                                        lineHeight = finalLineHeight,
                                        letterSpacing = config.letterSpacingEm.sp,
                                        fontFamily = if (block.isCodeBlock) FontFamily.Monospace else fontFamily,
                                        fontWeight = if (block.headingLevel in 1..3) FontWeight.Bold else FontWeight.Normal,
                                        textAlign = if (block.headingLevel in 1..3) TextAlign.Start else textAlign,
                                        color = canvasInk,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }

                    item(key = "chapter_end_nav") {
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedButton(
                                onClick = { stepChapter(-1) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.SkipPrevious, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Previous")
                            }
                            Button(
                                onClick = { stepChapter(1) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Next Chapter")
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.Default.SkipNext, null, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // Subtle Focus Footer when HUD overlays are hidden
        if (!showControls && config.showFocusFooter && !isLoading && blocks.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                color = canvasBg.copy(alpha = 0.85f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = activeChapterTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = canvasSecondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "${(scrollFraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // AnymeX Top Control Bar
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = activeChapterTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { showChaptersSheet = true }) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Chapters")
                    }
                    IconButton(
                        onClick = {
                            if (isTtsPlaying) stopTts() else startTtsFromCurrent()
                        }
                    ) {
                        Icon(
                            imageVector = if (isTtsPlaying) Icons.Default.Stop else Icons.Default.RecordVoiceOver,
                            contentDescription = "Read Aloud",
                            tint = if (isTtsPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = { isAutoScrolling = !isAutoScrolling }) {
                        Icon(
                            imageVector = if (isAutoScrolling) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Auto Scroll",
                            tint = if (isAutoScrolling) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(Icons.Default.Tune, contentDescription = "Reader Settings")
                    }
                }
            }
        }

        // AnymeX Bottom Control Bar
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (blocks.size > 1) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "${(scrollFraction * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Slider(
                                value = scrollFraction,
                                onValueChange = { target ->
                                    val idx = (target * (blocks.size - 1)).roundToInt().coerceIn(0, blocks.size - 1)
                                    scope.launch { listState.scrollToItem(idx) }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        LinearProgressIndicator(progress = { scrollFraction }, modifier = Modifier.fillMaxWidth())
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { stepChapter(-1) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Default.SkipPrevious, null, modifier = Modifier.size(18.dp))
                                Text("Prev", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        if (sourceExt != null && !activeChapterUrl.startsWith("local_novel://")) {
                            IconButton(
                                onClick = {
                                    val chItem = allChapters.find { it.url == activeChapterUrl }
                                        ?: com.anisync.android.extension.ExtensionMediaItem(
                                            number = activeChapterNumber,
                                            title = activeChapterTitle,
                                            subtitle = sourceName,
                                            url = activeChapterUrl,
                                        )
                                    repository.enqueueDownload(
                                        extension = sourceExt,
                                        mediaKey = if (mediaId > 0) mediaId.toString() else title,
                                        mediaTitle = title,
                                        item = chItem,
                                        isAnime = false,
                                    )
                                    Toast.makeText(context, "Saving Chapter $activeChapterNumber offline…", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(
                                    imageVector = if (dlEntry?.status == ExtensionDownloadStatus.COMPLETED) {
                                        Icons.Default.Check
                                    } else {
                                        Icons.Default.Download
                                    },
                                    contentDescription = "Download Chapter",
                                    tint = if (dlEntry?.status == ExtensionDownloadStatus.COMPLETED) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { stepChapter(1) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    "Next",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Icon(
                                    Icons.Default.SkipNext,
                                    null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Searchable Chapters Drawer Sheet
    if (showChaptersSheet) {
        ModalBottomSheet(
            onDismissRequest = { showChaptersSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            val filteredChapters = remember(allChapters, chapterFilterQuery) {
                if (chapterFilterQuery.isBlank()) allChapters
                else allChapters.filter {
                    it.title.contains(chapterFilterQuery, ignoreCase = true) ||
                        it.number.toString().contains(chapterFilterQuery)
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Chapters (${allChapters.size})",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedTextField(
                    value = chapterFilterQuery,
                    onValueChange = { chapterFilterQuery = it },
                    placeholder = { Text("Search chapter…") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filteredChapters, key = { "${it.number}|${it.url}" }) { item ->
                        val isCurrent = item.url == activeChapterUrl || item.number == activeChapterNumber
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    activeChapterUrl = item.url
                                    activeChapterNumber = item.number
                                    activeChapterTitle = item.title.ifBlank { "Chapter ${item.number}" }
                                    autoSynced = false
                                    showChaptersSheet = false
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = item.title.ifBlank { "Chapter ${item.number}" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (isCurrent) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = "Reading",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // AnymeX 4-Tab Novel Reader Settings Sheet (Display | Theme | Navigation | TTS)
    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Novel Reader Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("Display", "Theme", "Navigation", "TTS").forEachIndexed { idx, label ->
                        FilterChip(
                            selected = settingsTab == idx,
                            onClick = { settingsTab = idx },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (settingsTab) {
                        0 -> {
                            Text("Font Family", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Serif", "Sans", "Mono").forEach { fam ->
                                    FilterChip(
                                        selected = config.fontFamily == fam,
                                        onClick = {
                                            repository.updateNovelSettings { it.copy(fontFamily = fam) }
                                        },
                                        label = { Text(fam) },
                                    )
                                }
                            }

                            Text("Text Alignment", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Left", "Center", "Justify", "Right").forEach { align ->
                                    FilterChip(
                                        selected = config.textAlign == align,
                                        onClick = {
                                            repository.updateNovelSettings { it.copy(textAlign = align) }
                                        },
                                        label = { Text(align) },
                                    )
                                }
                            }

                            NovelSliderSetting(
                                label = "Font Size (${config.fontSizeSp.roundToInt()} sp)",
                                value = config.fontSizeSp,
                                valueRange = 12f..32f,
                                onValueChange = { v ->
                                    repository.updateNovelSettings { it.copy(fontSizeSp = v) }
                                },
                            )
                            NovelSliderSetting(
                                label = "Line Spacing (${"%.2f".format(config.lineHeightMultiplier)}x)",
                                value = config.lineHeightMultiplier,
                                valueRange = 1.2f..2.5f,
                                onValueChange = { v ->
                                    repository.updateNovelSettings { it.copy(lineHeightMultiplier = v) }
                                },
                            )
                            NovelSliderSetting(
                                label = "Paragraph Gap (${config.paragraphSpacingDp.roundToInt()} dp)",
                                value = config.paragraphSpacingDp,
                                valueRange = 4f..32f,
                                onValueChange = { v ->
                                    repository.updateNovelSettings { it.copy(paragraphSpacingDp = v) }
                                },
                            )
                            NovelSliderSetting(
                                label = "Side Margins (${config.horizontalPaddingDp.roundToInt()} dp)",
                                value = config.horizontalPaddingDp,
                                valueRange = 8f..48f,
                                onValueChange = { v ->
                                    repository.updateNovelSettings { it.copy(horizontalPaddingDp = v) }
                                },
                            )
                        }

                        1 -> {
                            Text("Reader Theme", style = MaterialTheme.typography.labelLarge)
                            val presets = listOf(
                                Triple("App Theme", MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.onBackground),
                                Triple("Sepia", Color(0xFFF6EEDF), Color(0xFF3E2F1E)),
                                Triple("Paper", Color(0xFFFAF9F5), Color(0xFF1F1E1C)),
                                Triple("Dark", Color(0xFF18191D), Color(0xFFE6E6EC)),
                                Triple("AMOLED", Color(0xFF000000), Color(0xFFE8E8EE)),
                            )
                            presets.forEach { (presetName, bgColor, inkColor) ->
                                val selected = config.themePreset == presetName
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = bgColor,
                                    border = BorderStroke(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                        },
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable {
                                            repository.updateNovelSettings { it.copy(themePreset = presetName) }
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "$presetName · Sample Novel Typography",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = inkColor,
                                        )
                                        if (selected) {
                                            Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }

                        2 -> {
                            NovelSwitchRow(
                                label = "Keep Screen Awake",
                                checked = config.keepScreenOn,
                                onCheckedChange = { v ->
                                    repository.updateNovelSettings { it.copy(keepScreenOn = v) }
                                },
                            )
                            NovelSwitchRow(
                                label = "Volume Keys Scroll",
                                checked = config.volumeKeysScroll,
                                onCheckedChange = { v ->
                                    repository.updateNovelSettings { it.copy(volumeKeysScroll = v) }
                                },
                            )
                            NovelSwitchRow(
                                label = "Show Progress Footer",
                                checked = config.showFocusFooter,
                                onCheckedChange = { v ->
                                    repository.updateNovelSettings { it.copy(showFocusFooter = v) }
                                },
                            )
                            NovelSwitchRow(
                                label = "Clean Excess Blank Lines",
                                checked = config.cleanText,
                                onCheckedChange = { v ->
                                    repository.updateNovelSettings { it.copy(cleanText = v) }
                                },
                            )
                            NovelSliderSetting(
                                label = "Auto-Scroll Speed (${"%.1f".format(config.autoScrollSpeed)}x)",
                                value = config.autoScrollSpeed,
                                valueRange = 0.5f..8.0f,
                                onValueChange = { v ->
                                    repository.updateNovelSettings { it.copy(autoScrollSpeed = v) }
                                },
                            )
                        }

                        3 -> {
                            Text("Voice Narration (Android TTS)", style = MaterialTheme.typography.labelLarge)
                            NovelSliderSetting(
                                label = "Speech Rate (${"%.2f".format(config.ttsSpeechRate)}x)",
                                value = config.ttsSpeechRate,
                                valueRange = 0.5f..2.2f,
                                onValueChange = { v ->
                                    repository.updateNovelSettings { it.copy(ttsSpeechRate = v) }
                                },
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = { startTtsFromCurrent() },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isTtsPlaying) "Restart Here" else "Read From Here")
                                }
                                if (isTtsPlaying) {
                                    OutlinedButton(
                                        onClick = { stopTts() },
                                        modifier = Modifier.weight(1f),
                                    ) {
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
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.fillMaxWidth(),
        )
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
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun parseNovelHtmlBlocks(
    html: String,
    baseUrl: String,
    cleanText: Boolean,
): List<NovelBlock> {
    val doc = Jsoup.parseBodyFragment(html, baseUrl)
    val out = mutableListOf<NovelBlock>()

    fun collectTextBlocks(root: Element) {
        fun walkInline(node: Node, builder: AnnotatedString.Builder, pBuf: StringBuilder, style: SpanStyle) {
            when (node) {
                is TextNode -> {
                    val raw = node.text()
                    val t = if (cleanText) raw.replace(Regex("""[ \t]+"""), " ") else raw
                    if (t.isNotEmpty()) {
                        builder.pushStyle(style)
                        builder.append(t)
                        builder.pop()
                        pBuf.append(t)
                    }
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    when (tag) {
                        "br" -> {
                            builder.append('\n')
                            pBuf.append('\n')
                        }
                        "img" -> {
                            val src = node.absUrl("src").ifBlank { node.attr("src") }
                            if (src.isNotBlank()) {
                                val currentPlain = pBuf.toString().trim()
                                if (currentPlain.isNotEmpty()) {
                                    out += NovelBlock.TextBlock(builder.toAnnotatedString(), currentPlain)
                                }
                                out += NovelBlock.ImageBlock(src = src, alt = node.attr("alt"))
                            }
                        }
                        else -> {
                            val merged = when (tag) {
                                "b", "strong" -> style.copy(fontWeight = FontWeight.Bold)
                                "i", "em" -> style.copy(fontStyle = FontStyle.Italic)
                                "u" -> style.copy(textDecoration = TextDecoration.Underline)
                                "s", "del", "strike" -> style.copy(textDecoration = TextDecoration.LineThrough)
                                "code" -> style.copy(fontFamily = FontFamily.Monospace)
                                else -> style
                            }
                            node.childNodes().forEach { child -> walkInline(child, builder, pBuf, merged) }
                        }
                    }
                }
            }
        }

        for (child in root.childNodes()) {
            if (child is TextNode) {
                val txt = child.wholeText.trim()
                if (txt.isNotEmpty()) {
                    out += NovelBlock.TextBlock(AnnotatedString(txt), txt)
                }
                continue
            }
            if (child !is Element) continue
            val tag = child.tagName().lowercase()
            when {
                tag == "script" || tag == "style" -> Unit
                tag == "hr" -> out += NovelBlock.DividerBlock
                tag == "img" -> {
                    val src = child.absUrl("src").ifBlank { child.attr("src") }
                    if (src.isNotBlank()) out += NovelBlock.ImageBlock(src, child.attr("alt"))
                }
                tag in setOf("h1", "h2", "h3", "h4", "h5", "h6") -> {
                    val level = tag.drop(1).toIntOrNull() ?: 2
                    val b = AnnotatedString.Builder()
                    val p = StringBuilder()
                    child.childNodes().forEach { walkInline(it, b, p, SpanStyle()) }
                    val plain = p.toString().trim()
                    if (plain.isNotEmpty()) {
                        out += NovelBlock.TextBlock(b.toAnnotatedString(), plain, headingLevel = level)
                    }
                }
                tag == "blockquote" -> {
                    val b = AnnotatedString.Builder()
                    val p = StringBuilder()
                    child.childNodes().forEach { walkInline(it, b, p, SpanStyle()) }
                    val plain = p.toString().trim()
                    if (plain.isNotEmpty()) {
                        out += NovelBlock.TextBlock(b.toAnnotatedString(), plain, isBlockquote = true)
                    }
                }
                tag == "pre" -> {
                    val code = child.text().trim()
                    if (code.isNotEmpty()) {
                        out += NovelBlock.TextBlock(AnnotatedString(code), code, isCodeBlock = true)
                    }
                }
                tag == "li" -> {
                    val b = AnnotatedString.Builder()
                    val p = StringBuilder()
                    b.append("• ")
                    p.append("• ")
                    child.childNodes().forEach { walkInline(it, b, p, SpanStyle()) }
                    val plain = p.toString().trim()
                    if (plain.isNotEmpty()) out += NovelBlock.TextBlock(b.toAnnotatedString(), plain)
                }
                tag in setOf("p", "div", "section", "article", "ul", "ol") -> {
                    val hasBlockChildren = child.children().any { c ->
                        c.tagName().lowercase() in setOf("p", "div", "section", "article", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "pre", "ul", "ol", "hr", "img")
                    }
                    if (hasBlockChildren && tag in setOf("div", "section", "article", "ul", "ol")) {
                        collectTextBlocks(child)
                    } else {
                        val b = AnnotatedString.Builder()
                        val p = StringBuilder()
                        child.childNodes().forEach { walkInline(it, b, p, SpanStyle()) }
                        val plain = p.toString().trim()
                        if (plain.isNotEmpty()) {
                            out += NovelBlock.TextBlock(b.toAnnotatedString(), plain)
                        }
                    }
                }
                else -> {
                    val b = AnnotatedString.Builder()
                    val p = StringBuilder()
                    walkInline(child, b, p, SpanStyle())
                    val plain = p.toString().trim()
                    if (plain.isNotEmpty()) {
                        out += NovelBlock.TextBlock(b.toAnnotatedString(), plain)
                    }
                }
            }
        }
    }

    collectTextBlocks(doc.body())
    if (out.isEmpty()) {
        val fallbackLines = doc.body().text()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        fallbackLines.forEach { out += NovelBlock.TextBlock(AnnotatedString(it), it) }
    }
    return if (cleanText) {
        out.filterNot { it is NovelBlock.TextBlock && it.plainText.isBlank() }
    } else out
}

private tailrec fun Context.findNovelActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findNovelActivity()
    else -> null
}
