package app.chan24.android.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.chan24.android.domain.ThreadPost
import app.chan24.android.domain.ThreadRepository
import app.chan24.android.data.OfflineArchiveStore
import app.chan24.android.data.MyPostsStore
import app.chan24.android.data.MyPostsState
import app.chan24.android.data.HttpStatusException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Reuses unchanged post instances from the currently displayed snapshot.
 *
 * The incoming snapshot remains authoritative for ordering and removals.
 * Only structurally identical posts are reused, so edited posts always use
 * the latest server version.
 */
internal object ThreadPostSnapshotMerger {
    fun reuseUnchanged(previous: List<ThreadPost>, incoming: List<ThreadPost>): List<ThreadPost> {
        if (previous.isEmpty() || incoming.isEmpty()) return incoming
        if (previous == incoming) return previous

        val previousByNumber = previous.associateBy(ThreadPost::number)
        return incoming.map { candidate ->
            previousByNumber[candidate.number]?.takeIf { it == candidate } ?: candidate
        }
    }
}

data class ThreadReaderUiState(
    val boardId: String,
    val threadNumber: Int,
    val posts: List<ThreadPost> = emptyList(),
    val isLoading: Boolean = false,
    val isGone: Boolean = false,
    val isShowingCache: Boolean = false,
    val errorMessage: String? = null,
    val notice: String? = null
)

class ThreadReaderViewModel(
    private val boardId: String,
    private val threadNumber: Int,
    private val repository: ThreadRepository,
    private val archiveStore: OfflineArchiveStore? = null,
    private val myPostsStore: MyPostsStore? = null
) : ViewModel() {
    val myPostsState = myPostsStore?.state ?: MutableStateFlow(MyPostsState()).asStateFlow()
    private val mutableState = MutableStateFlow(ThreadReaderUiState(boardId, threadNumber))
    val state = mutableState.asStateFlow()
    private var loadJob: Job? = null
    private var generation = 0L

    fun activate() {
        if (loadJob?.isActive != true) load()
    }

    fun deactivate() {
        generation++
        loadJob?.cancel()
        loadJob = null
        // Large post lists are reloadable from the HTTP cache/archive. Release them when
        // the reader leaves composition; SaveableStateHolder retains the UI scroll state.
        mutableState.value = mutableState.value.copy(
            posts = emptyList(),
            isLoading = false,
            isGone = false,
            isShowingCache = false,
            errorMessage = null,
            notice = null
        )
    }

    fun refresh(forceFull: Boolean = false) {
        load(forceFull)
    }

    fun recordOwnPost(number: Int) {
        if (number > 0) myPostsStore?.add(boardId, number, threadNumber)
    }

    private fun load(forceFull: Boolean = false) {
        val request = ++generation
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val previous = mutableState.value
            mutableState.value = previous.copy(isLoading = true, errorMessage = null, notice = null)
            try {
                val loaded = repository.loadThread(
                    boardId, threadNumber, forceFull
                ) { cached ->
                    if (previous.posts.isEmpty() && request == generation) {
                        // The repository has already parsed this cache payload and will reuse
                        // the same parsed posts for conditional/delta synchronization.
                        val archived = if (cached == null) archiveStore?.readThread(boardId, threadNumber) else null
                        if (request == generation) {
                            val available = cached ?: archived
                            if (available != null) {
                                myPostsStore?.recordReplies(boardId, threadNumber, available.posts)
                                mutableState.value = mutableState.value.copy(
                                    posts = available.posts, isShowingCache = true,
                                    notice = if (archived != null) "Офлайн-архив · сохранённая копия" else null
                                )
                            }
                        }
                    }
                }
                if (request != generation) return@launch
                // Reuse unchanged post instances so Compose can skip unchanged PostCards
                // on periodic refreshes of large threads. The server snapshot still defines
                // the final order and removes posts no longer present on the server.
                val displayedPosts = ThreadPostSnapshotMerger.reuseUnchanged(
                    mutableState.value.posts,
                    loaded.posts
                )
                myPostsStore?.recordReplies(boardId, threadNumber, displayedPosts)
                mutableState.value = mutableState.value.copy(
                    posts = displayedPosts, isLoading = false, isGone = false, isShowingCache = false,
                    errorMessage = null, notice = null
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (request != generation) return@launch
                val current = mutableState.value
                val gone = error is app.chan24.android.data.HttpStatusException && error.statusCode == 404
                val safeError = when (error) {
                    is app.chan24.android.data.HttpStatusException -> "HTTP ${error.statusCode}"
                    is java.net.SocketTimeoutException -> "таймаут сети"
                    is java.io.IOException -> "ошибка сети"
                    else -> error.javaClass.simpleName
                }
                val displayError = when (error) {
                    is app.chan24.android.data.HttpStatusException -> "Ошибка сервера (HTTP ${error.statusCode})."
                    is java.net.SocketTimeoutException -> "Превышено время ожидания ответа сервера."
                    is java.io.IOException -> "Не удалось подключиться к серверу."
                    else -> "Не удалось загрузить тред."
                }
                app.chan24.android.data.AppLog.add("Тред", "$boardId/$threadNumber · $safeError")
                mutableState.value = current.copy(
                    isLoading = false,
                    isGone = gone,
                    errorMessage = if (current.posts.isEmpty()) {
                        if (gone) "Тред утонул или удалён (404)." else displayError
                    } else null,
                    notice = if (current.posts.isNotEmpty()) {
                        if (gone) "Тред утонул или удалён. Показана сохранённая копия."
                        else if (current.isShowingCache) "Нет соединения. Показана сохранённая локальная копия треда."
                        else "Не удалось обновить тред. Показаны ранее загруженные сообщения."
                    } else null
                )
            }
        }
    }

    override fun onCleared() {
        generation++
        loadJob?.cancel()
        super.onCleared()
    }
}

class ThreadReaderViewModelFactory(
    private val boardId: String,
    private val threadNumber: Int,
    private val repository: ThreadRepository,
    private val archiveStore: OfflineArchiveStore? = null,
    private val myPostsStore: MyPostsStore? = null
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(ThreadReaderViewModel::class.java))
        @Suppress("UNCHECKED_CAST")
        return ThreadReaderViewModel(boardId, threadNumber, repository, archiveStore, myPostsStore) as T
    }
}
