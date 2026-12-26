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
    private val classRegex = Regex("""\bclass\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)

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

        fun decode(raw: String): String = entityRegex.replace(raw) { match ->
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
                    digits.toIntOrNull(radix)?.takeIf {
                        it in 0..0x10FFFF && it !in 0xD800..0xDFFF
                    }?.let { String(Character.toChars(it)) } ?: match.value
                }
            }
        }

        // В отличие от HTML-парсера браузера, здесь поддерживается только
        // безопасная текстовая подмножина разметки досок.
        fun appendDecoded(raw: String) {
            val decoded = decode(raw)
            val lines = decoded.split('\n')
            lines.forEachIndexed { index, line ->
                if (index > 0) append('\n')
                val isGreentext = line.startsWith(">") && !line.startsWith(">>")
                if (isGreentext && line.isNotEmpty()) {
                    pushStyle(SpanStyle(color = quoteColor))
                    append(line)
                    pop()
                } else {
                    append(line)
                }
            }
        }

        fun appendLineBreak() {
            if (length > 0 && !toAnnotatedString().text.endsWith("\n")) append('\n')
        }

        tagRegex.findAll(html).forEach { match ->
            if (match.range.first > cursor) appendDecoded(html.substring(cursor, match.range.first))
            val closing = match.groupValues[1] == "/"
            val name = match.groupValues[2].lowercase()
            val attributes = match.groupValues[3]
            val classes = classRegex.find(attributes)?.groupValues?.get(1)
                ?.split(Regex("\\s+"))?.toSet().orEmpty()

            when {
                name == "wbr" -> Unit
                name == "br" || name == "hr" -> appendLineBreak()
                name == "p" || name == "div" -> {
                    if (closing) appendLineBreak()
                }
                closing -> {
                    val index = open.indexOfLast { it.name == name }
                    if (index >= 0) {
                        while (open.size > index) {
                            pop()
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
                            "spoiler" in classes ->
                                if (revealSpoilers) SpanStyle(color = normalColor)
                                else SpanStyle(color = spoilerBackground, background = spoilerBackground)
                            "quote" in classes || "unkfunc" in classes -> SpanStyle(color = quoteColor)
                            "u" in classes -> SpanStyle(textDecoration = TextDecoration.Underline)
                            "s" in classes -> SpanStyle(textDecoration = TextDecoration.LineThrough)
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
