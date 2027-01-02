package com.anisync.android.presentation.reader

import com.anisync.android.extension.normalizeNovelTextToHtml
import com.anisync.android.extension.novelContentHasReadableText
import com.anisync.android.extension.unwrapNovelChapterContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Novel chapter bodies arrive as bare HTML, plain text, JSON-wrapped,
 * JSON-quoted, and HTML-escaped markup depending on engine/source, and
 * downloaded `.html` files hold the same shapes. Every shape with readable
 * text must produce reader blocks; only genuinely empty bodies may not.
 */
class NovelHtmlParserTest {

    private fun texts(html: String, baseUrl: String = "https://example.com/novel/"): List<String> =
        parseNovelHtmlBlocks(html, baseUrl, cleanText = false)
            .filterIsInstance<NovelBlock.TextBlock>()
            .map { it.plainText }

    @Test
    fun `lnreader html fragment paragraphs`() {
        val blocks = texts("<p>First para.</p><p>Second <b>bold</b> para.</p>")
        assertEquals(listOf("First para.", "Second bold para."), blocks)
    }

    @Test
    fun `nested divs blockquote lists headings`() {
        val html = """
            <div class="chapter"><div><h2>Chapter 1</h2>
            <div><p>Alpha.</p><blockquote><p>Quoted.</p></blockquote>
            <ul><li>One</li><li>Two</li></ul>
            <ol><li>First</li><li>Second</li></ol></div></div></div>
        """.trimIndent()
        val blocks = parseNovelHtmlBlocks(html, "", cleanText = false)
        val texts = blocks.filterIsInstance<NovelBlock.TextBlock>()
        assertEquals("Chapter 1", texts[0].plainText)
        assertEquals(2, texts[0].headingLevel)
        assertTrue(texts.any { it.plainText == "Alpha." })
        assertTrue(texts.any { it.plainText == "Quoted." && it.isBlockquote })
        assertTrue(texts.any { it.plainText == "• One" })
        assertTrue(texts.any { it.plainText == "2. Second" })
    }

    @Test
    fun `full document strips nav header footer script ads`() {
        val html = """
            <!DOCTYPE html><html><head><title>Site</title><style>.x{}</style></head>
            <body>
              <header><p>Site header</p></header>
              <nav><a href="/">Home</a></nav>
              <div class="adsbygoogle"><p>Buy stuff now</p></div>
              <main><div id="chr-content">
                <p>${"The hero walked on. ".repeat(20)}</p>
                <p>${"Night fell over the valley. ".repeat(20)}</p>
              </div></main>
              <footer><p>Copyright site</p></footer>
              <script>var x = "tracker";</script>
            </body></html>
        """.trimIndent()
        val joined = texts(html).joinToString(" ")
        assertTrue(joined.contains("The hero walked on."))
        assertTrue(joined.contains("Night fell over the valley."))
        assertFalse(joined.contains("Site header"))
        assertFalse(joined.contains("Buy stuff"))
        assertFalse(joined.contains("Copyright"))
        assertFalse(joined.contains("tracker"))
    }

    @Test
    fun `json object wrapped chapterText`() {
        val html = """{"chapterText":"<p>Wrapped one.</p><p>Wrapped two.</p>"}"""
        assertEquals(listOf("Wrapped one.", "Wrapped two."), texts(html))
    }

    @Test
    fun `json nested data and array of paragraphs`() {
        assertEquals(
            listOf("Nested."),
            texts("""{"data":{"html":"<p>Nested.</p>"}}"""),
        )
        assertEquals(
            listOf("Para A.", "Para B."),
            texts("""["<p>Para A.</p>", "<p>Para B.</p>"]"""),
        )
    }

    @Test
    fun `json quoted string body`() {
        val html = "\"<p>Quoted body.</p>\\n<p>Second.</p>\""
        assertEquals(listOf("Quoted body.", "Second."), texts(html))
    }

    @Test
    fun `html escaped and double escaped markup`() {
        assertEquals(
            listOf("Escaped one.", "Escaped two."),
            texts("&lt;p&gt;Escaped one.&lt;/p&gt;&lt;p&gt;Escaped two.&lt;/p&gt;"),
        )
        assertEquals(
            listOf("Double escaped."),
            texts("&amp;lt;p&amp;gt;Double escaped.&amp;lt;/p&amp;gt;"),
        )
    }

