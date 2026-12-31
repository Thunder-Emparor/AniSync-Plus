package com.anisync.android.presentation.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatListBulleted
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
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.NovelReplacementRule
import com.anisync.android.extension.NovelSettingsConfig
import com.anisync.android.extension.NovelTextBookmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

internal sealed interface NovelBlock {
    data class TextBlock(
        val text: AnnotatedString,
        val plainText: String,
        val headingLevel: Int = 0,
        val isBlockquote: Boolean = false,
        val isCodeBlock: Boolean = false,
        val links: List<Pair<String, String>> = emptyList(),
    ) : NovelBlock

    data class ImageBlock(
        val src: String,
        val alt: String = "",
    ) : NovelBlock

    data object DividerBlock : NovelBlock
}

internal data class IndexedNovelBlock(
    val globalIndex: Int,
    val block: NovelBlock,
)

internal data class NovelThemeColors(
    val name: String,
    val background: Color,
    val surface: Color,
    val ink: Color,
    val secondaryInk: Color,
)

internal data class DictionaryEntryUi(
    val word: String,
    val phonetic: String = "",
    val meanings: List<Pair<String, List<String>>> = emptyList(),
)

private val dictHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
}

internal suspend fun lookupDictionaryWord(rawWord: String): Result<DictionaryEntryUi> = withContext(Dispatchers.IO) {
    runCatching {
        val word = rawWord.trim().lowercase().replace(Regex("""^[^\p{L}]+|[^\p{L}]+$"""), "")
        require(word.isNotBlank()) { "Select a word to look up" }
        val req = Request.Builder()
            .url("https://api.dictionaryapi.dev/api/v2/entries/en/$word")
            .get()
            .build()
        val body = dictHttpClient.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "No dictionary entry found for \"$word\"" }
            resp.body.string()
        }
        val first = JSONArray(body).getJSONObject(0)
        val phonetic = first.optString("phonetic").ifBlank {
            val ph = first.optJSONArray("phonetics")
            (0 until (ph?.length() ?: 0))
                .asSequence()
                .mapNotNull { ph?.optJSONObject(it)?.optString("text")?.takeIf(String::isNotBlank) }
                .firstOrNull()
                .orEmpty()
        }
        val meanings = mutableListOf<Pair<String, List<String>>>()
        val mArr = first.optJSONArray("meanings") ?: JSONArray()
        for (i in 0 until mArr.length()) {
            val m = mArr.optJSONObject(i) ?: continue
            val pos = m.optString("partOfSpeech", "")
            val defs = mutableListOf<String>()
            val dArr = m.optJSONArray("definitions") ?: JSONArray()
            for (j in 0 until minOf(dArr.length(), 3)) {
                val d = dArr.optJSONObject(j)?.optString("definition")?.takeIf { it.isNotBlank() } ?: continue
                defs += d
            }
            if (defs.isNotEmpty()) meanings += pos to defs
        }
        check(meanings.isNotEmpty()) { "No definitions listed for \"$word\"" }
        DictionaryEntryUi(
            word = first.optString("word", word),
            phonetic = phonetic,
            meanings = meanings,
        )
    }
}

internal fun resolveNovelPages(
    blocks: List<NovelBlock>,
    config: NovelSettingsConfig,
): List<List<IndexedNovelBlock>> {
    if (blocks.isEmpty()) return emptyList()
    val scaleFactor = (18f / config.fontSizeSp.coerceAtLeast(11f)) * (1.65f / config.lineHeightMultiplier.coerceAtLeast(1.1f))
    val charBudget = (980f * scaleFactor).roundToInt().coerceIn(450, 2200)
    val pages = mutableListOf<MutableList<IndexedNovelBlock>>()
    var currentPage = mutableListOf<IndexedNovelBlock>()
    var charCount = 0

    blocks.forEachIndexed { idx, blk ->
        val cost = when (blk) {
            is NovelBlock.TextBlock -> blk.plainText.length + 70
            is NovelBlock.ImageBlock -> 550
            NovelBlock.DividerBlock -> 40
        }
        if (currentPage.isNotEmpty() && charCount + cost > charBudget) {
            pages += currentPage
            currentPage = mutableListOf()
            charCount = 0
        }
        currentPage += IndexedNovelBlock(idx, blk)
        charCount += cost
    }
    if (currentPage.isNotEmpty()) pages += currentPage
    return pages
}

