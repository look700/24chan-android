package app.chan24.android.presentation

internal sealed interface TranslationPiece {
    data class Text(val index: Int, val leadingWhitespace: String, val source: String, val trailingWhitespace: String) : TranslationPiece
    data class Fixed(val value: String) : TranslationPiece
    data class Markup(val value: String) : TranslationPiece
    data class Link(val href: String, val label: String) : TranslationPiece
    data object LineBreak : TranslationPiece
}
internal data class TranslationText(val id: String, val value: String)

/** Splits board HTML into translatable text and protected structural pieces. */
internal object ThreadTranslationPlan {
    private const val DEFAULT_BATCH_SIZE = 40
    private val anchorRegex = Regex("""(?is)<a\b([^>]*)>(.*?)</a\s*>""")
    private val hrefRegex = Regex("""(?is)\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
    private val tokenRegex = Regex("""(?s)<[^>]+>|[^<]+""")
    private val protectedRegex = Regex("""https?://[^\s<>"']+|>>\d+""", RegexOption.IGNORE_CASE)
    private val blockTags = setOf("p", "div", "li", "blockquote", "pre", "h1", "h2", "h3", "h4", "h5", "h6")
    private val formattingTags = setOf("b", "strong", "i", "em", "u", "s", "strike", "del", "blockquote", "pre", "code", "span")
    private val allowedSpanClasses = setOf("spoiler", "quote", "unkfunc", "u", "s")

    fun pieces(html: String): List<TranslationPiece> {
        val result = mutableListOf<TranslationPiece>()
        fun addFixed(value: String) { if (value.isNotEmpty()) result += TranslationPiece.Fixed(value) }
        fun addTextChunk(chunk: String) {
            if (chunk.isEmpty()) return
            val leading = chunk.takeWhile(Char::isWhitespace)
            val trailing = chunk.takeLastWhile(Char::isWhitespace)
            val end = chunk.length - trailing.length
            val core = if (end >= leading.length) chunk.substring(leading.length, end) else ""
            if (core.isEmpty() || core.none(Char::isLetter)) addFixed(chunk)
            else result += TranslationPiece.Text(result.size, leading, core, trailing)
        }
        fun addPlainText(raw: String) {
            val decoded = decodeEntities(raw)
            var cursor = 0
            protectedRegex.findAll(decoded).forEach { match ->
                if (match.range.first > cursor) addTextChunk(decoded.substring(cursor, match.range.first))
                var protectedEnd = match.range.last + 1
                if (match.value.startsWith("http", ignoreCase = true)) {
                    while (protectedEnd > match.range.first && decoded[protectedEnd - 1] in ".,;:!?)]}»") protectedEnd--
                }
                if (protectedEnd > match.range.first) addFixed(decoded.substring(match.range.first, protectedEnd))
                if (protectedEnd <= match.range.last) addTextChunk(decoded.substring(protectedEnd, match.range.last + 1))
                cursor = match.range.last + 1
            }
            if (cursor < decoded.length) addTextChunk(decoded.substring(cursor))
        }
        fun addFragment(fragment: String) {
            val safe = fragment
                .replace(Regex("""(?is)<script\b[^>]*>.*?</script\s*>"""), "")
                .replace(Regex("""(?is)<style\b[^>]*>.*?</style\s*>"""), "")
            tokenRegex.findAll(safe).forEach { tokenMatch ->
                val token = tokenMatch.value
                if (!token.startsWith("<")) {
                    token.split('\n').forEachIndexed { index, line ->
                        if (index > 0) result += TranslationPiece.LineBreak
                        addPlainText(line)
                    }
                    return@forEach
                }
                val tag = Regex("""(?is)^<\s*(/?)\s*([a-z0-9]+)\b([^>]*)>""").find(token) ?: return@forEach
                val closing = tag.groupValues[1] == "/"
                val name = tag.groupValues[2].lowercase()
                val attributes = tag.groupValues[3]
                when {
                    name == "br" || name == "hr" -> result += TranslationPiece.LineBreak
                    closing && name in blockTags -> {
                        if (name in formattingTags) result += TranslationPiece.Markup("</$name>")
                        result += TranslationPiece.LineBreak
                    }
                    name == "script" || name == "style" -> Unit
                    name in formattingTags -> {
                        if (name == "span") {
                            val rawClasses = Regex("""(?is)\bclass\s*=\s*(?:"([^"]*)"|'([^']*)')""")
                                .find(attributes)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
                            val classes = rawClasses.orEmpty().split(Regex("""\s+"""))
                                .filter { it in allowedSpanClasses }.distinct()
                            val safeTag = if (closing) "</span>" else if (classes.isEmpty()) "<span>"
                                else "<span class=\"" + classes.joinToString(" ") + "\">"
                            result += TranslationPiece.Markup(safeTag)
                        } else result += TranslationPiece.Markup(if (closing) "</$name>" else "<$name>")
                    }
                    else -> Unit
                }
            }
        }

        var cursor = 0
        anchorRegex.findAll(html).forEach { match ->
            if (match.range.first > cursor) addFragment(html.substring(cursor, match.range.first))
            val attributes = match.groupValues[1]
            val rawLabel = match.groupValues[2]
            val label = decodeEntities(Regex("""<[^>]+>""").replace(rawLabel, ""))
            val hrefMatch = hrefRegex.find(attributes)
            val href = hrefMatch?.let { it.groupValues.drop(1).firstOrNull(String::isNotEmpty).orEmpty() }
                .orEmpty().let(::decodeEntities)
            if (label.startsWith(">>") || href.isBlank() || href.startsWith("#")) addFixed(label)
            else result += TranslationPiece.Link(href, label)
            cursor = match.range.last + 1
        }
        if (cursor < html.length) addFragment(html.substring(cursor))

        val normalized = ArrayList<TranslationPiece>(result.size)
        result.forEach { piece ->
            if (piece == TranslationPiece.LineBreak && normalized.lastOrNull() == TranslationPiece.LineBreak) return@forEach
            normalized += piece
        }
        return normalized.mapIndexed { index, piece ->
            if (piece is TranslationPiece.Text) piece.copy(index = index) else piece
        }
    }

    fun requests(postNumber: Int, pieces: List<TranslationPiece>): List<TranslationText> =
        pieces.mapNotNull { piece ->
            (piece as? TranslationPiece.Text)?.let { TranslationText(id = postNumber.toString() + "#" + it.index, value = it.source) }
        }

    fun batches(requests: List<TranslationText>, batchSize: Int = DEFAULT_BATCH_SIZE): List<List<TranslationText>> {
        require(batchSize > 0) { "batchSize must be positive" }
        return requests.chunked(batchSize)
    }

    fun assemble(postNumber: Int, pieces: List<TranslationPiece>, translated: Map<String, String>): String =
        buildString {
            pieces.forEach { piece ->
                when (piece) {
                    is TranslationPiece.Text -> {
                        val value = translated[postNumber.toString() + "#" + piece.index] ?: piece.source
                        append(escapeHtml(piece.leadingWhitespace)); append(escapeHtml(value)); append(escapeHtml(piece.trailingWhitespace))
                    }
                    is TranslationPiece.Fixed -> append(escapeHtml(piece.value))
                    is TranslationPiece.Markup -> append(piece.value)
                    is TranslationPiece.Link -> {
                        append("<a href=\""); append(escapeAttribute(piece.href)); append("\">")
                        append(escapeHtml(piece.label)); append("</a>")
                    }
                    TranslationPiece.LineBreak -> append("<br>")
                }
            }
        }

    private fun decodeEntities(value: String): String = Regex(
        """&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos|nbsp|hellip|mdash|ndash);""", RegexOption.IGNORE_CASE
    ).replace(value) { match ->
        when (val entity = match.groupValues[1].lowercase()) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
            "nbsp" -> "\u00a0"; "hellip" -> "…"; "mdash" -> "—"; "ndash" -> "–"
            else -> {
                val radix = if (entity.startsWith("#x")) 16 else 10
                val digits = entity.removePrefix("#x").removePrefix("#")
                digits.toIntOrNull(radix)?.takeIf { it in 0..0x10ffff && it !in 0xd800..0xdfff }
                    ?.let { String(Character.toChars(it)) } ?: match.value
            }
        }
    }
    private fun escapeHtml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun escapeAttribute(value: String) = escapeHtml(value).replace("\"", "&quot;").replace("'", "&#39;")
}
