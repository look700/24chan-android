package app.chan24.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.chan24.android.domain.ThreadPost
import java.util.UUID

data class ThreadBookmark(
    val boardId: String,
    val number: Int,
    val title: String,
    val lastActivityEpochMillis: Long? = null,
    val lastPostNumber: Int? = null,
    val unreadCount: Int = 0,
    val lastCheckedEpochMillis: Long? = null
) {
    val id: String get() = "$boardId/$number"
}

data class BookmarkFolder(val id: String, val name: String)

data class ThreadHistoryEntry(
    val boardId: String,
    val number: Int,
    val title: String,
    val visitedAtEpochMillis: Long
) {
    val id: String get() = "$boardId/$number"
}

data class ThreadLibraryState(
    val bookmarks: List<ThreadBookmark> = emptyList(),
    val folders: List<BookmarkFolder> = emptyList(),
    val folderAssignments: Map<String, String> = emptyMap(),
    val history: List<ThreadHistoryEntry> = emptyList(),
    val readProgress: Map<String, Int> = emptyMap(),
    val scrollPositions: Map<String, Int> = emptyMap(),
    val scrollOffsets: Map<String, Int> = emptyMap()
)

internal object ThreadLibraryReducer {
    private const val MAX_HISTORY = 100

    fun toggleBookmark(state: ThreadLibraryState, boardId: String, number: Int, title: String): ThreadLibraryState {
        if (!isValidThread(boardId, number)) return state
        val id = "$boardId/$number"
        val existing = state.bookmarks.indexOfFirst { it.id == id }
        return if (existing >= 0) {
            state.copy(
                bookmarks = state.bookmarks.filterNot { it.id == id },
                folderAssignments = state.folderAssignments - id
            )
        } else {
            state.copy(bookmarks = listOf(ThreadBookmark(boardId, number, title)) + state.bookmarks)
        }
    }

    fun removeBookmarks(state: ThreadLibraryState, ids: Set<String>): ThreadLibraryState {
        if (ids.isEmpty()) return state
        return state.copy(
            bookmarks = state.bookmarks.filterNot { it.id in ids },
            folderAssignments = state.folderAssignments - ids
        )
    }

    fun sortedBookmarks(bookmarks: List<ThreadBookmark>, sortMode: Int): List<ThreadBookmark> = when (sortMode) {
        1 -> bookmarks.sortedWith(
            compareByDescending<ThreadBookmark> { it.unreadCount }
                .thenByDescending { it.lastActivityEpochMillis ?: 0L }
        )
        2 -> bookmarks.sortedByDescending { it.lastActivityEpochMillis ?: 0L }
        else -> bookmarks
    }

    fun addHistory(
        state: ThreadLibraryState,
        boardId: String,
        number: Int,
        title: String,
        visitedAt: Long,
        allowHistory: Boolean = true
    ): ThreadLibraryState {
        if (!allowHistory || !isValidThread(boardId, number)) return state
        val entry = ThreadHistoryEntry(boardId, number, title, visitedAt)
        return state.copy(history = (listOf(entry) + state.history.filterNot { it.id == entry.id }).take(MAX_HISTORY))
    }

    fun removeHistory(state: ThreadLibraryState, ids: Set<String>): ThreadLibraryState =
        state.copy(history = state.history.filterNot { it.id in ids })

    fun clearHistory(state: ThreadLibraryState): ThreadLibraryState = state.copy(history = emptyList())
    fun clearReadProgress(state: ThreadLibraryState): ThreadLibraryState =
        state.copy(readProgress = emptyMap(), scrollPositions = emptyMap(), scrollOffsets = emptyMap())

    fun markVisited(state: ThreadLibraryState, boardId: String, number: Int): ThreadLibraryState {
        if (!isValidThread(boardId, number)) return state
        val key = "$boardId/$number"
        if (key in state.readProgress) return state
        return state.copy(readProgress = state.readProgress + (key to 0))
    }

