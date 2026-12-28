package app.chan24.android.presentation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

/**
 * Bounded HTML-to-Compose renderer for the markup emitted by 2ch and 4chan.
 * It never interprets arbitrary HTML or loads remote resources.
 */
internal object ThreadMarkupParser {
    private data class OpenTag(val name: String, val spoiler: Boolean = false, val link: Boolean = false)
    private val linkRegex = Regex(""">>(\d+)|https?://[^\s<>"']+""")
    private val hrefRegex = Regex("""\bhref\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val tagRegex = Regex("""<(/?)([a-zA-Z0-9]+)([^>]*)>""")
    private val entityRegex = Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos|nbsp|hellip|mdash|ndash);""", RegexOption.IGNORE_CASE)
    private val classRegex = Regex("""\bclass\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)

    fun parse(
        html: String,
        quoteColor: Color,
        linkColor: Color,
        normalColor: Color,
        spoilerBackground: Color,
        revealSpoilers: Boolean,
        onReplyLink: (Int) -> Unit = {}
    ): AnnotatedString = AnnotatedString.Builder().apply {
        val open = ArrayList<OpenTag>()
        var cursor = 0
        var lastWasLineBreak = false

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

        fun appendLinked(text: String) {
            // Под скрытым спойлером и внутри <a> ссылок не создаём.
            if (text.isEmpty()) return
            if (open.any { (it.spoiler && !revealSpoilers) || it.link }) {
                append(text)
                lastWasLineBreak = text.lastOrNull() == '\n'
                return
            }
            var last = 0
            linkRegex.findAll(text).forEach { m ->
                var end = m.range.last + 1
                val isReply = m.groupValues[1].isNotEmpty()
                if (!isReply) {
                    while (end > m.range.first && text[end - 1] in ".,;:!?)»") end--
                    if (end <= m.range.first) return@forEach
                }
                if (m.range.first > last) append(text.substring(last, m.range.first))
                val label = text.substring(m.range.first, end)
                val number = if (isReply) m.groupValues[1].toIntOrNull() else null
                if (isReply && number == null) {
                    append(label)
                } else if (isReply) {
                    pushLink(LinkAnnotation.Clickable(
                        tag = "reply:$number",
                        styles = TextLinkStyles(SpanStyle(color = linkColor))
                    ) { onReplyLink(number!!) })
                    append(label)
                    pop()
                } else {
                    pushLink(LinkAnnotation.Url(
                        url = label,
                        styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                    ))
                    append(label)
                    pop()
                }
                last = end
            }
            if (last < text.length) append(text.substring(last))
            lastWasLineBreak = text.lastOrNull() == '\n'
        }

        // В отличие от HTML-парсера браузера, здесь поддерживается только
        // безопасная текстовая подмножина разметки досок.
        fun appendDecoded(raw: String) {
            val decoded = decode(raw)
            val lines = decoded.split('\n')
            lines.forEachIndexed { index, line ->
                if (index > 0) {
                    append('\n')
                    lastWasLineBreak = true
                }
                val isGreentext = line.startsWith(">") && !line.startsWith(">>")
                if (isGreentext && line.isNotEmpty()) {
                    pushStyle(SpanStyle(color = quoteColor))
                    appendLinked(line)
                    pop()
                } else {
                    appendLinked(line)
                }
            }
        }

        fun appendLineBreak() {
            if (length > 0 && !lastWasLineBreak) {
                append('\n')
                lastWasLineBreak = true
            }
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
                    val href = if (name == "a") hrefRegex.find(attributes)?.groupValues?.get(1) else null
                    val externalUrl = href?.let { decode(it) }
                        ?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
                    val isSpoiler = name == "span" && "spoiler" in classes
                    if (externalUrl != null) {
                        pushLink(LinkAnnotation.Url(
                            url = externalUrl,
                            styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                        ))
                        open.add(OpenTag(name, link = true))
                        cursor = match.range.last + 1
                        return@forEach
                    }
                    val style: SpanStyle? = when (name) {
                        "pre", "code" -> SpanStyle(fontFamily = FontFamily.Monospace)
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
                        open.add(OpenTag(name, spoiler = isSpoiler))
                    }
                }
            }
            cursor = match.range.last + 1
        }
        if (cursor < html.length) appendDecoded(html.substring(cursor))
    }.toAnnotatedString()
}
