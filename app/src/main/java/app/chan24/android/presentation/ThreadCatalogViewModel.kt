package app.chan24.android.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.chan24.android.domain.CatalogRepository
import app.chan24.android.domain.CatalogSort
import app.chan24.android.domain.CatalogThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class ThreadCatalogUiState(
    val boardId: String,
    val threads: List<CatalogThread> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val sort: CatalogSort = CatalogSort.BUMP,
    val isOffline: Boolean = false
)

class ThreadCatalogViewModel(private val boardId: String, private val repository: CatalogRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(ThreadCatalogUiState(boardId))
    val state = mutableState.asStateFlow()
    private var loadJob: Job? = null
    private var requestId = 0L

    init { refresh() }

    fun setSort(sort: CatalogSort) {
        if (mutableState.value.sort == sort) return
        mutableState.value = mutableState.value.copy(sort = sort)
        refresh()
    }

    fun refresh() {
        val request = ++requestId
        loadJob?.cancel()
        val byNumber = mutableState.value.sort == CatalogSort.NEWEST
        loadJob = viewModelScope.launch {
            mutableState.value = mutableState.value.copy(isLoading = true, errorMessage = null)
            val cached = try {
                repository.cachedCatalog(boardId, byNumber)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (request != requestId) return@launch
            if (!cached.isNullOrEmpty()) {
                mutableState.value = mutableState.value.copy(threads = cached, isOffline = true)
            }
            try {
                val result = withTimeoutOrNull(20_000L) { repository.loadCatalog(boardId, byNumber) }
                    ?: throw java.net.SocketTimeoutException("Истекло время ожидания каталога /$boardId/")
                if (request == requestId) mutableState.value =
                    mutableState.value.copy(threads = result, isLoading = false, errorMessage = null, isOffline = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (request == requestId) mutableState.value = mutableState.value.copy(
                    isLoading = false,
                    errorMessage = if (mutableState.value.threads.isEmpty()) error.message ?: "Не удалось загрузить каталог" else null,
                    isOffline = mutableState.value.threads.isNotEmpty()
                )
            }
        }
    }

    fun visibleThreads(query: String, ascending: Boolean = false): List<CatalogThread> {
        val current = mutableState.value
        val filtered = if (query.isBlank()) current.threads else current.threads.filter {
            it.title.contains(query, true) || it.comment.contains(query, true) || it.id.toString().contains(query)
        }
        return current.sort.order(filtered, ascending)
    }

    override fun onCleared() {
        requestId++
        loadJob?.cancel()
        super.onCleared()
    }
}

class ThreadCatalogViewModelFactory(
    private val boardId: String, private val repository: CatalogRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(ThreadCatalogViewModel::class.java))
        @Suppress("UNCHECKED_CAST")
        return ThreadCatalogViewModel(boardId, repository) as T
    }
}
