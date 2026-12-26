package app.chan24.android.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

internal data class CachedThread(val rawPayload: String, val lastModified: String?, val lastFullRefreshAt: Long)

internal class ThreadCache(context: Context) {
    private val directory = File(context.filesDir, "thread-http-cache").apply { mkdirs() }
    private val preferences = context.getSharedPreferences("thread-http-cache-metadata", Context.MODE_PRIVATE)
    private val settings = context.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
    private fun paranoia() = settings.getBoolean("paranoia", false) || settings.getBoolean("paranoia_cleanup_pending", false)
    private fun key(boardId: String, number: Int) = "${boardId}_$number"
    private fun file(boardId: String, number: Int) = File(directory, key(boardId, number) + ".json")

    suspend fun read(boardId: String, number: Int): CachedThread? = withContext(Dispatchers.IO) {
        if (paranoia()) return@withContext null
        val target = file(boardId, number)
        if (!target.isFile || target.length() !in 1L..MAX_CACHE_BYTES.toLong()) return@withContext null
        val raw = runCatching { target.readText(Charsets.UTF_8) }.getOrNull() ?: return@withContext null
        CachedThread(raw, preferences.getString("lm:${key(boardId, number)}", null),
            preferences.getLong("full:${key(boardId, number)}", 0L))
    }

    suspend fun write(boardId: String, number: Int, rawPayload: String, lastModified: String? = null,
                      fullRefreshAt: Long? = null) = withContext(Dispatchers.IO) {
        if (paranoia()) return@withContext
        val bytes = rawPayload.toByteArray(Charsets.UTF_8)
        require(bytes.isNotEmpty() && bytes.size <= MAX_CACHE_BYTES) { "Размер кэша треда недопустим" }
        val destination = file(boardId, number)
        val temporary = File(directory, destination.name + ".tmp")
        try {
            FileOutputStream(temporary).use { stream -> stream.write(bytes); stream.fd.sync() }
            if (paranoia()) { temporary.delete(); return@withContext }
            if (!temporary.renameTo(destination)) {
                destination.delete()
                if (!temporary.renameTo(destination)) throw java.io.IOException("Не удалось атомарно сохранить кэш треда")
            }
            if (paranoia()) {
                destination.delete()
                preferences.edit().remove("lm:${key(boardId, number)}").remove("full:${key(boardId, number)}").apply()
                return@withContext
            }
            preferences.edit().apply {
                if (lastModified != null) putString("lm:${key(boardId, number)}", lastModified)
                else if (boardId.startsWith("4:")) remove("lm:${key(boardId, number)}")
                if (fullRefreshAt != null) putLong("full:${key(boardId, number)}", fullRefreshAt)
            }.apply()
            if (paranoia()) {
                destination.delete()
                preferences.edit().remove("lm:${key(boardId, number)}").remove("full:${key(boardId, number)}").apply()
            }
        } finally { temporary.delete() }
    }

    companion object { private const val MAX_CACHE_BYTES = 4 * 1024 * 1024 }
}
