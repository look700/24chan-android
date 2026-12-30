package app.chan24.android.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal data class CachedThread(val rawPayload: String, val lastModified: String?, val lastFullRefreshAt: Long)

internal class ThreadCache(context: Context) {
    private val directory = File(context.filesDir, "thread-http-cache").apply { mkdirs() }
    private val preferences = SecurePrefs.open(context, "thread-http-cache-metadata")
    private val settings = SecurePrefs.open(context, "app-settings")
    private val maintenanceLock = Any()
    private var writesSincePrune = 0
    private fun paranoia() = settings.getBoolean("paranoia", false) || settings.getBoolean("paranoia_cleanup_pending", false)
    private fun key(boardId: String, number: Int) = "${boardId}_$number"
    private fun file(boardId: String, number: Int) = File(directory, key(boardId, number) + ".json")

    suspend fun read(boardId: String, number: Int): CachedThread? = withContext(Dispatchers.IO) {
        if (paranoia()) return@withContext null
        val target = file(boardId, number)
        if (!target.isFile) return@withContext null
        if (!isValidThreadCacheLength(target.length())) {
            invalidateBlocking(boardId, number)
            return@withContext null
        }
        val raw = try {
            target.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            invalidateBlocking(boardId, number)
            return@withContext null
        }
        target.setLastModified(System.currentTimeMillis())
        CachedThread(raw, preferences.getString("lm:${key(boardId, number)}", null),
            preferences.getLong("full:${key(boardId, number)}", 0L))
    }

    suspend fun invalidate(boardId: String, number: Int) = withContext(Dispatchers.IO) {
        invalidateBlocking(boardId, number)
    }

    private fun invalidateBlocking(boardId: String, number: Int) {
        val target = file(boardId, number)
        target.delete()
        File(directory, target.name + ".tmp").delete()
        preferences.edit()
            .remove("lm:${key(boardId, number)}")
            .remove("full:${key(boardId, number)}")
            .apply()
    }

    suspend fun write(boardId: String, number: Int, rawPayload: String, lastModified: String? = null,
                      fullRefreshAt: Long? = null) = withContext(Dispatchers.IO) {
        if (paranoia()) return@withContext
        val bytes = rawPayload.toByteArray(Charsets.UTF_8)
        // Never leave an older snapshot behind when a newer server response cannot be cached.
        // Otherwise cachedThread() could later present stale posts as the latest available copy.
        if (bytes.isEmpty() || bytes.size > MAX_CACHE_BYTES) {
            file(boardId, number).delete()
            preferences.edit()
                .remove("lm:${key(boardId, number)}")
                .remove("full:${key(boardId, number)}")
                .apply()
            return@withContext
        }
        val destination = file(boardId, number)
        val temporary = File(directory, destination.name + ".tmp")
        try {
            FileOutputStream(temporary).use { stream -> stream.write(bytes); stream.fd.sync() }
            if (paranoia()) { temporary.delete(); return@withContext }
            if (!temporary.renameTo(destination)) {
                destination.delete()
                if (!temporary.renameTo(destination)) throw IOException("Не удалось атомарно сохранить кэш треда")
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
                return@withContext
            }
            synchronized(maintenanceLock) {
                writesSincePrune++
                if (writesSincePrune >= 4) {
                    writesSincePrune = 0
                    pruneCache()
                }
            }
        } catch (error: IOException) {
            // Cache failures must never turn a successfully loaded thread into a reader error.
            AppLog.add("Кэш тредов", error.javaClass.simpleName)
        } finally { temporary.delete() }
    }

    private fun pruneCache() {
        val files = directory.listFiles()?.filter { it.isFile && it.extension == "json" } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_TOTAL_CACHE_BYTES) return
        files.sortedBy { it.lastModified() }.forEach { cachedFile ->
            if (total <= MAX_TOTAL_CACHE_BYTES) return
            val size = cachedFile.length()
            if (cachedFile.delete()) {
                total -= size
                val rawKey = cachedFile.nameWithoutExtension
                val separator = rawKey.lastIndexOf('_')
                val boardId = rawKey.takeIf { separator > 0 }?.substring(0, separator)
                val number = rawKey.substringAfterLast('_').toIntOrNull()
                if (boardId != null && number != null) {
                    preferences.edit().remove("lm:${key(boardId, number)}")
                        .remove("full:${key(boardId, number)}").apply()
                }
            }
        }
    }

    companion object {
        private const val MAX_CACHE_BYTES = 16 * 1024 * 1024
        private const val MAX_TOTAL_CACHE_BYTES = 128L * 1024 * 1024
    }
}

internal fun isValidThreadCacheLength(length: Long): Boolean =
    length in 1L..(16L * 1024L * 1024L)
