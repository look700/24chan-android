package app.chan24.android.data

import android.content.Context
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Persistent, source-separated cache for the public board directories. */
class BoardCache(context: Context) {
    private val directory = File(context.applicationContext.filesDir, "board-http-cache")
    private val settings = context.applicationContext.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
    private val lock = Any()

    suspend fun read(service: BoardService): List<Board>? = withContext(Dispatchers.IO) {
        if (privacyMode()) return@withContext null
        val target = file(service)
        if (!target.isFile || target.length() !in 2L..MAX_CACHE_BYTES.toLong()) return@withContext null
        val raw = runCatching { target.readText(Charsets.UTF_8) }.getOrNull() ?: return@withContext null
        decode(raw, service)?.takeIf { it.isNotEmpty() }
    }

    suspend fun write(service: BoardService, boards: List<Board>) = withContext(Dispatchers.IO) {
        if (privacyMode() || boards.isEmpty() || boards.any { it.service != service }) return@withContext
        val bytes = encode(boards).toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty() || bytes.size > MAX_CACHE_BYTES) return@withContext
        runCatching {
            synchronized(lock) {
                if (privacyMode()) return@synchronized
                directory.mkdirs()
                val destination = file(service)
                val temporary = File(directory, destination.name + ".tmp")
                try {
                    FileOutputStream(temporary).use { stream ->
                        stream.write(bytes)
                        stream.fd.sync()
                    }
                    if (privacyMode()) return@synchronized
                    Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    if (privacyMode()) destination.delete()
                } finally {
                    temporary.delete()
                }
            }
        }
    }

    private fun privacyMode(): Boolean =
        settings.getBoolean("paranoia", false) || settings.getBoolean("paranoia_cleanup_pending", false)

    private fun file(service: BoardService) =
        File(directory, if (service == BoardService.TWO_CHAN) "2ch.json" else "4chan.json")

    private fun encode(boards: List<Board>) = JSONArray().apply {
        boards.forEach { board ->
            put(JSONObject().apply {
                put("id", board.id)
                put("name", board.name)
                put("category", board.category)
                put("info", board.info)
                put("isNsfw", board.isNsfw)
                put("supportsLikes", board.supportsLikes)
            })
        }
    }.toString()

    private fun decode(raw: String, expected: BoardService): List<Board>? = runCatching {
        val array = JSONArray(raw)
        val boards = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id")
                val name = item.optString("name")
                val category = item.optString("category")
                if (!validId(id, expected) || name.isBlank() || category.isBlank()) continue
                add(Board(
                    id = id,
                    name = name,
                    category = category,
                    info = item.optString("info"),
                    service = expected,
                    isNsfw = item.optBoolean("isNsfw"),
                    supportsLikes = item.optBoolean("supportsLikes")
                ))
            }
        }.distinctBy(Board::id)
        BoardParser.sortForService(boards, expected).takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun validId(id: String, service: BoardService): Boolean = when (service) {
        BoardService.TWO_CHAN -> id.matches(Regex("[a-z0-9_]{1,32}"))
        BoardService.FOUR_CHAN -> id.matches(Regex("4:[a-z0-9_]{1,32}"))
    }

    private companion object { const val MAX_CACHE_BYTES = 2 * 1024 * 1024 }
}
