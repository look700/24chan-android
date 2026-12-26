package app.chan24.android.data

import android.content.Context
import app.chan24.android.domain.CatalogThread
import app.chan24.android.domain.ThreadAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Persistent, source-aware cache for board thread catalogs (bump and number order). */
class CatalogCache(context: Context) {
    private val directory = File(context.applicationContext.filesDir, "catalog-data-cache")
    private val settings = context.applicationContext.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
    private val lock = Any()

    suspend fun read(boardId: String, byNumber: Boolean): List<CatalogThread>? = withContext(Dispatchers.IO) {
        if (privacyMode() || !isValidBoardId(boardId)) return@withContext null
        val target = file(boardId, byNumber)
        if (!target.isFile || target.length() !in 2L..MAX_CACHE_BYTES.toLong()) return@withContext null
        val raw = runCatching { target.readText(Charsets.UTF_8) }.getOrNull() ?: return@withContext null
        decode(raw)?.takeIf { it.isNotEmpty() }
    }

    suspend fun write(boardId: String, byNumber: Boolean, threads: List<CatalogThread>) = withContext(Dispatchers.IO) {
        if (privacyMode() || !isValidBoardId(boardId) || threads.isEmpty()) return@withContext
        val bytes = runCatching { encode(threads).toByteArray(Charsets.UTF_8) }.getOrNull() ?: return@withContext
        if (bytes.isEmpty() || bytes.size > MAX_CACHE_BYTES) return@withContext
        runCatching {
            synchronized(lock) {
                if (privacyMode()) return@synchronized
                directory.mkdirs()
                val destination = file(boardId, byNumber)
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

    private fun file(boardId: String, byNumber: Boolean): File {
        val safeId = boardId.replace(':', '_')
        return File(directory, safeId + if (byNumber) "-number.json" else "-bump.json")
    }

    private fun isValidBoardId(boardId: String): Boolean =
        boardId.matches(Regex("(?:4:)?[a-z0-9_]{1,32}"))

    private fun encode(threads: List<CatalogThread>) = JSONArray().apply {
        threads.forEach { thread ->
            put(JSONObject().apply {
                put("id", thread.id)
                put("subject", thread.subject)
                put("comment", thread.comment)
                put("posts", thread.postsCount)
                put("files", thread.filesCount)
                put("views", thread.views)
                put("timestamp", thread.timestamp)
                put("attachments", JSONArray().apply {
                    thread.attachments.forEach { attachment ->
                        put(JSONObject().apply {
                            put("url", attachment.url)
                            put("thumbnail", attachment.thumbnailUrl)
                            put("name", attachment.name)
                            put("sizeKb", attachment.sizeKb)
                            put("width", attachment.width)
                            put("height", attachment.height)
                        })
                    }
                })
            })
        }
    }.toString()

    private fun decode(raw: String): List<CatalogThread>? = runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optInt("id")
                if (id <= 0) continue
                val attachments = item.optJSONArray("attachments") ?: JSONArray()
                val files = buildList {
                    for (fileIndex in 0 until attachments.length()) {
                        val file = attachments.optJSONObject(fileIndex) ?: continue
                        val url = file.optString("url")
                        if (url.isBlank()) continue
                        add(ThreadAttachment(
                            url = url,
                            thumbnailUrl = file.optString("thumbnail"),
                            name = file.optString("name"),
                            sizeKb = file.optInt("sizeKb").coerceAtLeast(0),
                            width = file.optInt("width").coerceAtLeast(0),
                            height = file.optInt("height").coerceAtLeast(0)
                        ))
                    }
                }
                add(CatalogThread(
                    id = id,
                    subject = item.optString("subject"),
                    comment = item.optString("comment"),
                    attachments = files,
                    postsCount = item.optInt("posts").coerceAtLeast(0),
                    filesCount = item.optInt("files").coerceAtLeast(0),
                    views = item.optInt("views").coerceAtLeast(0),
                    timestamp = item.optLong("timestamp").coerceAtLeast(0L)
                ))
            }
        }.distinctBy(CatalogThread::id).takeIf { it.isNotEmpty() }
    }.getOrNull()

    private companion object { const val MAX_CACHE_BYTES = 16 * 1024 * 1024 }
}
