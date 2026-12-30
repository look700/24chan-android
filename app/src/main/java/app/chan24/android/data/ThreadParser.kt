package app.chan24.android.data

import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.ThreadPost
import kotlinx.serialization.json.*
import java.math.BigDecimal

/**
 * Converts the two incompatible server payloads into the same reader-domain model.
 * Raw HTML is deliberately retained alongside its plain-text representation.
 */
internal object ThreadParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val tagRegex = Regex("<[^>]+>")
    private val breakRegex = Regex("(?i)<br\\s*/?>|</p\\s*>")
    private val dataNumRegex = Regex("""data-num\s*=\s*["'](\d+)["']""", RegexOption.IGNORE_CASE)
    private val replyRegex = Regex(""">>(\d+)""")
    private val iconRegex = Regex("""(?i)<img[^>]*src\s*=\s*["']([^"']+)["']""")
    private val idMarkerRegex = Regex("ID:", RegexOption.IGNORE_CASE)
    private val numericEntityRegex = Regex("&#([xX]?)([0-9a-fA-F]+);")
    private val inlineSpaceRegex = Regex("[\\t\\r ]+")
    private val lineSpaceRegex = Regex(" *\\n *")
    private val namedEntities = mapOf(
        "&gt;" to ">", "&lt;" to "<", "&quot;" to "\"",
        "&apos;" to "'", "&nbsp;" to " ", "&hellip;" to "…",
        "&mdash;" to "—", "&ndash;" to "–"
    )

    fun parseTwoChan(payload: String): List<ThreadPost> {
        val root = json.parseToJsonElement(payload)
        val items = when (root) {
            is JsonObject -> {
                (root["posts"] as? JsonArray)
                    ?: (root["threads"] as? JsonArray)?.firstNotNullOfOrNull { thread ->
                        (thread as? JsonObject)?.get("posts") as? JsonArray
                    }
            }
            is JsonArray -> root
            else -> null
        } ?: throw IllegalArgumentException("Неизвестный формат ответа 2ch")
        return parseTwoChanItems(items, allowEmpty = false)
    }

    /** Parses only the posts returned by the incremental endpoint; an empty delta is valid. */
    fun parseTwoChanDelta(payload: String): List<ThreadPost> {
        val root = json.parseToJsonElement(payload) as? JsonObject
            ?: throw IllegalArgumentException("Некорректный ответ обновления 2ch")
        require(root["result"]?.jsonPrimitive?.content?.toIntOrNull() == 1) {
            "Инкрементальный API 2ch вернул неуспешный результат"
        }
        val items = root["posts"] as? JsonArray
            ?: throw IllegalArgumentException("В ответе обновления 2ch отсутствуют посты")
        return parseTwoChanItems(items, allowEmpty = true)
    }

    private fun parseTwoChanItems(items: JsonArray, allowEmpty: Boolean): List<ThreadPost> {
        // The incremental API can repeat a boundary post. Keep its newest occurrence,
        // matching the raw JSON cache merger, which applies delta entries last.
        val postsByNumber = linkedMapOf<Int, ThreadPost>()
        items.forEach { element ->
            val item = element as? JsonObject ?: return@forEach
            val number = item.int("num")
            if (number > 0) postsByNumber[number] = parseCommon(item, number, isOp = item.int("op") == 1)
        }
        val posts = postsByNumber.values.sortedBy(ThreadPost::number)
        if (!allowEmpty && posts.isEmpty()) throw IllegalStateException("Сервер 2ch не вернул посты")
        return posts
    }

    fun parseFourChan(payload: String, boardId: String): List<ThreadPost> {
        val board = boardId.removePrefix("4:")
        require(boardId.startsWith("4:") && board.matches(Regex("[a-z0-9]+"))) {
            "Некорректный идентификатор доски 4chan"
        }
        val root = json.parseToJsonElement(payload) as? JsonObject
            ?: throw IllegalArgumentException("Неизвестный формат ответа 4chan")
        val items = root["posts"] as? JsonArray
            ?: throw IllegalArgumentException("В ответе 4chan отсутствует список постов")
        val posts = items.mapIndexedNotNull { index, element ->
            val item = element as? JsonObject ?: return@mapIndexedNotNull null
            val number = item.int("no")
            if (number <= 0) return@mapIndexedNotNull null
            val name = item.string("name") ?: "Anonymous"
            val html = convertFourChanHtml(item.string("com").orEmpty())
            val file = fourChanAttachment(item, board)
            ThreadPost(
                number = number,
                subject = cleanHtml(item.string("sub").orEmpty()),
                name = cleanHtml(name),
                date = item.string("now").orEmpty(),
                timestamp = item.long("time").coerceAtLeast(0),
                plainText = cleanHtml(html),
                html = html,
                isOriginalPost = index == 0,
                references = extractReferences(html, cleanHtml(html)),
                files = listOfNotNull(file),
                trip = item.string("trip").nonBlankOrNull(),
                posterId = item.string("id").nonBlankOrNull(),
                countryCode = item.string("country").nonBlankOrNull(),
                countryName = item.string("country_name").nonBlankOrNull(),
                boardFlagCode = item.string("board_flag").nonBlankOrNull(),
                boardFlagName = item.string("flag_name").nonBlankOrNull(),
                capcode = item.string("capcode").nonBlankOrNull()
            )
        }.distinctBy(ThreadPost::number).sortedBy(ThreadPost::number)
        if (posts.isEmpty()) throw IllegalStateException("Сервер 4chan не вернул посты")
        return posts
    }

    private fun parseCommon(item: JsonObject, number: Int, isOp: Boolean): ThreadPost {
        val rawName = item.string("name").orEmpty()
        val cleanedName = cleanHtml(rawName).trim()
        val idMarker = idMarkerRegex.find(cleanedName)
        val nameBeforeId = idMarker?.let { cleanedName.substring(0, it.range.first).trim() }.orEmpty()
        val generatedId = rawName.contains("id_tag_") ||
            nameBeforeId.equals("Аноним", true) || nameBeforeId.equals("Anonymous", true)
        val embeddedId = if (generatedId && idMarker != null) {
            cleanedName.substring(idMarker.range.last + 1).trim().nonBlankOrNull()
        } else null
        val displayName = if (generatedId && idMarker != null) nameBeforeId else cleanedName
        val html = item.string("comment").orEmpty()
        val plain = cleanHtml(html)
        val icon = item.string("icon").orEmpty().let { iconRegex.find(it)?.groupValues?.get(1) }
        val flagPath = icon?.takeIf { it.contains("/flags/", ignoreCase = true) }
        val countryFromIcon = flagPath?.substringAfterLast('/')?.substringBeforeLast('.')
        return ThreadPost(
            number = number,
            subject = cleanHtml(item.string("subject").orEmpty()),
            name = displayName,
            date = item.string("date").orEmpty(),
            timestamp = item.long("timestamp").coerceAtLeast(0),
            plainText = plain,
            html = html,
            isOriginalPost = isOp,
            references = extractReferences(html, plain),
            files = (item["files"] as? JsonArray).orEmpty().mapNotNull(::twoChanAttachment),
            likes = item.intOrNull("likes"),
            dislikes = item.intOrNull("dislikes"),
            trip = item.string("trip").nonBlankOrNull(),
            posterId = (item.string("poster_id") ?: item.string("id") ?: item.string("user_id") ?: embeddedId).nonBlankOrNull(),
            countryCode = (item.string("country") ?: item.string("flag") ?: countryFromIcon).nonBlankOrNull(),
            countryName = item.string("country_name").nonBlankOrNull(),
            boardFlagCode = item.string("board_flag").nonBlankOrNull(),
            boardFlagName = item.string("flag_name").nonBlankOrNull(),
            capcode = item.string("capcode").nonBlankOrNull(),
            iconPath = icon,
            flagPath = flagPath
        )
    }

    private fun twoChanAttachment(element: JsonElement): MediaAttachment? {
        val item = element as? JsonObject ?: return null
        val path = item.string("path").orEmpty()
        if (path.isBlank()) return null
        val name = (item.string("fullname") ?: item.string("name")).orEmpty()
            .ifBlank { path.substringAfterLast('/') }
        return MediaAttachment(
            path = path,
            thumbnail = item.string("thumbnail").orEmpty(),
            name = name,
            sizeKb = item.int("size").coerceAtLeast(0),
            width = item.int("width").coerceAtLeast(0),
            height = item.int("height").coerceAtLeast(0),
            duration = item.string("duration").orEmpty()
        )
    }

    private fun fourChanAttachment(item: JsonObject, board: String): MediaAttachment? {
        val tim = item.longOrNull("tim") ?: return null
        val ext = item.string("ext") ?: return null
        if (ext.isBlank() || item.int("filedeleted") == 1) return null
        val base = "https://i.4cdn.org/$board/$tim"
        return MediaAttachment(
            path = base + ext,
            thumbnail = base + "s.jpg",
            name = (item.string("filename") ?: tim.toString()) + ext,
            sizeKb = (item.int("fsize") / 1024).coerceAtLeast(0),
            width = item.int("w").coerceAtLeast(0),
            height = item.int("h").coerceAtLeast(0)
        )
    }

    private fun convertFourChanHtml(value: String): String = value
        .replace("<wbr>", "")
        .replace("<span class=\"quote\">", "<span class=\"unkfunc\">")
        .replace("<span class=\"deadlink\">", "<span>")
        .replace("<s>", "<span class=\"spoiler\">")
        .replace("</s>", "</span>")

    private fun extractReferences(html: String, plain: String): List<Int> {
        val result = LinkedHashSet<Int>()
        dataNumRegex.findAll(html).forEach { it.groupValues[1].toIntOrNull()?.let(result::add) }
        replyRegex.findAll(plain).forEach { it.groupValues[1].toIntOrNull()?.let(result::add) }
        return result.toList()
    }

    /** Mirrors the iOS cleanHTML contract: line breaks survive, markup does not. */
    internal fun cleanHtml(value: String): String {
        var text = breakRegex.replace(value, "\n")
        text = tagRegex.replace(text, "")
        text = decodeEntities(text)
        return text.replace(inlineSpaceRegex, " ")
            .replace(lineSpaceRegex, "\n").trim()
    }

    private fun decodeEntities(value: String): String {
        if ('&' !in value) return value
        var output = numericEntityRegex.replace(value) { match ->
            val radix = if (match.groupValues[1].equals("x", true)) 16 else 10
            val codePoint = match.groupValues[2].toIntOrNull(radix)
            if (codePoint != null && Character.isValidCodePoint(codePoint) &&
                codePoint !in 0xD800..0xDFFF) String(Character.toChars(codePoint)) else match.value
        }
        namedEntities.forEach { (entity, replacement) -> output = output.replace(entity, replacement) }
        return output.replace("&amp;", "&")
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
    private fun JsonObject.int(key: String): Int = this[key].intOrNullCompat() ?: 0
    private fun JsonObject.intOrNull(key: String): Int? = this[key].intOrNullCompat()
    private fun JsonObject.long(key: String): Long = this[key].longOrNullCompat() ?: 0L
    private fun JsonObject.longOrNull(key: String): Long? = this[key].longOrNullCompat()
    private fun JsonElement?.intOrNullCompat(): Int? = (this as? JsonPrimitive)?.content?.let {
        it.toIntOrNull() ?: runCatching { BigDecimal(it).toInt() }.getOrNull()
    }
    private fun JsonElement?.longOrNullCompat(): Long? = (this as? JsonPrimitive)?.content?.let {
        it.toLongOrNull() ?: runCatching { BigDecimal(it).toLong() }.getOrNull()
    }
    private fun String?.nonBlankOrNull(): String? = this?.trim()?.takeIf(String::isNotEmpty)
}
