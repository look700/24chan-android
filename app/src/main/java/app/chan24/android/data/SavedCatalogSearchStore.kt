package app.chan24.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class SavedCatalogSearch(
    val id: String,
    val query: String,
    val boardId: String,
    val createdAt: Long
) {
    val title: String get() = if (boardId.isBlank()) query else "$query · /$boardId/"
}

internal object SavedCatalogSearchReducer {
    const val MAX_SEARCHES = 50

    fun save(
        current: List<SavedCatalogSearch>,
        query: String,
        boardId: String,
        id: String = UUID.randomUUID().toString(),
        createdAt: Long = System.currentTimeMillis()
    ): List<SavedCatalogSearch> {
        val normalized = query.trim()
        if (normalized.isEmpty()) return current
        return (listOf(SavedCatalogSearch(id, normalized, boardId, createdAt)) +
            current.filterNot {
                it.query.equals(normalized, ignoreCase = true) &&
                    it.boardId.equals(boardId, ignoreCase = true)
            }).take(MAX_SEARCHES)
    }

    fun delete(current: List<SavedCatalogSearch>, id: String): List<SavedCatalogSearch> =
        current.filterNot { it.id == id }
}

class SavedCatalogSearchStore private constructor(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("catalog-saved-searches", Context.MODE_PRIVATE)
    private val key = "items"
    private val mutableState = MutableStateFlow(read())
    val state = mutableState.asStateFlow()

    @Synchronized
    fun reload() { mutableState.value = read() }

    @Synchronized
    fun save(query: String, boardId: String) {
        mutableState.value = SavedCatalogSearchReducer.save(mutableState.value, query, boardId)
        persist()
    }

    @Synchronized
    fun delete(id: String) {
        val next = SavedCatalogSearchReducer.delete(mutableState.value, id)
        if (next == mutableState.value) return
        mutableState.value = next
        persist()
    }

    private fun read(): List<SavedCatalogSearch> = runCatching {
        val array = JSONArray(preferences.getString(key, "[]") ?: "[]")
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id")
                val query = item.optString("query").trim()
                if (id.isBlank() || query.isBlank()) continue
                add(SavedCatalogSearch(
                    id = id,
                    query = query,
                    boardId = item.optString("boardId"),
                    createdAt = item.optLong("createdAt", 0L)
                ))
            }
        }.take(SavedCatalogSearchReducer.MAX_SEARCHES)
    }.getOrDefault(emptyList())

    private fun persist() {
        val array = JSONArray().apply {
            mutableState.value.forEach { item ->
                put(JSONObject()
                    .put("id", item.id)
                    .put("query", item.query)
                    .put("boardId", item.boardId)
                    .put("createdAt", item.createdAt))
            }
        }
        preferences.edit().putString(key, array.toString()).apply()
    }

    companion object {
        @Volatile private var instance: SavedCatalogSearchStore? = null
        fun getInstance(context: Context): SavedCatalogSearchStore =
            instance ?: synchronized(this) {
                instance ?: SavedCatalogSearchStore(context).also { instance = it }
            }
    }
}
