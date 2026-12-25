package app.chan24.android.presentation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

/**
 * Bounded HTML-to-Compose renderer for the markup emitted by 2ch and 4chan.
 * It never interprets arbitrary HTML or loads remote resources.
 */
internal object ThreadMarkupParser {
    private data class OpenTag(val name: String)
    private val tagRegex = Regex("""<(/?)([a-zA-Z0-9]+)([^>]*)>""")
    private val entityRegex = Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos|nbsp|hellip|mdash|ndash);""", RegexOption.IGNORE_CASE)

    fun parse(
        html: String,
        quoteColor: Color,
        linkColor: Color,
        normalColor: Color,
        spoilerBackground: Color,
        revealSpoilers: Boolean
    ): AnnotatedString = AnnotatedString.Builder().apply {
        val open = ArrayList<OpenTag>()
        var cursor = 0

        fun appendDecoded(raw: String) {
            append(entityRegex.replace(raw) { match ->
                when (val entity = match.groupValues[1].lowercase()) {
                    "amp" -> "&"
                    "lt" -> "<"
                    "gt" -> ">"
                    "quot" -> "\""
                    "apos" -> "'"
                    "nbsp" -> " "
                    "hellip" -> "…"
                    "mdash" -> "—"
                    "ndash" -> "–"
                    else -> {
                        val radix = if (entity.startsWith("#x")) 16 else 10
                        val digits = entity.removePrefix("#x").removePrefix("#")
                        digits.toIntOrNull(radix)?.takeIf { it in 0..0x10FFFF && it !in 0xD800..0xDFFF }
                            ?.let { String(Character.toChars(it)) } ?: match.value
                    }
                }
            })
        }

        tagRegex.findAll(html).forEach { match ->
            if (match.range.first > cursor) appendDecoded(html.substring(cursor, match.range.first))
            val closing = match.groupValues[1] == "/"
            val name = match.groupValues[2].lowercase()
            val attributes = match.groupValues[3]
            when {
                name == "br" || name == "hr" -> append("\n")
                name == "p" || name == "div" -> {
                    if (closing && length > 0 && !toAnnotatedString().text.endsWith("\n")) append("\n")
                }
                closing -> {
                    val index = open.indexOfLast { it.name == name }
                    if (index >= 0) {
                        while (open.size > index) {
                            popStyle()
                            open.removeAt(open.lastIndex)
                        }
                    }
                }
                else -> {
                    val style: SpanStyle? = when (name) {
                        "b", "strong" -> SpanStyle(fontWeight = FontWeight.Bold)
                        "i", "em" -> SpanStyle(fontStyle = FontStyle.Italic)
                        "u" -> SpanStyle(textDecoration = TextDecoration.Underline)
                        "s", "strike", "del" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                        "a" -> SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                        "blockquote" -> SpanStyle(color = quoteColor)
                        "span" -> when {
                            attributes.contains("spoiler", ignoreCase = true) ->
                                if (revealSpoilers) SpanStyle(color = normalColor)
                                else SpanStyle(color = spoilerBackground, background = spoilerBackground)
                            attributes.contains("quote", ignoreCase = true) ||
                                attributes.contains("unkfunc", ignoreCase = true) -> SpanStyle(color = quoteColor)
                            else -> null
                        }
                        else -> null
                    }
                    if (style != null) {
                        pushStyle(style)
                        open.add(OpenTag(name))
                    }
                }
            }
            cursor = match.range.last + 1
        }
        if (cursor < html.length) appendDecoded(html.substring(cursor))
    }.toAnnotatedString()
}
