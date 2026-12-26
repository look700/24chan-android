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

data class ThreadCatalogUiState(
    val boardId: String,
    val threads: List<CatalogThread> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val sort: CatalogSort = CatalogSort.BUMP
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
            try {
                val result = repository.loadCatalog(boardId, byNumber)
                if (request == requestId) mutableState.value =
                    mutableState.value.copy(threads = result, isLoading = false, errorMessage = null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (request == requestId) mutableState.value = mutableState.value.copy(
                    isLoading = false, errorMessage = error.message ?: "Не удалось загрузить каталог")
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
