package com.anisync.android.extension

import org.jsoup.parser.Parser

/**
 * Normalises a novel chapter body coming from LNReader plugins, Tsundoku
 * `fetchPageText`, the LNReader chapter cache, or a downloaded `.html` file
 * into the HTML (or plain text) the novel reader can render.
 *
 * Sources do not all return bare HTML. In the wild the same chapter body
 * arrives as:
 *  - bare HTML (`<p>…</p>`) or plain text — passed through untouched;
 *  - a JSON object wrapping the body (`{"chapterText":"<p>…"}`), e.g. when a
 *    plugin returns an object instead of the documented string, or an older
 *    download saved that object verbatim;
 *  - a JSON array of paragraph strings;
 *  - a single JSON-quoted string (`"<p>…\n…</p>"`) from a double-encoded
 *    JS bridge reply;
 *  - HTML-escaped markup (`&lt;p&gt;…&lt;/p&gt;`), sometimes double-escaped
 *    (`&amp;lt;p&amp;gt;`) when a plain-text normaliser escaped it again;
 *  - text with literal `\n` escape sequences instead of real newlines.
 *
 * Feeding any of the wrapped forms straight to an HTML parser renders as
 * literal tags/JSON or as nothing at all, which is why chapters could
 * download fine (non-blank `.html` on disk) yet open blank in the reader.
 * This unwraps them. It is deliberately conservative: plain prose that
 * merely contains braces, quotes, or `&lt;` is left alone unless the decoded
 * result actually contains markup.
 *
 * Pure Kotlin + jsoup (no Android APIs) so it is unit-testable on the JVM.
 */
internal fun unwrapNovelChapterContent(raw: String): String {
    var s = raw.trim().trimStart('\uFEFF').trim()
    if (s.isEmpty()) return s

    // JSON object / array wrapping the body.
    if (s.startsWith("{") || s.startsWith("[")) {
        extractJsonChapterBody(s)?.let { s = it.trim() }
    }

    // Whole body as one JSON-quoted string.
    if (s.length >= 2 && s.startsWith("\"")) {
        decodeJsonStringAt(s, 0)?.let { (decoded, end) ->
            if (s.substring(end).isBlank()) s = decoded.trim()
        }
    }

    // HTML-escaped markup, possibly escaped more than once. Only decode
    // while the result gains real tags; prose containing "&lt;3" or a
    // comparison must not be rewritten.
    repeat(3) {
        val mayBeEscaped = s.contains("&lt;", ignoreCase = true) ||
            s.contains("&amp;lt;", ignoreCase = true) ||
            s.contains("&#60;") || s.contains("&#x3c;", ignoreCase = true)
        if (!mayBeEscaped) return@repeat
        val decoded = Parser.unescapeEntities(s, false)
        // Accept a decode step that reaches real tags or gets one layer
        // closer (double-escaped -> escaped -> real).
        if (decoded == s ||
            (!TAG_LIKE.containsMatchIn(decoded) && !ESCAPED_TAG_LIKE.containsMatchIn(decoded))
        ) return@repeat
        // If real markup already dominates, the entities are content, not
        // an escaped document (e.g. a code sample inside a chapter).
        val realTags = TAG_LIKE.findAll(s).count()
        val escapedTags = ESCAPED_TAG_LIKE.findAll(s).count()
        if (realTags > escapedTags) return@repeat
        s = decoded.trim()
    }

    // Literal "\n" escapes with no real newlines: a JSON string that lost
    // its quotes somewhere in the pipeline.
    if (!s.contains('\n') && LITERAL_NEWLINE.findAll(s).count() >= 3) {
        s = s.replace("\\r\\n", "\n")
            .replace("\\n", "\n")
            .replace("\\t", "\t")
            .replace("\\\"", "\"")
            .replace("\\/", "/")
            .trim()
    }

    return s
}

/**
 * True when [content] (already unwrapped, or not) carries something a reader
 * can show: visible text or an image. Used to reject empty/challenge bodies
 * before they are cached, downloaded, or handed to the reader as "success".
 */
