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
                if (previous.posts.isEmpty()) {
                    val cached = repository.cachedThread(boardId, threadNumber)
                    val archived = if (cached == null) archiveStore?.readThread(boardId, threadNumber) else null
                    if (request != generation) return@launch
                    val available = cached ?: archived
                    if (available != null) {
                        myPostsStore?.recordReplies(boardId, threadNumber, available.posts)
                        mutableState.value = mutableState.value.copy(
                            posts = available.posts, isShowingCache = true,
                            notice = if (archived != null) "Офлайн-архив · сохранённая копия" else null
                        )
                    }
                }
                val loaded = repository.loadThread(boardId, threadNumber, forceFull)
                if (request != generation) return@launch
                myPostsStore?.recordReplies(boardId, threadNumber, loaded.posts)
                mutableState.value = mutableState.value.copy(
                    posts = loaded.posts, isLoading = false, isGone = false, isShowingCache = false,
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
