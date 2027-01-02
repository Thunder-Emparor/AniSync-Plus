package com.anisync.android.presentation.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import com.anisync.android.extension.NovelReplacementRule
import com.anisync.android.extension.NovelSettingsConfig
import com.anisync.android.extension.unwrapNovelChapterContent
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.net.URI
import kotlin.math.roundToInt

/**
 * Novel chapter HTML -> reader blocks.
 *
 * Chapter bodies reach the reader in many shapes depending on the engine:
 * LNReader plugins return HTML fragments (`<p>…`), plain text, or (from some
 * plugins / older downloads) JSON-wrapped or HTML-escaped markup; Tsundoku
 * `fetchPageText` returns HTML from some sources and plain text from others;
 * downloaded chapters are the same bodies saved as `.html` files, and some
 * sources return a whole web page including nav/header/footer chrome.
 *
 * [parseNovelHtmlBlocks] therefore: unwraps JSON/escaped bodies
 * ([unwrapNovelChapterContent]), parses full documents as documents and
 * fragments as fragments, strips page chrome (nav/header/footer/aside,
 * script/style, forms, hidden and ad-ish elements), then walks the DOM
 * recursively so text nested at any depth (div > div > p, blockquote > p,
 * li > p, table cells, …) becomes readable paragraphs with inline
 * formatting, headings, lists, quotes, code, dividers, images and links
 * preserved. Plain text is split into paragraphs.
 *
 * It never throws and never returns blank when the body contains readable
 * text: if structured parsing yields nothing (or far less text than the raw
 * body holds), it falls back to [novelRawTextBlocks]. An empty result means
 * the source genuinely returned no readable text, and the reader shows
 * error + Retry for that case.
 *
 * Kept in its own file with no Android-framework dependencies (jsoup +
 * Compose text types only) so it is unit-testable on the JVM.
 */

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
    var s = raw.replace("\u200B", "").replace("\uFEFF", "").replace('\u00A0', ' ')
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

private val TAG_LIKE = Regex("""</?[a-zA-Z][a-zA-Z0-9-]*(?:\s[^>]*)?/?>""")
private val FULL_DOCUMENT = Regex(
    """<!doctype\s+html|<html[\s>]|<body[\s>]""",
    RegexOption.IGNORE_CASE,
)

internal fun parseNovelHtmlBlocks(
    html: String,
    baseUrl: String,
    cleanText: Boolean,
    replacementRules: List<NovelReplacementRule> = emptyList(),
): List<NovelBlock> {
    val content = unwrapNovelChapterContent(html)
    if (content.isBlank()) return emptyList()

    if (!TAG_LIKE.containsMatchIn(content)) {
        return plainTextBlocks(content, cleanText, replacementRules)
    }

    val blocks = runCatching {
        parseHtmlToBlocks(content, baseUrl, cleanText, replacementRules)
    }.getOrDefault(emptyList())

    val parsedTextLength = blocks.sumOf {
        (it as? NovelBlock.TextBlock)?.plainText?.length ?: 0
    }
    val hasImage = blocks.any { it is NovelBlock.ImageBlock }
    val rawTextLength = stripHtmlToText(content).length
    val parsedTooLittle = blocks.isEmpty() ||
        (rawTextLength > 200 && parsedTextLength == 0) ||
        (rawTextLength > 800 && !hasImage && parsedTextLength < rawTextLength * 0.25)
    if (parsedTooLittle) {
        val fallback = novelRawTextBlocks(content, cleanText, replacementRules)
        val fallbackTextLength = fallback.sumOf {
            (it as? NovelBlock.TextBlock)?.plainText?.length ?: 0
        }
        if (fallbackTextLength > parsedTextLength) return fallback
    }
    return blocks
}

/**
 * Last-resort rendering: strip markup to text lines and show those. Used
 * when structured parsing finds no readable blocks, so a chapter with text
 * in it is never a blank page.
 */
internal fun novelRawTextBlocks(
    raw: String,
    cleanText: Boolean,
    replacementRules: List<NovelReplacementRule> = emptyList(),
): List<NovelBlock> {
    val content = unwrapNovelChapterContent(raw)
    if (content.isBlank()) return emptyList()
    if (!TAG_LIKE.containsMatchIn(content)) {
        return plainTextBlocks(content, cleanText, replacementRules)
    }
    // Last resort: keep nav/header/footer text too — if structured parsing
    // removed the chapter along with the chrome, this still shows it.
    val text = stripHtmlToText(content, keepLineBreaks = true, stripChrome = false)
    val lines = text.lines()
        .map { applyNovelTextTransforms(it, cleanText, replacementRules).trim() }
        .filter { it.isNotEmpty() }
    return lines.flatMap { line ->
        chunkLongParagraph(line).map { NovelBlock.TextBlock(AnnotatedString(it), it) }
    }
}

