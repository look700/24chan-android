package app.chan24.android.data

import android.content.Context
import android.content.SharedPreferences
import app.chan24.android.domain.ThreadPost
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class MyPostEntry(val boardId: String, val number: Int, val threadNumber: Int) {
    val id: String get() = boardId + "/" + number
}
data class MyPostReplyEntry(val boardId: String, val threadNumber: Int, val replyNumber: Int, val targetPostNumber: Int, val timestamp: Long) {
    val id: String get() = boardId + "/" + threadNumber + "/" + replyNumber + "/" + targetPostNumber
}
data class MyPostsState(val entries: List<MyPostEntry> = emptyList(), val replies: List<MyPostReplyEntry> = emptyList())

internal object MyPostsReducer {
    fun add(state: MyPostsState, boardId: String, number: Int, threadNumber: Int): MyPostsState {
        if (boardId.isBlank() || number <= 0) return state
        val entry = MyPostEntry(boardId, number, threadNumber.takeIf { it > 0 } ?: number)
        var entries = listOf(entry) + state.entries.filterNot { it.id == entry.id }
        if (entries.size > 3_000) entries = entries.take(2_000)
        return state.copy(entries = entries)
    }
    fun recordReplies(state: MyPostsState, boardId: String, threadNumber: Int, posts: List<ThreadPost>): MyPostsState {
        if (boardId.isBlank() || threadNumber <= 0) return state
        val loaded = posts.mapTo(HashSet()) { it.number }
        val entries = state.entries.map { if (it.boardId == boardId && it.number in loaded) it.copy(threadNumber = threadNumber) else it }
        val owned = entries.asSequence().filter { it.boardId == boardId && it.threadNumber == threadNumber }.map { it.number }.toSet()
        if (owned.isEmpty()) return state.copy(entries = entries)
        val known = state.replies.mapTo(HashSet()) { it.id }
        val additions = posts.flatMap { post ->
            post.references.asSequence().distinct().filter { it in owned }.map {
                MyPostReplyEntry(boardId, threadNumber, post.number, it, post.timestamp)
            }.toList()
        }.filter { known.add(it.id) }
        return state.copy(entries = entries, replies = (state.replies + additions).sortedByDescending { it.timestamp }.take(5_000))
    }
    fun remove(state: MyPostsState, entry: MyPostEntry) = state.copy(
        entries = state.entries.filterNot { it.id == entry.id },
        replies = state.replies.filterNot { it.boardId == entry.boardId && it.targetPostNumber == entry.number }
    )
    fun removeReply(state: MyPostsState, entry: MyPostReplyEntry) = state.copy(replies = state.replies.filterNot { it.id == entry.id })
    fun clearReplies(state: MyPostsState) = state.copy(replies = emptyList())
    fun clear(state: MyPostsState) = MyPostsState()
}

