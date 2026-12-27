package app.chan24.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.Locale

data class ThreadCollectionThread(
    val boardId: String,
    val number: Int,
    val title: String
) {
    val id: String get() = "$boardId/$number"
}

data class ThreadCollection(
    val id: String,
    val name: String,
    val threads: List<ThreadCollectionThread>,
    val createdAtEpochMillis: Long
)

internal object ThreadCollectionReducer {
    fun normalizeName(raw: String): String? =
        raw.trim().take(40).takeIf { it.isNotEmpty() }

    fun create(
        collections: List<ThreadCollection>,
        id: String,
        rawName: String,
        createdAt: Long
    ): List<ThreadCollection>? {
        val name = normalizeName(rawName) ?: return null
        if (collections.any { it.id == id || it.name.equals(name, ignoreCase = true) }) return null
        return collections + ThreadCollection(id, name, emptyList(), createdAt)
    }

    fun rename(collections: List<ThreadCollection>, id: String, rawName: String): List<ThreadCollection>? {
        val name = normalizeName(rawName) ?: return null
        if (collections.any { it.id != id && it.name.equals(name, ignoreCase = true) }) return null
        if (collections.none { it.id == id }) return null
        return collections.map { if (it.id == id) it.copy(name = name) else it }
    }

    fun delete(collections: List<ThreadCollection>, id: String): List<ThreadCollection> =
        collections.filterNot { it.id == id }

    fun addThreads(
        collections: List<ThreadCollection>,
        collectionId: String,
        threads: List<ThreadCollectionThread>
    ): List<ThreadCollection> {
        if (threads.isEmpty()) return collections
        val index = collections.indexOfFirst { it.id == collectionId }
        if (index < 0) return collections
        val current = collections[index]
        val known = current.threads.mapTo(mutableSetOf()) { it.id }
        val additions = threads.filter { thread ->
            ThreadLibraryReducer.isValidThread(thread.boardId, thread.number) && known.add(thread.id)
        }
        if (additions.isEmpty()) return collections
        return collections.toMutableList().also { it[index] = current.copy(threads = current.threads + additions) }
    }

    fun removeThreads(
        collections: List<ThreadCollection>,
        collectionId: String,
        threadIds: Set<String>
    ): List<ThreadCollection> {
        if (threadIds.isEmpty()) return collections
        return collections.map { collection ->
            if (collection.id == collectionId) collection.copy(threads = collection.threads.filterNot { it.id in threadIds })
            else collection
        }
    }

    fun normalizeRestored(collections: List<ThreadCollection>): List<ThreadCollection> {
        val names = mutableSetOf<String>()
        val ids = mutableSetOf<String>()
        return collections.mapNotNull { collection ->
            val name = normalizeName(collection.name) ?: return@mapNotNull null
            if (collection.id.isBlank() || !ids.add(collection.id) || !names.add(name.lowercase(Locale.ROOT))) return@mapNotNull null
            val threads = collection.threads.filter {
                ThreadLibraryReducer.isValidThread(it.boardId, it.number)
            }.distinctBy { it.id }
            collection.copy(name = name, threads = threads)
        }
    }
}

class ThreadCollectionsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("thread-collections", Context.MODE_PRIVATE)
    private val lock = Any()
    private val mutableCollections = MutableStateFlow(readCollections())
    val collections = mutableCollections.asStateFlow()

    fun reload() {
        synchronized(lock) { mutableCollections.value = readCollections() }
    }

    fun create(rawName: String): String? {
        val id = UUID.randomUUID().toString()
        var created = false
        update { current ->
            ThreadCollectionReducer.create(current, id, rawName, System.currentTimeMillis())
                ?.also { created = true } ?: current
        }
        return id.takeIf { created }
    }

    fun rename(id: String, rawName: String): Boolean {
        var renamed = false
        update { current ->
            ThreadCollectionReducer.rename(current, id, rawName)?.also { renamed = true } ?: current
        }
        return renamed
    }

    fun delete(id: String) = update { ThreadCollectionReducer.delete(it, id) }

    fun addThread(collectionId: String, boardId: String, number: Int, title: String) =
        addThreads(collectionId, listOf(ThreadCollectionThread(boardId, number, title)))

    fun addThreads(collectionId: String, threads: List<ThreadCollectionThread>) =
        update { ThreadCollectionReducer.addThreads(it, collectionId, threads) }

    fun addBookmarks(collectionId: String, bookmarks: List<ThreadBookmark>) =
        addThreads(collectionId, bookmarks.map { ThreadCollectionThread(it.boardId, it.number, it.title) })

    fun removeThreads(collectionId: String, threadIds: Set<String>) =
        update { ThreadCollectionReducer.removeThreads(it, collectionId, threadIds) }

    private fun update(transform: (List<ThreadCollection>) -> List<ThreadCollection>) {
        synchronized(lock) {
            val next = ThreadCollectionReducer.normalizeRestored(transform(mutableCollections.value))
            if (next == mutableCollections.value) return
            mutableCollections.value = next
            preferences.edit().putString(KEY_COLLECTIONS, encode(next)).apply()
        }
    }

    private fun readCollections(): List<ThreadCollection> {
        val raw = preferences.getString(KEY_COLLECTIONS, null) ?: return emptyList()
        val decoded = runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = item.optString("name")
                    val threadsJson = item.optJSONArray("threads") ?: JSONArray()
                    val threads = buildList {
                        for (j in 0 until threadsJson.length()) {
                            val thread = threadsJson.optJSONObject(j) ?: continue
                            add(ThreadCollectionThread(
                                thread.optString("board"),
                                thread.optInt("number"),
                                thread.optString("title")
                            ))
                        }
                    }
                    add(ThreadCollection(id, name, threads, item.optLong("createdAt")))
                }
            }
        }.getOrDefault(emptyList())
        return ThreadCollectionReducer.normalizeRestored(decoded)
    }

    private fun encode(values: List<ThreadCollection>) = JSONArray().apply {
        values.forEach { collection ->
            put(JSONObject()
                .put("id", collection.id)
                .put("name", collection.name)
                .put("createdAt", collection.createdAtEpochMillis)
                .put("threads", JSONArray().apply {
                    collection.threads.forEach { thread ->
                        put(JSONObject().put("board", thread.boardId).put("number", thread.number).put("title", thread.title))
                    }
                }))
        }
    }.toString()

    companion object {
        private const val KEY_COLLECTIONS = "collections"
        @Volatile private var instance: ThreadCollectionsStore? = null

        fun getInstance(context: Context): ThreadCollectionsStore =
            instance ?: synchronized(this) {
                instance ?: ThreadCollectionsStore(context).also { instance = it }
            }
    }
}