    @Test
    fun `plain text paragraphs and entities`() {
        val blocks = texts("Tom &amp; Jerry went home.\n\nIt was &quot;late&quot; &mdash; very late.")
        assertEquals(2, blocks.size)
        assertTrue(blocks[0].contains("Tom & Jerry"))
        assertTrue(blocks[1].contains("\"late\""))
    }

    @Test
    fun `br separated paragraphs and hr and image`() {
        val html = "<div>${"A long first paragraph of the chapter. ".repeat(3)}<br>" +
            "${"A long second paragraph follows here. ".repeat(3)}<br>" +
            "${"A long third paragraph ends it all. ".repeat(3)}</div>" +
            "<hr><p><img src=\"/img/cover.jpg\" alt=\"Cover\"></p>"
        val blocks = parseNovelHtmlBlocks(html, "https://example.com/novel/ch1", cleanText = false)
        val textBlocks = blocks.filterIsInstance<NovelBlock.TextBlock>()
        assertEquals(3, textBlocks.size)
        assertTrue(blocks.any { it is NovelBlock.DividerBlock })
        val image = blocks.filterIsInstance<NovelBlock.ImageBlock>().single()
        assertEquals("https://example.com/img/cover.jpg", image.src)
        assertEquals("Cover", image.alt)
    }

    @Test
    fun `links kept and prev next nav dropped`() {
        val html = "<p><a href=\"/ch0\">Previous Chapter</a> | " +
            "<a href=\"/ch2\">Next Chapter</a></p>" +
            "<p>Story text with a <a href=\"https://example.com/wiki\">wiki link</a>.</p>"
        val blocks = parseNovelHtmlBlocks(html, "https://example.com/novel/", cleanText = false)
            .filterIsInstance<NovelBlock.TextBlock>()
        assertEquals(1, blocks.size)
        assertEquals("wiki link" to "https://example.com/wiki", blocks[0].links.single())
    }

    @Test
    fun `content only in header still readable via fallback`() {
        val html = "<header><p>${"Only here. ".repeat(30)}</p></header>"
        assertTrue(texts(html).joinToString(" ").contains("Only here."))
    }

    @Test
    fun `empty and script only bodies yield no blocks`() {
        assertTrue(texts("").isEmpty())
        assertTrue(texts("<script>only()</script><style>.a{}</style>").isEmpty())
        assertFalse(novelContentHasReadableText("<p> &nbsp; </p>"))
        assertTrue(novelContentHasReadableText("<p>Real text</p>"))
        assertTrue(novelContentHasReadableText("&lt;p&gt;Escaped&lt;/p&gt;"))
    }

    @Test
    fun `unwrap leaves ordinary prose alone`() {
        val prose = "He said \"hello\" and counted {1, 2, 3} &lt;3 times."
        assertEquals(prose, unwrapNovelChapterContent(prose))
        assertEquals(
            "<p>Hi</p>",
            unwrapNovelChapterContent("""{"chapterText":"<p>Hi</p>"}"""),
        )
    }

    @Test
    fun `tsundoku normalize does not double escape`() {
        val escaped = normalizeNovelTextToHtml("&lt;p&gt;Tsundoku para.&lt;/p&gt;")
        assertEquals(listOf("Tsundoku para."), texts(escaped))

        val inlineOnly = normalizeNovelTextToHtml("Some <b>bold</b> text")
        assertEquals(listOf("Some bold text"), texts(inlineOnly))

        val plain = normalizeNovelTextToHtml("Para one.\n\nPara two <notatag")
        assertEquals(listOf("Para one.", "Para two <notatag"), texts(plain))
    }

    @Test
    fun `raw fallback strips tags to lines`() {
        val blocks = novelRawTextBlocks(
            "<div><p>Line one.</p><p>Line two &amp; more.</p></div>",
            cleanText = false,
        ).filterIsInstance<NovelBlock.TextBlock>().map { it.plainText }
        assertEquals(listOf("Line one.", "Line two & more."), blocks)
    }
}
