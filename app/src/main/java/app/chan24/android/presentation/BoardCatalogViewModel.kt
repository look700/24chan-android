package app.chan24.android.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class BoardCatalogUiState(
    val boards: List<Board> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null
)

class BoardCatalogViewModel(private val repository: BoardRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(BoardCatalogUiState())
    val state = mutableState.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(isLoading = true, errorMessage = null)
            try {
                mutableState.value = BoardCatalogUiState(
                    boards = repository.loadBoards(), isLoading = false
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = mutableState.value.copy(
                    isLoading = false,
                    errorMessage = error.message ?: "Не удалось загрузить список досок"
                )
            }
        }
    }
}

class BoardCatalogViewModelFactory(private val repository: BoardRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(BoardCatalogViewModel::class.java)) {
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
        @Suppress("UNCHECKED_CAST")
        return BoardCatalogViewModel(repository) as T
    }
}
