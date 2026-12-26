package app.chan24.android.data

import app.chan24.android.domain.*
import kotlinx.serialization.json.*

internal object BoardParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseTwoChan(payload: String): List<Board> {
        val root = json.parseToJsonElement(payload)
        val items = when (root) {
            is JsonArray -> root
            is JsonObject -> when (val nested = root["boards"]) {
                is JsonArray -> nested
                is JsonObject -> nested.values.filterIsInstance<JsonArray>().flatten()
                else -> root.values.filterIsInstance<JsonArray>().flatten()
            }
            else -> emptyList()
        }
        return items.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item.string("id")?.trim().orEmpty()
            if (id.isEmpty()) return@mapNotNull null
            val category = item.string("category").clean().ifEmpty { "Прочее" }
            Board(id, item.string("name").clean().ifEmpty { "/$id/" }, category,
                item.string("info").clean(), BoardService.TWO_CHAN,
                category.contains("18+", true) || id in NSFW_TWO_CHAN, item["enable_likes"].asBoolean())
        }.distinctBy { it.id }.let { sortForService(it, BoardService.TWO_CHAN) }
    }

    fun parseFourChan(payload: String): List<Board> {
        val root = json.parseToJsonElement(payload) as? JsonObject ?: return emptyList()
        val items = root["boards"] as? JsonArray ?: return emptyList()
        return items.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item.string("board")?.trim().orEmpty()
            if (id.isEmpty()) return@mapNotNull null
            val safe = item["ws_board"].asBoolean(true)
            var category = FOUR_CATEGORIES[id] ?: if (safe) "Разное" else "Разное (18+)"
            if (!safe && !category.contains("18+")) category = "Для взрослых (18+)"
            Board("4:$id", item.string("title").clean().ifEmpty { "/$id/" }, category,
                item.string("meta_description").clean(), BoardService.FOUR_CHAN,
                !safe || category.contains("18+"))
        }.distinctBy { it.id }.let { sortForService(it, BoardService.FOUR_CHAN) }
    }

    internal fun sortForService(boards: List<Board>, service: BoardService): List<Board> = when (service) {
        BoardService.TWO_CHAN -> boards.sortedWith(compareBy(Board::category, Board::id))
        BoardService.FOUR_CHAN -> boards.sortedWith(
            compareBy<Board> {
                FOUR_CATEGORY_ORDER.indexOf(it.category).let { index -> if (index < 0) Int.MAX_VALUE else index }
            }.thenBy(Board::id)
        )
    }

    private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonElement?.asBoolean(default: Boolean = false): Boolean {
        val value = (this as? JsonPrimitive)?.content ?: return default
        return when (value.lowercase()) { "1", "true" -> true; "0", "false" -> false; else -> default }
    }
    private val htmlBreakRegex = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val htmlParagraphEndRegex = Regex("</p>", RegexOption.IGNORE_CASE)
    private val htmlTagRegex = Regex("<[^>]+>")
    private val numericEntityRegex = Regex("&#([xX]?)([0-9a-fA-F]+);")

    private fun String?.clean(): String {
        val withoutMarkup = this.orEmpty()
            .replace(htmlBreakRegex, "\n")
            .replace(htmlParagraphEndRegex, "\n")
            .replace(htmlTagRegex, "")
        val decoded = numericEntityRegex.replace(withoutMarkup) { match ->
            val radix = if (match.groupValues[1].equals("x", ignoreCase = true)) 16 else 10
            val codePoint = match.groupValues[2].toIntOrNull(radix)
            if (codePoint != null && codePoint in 0..0x10FFFF && codePoint !in 0xD800..0xDFFF) {
                String(Character.toChars(codePoint))
            } else match.value
        }
        val named = mapOf(
            "&gt;" to ">", "&lt;" to "<", "&quot;" to "\u0022", "&apos;" to "'",
            "&nbsp;" to " ", "&hellip;" to "…", "&mdash;" to "—", "&ndash;" to "–"
        )
        var result = decoded
        named.forEach { (entity, value) -> result = result.replace(entity, value) }
        return result.replace("&amp;", "&").replace('\u00A0', ' ')
            .replace(Regex("[ \\t\\r\\u000B\\f]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private val NSFW_TWO_CHAN = setOf("b", "gg", "sex", "fag", "nf", "r", "rf", "soc", "media", "o", "man")
    private val FOUR_CATEGORY_ORDER = listOf(
        "Японская культура", "Игры", "Интересы", "Творчество", "Разное", "Разное (18+)", "Для взрослых (18+)"
    )

    private val FOUR_CATEGORIES = mapOf(
        "a" to "Японская культура", "c" to "Японская культура", "w" to "Японская культура", "m" to "Японская культура",
        "cgl" to "Японская культура", "cm" to "Японская культура", "f" to "Японская культура", "n" to "Японская культура",
        "jp" to "Японская культура", "vt" to "Японская культура", "vm" to "Японская культура",
        "v" to "Игры", "vg" to "Игры", "vmg" to "Игры", "vp" to "Игры", "vr" to "Игры", "vrpg" to "Игры", "vst" to "Игры",
        "co" to "Интересы", "g" to "Интересы", "tv" to "Интересы", "k" to "Интересы", "o" to "Интересы",
        "an" to "Интересы", "tg" to "Интересы", "sp" to "Интересы", "xs" to "Интересы", "pw" to "Интересы",
        "sci" to "Интересы", "his" to "Интересы", "int" to "Интересы", "out" to "Интересы", "toy" to "Интересы",
        "i" to "Творчество", "po" to "Творчество", "p" to "Творчество", "ck" to "Творчество", "ic" to "Творчество",
        "wg" to "Творчество", "lit" to "Творчество", "mu" to "Творчество", "fa" to "Творчество", "3" to "Творчество",
        "gd" to "Творчество", "diy" to "Творчество", "wsg" to "Творчество", "qst" to "Творчество",
        "biz" to "Разное", "trv" to "Разное", "fit" to "Разное", "x" to "Разное", "adv" to "Разное",
        "lgbt" to "Разное", "mlp" to "Разное", "news" to "Разное", "wsr" to "Разное", "vip" to "Разное",
        "b" to "Разное (18+)", "r9k" to "Разное (18+)", "pol" to "Разное (18+)", "bant" to "Разное (18+)",
        "soc" to "Разное (18+)", "s4s" to "Разное (18+)",
        "s" to "Для взрослых (18+)", "hc" to "Для взрослых (18+)", "hm" to "Для взрослых (18+)",
        "h" to "Для взрослых (18+)", "e" to "Для взрослых (18+)", "u" to "Для взрослых (18+)",
        "d" to "Для взрослых (18+)", "y" to "Для взрослых (18+)", "t" to "Для взрослых (18+)",
        "hr" to "Для взрослых (18+)", "gif" to "Для взрослых (18+)", "aco" to "Для взрослых (18+)", "r" to "Для взрослых (18+)"
    )
}
