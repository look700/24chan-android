package app.chan24.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import app.chan24.android.domain.BoardService

data class BoardLibraryState(
    val favorites: List<String> = emptyList(),
    val pinned: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
    val hideNsfw: Boolean = false,
    val hideFavorites: Boolean = false,
    val showPinned: Boolean = true,
    val showRecent: Boolean = true,
    val favoriteGroupNames: List<String> = emptyList(),
    val favoriteBoardGroups: Map<String, String> = emptyMap(),
    val showFavoritesBoards: Boolean = true,
    val showFavoritesCatalog: Boolean = true,
    val showFavoriteGroups: Boolean = true
)

internal object BoardLibraryReducer {
    private const val MAX_RECENT = 12

    fun toggleFavorite(state: BoardLibraryState, boardId: String): BoardLibraryState {
        if (!isValidBoardId(boardId)) return state
        val updated = state.favorites.toMutableList()
        val removing = updated.remove(boardId)
        if (!removing) updated.add(boardId)
        return state.copy(
            favorites = updated.distinct(),
            favoriteBoardGroups = if (removing) state.favoriteBoardGroups - boardId else state.favoriteBoardGroups
        )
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

    fun movePinned(state: BoardLibraryState, boardId: String, targetBoardId: String, service: BoardService): BoardLibraryState {
        val prefix = if (service == BoardService.FOUR_CHAN) "4:" else null
        fun belongs(id: String) = if (prefix == null) !id.startsWith("4:") else id.startsWith(prefix)
        val visibleKeys = state.pinned.filter(::belongs)
        val fromIndex = visibleKeys.indexOf(boardId)
        val toIndex = visibleKeys.indexOf(targetBoardId)
        if (fromIndex < 0 || toIndex < 0 || fromIndex == toIndex) return state
        val reordered = visibleKeys.toMutableList()
        val moving = reordered.removeAt(fromIndex)
        reordered.add(toIndex, moving)
        val iterator = reordered.iterator()
        val updated = state.pinned.map { key -> if (belongs(key)) iterator.next() else key }
        return state.copy(pinned = updated)
    }

    fun clearRecent(state: BoardLibraryState): BoardLibraryState = state.copy(recent = emptyList())

    fun movePinned(state: BoardLibraryState, fromIndex: Int, toIndex: Int): BoardLibraryState {
        if (fromIndex !in state.pinned.indices || toIndex !in state.pinned.indices || fromIndex == toIndex) return state
        val updated = state.pinned.toMutableList()
        val item = updated.removeAt(fromIndex)
        updated.add(toIndex, item)
        return state.copy(pinned = updated)
    }


    fun setFavoriteSectionVisible(state: BoardLibraryState, section: String, visible: Boolean): BoardLibraryState {
        val current = when (section) {
            "boards" -> state.showFavoritesBoards
            "catalog" -> state.showFavoritesCatalog
            "groups" -> state.showFavoriteGroups
            else -> return state
        }
        if (current == visible) return state
        val visibleCount = listOf(state.showFavoritesBoards, state.showFavoritesCatalog, state.showFavoriteGroups).count { it }
        if (!visible && visibleCount <= 1) return state
        return when (section) {
            "boards" -> state.copy(showFavoritesBoards = visible)
            "catalog" -> state.copy(showFavoritesCatalog = visible)
            else -> state.copy(showFavoriteGroups = visible)
        }
    }

    fun createFavoriteGroup(state: BoardLibraryState, rawName: String): BoardLibraryState? {
        val name = normalizeGroupName(rawName) ?: return null
        if (state.favoriteGroupNames.any { it.equals(name, ignoreCase = true) }) return null
        return state.copy(favoriteGroupNames = state.favoriteGroupNames + name)
    }

    fun renameFavoriteGroup(state: BoardLibraryState, oldName: String, rawName: String): BoardLibraryState? {
        val name = normalizeGroupName(rawName) ?: return null
        if (state.favoriteGroupNames.none { it == oldName }) return null
        if (state.favoriteGroupNames.any { it != oldName && it.equals(name, ignoreCase = true) }) return null
        return state.copy(
            favoriteGroupNames = state.favoriteGroupNames.map { if (it == oldName) name else it },
            favoriteBoardGroups = state.favoriteBoardGroups.mapValues { (_, group) -> if (group == oldName) name else group }
        )
    }

    fun deleteFavoriteGroup(state: BoardLibraryState, name: String): BoardLibraryState =
        state.copy(
            favoriteGroupNames = state.favoriteGroupNames.filterNot { it == name },
            favoriteBoardGroups = state.favoriteBoardGroups.filterValues { it != name }
        )

    fun assignFavoriteBoard(state: BoardLibraryState, boardId: String, groupName: String?): BoardLibraryState {
        if (!isValidBoardId(boardId) || boardId !in state.favorites) return state
        val assignments = state.favoriteBoardGroups.toMutableMap()
        val validGroup = groupName?.takeIf { it in state.favoriteGroupNames }
        if (validGroup == null) assignments.remove(boardId) else assignments[boardId] = validGroup
        return state.copy(favoriteBoardGroups = assignments)
    }

    fun normalizeGroupName(rawName: String): String? =
        rawName.trim().take(40).takeIf { it.isNotEmpty() }

    fun validatedFavoriteGroupAssignments(
        assignments: Map<String, String>,
        favoriteBoardIds: Collection<String>,
        groupNames: List<String>
    ): Map<String, String> {
        val canonicalNames = groupNames.associateBy { it.lowercase() }
        return buildMap {
            assignments.forEach { (boardId, rawGroupName) ->
                if (!isValidBoardId(boardId) || boardId !in favoriteBoardIds) return@forEach
                val normalized = normalizeGroupName(rawGroupName) ?: return@forEach
                val canonical = canonicalNames[normalized.lowercase()] ?: return@forEach
                put(boardId, canonical)
            }
        }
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

    fun reload() { synchronized(lock) { mutableState.value = readState() } }

    fun toggleFavorite(boardId: String) = update { BoardLibraryReducer.toggleFavorite(it, boardId) }
    fun togglePinned(boardId: String) = update { BoardLibraryReducer.togglePinned(it, boardId) }
    fun visit(boardId: String, allowHistory: Boolean = true) =
        update { BoardLibraryReducer.visit(it, boardId, allowHistory) }
    fun clearRecent() = update(BoardLibraryReducer::clearRecent)
    fun movePinned(boardId: String, targetBoardId: String) = update { BoardLibraryReducer.movePinned(it, boardId, targetBoardId, if (boardId.startsWith("4:")) BoardService.FOUR_CHAN else BoardService.TWO_CHAN) }
    fun movePinned(fromIndex: Int, toIndex: Int) =
        update { BoardLibraryReducer.movePinned(it, fromIndex, toIndex) }
    fun setHideNsfw(hidden: Boolean) = update { it.copy(hideNsfw = hidden) }
    fun setHideFavorites(hidden: Boolean) = update { it.copy(hideFavorites = hidden) }
    fun setShowPinned(show: Boolean) = update { it.copy(showPinned = show) }
    fun setShowRecent(show: Boolean) = update { it.copy(showRecent = show) }
    fun createFavoriteGroup(name: String): Boolean {
        var created = false
        update { current -> BoardLibraryReducer.createFavoriteGroup(current, name)?.also { created = true } ?: current }
        return created
    }
    fun renameFavoriteGroup(oldName: String, newName: String): Boolean {
        var renamed = false
        update { current -> BoardLibraryReducer.renameFavoriteGroup(current, oldName, newName)?.also { renamed = true } ?: current }
        return renamed
    }
    fun deleteFavoriteGroup(name: String) = update { BoardLibraryReducer.deleteFavoriteGroup(it, name) }
    fun assignFavoriteBoard(boardId: String, groupName: String?) = update { BoardLibraryReducer.assignFavoriteBoard(it, boardId, groupName) }
    fun setFavoriteSectionVisible(section: String, visible: Boolean) =
        update { BoardLibraryReducer.setFavoriteSectionVisible(it, section, visible) }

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
                .putString(KEY_FAVORITE_GROUPS, JSONArray(next.favoriteGroupNames).toString())
                .putString(KEY_FAVORITE_GROUP_ASSIGNMENTS, JSONObject(next.favoriteBoardGroups).toString())
                .putBoolean(KEY_SHOW_FAVORITES_BOARDS, next.showFavoritesBoards)
                .putBoolean(KEY_SHOW_FAVORITES_CATALOG, next.showFavoritesCatalog)
                .putBoolean(KEY_SHOW_FAVORITE_GROUPS, next.showFavoriteGroups)
                .apply()
        }
    }

