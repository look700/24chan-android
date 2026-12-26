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
}