private fun stripHtmlToText(
    html: String,
    keepLineBreaks: Boolean = false,
    stripChrome: Boolean = true,
): String {
    val dropTags = if (stripChrome) {
        "script|style|head|nav|header|footer|aside|form|noscript"
    } else {
        "script|style|head|form"
    }
    var s = html.replace(
        Regex(
            "<($dropTags)\\b[^>]*>.*?</\\1\\s*>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        ),
        " ",
    )
    if (keepLineBreaks) {
        s = s.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(
                Regex(
                    """</(p|div|section|article|main|li|h[1-6]|blockquote|pre|tr|figure|figcaption)\s*>""",
                    RegexOption.IGNORE_CASE,
                ),
                "\n",
            )
            .replace(Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE), "\n• ")
    }
    s = s.replace(TAG_LIKE, if (keepLineBreaks) "" else " ")
    s = Parser.unescapeEntities(s, false).replace('\u00A0', ' ')
    return if (keepLineBreaks) s else s.replace(Regex("""\s+"""), " ").trim()
}

private fun plainTextBlocks(
    text: String,
    cleanText: Boolean,
    replacementRules: List<NovelReplacementRule>,
): List<NovelBlock> {
    val normalized = Parser.unescapeEntities(text, false)
        .replace("\r\n", "\n").replace('\r', '\n').replace('\u00A0', ' ')
    var paragraphs = normalized.split(Regex("""\n[ \t]*\n+"""))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    // One giant blob with single newlines: each line is a paragraph.
    if (paragraphs.size == 1 && paragraphs[0].length > 600 && paragraphs[0].contains('\n')) {
        val lines = paragraphs[0].lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size >= 3) paragraphs = lines
    }
    return paragraphs.flatMap { paragraph ->
        val cleaned = applyNovelTextTransforms(
            paragraph.replace(Regex("""[ \t]*\n[ \t]*"""), " "),
            cleanText,
            replacementRules,
        ).trim()
        if (cleaned.isEmpty()) emptyList()
        else chunkLongParagraph(cleaned).map { NovelBlock.TextBlock(AnnotatedString(it), it) }
    }
}

/** Splits very long paragraphs at sentence boundaries (TTS/progress friendly). */
private fun chunkLongParagraph(text: String, maxChars: Int = 1000): List<String> {
    if (text.length <= maxChars) return listOf(text)
    val sentences = text.split(Regex("""(?<=[.!?…。！？])\s+"""))
    if (sentences.size == 1) {
        // No sentence punctuation to split on; hard-split on word bounds.
        val chunks = mutableListOf<String>()
        var rest = text
        while (rest.length > maxChars) {
            val cut = rest.lastIndexOf(' ', maxChars).takeIf { it > maxChars / 2 } ?: maxChars
            chunks += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) chunks += rest
        return chunks.filter { it.isNotEmpty() }
    }
    val chunks = mutableListOf<String>()
    val current = StringBuilder()
    for (sentence in sentences) {
        if (current.isNotEmpty() && current.length + sentence.length + 1 > maxChars) {
            chunks += current.toString().trim()
            current.clear()
        }
        if (current.isNotEmpty()) current.append(' ')
        current.append(sentence)
    }
    if (current.isNotBlank()) chunks += current.toString().trim()
    return chunks.filter { it.isNotEmpty() }
}