internal fun novelContentHasReadableText(content: String): Boolean {
    val s = unwrapNovelChapterContent(content)
    if (s.isBlank()) return false
    if (IMG_TAG.containsMatchIn(s)) return true
    val text = s
        .replace(SCRIPT_OR_STYLE, " ")
        .replace(TAG_LIKE, " ")
    return Parser.unescapeEntities(text, false).replace('\u00A0', ' ').isNotBlank()
}

private val TAG_LIKE = Regex("""</?[a-zA-Z][a-zA-Z0-9-]*(?:\s[^>]*)?/?>""")
private val ESCAPED_TAG_LIKE = Regex("""&lt;/?[a-zA-Z]""", RegexOption.IGNORE_CASE)
private val IMG_TAG = Regex("""<img[\s>]""", RegexOption.IGNORE_CASE)
private val SCRIPT_OR_STYLE = Regex(
    """<(script|style)\b[^>]*>.*?</\1\s*>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val LITERAL_NEWLINE = Regex("""\\n""")

private val CHAPTER_BODY_KEYS = listOf(
    "chapterText", "chapterContent", "html", "content", "body",
    "text", "chapter", "data", "result",
)

/**
 * Pulls the chapter body out of a JSON object/array string without pulling
 * in org.json (keeps this JVM-unit-testable). Looks for known body keys in
 * priority order anywhere in the structure, so `{"data":{"chapterText":…}}`
 * works; for a bare array of strings, joins the string items as paragraphs.
 */
private fun extractJsonChapterBody(s: String): String? {
    for (key in CHAPTER_BODY_KEYS) {
        // Regular string, not a raw string: """"key"…"""" would smuggle a
        // trailing quote into the pattern, consuming the value's opening
        // quote so the value scan below never sees a string literal.
        val keyPattern = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*")
        for (match in keyPattern.findAll(s)) {
            val valueStart = match.range.last + 1
            if (valueStart < s.length && s[valueStart] == '"') {
                val decoded = decodeJsonStringAt(s, valueStart)?.first
                if (!decoded.isNullOrBlank()) return decoded
            }
            // Non-string value (nested object/array): keep searching; the
            // inner body key will be found by this same scan.
        }
    }
    if (s.startsWith("[")) {
        val items = mutableListOf<String>()
        var i = 0
        while (i < s.length) {
            if (s[i] == '"') {
                val (decoded, end) = decodeJsonStringAt(s, i) ?: break
                if (decoded.isNotBlank()) items += decoded
                i = end
            } else {
                i++
            }
        }
        if (items.isNotEmpty()) return items.joinToString("\n")
    }
    return null
}

/**
 * Decodes the JSON string literal starting at [start] (which must be `"`).
 * Returns the decoded value and the index just past the closing quote, or
 * null if the literal is malformed/unterminated.
 */
private fun decodeJsonStringAt(s: String, start: Int): Pair<String, Int>? {
    if (start >= s.length || s[start] != '"') return null
    val out = StringBuilder()
    var i = start + 1
    while (i < s.length) {
        when (val c = s[i]) {
            '"' -> return out.toString() to (i + 1)
            '\\' -> {
                if (i + 1 >= s.length) return null
                when (val esc = s[i + 1]) {
                    '"' -> { out.append('"'); i += 2 }
                    '\\' -> { out.append('\\'); i += 2 }
                    '/' -> { out.append('/'); i += 2 }
                    'b' -> { out.append('\b'); i += 2 }
                    'f' -> { out.append('\u000C'); i += 2 }
                    'n' -> { out.append('\n'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    'u' -> {
                        if (i + 5 >= s.length) return null
                        val hex = s.substring(i + 2, i + 6)
                        val code = hex.toIntOrNull(16) ?: return null
                        out.append(code.toChar())
                        i += 6
                    }
                    else -> { out.append(esc); i += 2 }
                }
            }
            else -> { out.append(c); i++ }
        }
    }
    return null
}
