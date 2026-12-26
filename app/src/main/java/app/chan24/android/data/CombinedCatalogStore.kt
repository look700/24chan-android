package app.chan24.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BoardThreadCatalog(
    val id: String,
    val name: String,
    val boardIds: List<String>
)

data class CombinedCatalogState(val catalogs: List<BoardThreadCatalog> = emptyList())

internal object CombinedCatalogReducer {
    fun create(state: CombinedCatalogState, name: String, boardIds: List<String>): CombinedCatalogState? {
        val normalized = normalizeName(name) ?: return null
        val ids = boardIds.filter(BoardLibraryReducer::isValidBoardId).distinct().sorted()
        if (ids.isEmpty() || state.catalogs.any { it.name.equals(normalized, true) }) return null
        return state.copy(catalogs = state.catalogs + BoardThreadCatalog(
            id = java.util.UUID.randomUUID().toString(), name = normalized, boardIds = ids
        ))
    }

    fun rename(state: CombinedCatalogState, id: String, name: String): CombinedCatalogState? {
        val normalized = normalizeName(name) ?: return null
        if (state.catalogs.none { it.id == id } ||
            state.catalogs.any { it.id != id && it.name.equals(normalized, true) }) return null
        return state.copy(catalogs = state.catalogs.map {
            if (it.id == id) it.copy(name = normalized) else it
        })
    }

    fun delete(state: CombinedCatalogState, id: String) =
        state.copy(catalogs = state.catalogs.filterNot { it.id == id })

    fun normalizeName(name: String): String? =
        name.trim().replace(Regex("\\s+"), " ").take(48).takeIf { it.isNotEmpty() }
}

class CombinedCatalogStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("combined-catalogs", Context.MODE_PRIVATE)
    private val lock = Any()
    private val mutableState = MutableStateFlow(read())
    val state = mutableState.asStateFlow()

    fun reload() { synchronized(lock) { mutableState.value = read() } }

    fun create(name: String, boardIds: List<String>): Boolean {
        var changed = false
        update { CombinedCatalogReducer.create(it, name, boardIds)?.also { changed = true } ?: it }
        return changed
    }

    fun rename(id: String, name: String): Boolean {
        var changed = false
        update { CombinedCatalogReducer.rename(it, id, name)?.also { changed = true } ?: it }
        return changed
    }

    fun delete(id: String) = update { CombinedCatalogReducer.delete(it, id) }

    private fun update(transform: (CombinedCatalogState) -> CombinedCatalogState) {
        synchronized(lock) {
            val next = transform(mutableState.value)
            if (next == mutableState.value) return
            mutableState.value = next
            val json = JSONArray().apply {
                next.catalogs.forEach { catalog ->
                    put(JSONObject().put("id", catalog.id).put("name", catalog.name)
                        .put("boards", JSONArray(catalog.boardIds)))
                }
            }
            prefs.edit().putString(KEY, json.toString()).apply()
        }
    }

    private fun read(): CombinedCatalogState {
        val raw = prefs.getString(KEY, null) ?: return CombinedCatalogState()
        return runCatching {
            val json = JSONArray(raw)
            val catalogs: List<BoardThreadCatalog> = buildList {
                for (i in 0 until json.length()) {
                    val item = json.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val name = CombinedCatalogReducer.normalizeName(item.optString("name")) ?: continue
                    val boardsJson = item.optJSONArray("boards") ?: JSONArray()
                    val boards = buildList {
                        for (j in 0 until boardsJson.length()) {
                            val boardId = boardsJson.optString(j)
                            if (BoardLibraryReducer.isValidBoardId(boardId) && boardId !in this) add(boardId)
                        }
                    }
                    if (id.isNotBlank() && boards.isNotEmpty() &&
                        none { existing: BoardThreadCatalog -> existing.name.equals(name, true) }) add(BoardThreadCatalog(id, name, boards))
                }
            }
            CombinedCatalogState(catalogs)
        }.getOrDefault(CombinedCatalogState())
    }

    companion object {
        private const val KEY = "catalogs_v1"
        @Volatile private var instance: CombinedCatalogStore? = null
        fun getInstance(context: Context): CombinedCatalogStore =
            instance ?: synchronized(this) {
                instance ?: CombinedCatalogStore(context.applicationContext).also { instance = it }
            }
    }
}