private fun parseHtmlToBlocks(
    content: String,
    baseUrl: String,
    cleanText: Boolean,
    replacementRules: List<NovelReplacementRule>,
): List<NovelBlock> {
    val doc = if (FULL_DOCUMENT.containsMatchIn(content)) {
        Jsoup.parse(content, baseUrl)
    } else {
        Jsoup.parseBodyFragment(content, baseUrl)
    }
    val body = doc.body() ?: return emptyList()

    // Page chrome and non-content elements. If this ever removes the whole
    // chapter (content wrapped in e.g. <header>), the caller's raw-text
    // fallback still renders it.
    doc.select(
        "script, style, iframe, object, embed, svg, canvas, video, audio, " +
            "form, button, select, input, textarea[type=hidden], nav, header, " +
            "footer, aside, link, meta, title, base, frame, frameset, applet, map",
    ).remove()
    doc.select("[hidden]").remove()
    doc.select("[style]").forEach { el ->
        val style = el.attr("style").lowercase().replace(" ", "")
        if (style.contains("display:none") || style.contains("visibility:hidden")) {
            el.remove()
        }
    }
    // Ad / share / recommendation widgets, but never an element holding a
    // large share of the page text (that is the chapter, whatever its class).
    val bodyTextLength = body.text().length.coerceAtLeast(1)
    doc.select("div, section, span, ul").forEach { el ->
        val marker = (el.className() + " " + el.id()).lowercase()
        if (AD_MARKER.containsMatchIn(marker) && el.text().length < bodyTextLength / 3) {
            el.remove()
        }
    }

    // Prefer a semantic main/article when it clearly holds the chapter.
    val root = listOf("main", "article")
        .firstNotNullOfOrNull { tag ->
            body.select(tag).maxByOrNull { it.text().length }
                ?.takeIf { it.text().length >= bodyTextLength * 0.6 }
        } ?: body

    val walker = NovelHtmlBlockWalker(cleanText, replacementRules)
    walker.walkChildren(root, SpanStyle(), inQuote = false)
    walker.flush()
    return walker.blocks
}

private val AD_MARKER = Regex(
    """advert|adsbygoogle|banner-ad|ad-container|social-share|share-buttons|""" +
        """newsletter|cookie-consent|popup|sidebar|related-posts|recommended|""" +
        """comment-section|disqus""",
)

private val SKIP_TAGS = setOf(
    "script", "style", "iframe", "object", "embed", "svg", "canvas", "video",
    "audio", "button", "select", "input", "nav", "header", "footer", "aside",
    "link", "meta", "title", "head", "base", "frame", "frameset", "applet",
    "map", "area", "source", "track", "param",
)

private val CONTAINER_TAGS = setOf(
    "div", "section", "article", "main", "figure", "details", "ul", "ol",
    "table", "thead", "tbody", "tfoot", "fieldset", "address", "center",
    "hgroup", "search", "body", "html", "noscript", "template", "picture",
)

private val NAV_PHRASE = Regex(
    """(?i)^[\s|«»<>‹›\-–—/]*((previous|prev|next|index|home|table of contents|contents)""" +
        """(\s+(chapter|page))?[\s|«»<>‹›\-–—/]*)+$""",
)