    fun markRead(state: ThreadLibraryState, boardId: String, number: Int, postNumber: Int): ThreadLibraryState {
        if (!isValidThread(boardId, number) || postNumber <= 0) return state
        val key = "$boardId/$number"
        val previous = state.readProgress[key] ?: 0
        if (postNumber <= previous) return state
        return state.copy(readProgress = state.readProgress + (key to postNumber))
    }

    fun setScrollPosition(state: ThreadLibraryState, boardId: String, number: Int, postNumber: Int, offsetPx: Int = 0): ThreadLibraryState {
        if (!isValidThread(boardId, number) || postNumber <= 0) return state
        val key = "$boardId/$number"
        val safeOffset = offsetPx.coerceAtLeast(0)
        if (state.scrollPositions[key] == postNumber && state.scrollOffsets[key] == safeOffset) return state
        return state.copy(
            scrollPositions = state.scrollPositions + (key to postNumber),
            scrollOffsets = state.scrollOffsets + (key to safeOffset)
        )
    }

    fun updateBookmarkActivity(
        state: ThreadLibraryState,
        boardId: String,
        number: Int,
        posts: List<Pair<Int, Long>>,
        checkedAt: Long
    ): ThreadLibraryState {
        if (posts.isEmpty()) return state
        val index = state.bookmarks.indexOfFirst { it.boardId == boardId && it.number == number }
        if (index < 0) return state
        val latest = posts.maxByOrNull { it.first } ?: return state
        val key = "$boardId/$number"
        val lastRead = state.readProgress[key] ?: 0
        val unread = if (lastRead > 0) posts.count { it.first > lastRead } else 0
        val previous = state.bookmarks[index]
        val updated = previous.copy(
            lastActivityEpochMillis = if (previous.lastPostNumber != latest.first) {
                latest.second.takeIf { it > 0 } ?: checkedAt
            } else previous.lastActivityEpochMillis,
            lastPostNumber = latest.first,
            unreadCount = unread,
            lastCheckedEpochMillis = checkedAt
        )
        if (updated == previous) return state
        return state.copy(bookmarks = state.bookmarks.toMutableList().also { it[index] = updated })
    }

    fun createFolder(state: ThreadLibraryState, id: String, rawName: String): ThreadLibraryState? {
        val name = normalizeFolderName(rawName) ?: return null
        if (state.folders.any { it.name.equals(name, ignoreCase = true) }) return null
        return state.copy(folders = state.folders + BookmarkFolder(id, name))
    }

    fun renameFolder(state: ThreadLibraryState, id: String, rawName: String): ThreadLibraryState? {
        val name = normalizeFolderName(rawName) ?: return null
        if (state.folders.any { it.id != id && it.name.equals(name, ignoreCase = true) }) return null
        if (state.folders.none { it.id == id }) return null
        return state.copy(folders = state.folders.map { if (it.id == id) it.copy(name = name) else it })
    }

    fun deleteFolder(state: ThreadLibraryState, id: String): ThreadLibraryState {
        if (state.folders.none { it.id == id }) return state
        return state.copy(
            folders = state.folders.filterNot { it.id == id },
            folderAssignments = state.folderAssignments.filterValues { it != id }
        )
    }

    fun assignBookmarks(state: ThreadLibraryState, ids: Set<String>, folderId: String?): ThreadLibraryState {
        if (ids.isEmpty()) return state
        val validFolder = folderId?.takeIf { id -> state.folders.any { it.id == id } }
        val bookmarkIds = state.bookmarks.mapTo(mutableSetOf()) { it.id }
        val assignments = state.folderAssignments.toMutableMap()
        ids.filter { it in bookmarkIds }.forEach { id ->
            if (validFolder == null) assignments.remove(id) else assignments[id] = validFolder
        }
        return state.copy(folderAssignments = assignments)
    }

    fun normalizeFolderName(rawName: String): String? =
        rawName.trim().take(40).takeIf { it.isNotEmpty() }

    fun isValidThread(boardId: String, number: Int): Boolean =
        isValidBoardId(boardId) && number > 0

    fun isValidBoardId(value: String): Boolean =
        value.matches(Regex("(?:4:)?[a-z0-9_]{1,32}"))
}

