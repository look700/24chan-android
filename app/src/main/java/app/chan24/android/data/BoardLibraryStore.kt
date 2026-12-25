package app.chan24.android.data

import android.content.Context
import org.json.JSONArray
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BoardLibraryState(
    val favorites: List<String> = emptyList(),
    val pinned: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
    val hideNsfw: Boolean = false,
    val hideFavorites: Boolean = false,
    val showPinned: Boolean = true,
    val showRecent: Boolean = true
)

internal object BoardLibraryReducer {
    private const val MAX_RECENT = 12

    fun toggleFavorite(state: BoardLibraryState, boardId: String): BoardLibraryState {
        if (!isValidBoardId(boardId)) return state
        val updated = state.favorites.toMutableList()
        if (!updated.remove(boardId)) updated.add(boardId)
        return state.copy(favorites = updated.distinct())
    }

    fun togglePinned(state: BoardLibraryState, boardId: String): BoardLibraryState {
        if (!isValidBoardId(boardId)) return state
        val updated = state.pinned.toMutableList()
        if (!updated.remove(boardId)) updated.add(boardId)
        return state.copy(pinned = updated.distinct())
    }

    fun visit(state: BoardLibraryState, boardId: String, allowHistory: Boolean = true): BoardLibraryState {
        if (!allowHistory || !isValidBoardId(boardId)) return state
        return state.copy(recent = (listOf(boardId) + state.recent.filterNot { it == boardId })
            .take(MAX_RECENT))
    }

    fun clearRecent(state: BoardLibraryState): BoardLibraryState = state.copy(recent = emptyList())

    fun movePinned(state: BoardLibraryState, fromIndex: Int, toIndex: Int): BoardLibraryState {
        if (fromIndex !in state.pinned.indices || toIndex !in state.pinned.indices || fromIndex == toIndex) return state
        val updated = state.pinned.toMutableList()
        val item = updated.removeAt(fromIndex)
        updated.add(toIndex, item)
        return state.copy(pinned = updated)
    }

    fun isValidBoardId(value: String): Boolean =
        value.matches(Regex("(?:4:)?[a-z0-9_]{1,32}"))
}

/**
 * Small persistent user library for board favorites, pins, and recents.
 * 4chan IDs are already namespaced by the domain layer, so 2ch and 4chan
 * boards with the same short name cannot collide.
 */
class BoardLibraryStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("board-library", Context.MODE_PRIVATE)
    private val lock = Any()
    private val mutableState = MutableStateFlow(readState())
    val state = mutableState.asStateFlow()

    fun toggleFavorite(boardId: String) = update { BoardLibraryReducer.toggleFavorite(it, boardId) }
    fun togglePinned(boardId: String) = update { BoardLibraryReducer.togglePinned(it, boardId) }
    fun visit(boardId: String, allowHistory: Boolean = true) =
        update { BoardLibraryReducer.visit(it, boardId, allowHistory) }
    fun clearRecent() = update(BoardLibraryReducer::clearRecent)
    fun movePinned(fromIndex: Int, toIndex: Int) =
        update { BoardLibraryReducer.movePinned(it, fromIndex, toIndex) }
    fun setHideNsfw(hidden: Boolean) = update { it.copy(hideNsfw = hidden) }
    fun setHideFavorites(hidden: Boolean) = update { it.copy(hideFavorites = hidden) }
    fun setShowPinned(show: Boolean) = update { it.copy(showPinned = show) }
    fun setShowRecent(show: Boolean) = update { it.copy(showRecent = show) }

    private fun update(transform: (BoardLibraryState) -> BoardLibraryState) {
        synchronized(lock) {
            val next = transform(mutableState.value)
            if (next == mutableState.value) return
            mutableState.value = next
            preferences.edit()
                .putString(KEY_FAVORITES, encode(next.favorites))
                .putString(KEY_PINNED, encode(next.pinned))
                .putString(KEY_RECENT, encode(next.recent))
                .putBoolean(KEY_HIDE_NSFW, next.hideNsfw)
                .putBoolean(KEY_HIDE_FAVORITES, next.hideFavorites)
                .putBoolean(KEY_SHOW_PINNED, next.showPinned)
                .putBoolean(KEY_SHOW_RECENT, next.showRecent)
                .apply()
        }
    }

    private fun readState(): BoardLibraryState = BoardLibraryState(
        favorites = decode(preferences.getString(KEY_FAVORITES, null)),
        pinned = decode(preferences.getString(KEY_PINNED, null)),
        recent = decode(preferences.getString(KEY_RECENT, null)).take(12),
        hideNsfw = preferences.getBoolean(KEY_HIDE_NSFW, false),
        hideFavorites = preferences.getBoolean(KEY_HIDE_FAVORITES, false),
        showPinned = preferences.getBoolean(KEY_SHOW_PINNED, true),
        showRecent = preferences.getBoolean(KEY_SHOW_RECENT, true)
    )

    private fun encode(values: List<String>): String = JSONArray().apply {
        values.distinct().filter(BoardLibraryReducer::isValidBoardId).forEach(::put)
    }.toString()

    private fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val json = JSONArray(raw)
            buildList {
                for (index in 0 until json.length()) {
                    val value = json.optString(index)
                    if (BoardLibraryReducer.isValidBoardId(value) && value !in this) add(value)
                }
            }
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val KEY_FAVORITES = "favorites"
        const val KEY_PINNED = "pinned"
        const val KEY_RECENT = "recent"
        const val KEY_HIDE_NSFW = "hide_nsfw"
        const val KEY_HIDE_FAVORITES = "hide_favorites"
        const val KEY_SHOW_PINNED = "show_pinned"
        const val KEY_SHOW_RECENT = "show_recent"
    }
}
