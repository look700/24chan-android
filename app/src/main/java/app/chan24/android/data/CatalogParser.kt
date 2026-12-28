package app.chan24.android.data

import app.chan24.android.domain.CatalogThread
import app.chan24.android.domain.ThreadAttachment
import kotlinx.serialization.json.*

internal object CatalogParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseTwoChan(payload: String): List<CatalogThread> {
        val root = json.parseToJsonElement(payload)
        val items = when (root) {
            is JsonArray -> root
            is JsonObject -> root["threads"] as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return items.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val num = item.int("num")
            if (num <= 0) return@mapNotNull null
            val attachments = (item["files"] as? JsonArray).orEmpty().mapNotNull { file ->
                val f = file as? JsonObject ?: return@mapNotNull null
                val path = f.string("path").orEmpty()
                if (path.isBlank()) return@mapNotNull null
                ThreadAttachment(path, f.string("thumbnail").orEmpty(),
                    f.string("fullname") ?: f.string("name") ?: path.substringAfterLast('/'),
                    f.int("size").coerceAtLeast(0), f.int("width").coerceAtLeast(0),
                    f.int("height").coerceAtLeast(0))
            }
            CatalogThread(num, clean(item.string("subject").orEmpty()),
                clean(item.string("comment").orEmpty()), attachments,
                item.int("posts_count").coerceAtLeast(0),
                item.int("files_count").coerceAtLeast(attachments.size),
                item.int("views").coerceAtLeast(0), item.long("timestamp").coerceAtLeast(0))
        }.distinctBy(CatalogThread::id)
    }

    fun parseFourChan(payload: String, boardId: String, byNumber: Boolean = false): List<CatalogThread> {
        val board = boardId.removePrefix("4:")
        require(boardId.startsWith("4:") && board.matches(Regex("[a-z0-9]+"))) {
            "Некорректный идентификатор доски 4chan"
        }
        val pages = json.parseToJsonElement(payload) as? JsonArray ?: return emptyList()
        val result = pages.flatMap { page ->
            val threads = (page as? JsonObject)?.get("threads") as? JsonArray ?: return@flatMap emptyList()
            threads.mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val num = item.int("no")
                if (num <= 0) return@mapNotNull null
                val attachments = buildList {
                    val tim = item.longOrNull("tim")
                    val ext = item.string("ext")
                    if (tim != null && ext != null && item.int("filedeleted") != 1) {
                        val base = "https://i.4cdn.org/$board/$tim"
                        add(ThreadAttachment(base + ext, base + "s.jpg",
                            (item.string("filename") ?: tim.toString()) + ext,
                            (item.int("fsize") / 1024).coerceAtLeast(0),
                            item.int("w").coerceAtLeast(0), item.int("h").coerceAtLeast(0)))
                    }
                }
                CatalogThread(num, clean(item.string("sub").orEmpty()),
                    clean(item.string("com").orEmpty()), attachments,
                    (item.int("replies") + 1).coerceAtLeast(1),
                    (item.int("images") + attachments.size).coerceAtLeast(attachments.size),
                    0, item.long("time").coerceAtLeast(0))
            }
        }.distinctBy(CatalogThread::id)
        return if (byNumber) result.sortedByDescending(CatalogThread::id) else result
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.let { if (it is JsonNull) null else it.content }
    private fun JsonObject.int(key: String): Int = this[key].intOrNullCompat() ?: 0
    private fun JsonObject.long(key: String): Long = this[key].longOrNullCompat() ?: 0L
    private fun JsonObject.longOrNull(key: String): Long? = this[key].longOrNullCompat()
    private fun JsonElement?.intOrNullCompat(): Int? =
        (this as? JsonPrimitive)?.content?.toIntOrNull()
            ?: (this as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt()
    private fun JsonElement?.longOrNullCompat(): Long? =
        (this as? JsonPrimitive)?.content?.toLongOrNull()
            ?: (this as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()

    private val brRegex = Regex("(?i)<br\\s*/?>")
    private val tagRegex = Regex("<[^>]*>")
    private val numericEntity = Regex("&#([xX]?)([0-9a-fA-F]+);")
    private val inlineSpace = Regex("[\\t\\r ]+")
    private val lineSpace = Regex(" *\\n *")

    private fun clean(value: String): String {
        var text = value.replace(brRegex, "\n").replace(tagRegex, " ")
        if ('&' in text) {
            text = numericEntity.replace(text) { match ->
                val radix = if (match.groupValues[1].equals("x", true)) 16 else 10
                val codePoint = match.groupValues[2].toIntOrNull(radix)
                if (codePoint != null && Character.isValidCodePoint(codePoint) && codePoint !in 0xD800..0xDFFF)
                    String(Character.toChars(codePoint)) else match.value
            }
            text = text.replace("&quot;", "\"").replace("&apos;", "'").replace("&nbsp;", " ")
                .replace("&hellip;", "…").replace("&mdash;", "—").replace("&ndash;", "–")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        }
        return text.replace(inlineSpace, " ").replace(lineSpace, "\n").trim()
    }
}