/** Persistent bookmark, folder, history, and reading-progress state. */
class ThreadLibraryStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("thread-library", Context.MODE_PRIVATE)
    private val settings = context.applicationContext.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
    private val navigationSettings = context.applicationContext.getSharedPreferences("app-navigation", Context.MODE_PRIVATE)
    /** Paranoia mode: no history, visit marks, read marks or scroll positions are recorded. */
    private fun paranoia() = settings.getBoolean("paranoia", false) || settings.getBoolean("paranoia_cleanup_pending", false)
    private val lock = Any()
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persistenceRequests = Channel<Unit>(Channel.CONFLATED)
    private var mutationVersion = 0L
    private var reloadGeneration = 0L
    private val pendingLock = Any()
    private val pendingReadProgress = mutableMapOf<String, Int>()
    private val pendingScrollPositions = mutableMapOf<String, Pair<Int, Int>>()
    private val mutableState = MutableStateFlow(readState())
    val state = mutableState.asStateFlow()

    init {
        persistenceScope.launch {
            for (ignored in persistenceRequests) {
                delay(120)
                while (persistenceRequests.tryReceive().isSuccess) delay(120)
                val generation = synchronized(lock) { reloadGeneration }
                // Drain both queues atomically. Taking a snapshot and clearing in
                // separate critical sections can erase a scroll/read update that arrives
                // between them, leaving the newest position unpersisted.
                val pending = synchronized(pendingLock) {
                    (pendingReadProgress.toMap() to pendingScrollPositions.toMap()).also {
                        pendingReadProgress.clear()
                        pendingScrollPositions.clear()
                    }
                }
                if (paranoia()) continue
                val snapshot = synchronized(lock) {
                    if (generation != reloadGeneration) {
                        null
                    } else {
                        var next = mutableState.value
                        pending.first.forEach { (key, postNumber) ->
                            val separator = key.lastIndexOf('/')
                            val boardId = key.takeIf { separator > 0 }?.substring(0, separator) ?: return@forEach
                            val number = key.substringAfterLast('/').toIntOrNull() ?: return@forEach
                            next = ThreadLibraryReducer.markRead(next, boardId, number, postNumber)
                        }
                        pending.second.forEach { (key, position) ->
                            val separator = key.lastIndexOf('/')
                            val boardId = key.takeIf { separator > 0 }?.substring(0, separator) ?: return@forEach
                            val number = key.substringAfterLast('/').toIntOrNull() ?: return@forEach
                            next = ThreadLibraryReducer.setScrollPosition(next, boardId, number, position.first, position.second)
                        }
                        if (next != mutableState.value) {
                            mutableState.value = next
                            mutationVersion++
                        }
                        mutationVersion to mutableState.value
                    }
                }
                snapshot?.let { persist(it.first, it.second) }
            }
        }
    }

    fun reload() {
        synchronized(lock) {
            reloadGeneration++
            mutationVersion++
            mutableState.value = readState()
        }
        synchronized(pendingLock) {
            pendingReadProgress.clear()
            pendingScrollPositions.clear()
        }
    }

    fun toggleBookmark(boardId: String, number: Int, title: String) =
        update { ThreadLibraryReducer.toggleBookmark(it, boardId, number, title) }

    fun removeBookmarks(ids: Set<String>) = update { ThreadLibraryReducer.removeBookmarks(it, ids) }

    fun visitThread(
        boardId: String,
        number: Int,
        title: String,
        allowHistory: Boolean = true,
        allowReadTracking: Boolean = true
    ) {
        if (paranoia()) return
        update { current ->
        var next = ThreadLibraryReducer.addHistory(current, boardId, number, title, System.currentTimeMillis(), allowHistory)
        if (allowReadTracking) next = ThreadLibraryReducer.markVisited(next, boardId, number)
        next
        }
    }

    fun markRead(boardId: String, number: Int, postNumber: Int) {
        if (paranoia() || postNumber <= 0) return
        val key = "$boardId/$number"
        synchronized(pendingLock) {
            pendingReadProgress[key] = maxOf(pendingReadProgress[key] ?: 0, postNumber)
        }
        persistenceRequests.trySend(Unit)
    }

    fun setScrollPosition(boardId: String, number: Int, postNumber: Int, offsetPx: Int = 0) {
        if (paranoia() || !navigationSettings.getBoolean("history_enabled", true) || postNumber <= 0) return
        synchronized(pendingLock) {
            pendingScrollPositions["$boardId/$number"] = postNumber to offsetPx.coerceAtLeast(0)
        }
        persistenceRequests.trySend(Unit)
    }

    suspend fun updateBookmarkActivity(boardId: String, number: Int, posts: List<ThreadPost>) {
        if (paranoia()) return
        val checkedAt = System.currentTimeMillis()
        var changed = false
        while (true) {
            val snapshot = synchronized(lock) { mutationVersion to mutableState.value }
            val next = withContext(Dispatchers.Default) {
                ThreadLibraryReducer.updateBookmarkActivity(
                    snapshot.second,
                    boardId,
                    number,
                    posts.map { post -> post.number to post.timestamp },
                    checkedAt
                )
            }
            val applied = synchronized(lock) {
                if (snapshot.first != mutationVersion) {
                    false
                } else {
                    if (next != mutableState.value) {
                        mutableState.value = next
                        mutationVersion++
                        changed = true
                    }
                    true
                }
            }
            if (applied) break
        }
        if (changed) persistenceRequests.trySend(Unit)
    }

    fun createFolder(rawName: String): String? {
        val id = UUID.randomUUID().toString()
        var created = false
        update { current ->
            ThreadLibraryReducer.createFolder(current, id, rawName)?.also { created = true } ?: current
        }
        return id.takeIf { created }
    }

    fun renameFolder(id: String, name: String): Boolean {
        var changed = false
        update { current ->
            ThreadLibraryReducer.renameFolder(current, id, name)?.also { changed = true } ?: current
        }
        return changed
    }

    fun deleteFolder(id: String) = update { ThreadLibraryReducer.deleteFolder(it, id) }
    fun assignBookmarks(ids: Set<String>, folderId: String?) =
        update { ThreadLibraryReducer.assignBookmarks(it, ids, folderId) }
    fun removeHistory(ids: Set<String>) = update { ThreadLibraryReducer.removeHistory(it, ids) }
    fun clearHistory() = update(ThreadLibraryReducer::clearHistory)
    fun clearReadProgress() = update(ThreadLibraryReducer::clearReadProgress)

    private fun update(transform: (ThreadLibraryState) -> ThreadLibraryState) {
        val changed = synchronized(lock) {
            val current = mutableState.value
            val next = transform(current)
            if (next == current) false else {
                mutableState.value = next
                mutationVersion++
                true
            }
        }
        if (changed) persistenceRequests.trySend(Unit)
    }

    private fun persist(version: Long, snapshot: ThreadLibraryState) {
        if (paranoia()) return
        val editor = preferences.edit()
            .putString(KEY_BOOKMARKS, encodeBookmarks(snapshot.bookmarks))
            .putString(KEY_FOLDERS, encodeFolders(snapshot.folders))
            .putString(KEY_ASSIGNMENTS, JSONObject(snapshot.folderAssignments).toString())
            .putString(KEY_HISTORY, encodeHistory(snapshot.history))
            .putString(KEY_READ, JSONObject(snapshot.readProgress).toString())
            .putString(KEY_SCROLL, JSONObject(snapshot.scrollPositions).toString())
            .putString(KEY_SCROLL_OFFSETS, JSONObject(snapshot.scrollOffsets).toString())
        synchronized(lock) {
            if (version != mutationVersion || paranoia()) return
            editor.apply()
        }
    }

    private fun readState(): ThreadLibraryState {
        val bookmarks = decodeBookmarks(preferences.getString(KEY_BOOKMARKS, null))
        val folders = decodeFolders(preferences.getString(KEY_FOLDERS, null))
        val bookmarkIds = bookmarks.mapTo(mutableSetOf()) { it.id }
        val folderIds = folders.mapTo(mutableSetOf()) { it.id }
        return ThreadLibraryState(
            bookmarks = bookmarks,
            folders = folders,
            folderAssignments = decodeStringMap(preferences.getString(KEY_ASSIGNMENTS, null))
                .filter { it.key in bookmarkIds && it.value in folderIds },
            history = decodeHistory(preferences.getString(KEY_HISTORY, null)),
            readProgress = decodeIntMap(preferences.getString(KEY_READ, null)),
            scrollPositions = decodeIntMap(preferences.getString(KEY_SCROLL, null)),
            scrollOffsets = decodeIntMap(preferences.getString(KEY_SCROLL_OFFSETS, null))
        )
    }

    private fun encodeBookmarks(values: List<ThreadBookmark>) = JSONArray().apply {
        values.forEach { item ->
            put(JSONObject().put("board", item.boardId).put("number", item.number).put("title", item.title)
                .put("activity", item.lastActivityEpochMillis ?: JSONObject.NULL)
                .put("lastPost", item.lastPostNumber ?: JSONObject.NULL).put("unread", item.unreadCount)
                .put("checked", item.lastCheckedEpochMillis ?: JSONObject.NULL))
        }
    }.toString()

    private fun decodeBookmarks(raw: String?): List<ThreadBookmark> = decodeArray(raw) { item ->
        val board = item.optString("board")
        val number = item.optInt("number")
        if (!ThreadLibraryReducer.isValidThread(board, number)) return@decodeArray null
        ThreadBookmark(
            board, number, item.optString("title"),
            item.longOrNull("activity"), item.intOrNull("lastPost"),
            item.optInt("unread").coerceAtLeast(0), item.longOrNull("checked")
        )
    }.distinctBy { it.id }

    private fun encodeFolders(values: List<BookmarkFolder>) = JSONArray().apply {
        values.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) }
    }.toString()

    private fun decodeFolders(raw: String?): List<BookmarkFolder> = decodeArray(raw) { item ->
        val id = item.optString("id")
        val name = ThreadLibraryReducer.normalizeFolderName(item.optString("name"))
        if (id.isBlank() || name == null) null else BookmarkFolder(id, name)
    }.distinctBy { it.id }.distinctBy { it.name.lowercase() }

    private fun encodeHistory(values: List<ThreadHistoryEntry>) = JSONArray().apply {
        values.forEach { put(JSONObject().put("board", it.boardId).put("number", it.number)
            .put("title", it.title).put("visited", it.visitedAtEpochMillis)) }
    }.toString()

    private fun decodeHistory(raw: String?): List<ThreadHistoryEntry> = decodeArray(raw) { item ->
        val board = item.optString("board")
        val number = item.optInt("number")
        if (!ThreadLibraryReducer.isValidThread(board, number)) null
        else ThreadHistoryEntry(board, number, item.optString("title"), item.optLong("visited"))
    }.distinctBy { it.id }.take(100)

    private fun decodeStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = obj.optString(key)
                    if (value.isNotBlank()) put(key, value)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun decodeIntMap(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = obj.optInt(key, -1)
                    if (value >= 0) put(key, value)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private inline fun <T> decodeArray(raw: String?, transform: (JSONObject) -> T?): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    transform(item)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun JSONObject.longOrNull(key: String): Long? =
        if (isNull(key)) null else optLong(key).takeIf { it > 0 }

    private fun JSONObject.intOrNull(key: String): Int? =
        if (isNull(key)) null else optInt(key).takeIf { it > 0 }

    companion object {
        @Volatile private var instance: ThreadLibraryStore? = null

        fun getInstance(context: Context): ThreadLibraryStore = instance ?: synchronized(this) {
            instance ?: ThreadLibraryStore(context.applicationContext).also { instance = it }
        }

        private const val KEY_BOOKMARKS = "bookmarks"
        private const val KEY_FOLDERS = "folders"
        private const val KEY_ASSIGNMENTS = "folder_assignments"
        private const val KEY_HISTORY = "history"
        private const val KEY_READ = "read_progress"
        private const val KEY_SCROLL = "scroll_positions"
        private const val KEY_SCROLL_OFFSETS = "scroll_offsets"
    }
}