    private fun readState(): BoardLibraryState {
        val favorites = decode(preferences.getString(KEY_FAVORITES, null))
        val groupNames = decodeGroupNames(preferences.getString(KEY_FAVORITE_GROUPS, null))
        val assignments = BoardLibraryReducer.validatedFavoriteGroupAssignments(
            decodeGroupAssignments(preferences.getString(KEY_FAVORITE_GROUP_ASSIGNMENTS, null)),
            favorites,
            groupNames
        )
        val showBoards = preferences.getBoolean(KEY_SHOW_FAVORITES_BOARDS, true)
        val showCatalog = preferences.getBoolean(KEY_SHOW_FAVORITES_CATALOG, true)
        val showGroups = preferences.getBoolean(KEY_SHOW_FAVORITE_GROUPS, true)
        val state = BoardLibraryState(
            favorites = favorites,
            pinned = decode(preferences.getString(KEY_PINNED, null)),
            recent = decode(preferences.getString(KEY_RECENT, null)).take(12),
            hideNsfw = preferences.getBoolean(KEY_HIDE_NSFW, false),
            hideFavorites = preferences.getBoolean(KEY_HIDE_FAVORITES, false),
            showPinned = preferences.getBoolean(KEY_SHOW_PINNED, true),
            showRecent = preferences.getBoolean(KEY_SHOW_RECENT, true),
            favoriteGroupNames = groupNames,
            favoriteBoardGroups = assignments,
            showFavoritesBoards = showBoards,
            showFavoritesCatalog = showCatalog,
            showFavoriteGroups = showGroups
        )
        return if (!showBoards && !showCatalog && !showGroups) state.copy(showFavoritesBoards = true) else state
    }

    private fun encode(values: List<String>): String = JSONArray().apply {
        values.distinct().filter(BoardLibraryReducer::isValidBoardId).forEach(::put)
    }.toString()

    private fun decodeGroupNames(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val json = JSONArray(raw)
            buildList {
                for (index in 0 until json.length()) {
                    val name = BoardLibraryReducer.normalizeGroupName(json.optString(index)) ?: continue
                    if (this.none { existing: String -> existing.equals(name, ignoreCase = true) }) add(name)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun decodeGroupAssignments(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val boardId = keys.next()
                    val group = BoardLibraryReducer.normalizeGroupName(json.optString(boardId)) ?: continue
                    if (BoardLibraryReducer.isValidBoardId(boardId)) put(boardId, group)
                }
            }
        }.getOrDefault(emptyMap())
    }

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
        const val KEY_FAVORITE_GROUPS = "favorite_groups"
        const val KEY_FAVORITE_GROUP_ASSIGNMENTS = "favorite_group_assignments"
        const val KEY_SHOW_FAVORITES_BOARDS = "show_favorites_boards"
        const val KEY_SHOW_FAVORITES_CATALOG = "show_favorites_catalog"
        const val KEY_SHOW_FAVORITE_GROUPS = "show_favorite_groups"
    }
}