private class NovelHtmlBlockWalker(
    private val cleanText: Boolean,
    private val replacementRules: List<NovelReplacementRule>,
) {
    val blocks = mutableListOf<NovelBlock>()

    private var builder = AnnotatedString.Builder()
    private val plain = StringBuilder()
    private val links = mutableListOf<Pair<String, String>>()

    fun walkChildren(element: Element, style: SpanStyle, inQuote: Boolean) {
        element.childNodes().forEach { walk(it, style, inQuote) }
    }

    private fun walk(node: Node, style: SpanStyle, inQuote: Boolean) {
        when (node) {
            is TextNode -> appendText(node.wholeText, style)
            is Element -> walkElement(node, style, inQuote)
            else -> Unit // comments, doctypes, data nodes
        }
    }

    private fun walkElement(el: Element, style: SpanStyle, inQuote: Boolean) {
        when (val tag = el.tagName().lowercase()) {
            in SKIP_TAGS -> Unit
            "br" -> appendRaw("\n", style)
            "hr" -> {
                flush(inQuote = inQuote)
                if (blocks.isNotEmpty() && blocks.last() !is NovelBlock.DividerBlock) {
                    blocks += NovelBlock.DividerBlock
                }
            }
            "img" -> {
                val src = imageSrc(el)
                val alt = el.attr("alt").trim()
                if (src.isNotBlank()) {
                    flush(inQuote = inQuote)
                    blocks += NovelBlock.ImageBlock(src = src, alt = alt)
                } else if (alt.isNotBlank()) {
                    appendText("[$alt]", style)
                }
            }
            "a" -> {
                val href = el.absUrl("href").ifBlank { el.attr("href").trim() }
                val label = el.text().trim()
                if (href.isNotBlank() &&
                    !href.startsWith("javascript:", ignoreCase = true) &&
                    !href.startsWith("#")
                ) {
                    links += (label.ifBlank { href } to href)
                }
                val linkStyle = style.copy(
                    textDecoration = TextDecoration.Underline,
                    fontWeight = FontWeight.Medium,
                )
                walkChildren(el, linkStyle, inQuote)
            }
            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                flush(inQuote = inQuote)
                walkChildren(el, style, inQuote)
                flush(headingLevel = tag.drop(1).toIntOrNull() ?: 2, inQuote = inQuote)
            }
            "blockquote" -> {
                flush(inQuote = inQuote)
                walkChildren(el, style, inQuote = true)
                flush(inQuote = true)
            }
            "pre" -> {
                flush(inQuote = inQuote)
                val code = applyNovelTextTransforms(
                    el.wholeText().trim('\n', '\r'),
                    cleanText = false,
                    replacementRules,
                ).trim()
                if (code.isNotEmpty()) {
                    blocks += NovelBlock.TextBlock(
                        AnnotatedString(code), code, isCodeBlock = true,
                    )
                }
            }
            "textarea" -> {
                // Some sources embed the chapter body in a textarea.
                flush(inQuote = inQuote)
                blocks += plainTextBlocks(el.wholeText(), cleanText, replacementRules)
            }
            "li" -> {
                flush(inQuote = inQuote)
                appendRaw(listPrefix(el), style)
                walkChildren(el, style, inQuote)
                flush(inQuote = inQuote)
            }
            "tr" -> {
                walkChildren(el, style, inQuote)
                flush(inQuote = inQuote)
            }
            "td", "th" -> {
                walkChildren(el, style, inQuote)
                appendRaw("  ", style)
            }
            "p", "figcaption", "summary", "dt", "dd", "caption" -> {
                flush(inQuote = inQuote)
                walkChildren(el, style, inQuote)
                flush(inQuote = inQuote)
            }
            in CONTAINER_TAGS -> {
                flush(inQuote = inQuote)
                walkChildren(el, style, inQuote)
                flush(inQuote = inQuote)
            }
            "ruby" -> {
                val base = el.select("rb").text().ifBlank {
                    el.childNodes().filterIsInstance<TextNode>()
                        .joinToString("") { it.text() }
                }.trim()
                val rt = el.select("rt").text().trim()
                val rendered = when {
                    base.isNotBlank() && rt.isNotBlank() -> "$base ($rt)"
                    base.isNotBlank() -> base
                    else -> el.text()
                }
                if (rendered.isNotBlank()) appendText(rendered, style)
            }
            "rt", "rp" -> Unit
            "q" -> {
                appendText("“", style)
                walkChildren(el, style, inQuote)
                appendText("”", style)
            }
            else -> {
                // Inline formatting and unknown elements: keep their text.
                val merged = when (tag) {
                    "b", "strong" -> style.copy(fontWeight = FontWeight.Bold)
                    "i", "em", "cite", "dfn", "var" -> style.copy(fontStyle = FontStyle.Italic)
                    "u", "ins" -> style.copy(textDecoration = TextDecoration.Underline)
                    "s", "del", "strike" -> style.copy(textDecoration = TextDecoration.LineThrough)
                    "code", "kbd", "samp", "tt" -> style.copy(fontFamily = FontFamily.Monospace)
                    "sub" -> style.copy(baselineShift = BaselineShift.Subscript)
                    "sup" -> style.copy(baselineShift = BaselineShift.Superscript)
                    "mark" -> style.copy(background = Color(0x66FFEB3B))
                    else -> style
                }
                walkChildren(el, merged, inQuote)
            }
        }
    }

    private fun listPrefix(el: Element): String {
        val parent = el.parent()
        if (parent?.tagName()?.lowercase() != "ol") return "• "
        val siblings = parent.children().filter { it.tagName().lowercase() == "li" }
        val start = parent.attr("start").toIntOrNull() ?: 1
        val index = siblings.indexOf(el).coerceAtLeast(0)
        return "${start + index}. "
    }

    private fun imageSrc(el: Element): String {
        if (el.attr("width") == "1" && el.attr("height") == "1") return ""
        for (attr in listOf("src", "data-src", "data-lazy-src", "data-original", "data-url")) {
            val raw = el.attr(attr).trim()
            if (raw.isBlank()) continue
            val resolved = el.absUrl(attr).ifBlank { raw }
            val url = if (resolved.startsWith("//")) "https:$resolved" else resolved
            if (url.startsWith("http://") || url.startsWith("https://") ||
                url.startsWith("data:image/")
            ) {
                return url
            }
        }
        val srcset = el.attr("srcset").trim()
        if (srcset.isNotBlank()) {
            val first = srcset.split(',').firstOrNull()?.trim()
                ?.substringBefore(' ')?.trim().orEmpty()
            if (first.startsWith("http://") || first.startsWith("https://")) return first
            if (first.startsWith("//")) return "https:$first"
            val base = el.baseUri()
            if (first.isNotBlank() && base.isNotBlank()) {
                runCatching { URI(base).resolve(first).toString() }
                    .getOrNull()
                    ?.takeIf { it.startsWith("http") }
                    ?.let { return it }
            }
        }
        return ""
    }

    private fun appendText(raw: String, style: SpanStyle) {
        var t = raw.replace('\u00A0', ' ')
        t = t.replace(Regex("""[ \t\r\f]+"""), " ")
        // Blank lines in a text node are paragraph breaks (plain text nested
        // in a div); a single newline is HTML source formatting.
        t = t.replace(Regex(""" *\n(\s*\n)+ *"""), "\n\n")
        t = t.replace(Regex(""" *\n *"""), " ")
        if (t.isEmpty()) return
        if ((plain.isEmpty() || plain.endsWith("\n") || plain.endsWith(" ")) &&
            t.startsWith(" ")
        ) {
            t = t.trimStart(' ')
        }
        if (t.isEmpty()) return
        appendRaw(t, style)
    }

    private fun appendRaw(t: String, style: SpanStyle) {
        if (t.isEmpty()) return
        builder.pushStyle(style)
        builder.append(t)
        builder.pop()
        plain.append(t)
    }

    /**
     * Emits the accumulated inline run as one or more text blocks, splitting
     * on blank lines and on runs of `<br>`-separated paragraphs.
     */
    fun flush(headingLevel: Int = 0, inQuote: Boolean = false) {
        val rawPlain = plain.toString()
        if (rawPlain.isBlank()) {
            clearBuffer()
            return
        }
        val annotated = builder.toAnnotatedString()
        val blockLinks = links.distinct()
        var firstSegment = true
        for (range in segmentRanges(rawPlain)) {
            val segmentPlain = rawPlain.substring(range)
            val transformed = applyNovelTextTransforms(
                segmentPlain, cleanText, replacementRules,
            ).trim()
            if (transformed.isBlank()) continue
            if (blockLinks.isNotEmpty() && transformed.length <= 90 &&
                NAV_PHRASE.matches(transformed)
            ) {
                continue
            }
            val last = blocks.lastOrNull() as? NovelBlock.TextBlock
            if (headingLevel == 0 && last != null && last.plainText == transformed) {
                continue // consecutive duplicate (repeated title/nav text)
            }
            val segmentAnnotated = if (transformed == segmentPlain.trim()) {
                val start = range.first + segmentPlain.indexOfFirst { !it.isWhitespace() }
                val end = range.first + segmentPlain.indexOfLast { !it.isWhitespace() } + 1
                annotated.subSequence(start.coerceAtLeast(range.first), end.coerceAtMost(range.last + 1))
            } else {
                AnnotatedString(transformed)
            }
            blocks += NovelBlock.TextBlock(
                text = segmentAnnotated,
                plainText = transformed,
                headingLevel = headingLevel,
                isBlockquote = inQuote,
                links = if (firstSegment) blockLinks else emptyList(),
            )
            firstSegment = false
        }
        clearBuffer()
    }

    private fun segmentRanges(text: String): List<IntRange> {
        val blankLineRanges = splitRanges(text, Regex("""\n[ \t]*\n+"""))
        if (blankLineRanges.size > 1) return blankLineRanges
        // <br>-separated paragraphs: several long lines in one run.
        val lineRanges = splitRanges(text, Regex("""\n"""))
        val longLines = lineRanges.count { text.substring(it).trim().length >= 30 }
        return if (lineRanges.size >= 3 && longLines >= 3) lineRanges else blankLineRanges
    }

    private fun splitRanges(text: String, separator: Regex): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var start = 0
        for (match in separator.findAll(text)) {
            if (match.range.first > start) ranges += start until match.range.first
            start = match.range.last + 1
        }
        if (start < text.length) ranges += start until text.length
        return ranges.ifEmpty { listOf(text.indices) }
    }

    private fun clearBuffer() {
        builder = AnnotatedString.Builder()
        plain.clear()
        links.clear()
    }
}
