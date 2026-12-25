package app.chan24.android.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.chan24.android.domain.ThreadPost
import app.chan24.android.domain.ThreadRepository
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
    val isShowingCache: Boolean = false,
    val errorMessage: String? = null,
    val notice: String? = null
)

class ThreadReaderViewModel(
    private val boardId: String,
    private val threadNumber: Int,
    private val repository: ThreadRepository
) : ViewModel() {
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
        mutableState.value = mutableState.value.copy(isLoading = false)
    }

    fun refresh(forceFull: Boolean = false) {
        load(forceFull)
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
                    if (request != generation) return@launch
                    if (cached != null) mutableState.value = mutableState.value.copy(
                        posts = cached.posts, isShowingCache = true
                    )
                }
                val loaded = repository.loadThread(boardId, threadNumber, forceFull)
                if (request != generation) return@launch
                mutableState.value = mutableState.value.copy(
                    posts = loaded.posts, isLoading = false, isShowingCache = false,
                    errorMessage = null, notice = null
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (request != generation) return@launch
                val current = mutableState.value
                mutableState.value = current.copy(
                    isLoading = false,
                    errorMessage = if (current.posts.isEmpty()) error.message ?: "Не удалось загрузить тред" else null,
                    notice = if (current.posts.isNotEmpty())
                        "Не удалось обновить тред. Показаны ранее загруженные сообщения." else null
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
    private val repository: ThreadRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(ThreadReaderViewModel::class.java))
        @Suppress("UNCHECKED_CAST")
        return ThreadReaderViewModel(boardId, threadNumber, repository) as T
    }
}
