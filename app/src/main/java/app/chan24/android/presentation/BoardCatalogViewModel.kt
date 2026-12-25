package app.chan24.android.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class BoardCatalogUiState(val boards: List<Board> = emptyList(), val isLoading: Boolean = true,
    val errorMessage: String? = null)

class BoardCatalogViewModel(private val repository: BoardRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(BoardCatalogUiState())
    val state = mutableState.asStateFlow()
    private var loadJob: Job? = null
    private var requestId = 0L

    init { refresh() }

    fun refresh() {
        val request = ++requestId
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            mutableState.value = mutableState.value.copy(isLoading = true, errorMessage = null)
            try {
                val boards = repository.loadBoards()
                if (request == requestId) mutableState.value = BoardCatalogUiState(boards = boards, isLoading = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (request == requestId) mutableState.value = mutableState.value.copy(isLoading = false,
                    errorMessage = error.message ?: "Не удалось загрузить список досок")
            }
        }
    }

    override fun onCleared() {
        requestId++
        loadJob?.cancel()
        super.onCleared()
    }
}

class BoardCatalogViewModelFactory(private val repository: BoardRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(BoardCatalogViewModel::class.java))
        @Suppress("UNCHECKED_CAST")
        return BoardCatalogViewModel(repository) as T
    }
}
