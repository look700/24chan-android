package app.chan24.android.presentation

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadMarkupParserTest {
    @Test fun rendersBasicMarkupEntitiesAndLineBreaks() {
        val result = ThreadMarkupParser.parse(
            "<p><b>Bold</b> &amp; <span class=\"quote\">quote</span><br>next</p>",
            quoteColor = Color.Green,
            linkColor = Color.Blue,
            normalColor = Color.Black,
            spoilerBackground = Color.Gray,
            revealSpoilers = false
        )
        assertEquals("Bold & quote\nnext\n", result.text)
        assertTrue(result.spanStyles.any { it.item.fontWeight != null })
    }

    @Test fun repeatedParagraphsKeepSingleLineBreaks() {
        val html = buildString {
            repeat(500) { index -> append("<p>post ").append(index).append("</p>") }
        }
        val result = parse(html)
        assertEquals((0 until 500).joinToString("\n") { "post $it" } + "\n", result.text)
    }

    @Test fun keepsSpoilersHiddenUntilRevealed() {
        val hidden = ThreadMarkupParser.parse(
            "<span class=\"spoiler\">secret</span>",
            Color.Green, Color.Blue, Color.Black, Color.Gray, false
        )
        val shown = ThreadMarkupParser.parse(
            "<span class=\"spoiler\">secret</span>",
            Color.Green, Color.Blue, Color.Black, Color.Gray, true
        )
        assertEquals("secret", hidden.text)
        assertEquals("secret", shown.text)
        assertTrue(hidden.spanStyles.first().item.background == Color.Gray)
        assertTrue(shown.spanStyles.first().item.color == Color.Black)
    }

    private fun parse(html: String, reveal: Boolean = false, onReply: (Int) -> Unit = {}) = ThreadMarkupParser.parse(
        html, Color.Green, Color.Blue, Color.Black, Color.Gray, reveal, onReply
    )

    @Test fun makesReplyLinksAndPlainUrlsClickable() {
        val result = parse("<a href=\"#p5\" class=\"quotelink\">&gt;&gt;123</a> see https://example.org/x, ok")
        val links = result.getLinkAnnotations(0, result.length)
        assertEquals(2, links.size)
        assertTrue(links.any { it.item is androidx.compose.ui.text.LinkAnnotation.Clickable })
        val url = links.map { it.item }.filterIsInstance<androidx.compose.ui.text.LinkAnnotation.Url>().single()
        assertEquals("https://example.org/x", url.url)
    }

    @Test fun decodesEntitiesInExternalHref() {
        val result = parse("""<a href="https://example.org/?a=1&amp;b=2">link</a>""")
        val url = result.getLinkAnnotations(0, result.length).map { it.item }
            .filterIsInstance<androidx.compose.ui.text.LinkAnnotation.Url>().single()
        assertEquals("https://example.org/?a=1&b=2", url.url)
    }

    @Test fun replyLinkInvokesCallback() {
        var clicked = 0
        val result = parse(">>77", onReply = { clicked = it })
        val link = result.getLinkAnnotations(0, result.length).single().item as androidx.compose.ui.text.LinkAnnotation.Clickable
        link.linkInteractionListener?.onClick(link)
        assertEquals(77, clicked)
    }

    @Test fun doesNotLinkInsideHiddenSpoiler() {
        val hidden = parse("<span class=\"spoiler\">>>5 https://a.b</span>")
        assertTrue(hidden.getLinkAnnotations(0, hidden.length).isEmpty())
        val shown = parse("<span class=\"spoiler\">>>5 https://a.b</span>", reveal = true)
        assertEquals(2, shown.getLinkAnnotations(0, shown.length).size)
    }
}