class MyPostsStore private constructor(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("my-posts", Context.MODE_PRIVATE)
    private val settings = context.applicationContext.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
    private val lock = Any()
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persistenceRequests = Channel<Unit>(Channel.CONFLATED)
    private var mutationVersion = 0L
    private var storedState = readState()
    private val mutableState = MutableStateFlow(visible(storedState))
    val state = mutableState.asStateFlow()
    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "paranoia") synchronized(lock) { mutableState.value = visible(storedState) }
    }
    init {
        settings.registerOnSharedPreferenceChangeListener(settingsListener)
        persistenceScope.launch {
            for (ignored in persistenceRequests) {
                delay(120)
                while (persistenceRequests.tryReceive().isSuccess) delay(120)
                val snapshot = synchronized(lock) { mutationVersion to storedState }
                persist(snapshot.first, snapshot.second)
            }
        }
    }
    fun add(boardId: String, number: Int, threadNumber: Int) {
        if (!isParanoia()) mutate { MyPostsReducer.add(it, boardId, number, threadNumber) }
    }
    suspend fun recordReplies(boardId: String, threadNumber: Int, posts: List<ThreadPost>) {
        if (isParanoia()) return
        var changed = false
        while (true) {
            val snapshot = synchronized(lock) { mutationVersion to storedState }
            val next = withContext(Dispatchers.Default) {
                MyPostsReducer.recordReplies(snapshot.second, boardId, threadNumber, posts)
            }
            val applied = synchronized(lock) {
                if (snapshot.first != mutationVersion) {
                    false
                } else if (isParanoia()) {
                    true
                } else {
                    if (next != storedState) {
                        storedState = next
                        mutationVersion++
                        mutableState.value = visible(storedState)
                        changed = true
                    }
                    true
                }
            }
            if (applied) break
        }
        if (changed) persistenceRequests.trySend(Unit)
    }
    fun contains(boardId: String, number: Int): Boolean =
        !isParanoia() && state.value.entries.any { it.boardId == boardId && it.number == number }
    fun remove(entry: MyPostEntry) = mutate { MyPostsReducer.remove(it, entry) }
    fun removeReply(entry: MyPostReplyEntry) = mutate { MyPostsReducer.removeReply(it, entry) }
    fun clearReplies() = mutate(MyPostsReducer::clearReplies)
    fun clear() = mutate(MyPostsReducer::clear)
    fun reload() {
        synchronized(lock) {
            mutationVersion++
            storedState = readState()
            mutableState.value = visible(storedState)
        }
    }
    private fun mutate(transform: (MyPostsState) -> MyPostsState) {
        val changed = synchronized(lock) {
            val next = transform(storedState)
            if (next == storedState) false else {
                storedState = next
                mutationVersion++
                true
            }.also { mutableState.value = visible(storedState) }
        }
        if (changed) persistenceRequests.trySend(Unit)
    }
    private fun isParanoia() = settings.getBoolean("paranoia", false)
    private fun visible(value: MyPostsState) = if (isParanoia()) MyPostsState() else value
    private fun readState(): MyPostsState {
        val entries = runCatching {
            val array = JSONArray(preferences.getString(KEY_ENTRIES, "[]"))
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val board = o.optString("board"); val number = o.optInt("number"); val thread = o.optInt("thread")
                if (board.isBlank() || number <= 0) null else MyPostEntry(board, number, thread.takeIf { it > 0 } ?: number)
            }.distinctBy { it.id }.take(3_000)
        }.getOrDefault(emptyList())
        val replies = runCatching {
            val array = JSONArray(preferences.getString(KEY_REPLIES, "[]"))
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val board = o.optString("board"); val thread = o.optInt("thread")
                val reply = o.optInt("reply"); val target = o.optInt("target")
                if (board.isBlank() || thread <= 0 || reply <= 0 || target <= 0) null
                else MyPostReplyEntry(board, thread, reply, target, o.optLong("timestamp"))
            }.distinctBy { it.id }.sortedByDescending { it.timestamp }.take(5_000)
        }.getOrDefault(emptyList())
        return MyPostsState(entries, replies)
    }
    private fun persist(version: Long, value: MyPostsState) {
        val entries = JSONArray().apply {
            value.entries.forEach { put(JSONObject().put("board", it.boardId).put("number", it.number).put("thread", it.threadNumber)) }
        }
        val replies = JSONArray().apply {
            value.replies.forEach {
                put(JSONObject().put("board", it.boardId).put("thread", it.threadNumber).put("reply", it.replyNumber)
                    .put("target", it.targetPostNumber).put("timestamp", it.timestamp))
            }
        }
        val editor = preferences.edit().putString(KEY_ENTRIES, entries.toString()).putString(KEY_REPLIES, replies.toString())
        synchronized(lock) {
            if (version != mutationVersion) return
            editor.apply()
        }
    }
    companion object {
        @Volatile private var instance: MyPostsStore? = null
        fun getInstance(context: Context): MyPostsStore = instance ?: synchronized(this) {
            instance ?: MyPostsStore(context.applicationContext).also { instance = it }
        }
        private const val KEY_ENTRIES = "my_posts_entries_v1"
        private const val KEY_REPLIES = "my_posts_replies_v1"
    }
}
