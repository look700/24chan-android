package app.chan24.android.presentation

import org.junit.Assert.*
import org.junit.Test

class ThreadTranslationPlanTest {
    @Test fun protectsUrlsAndPostReferences() {
        val pieces = ThreadTranslationPlan.pieces("Read https://example.org/path?q=1, then reply &gt;&gt;123 please")
        val requests = ThreadTranslationPlan.requests(42, pieces)
        val fixed = pieces.filterIsInstance<TranslationPiece.Fixed>().joinToString("") { it.value }
        assertTrue(fixed.contains("https://example.org/path?q=1"))
        assertTrue(fixed.contains(">>123"))
        assertFalse(requests.any { it.value.contains("https://") || it.value.contains(">>123") })
        assertTrue(requests.any { it.value.contains("please") })
    }

    @Test fun preservesInlineFormatting() {
        val pieces = ThreadTranslationPlan.pieces("<b>Hello</b> <i>world</i>")
        val requests = ThreadTranslationPlan.requests(3, pieces)
        assertEquals(listOf("Hello", "world"), requests.map { it.value })
        assertEquals("<b>Привет</b> <i>мир</i>", ThreadTranslationPlan.assemble(
            3, pieces, mapOf("3#1" to "Привет", "3#5" to "мир")
        ))
    }

    @Test fun preservesAnchorHrefAndDoesNotTranslateLinkLabel() {
        val pieces = ThreadTranslationPlan.pieces("Visit <a class='quotelink' href='/g/thread/123#p45'><b>this thread</b></a> now")
        val link = pieces.filterIsInstance<TranslationPiece.Link>().single()
        assertEquals("/g/thread/123#p45", link.href)
        assertEquals("this thread", link.label)
        val result = ThreadTranslationPlan.assemble(7, pieces, mapOf("7#0" to "Посети", "7#2" to "сейчас"))
        assertTrue(result.contains("<a href=\"/g/thread/123#p45\">this thread</a>"))
        assertTrue(result.contains("Посети")); assertTrue(result.contains("сейчас"))
    }

    @Test fun preservesLineBreaksAndBlockBoundaries() {
        val pieces = ThreadTranslationPlan.pieces("first<br>second</p>third")
        assertEquals("first<br>second<br>third", ThreadTranslationPlan.assemble(1, pieces, emptyMap()))
    }

    @Test fun preservesUnicodeWhitespace() {
        val text = ThreadTranslationPlan.pieces("\u00a0 hello \u00a0").filterIsInstance<TranslationPiece.Text>().single()
        assertEquals("\u00a0 ", text.leadingWhitespace)
        assertEquals("hello", text.source)
        assertEquals(" \u00a0", text.trailingWhitespace)
    }

    @Test fun sanitizesSpanAttributesAndKeepsSpoilerQuoteClasses() {
        val pieces = ThreadTranslationPlan.pieces(
            "<span class='unkfunc extra' onclick='evil()'>Quoted</span> and <span class=\"spoiler\" style=\"color:red\">secret</span>"
        )
        val result = ThreadTranslationPlan.assemble(8, pieces, mapOf("8#1" to "Цитата", "8#5" to "секрет"))
        assertTrue(result.contains("<span class=\"unkfunc\">Цитата</span>"))
        assertTrue(result.contains("<span class=\"spoiler\">секрет</span>"))
        assertFalse(result.contains("onclick")); assertFalse(result.contains("style="))
    }

    @Test fun closesBlockFormattingBeforeAddingParagraphBreak() {
        val pieces = ThreadTranslationPlan.pieces("<blockquote>quoted</blockquote> after <pre>code</pre>")
        val html = ThreadTranslationPlan.assemble(9, pieces, emptyMap())
        assertTrue(html.contains("<blockquote>quoted</blockquote><br>"))
        assertTrue(html.contains("<pre>code</pre><br>"))
    }

    @Test fun removesScriptAndStylePayloads() {
        val pieces = ThreadTranslationPlan.pieces("Visible<script>window.secret = 'bad';</script><style>.x { color:red }</style> text")
        val requested = ThreadTranslationPlan.requests(5, pieces).joinToString(" ") { it.value }
        assertTrue(requested.contains("Visible")); assertTrue(requested.contains("text"))
        assertFalse(requested.contains("window.secret")); assertFalse(requested.contains("color:red"))
    }

    @Test fun chunksRequestsIntoStableBatchesOfForty() {
        val requests = (0 until 95).map { TranslationText("$it", "text $it") }
        val batches = ThreadTranslationPlan.batches(requests)
        assertEquals(listOf(40, 40, 15), batches.map { it.size })
        assertEquals(requests, batches.flatten())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidBatchSize() { ThreadTranslationPlan.batches(emptyList(), 0) }
}