internal fun applyNovelTextTransforms(
    raw: String,
    cleanText: Boolean,
    rules: List<NovelReplacementRule>,
): String {
    var s = raw
    for (rule in rules) {
        if (rule.pattern.isEmpty()) continue
        s = if (rule.isRegex) {
            runCatching { s.replace(Regex(rule.pattern), rule.replacement) }.getOrDefault(s)
        } else {
            s.replace(rule.pattern, rule.replacement)
        }
    }
    if (cleanText) {
        s = s.replace(Regex("""[ \t]+"""), " ")
            .replace("...", "…")
            .replace("--", "—")
    }
    return s
}

internal fun parseNovelHtmlBlocks(
    html: String,
    baseUrl: String,
    cleanText: Boolean,
    replacementRules: List<NovelReplacementRule> = emptyList(),
): List<NovelBlock> {
    val doc = Jsoup.parseBodyFragment(html, baseUrl)
    val out = mutableListOf<NovelBlock>()

    fun finishText(rawPlain: String, b: AnnotatedString, links: List<Pair<String, String>>, heading: Int = 0, quote: Boolean = false) {
        val transformed = applyNovelTextTransforms(rawPlain, cleanText, replacementRules).trim()
        if (transformed.isBlank()) return
        val finalAnnotated = if (replacementRules.isEmpty() && !cleanText) {
            b
        } else if (transformed == rawPlain.trim()) {
            b
        } else {
            AnnotatedString(transformed)
        }
        out += NovelBlock.TextBlock(
            text = finalAnnotated,
            plainText = transformed,
            headingLevel = heading,
            isBlockquote = quote,
            links = links.distinct(),
        )
    }

    fun collectTextBlocks(root: Element) {
        fun walkInline(
            node: Node,
            builder: AnnotatedString.Builder,
            pBuf: StringBuilder,
            links: MutableList<Pair<String, String>>,
            style: SpanStyle,
        ) {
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
                    when (val tag = node.tagName().lowercase()) {
                        "br" -> {
                            builder.append('\n')
                            pBuf.append('\n')
                        }
                        "ruby" -> {
                            val base = node.select("rb").text().ifBlank {
                                node.ownText().ifBlank {
                                    node.childNodes().filterIsInstance<TextNode>().joinToString("") { it.text() }
                                }
                            }.trim()
                            val rt = node.select("rt").text().trim()
                            val rendered = if (rt.isNotBlank() && base.isNotBlank()) "$base ($rt)" else base.ifBlank { node.text() }
                            if (rendered.isNotEmpty()) {
                                builder.pushStyle(style)
                                builder.append(rendered)
                                builder.pop()
                                pBuf.append(rendered)
                            }
                        }
                        "rt", "rp" -> Unit
                        "img" -> {
                            val src = node.absUrl("src")
                                .ifBlank { node.absUrl("data-src") }
                                .ifBlank { node.attr("src").ifBlank { node.attr("data-src") } }
                            if (src.isNotBlank()) {
                                val currentPlain = pBuf.toString().trim()
                                if (currentPlain.isNotEmpty()) {
                                    finishText(currentPlain, builder.toAnnotatedString(), links)
                                }
                                out += NovelBlock.ImageBlock(src = src, alt = node.attr("alt"))
                            }
                        }
                        "a" -> {
                            val href = node.absUrl("href").ifBlank { node.attr("href") }
                            val label = node.text().trim()
                            if (href.isNotBlank() && !href.startsWith("javascript:", true)) {
                                links += (label.ifBlank { href } to href)
                            }
                            val linkStyle = style.copy(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium)
                            node.childNodes().forEach { child -> walkInline(child, builder, pBuf, links, linkStyle) }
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
                            node.childNodes().forEach { child -> walkInline(child, builder, pBuf, links, merged) }
                        }
                    }
                }
            }
        }

        for (child in root.childNodes()) {
            if (child is TextNode) {
                val txt = applyNovelTextTransforms(child.wholeText, cleanText, replacementRules).trim()
                if (txt.isNotEmpty()) out += NovelBlock.TextBlock(AnnotatedString(txt), txt)
                continue
            }
            if (child !is Element) continue
            val tag = child.tagName().lowercase()
            when {
                tag == "script" || tag == "style" || tag == "noscript" -> Unit
                tag == "hr" -> out += NovelBlock.DividerBlock
                tag == "img" -> {
                    val src = child.absUrl("src")
                        .ifBlank { child.absUrl("data-src") }
                        .ifBlank { child.attr("src").ifBlank { child.attr("data-src") } }
                    if (src.isNotBlank()) out += NovelBlock.ImageBlock(src, child.attr("alt"))
                }
                tag in setOf("h1", "h2", "h3", "h4", "h5", "h6") -> {
                    val level = tag.drop(1).toIntOrNull() ?: 2
                    val b = AnnotatedString.Builder()
                    val p = StringBuilder()
                    val l = mutableListOf<Pair<String, String>>()
                    child.childNodes().forEach { walkInline(it, b, p, l, SpanStyle()) }
                    finishText(p.toString(), b.toAnnotatedString(), l, heading = level)
                }
                tag == "blockquote" -> {
                    val b = AnnotatedString.Builder()
                    val p = StringBuilder()
                    val l = mutableListOf<Pair<String, String>>()
                    child.childNodes().forEach { walkInline(it, b, p, l, SpanStyle()) }
                    finishText(p.toString(), b.toAnnotatedString(), l, quote = true)
                }
                tag == "pre" -> {
                    val code = applyNovelTextTransforms(child.text(), cleanText = false, replacementRules).trim()
                    if (code.isNotEmpty()) out += NovelBlock.TextBlock(AnnotatedString(code), code, isCodeBlock = true)
                }
                tag == "li" -> {
                    val b = AnnotatedString.Builder()
                    val p = StringBuilder()
                    val l = mutableListOf<Pair<String, String>>()
                    b.append("• ")
                    p.append("• ")
                    child.childNodes().forEach { walkInline(it, b, p, l, SpanStyle()) }
                    finishText(p.toString(), b.toAnnotatedString(), l)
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
                        val l = mutableListOf<Pair<String, String>>()
                        child.childNodes().forEach { walkInline(it, b, p, l, SpanStyle()) }
                        finishText(p.toString(), b.toAnnotatedString(), l)
                    }
                }
                else -> {
                    val b = AnnotatedString.Builder()
                    val p = StringBuilder()
                    val l = mutableListOf<Pair<String, String>>()
                    walkInline(child, b, p, l, SpanStyle())
                    finishText(p.toString(), b.toAnnotatedString(), l)
                }
            }
        }
    }

    collectTextBlocks(doc.body())
    if (out.isEmpty()) {
        val rawText = html
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<[^>]+>"""), "\n")
        val lines = rawText.split('\n').map { applyNovelTextTransforms(it, cleanText, replacementRules).trim() }.filter { it.isNotEmpty() }
        lines.forEach { out += NovelBlock.TextBlock(AnnotatedString(it), it) }
    }
    return if (cleanText) out.filterNot { it is NovelBlock.TextBlock && it.plainText.isBlank() } else out
}

@Composable
internal fun NovelTopControlsBar(
    visible: Boolean,
    chapterNumber: Int,
    totalChapters: Int,
    chapterTitle: String,
    novelTitle: String,
    bookmarkCount: Int,
    onBack: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                shadowElevation = 4.dp,
                modifier = Modifier.size(46.dp),
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenChapters),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (totalChapters > 0) "Ch. $chapterNumber / $totalChapters" else novelTitle,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = chapterTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (bookmarkCount > 0) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = bookmarkCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                shadowElevation = 4.dp,
                modifier = Modifier.size(46.dp),
            ) {
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Tune, contentDescription = "Novel Settings")
                }
            }
        }
    }
}

@Composable
internal fun NovelBottomControlsBar(
    visible: Boolean,
    timeText: String,
    batteryPercent: Int,
    showBatteryAndTime: Boolean,
    chapterNumber: Int,
    progressFraction: Float,
    pageLabel: String?,
    fontSizeSp: Float,
    isTtsPlaying: Boolean,
    canDownload: Boolean,
    isDownloaded: Boolean,
    onSliderChange: (Float) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onDecreaseFont: () -> Unit,
    onIncreaseFont: () -> Unit,
    onToggleTts: () -> Unit,
    onDownloadChapter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it },
        exit = fadeOut() + slideOutVertically { it },
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(36.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            shadowElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (showBatteryAndTime) {
                            Text(
                                text = "$timeText · $batteryPercent%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = "Ch. $chapterNumber",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    ) {
                        Text(
                            text = pageLabel ?: "${(progressFraction * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }

                Slider(
                    value = progressFraction.coerceIn(0f, 1f),
                    onValueChange = onSliderChange,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.size(40.dp),
                    ) {
                        IconButton(onClick = onPrevChapter) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous Chapter")
                        }
                    }

                    // AnymeX segmented font-size pill [ A- | 18 | A+ ]
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            IconButton(onClick = onDecreaseFont, modifier = Modifier.size(32.dp)) {
                                Text("A-", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "${fontSizeSp.roundToInt()}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                            IconButton(onClick = onIncreaseFont, modifier = Modifier.size(32.dp)) {
                                Text("A+", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = if (isTtsPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.size(40.dp),
                    ) {
                        IconButton(onClick = onToggleTts) {
                            Icon(
                                imageVector = if (isTtsPlaying) Icons.Default.Pause else Icons.Default.RecordVoiceOver,
                                contentDescription = "Read Aloud TTS",
                                tint = if (isTtsPlaying) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    if (canDownload) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.size(40.dp),
                        ) {
                            IconButton(onClick = onDownloadChapter) {
                                Icon(
                                    imageVector = if (isDownloaded) Icons.Default.Check else Icons.Default.Download,
                                    contentDescription = "Save Offline",
                                    tint = if (isDownloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.size(40.dp),
                    ) {
                        IconButton(onClick = onNextChapter) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next Chapter")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NovelTtsFloatingBar(
    visible: Boolean,
    isPlaying: Boolean,
    speechRate: Float,
    onPrevBlock: () -> Unit,
    onPlayPause: () -> Unit,
    onNextBlock: () -> Unit,
    onChangeRate: (Float) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it },
        exit = fadeOut() + slideOutVertically { it },
        modifier = modifier,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
            shadowElevation = 6.dp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onPrevBlock, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.SkipPrevious, null, modifier = Modifier.size(18.dp))
                }
                TextButton(
                    onClick = { onChangeRate((speechRate - 0.1f).coerceAtLeast(0.5f)) },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text("-", fontWeight = FontWeight.Bold) }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(38.dp),
                ) {
                    IconButton(onClick = onPlayPause) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "TTS Play/Pause",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Text(
                    text = "${"%.1f".format(speechRate)}x",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                TextButton(
                    onClick = { onChangeRate((speechRate + 0.1f).coerceAtMost(2.2f)) },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text("+", fontWeight = FontWeight.Bold) }
                IconButton(onClick = onNextBlock, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.SkipNext, null, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onStop, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Stop, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
internal fun NovelFocusFooterBar(
    timeText: String,
    batteryPercent: Int,
    showBatteryAndTime: Boolean,
    chapterNumber: Int,
    totalChapters: Int,
    progressFraction: Float,
    pageLabel: String?,
    inkColor: Color,
    secondaryInk: Color,
    surfaceColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(surfaceColor.copy(alpha = 0.88f))
            .navigationBarsPadding(),
    ) {
        LinearProgressIndicator(
            progress = { progressFraction.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (totalChapters > 0) "Ch. $chapterNumber / $totalChapters" else "Ch. $chapterNumber",
                style = MaterialTheme.typography.labelSmall,
                color = secondaryInk,
            )
            if (showBatteryAndTime) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(timeText, style = MaterialTheme.typography.labelSmall, color = secondaryInk)
                    Icon(Icons.Default.BatteryFull, null, tint = secondaryInk, modifier = Modifier.size(12.dp))
                    Text("$batteryPercent%", style = MaterialTheme.typography.labelSmall, color = secondaryInk)
                }
            }
            Text(
                text = pageLabel ?: "${(progressFraction * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = inkColor,
            )
        }
    }
}

@Composable
internal fun NovelOverscrollIndicator(
    isNextChapter: Boolean,
    progress: Float,
    chapterLabel: String?,
    modifier: Modifier = Modifier,
) {
    if (progress <= 0.04f) return
    val clamped = progress.coerceIn(0f, 1f)
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.95f),
        border = BorderStroke(
            width = 1.5.dp,
            color = if (clamped >= 1f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        shadowElevation = 6.dp,
        modifier = modifier.padding(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(
                progress = { clamped },
                strokeWidth = 3.dp,
                modifier = Modifier.size(22.dp),
            )
            Column {
                Text(
                    text = if (isNextChapter) {
                        if (clamped >= 1f) "Release for Next Chapter" else "Pull for Next Chapter"
                    } else {
                        if (clamped >= 1f) "Release for Previous Chapter" else "Pull for Previous Chapter"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (!chapterLabel.isNullOrBlank()) {
                    Text(
                        text = chapterLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NovelChaptersAndBookmarksSheet(
    chapters: List<ExtensionMediaItem>,
    bookmarks: List<NovelTextBookmark>,
    activeChapterUrl: String,
    activeChapterNumber: Int,
    onSelectChapter: (ExtensionMediaItem) -> Unit,
    onBookmarkCurrentSpot: () -> Unit,
    onJumpToBookmark: (NovelTextBookmark) -> Unit,
    onDeleteBookmark: (NovelTextBookmark) -> Unit,
    onDismiss: () -> Unit,
) {
    var sheetTab by remember { mutableIntStateOf(0) } // 0=Chapters, 1=Bookmarks & Highlights
    var query by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PrimaryTabRow(selectedTabIndex = sheetTab) {
                Tab(
                    selected = sheetTab == 0,
                    onClick = { sheetTab = 0 },
                    text = { Text("Chapters (${chapters.size})") },
                    icon = { Icon(Icons.Default.FormatListBulleted, null, modifier = Modifier.size(16.dp)) },
                )
                Tab(
                    selected = sheetTab == 1,
                    onClick = { sheetTab = 1 },
                    text = { Text("Saved (${bookmarks.size})") },
                    icon = { Icon(Icons.Default.Bookmark, null, modifier = Modifier.size(16.dp)) },
                )
            }

            if (sheetTab == 0) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search chapter title or number...") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                val filtered = remember(chapters, query) {
                    val q = query.trim().lowercase()
                    if (q.isEmpty()) chapters
                    else chapters.filter {
                        it.title.lowercase().contains(q) || "chapter ${it.number}".contains(q) || it.number.toString() == q
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(filtered, key = { idx, c -> "${c.url}_${c.number}_$idx" }) { _, ch ->
                        val isCurrent = ch.url == activeChapterUrl || ch.number == activeChapterNumber
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectChapter(ch) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ch.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Chapter ${ch.number}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (isCurrent) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            } else {
                Button(
                    onClick = onBookmarkCurrentSpot,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.BookmarkAdd, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Bookmark Current Reading Spot")
                }

                if (bookmarks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Long-press any paragraph while reading to highlight or save a bookmark.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(bookmarks, key = { it.id }) { bm ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onJumpToBookmark(bm) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .padding(top = 4.dp)
                                            .clip(CircleShape)
                                            .background(
                                                bm.highlightColorHex?.let { Color(android.graphics.Color.parseColor(it)) }
                                                    ?: MaterialTheme.colorScheme.primary
                                            )
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "Ch. ${bm.chapterNumber} · ${bm.chapterTitle}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = bm.snippet,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (bm.note.isNotBlank()) {
                                            Text(
                                                text = "Note: ${bm.note}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    IconButton(onClick = { onDeleteBookmark(bm) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun NovelParagraphActionSheet(
    blockText: String,
    existingHighlightHex: String?,
    onBookmark: (note: String, colorHex: String?) -> Unit,
    onRemoveBookmark: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    var noteInput by remember { mutableStateOf("") }
    var lookupWord by remember { mutableStateOf("") }
    var dictLoading by remember { mutableStateOf(false) }
    var dictResult by remember { mutableStateOf<DictionaryEntryUi?>(null) }
    var dictError by remember { mutableStateOf<String?>(null) }

    val candidateWords = remember(blockText) {
        blockText.split(Regex("""\s+"""))
            .map { it.replace(Regex("""[^\p{L}-]"""), "") }
            .filter { it.length >= 3 }
            .distinct()
            .take(10)
    }

    LaunchedEffect(lookupWord) {
        val clean = lookupWord.trim()
        if (clean.isBlank()) {
            dictResult = null
            dictError = null
            return@LaunchedEffect
        }
        dictLoading = true
        dictError = null
        lookupDictionaryWord(clean)
            .onSuccess { dictResult = it }
            .onFailure { dictError = it.message }
        dictLoading = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Passage Actions & Dictionary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = blockText,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(12.dp),
                )
            }

            // Highlight Color Swatches + Note + Bookmark
            Text("Highlight Color", style = MaterialTheme.typography.labelLarge)
            val swatches = listOf("#FFF59D", "#A5D6A7", "#90CAF9", "#F48FB1")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                swatches.forEach { hex ->
                    val c = Color(android.graphics.Color.parseColor(hex))
                    Surface(
                        shape = CircleShape,
                        color = c,
                        border = BorderStroke(if (existingHighlightHex == hex) 2.5.dp else 1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable {
                                onBookmark(noteInput.trim(), hex)
                                onDismiss()
                            },
                    ) {}
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Novel", blockText))
                        android.widget.Toast.makeText(context, "Copied passage", android.widget.Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                ) {
                    Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy")
                }
            }

            OutlinedTextField(
                value = noteInput,
                onValueChange = { noteInput = it },
                label = { Text("Optional Bookmark Note") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (existingHighlightHex != null) {
                    OutlinedButton(
                        onClick = {
                            onRemoveBookmark()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Clear Highlight") }
                }
                Button(
                    onClick = {
                        onBookmark(noteInput.trim(), existingHighlightHex)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1.2f),
                ) {
                    Icon(Icons.Default.BookmarkAdd, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Bookmark")
                }
            }

            HorizontalDivider()

            // AnymeX Dictionary Lookup
            Text("Dictionary Lookup", style = MaterialTheme.typography.labelLarge)
            if (candidateWords.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    candidateWords.forEach { w ->
                        FilterChip(
                            selected = lookupWord.equals(w, ignoreCase = true),
                            onClick = { lookupWord = w },
                            label = { Text(w) },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = lookupWord,
                onValueChange = { lookupWord = it },
                placeholder = { Text("Type any English word...") },
                singleLine = true,
                trailingIcon = {
                    if (lookupWord.isNotEmpty()) {
                        IconButton(onClick = { lookupWord = "" }) { Icon(Icons.Default.Clear, null) }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (dictLoading) {
                Box(modifier = Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp))
                }
            } else if (dictError != null) {
                Text(dictError.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else if (dictResult != null) {
                val res = dictResult!!
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "${res.word} ${if (res.phonetic.isNotBlank()) "· ${res.phonetic}" else ""}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        res.meanings.forEach { (pos, defs) ->
                            Text(pos, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            defs.forEach { d ->
                                Text("• $d", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
