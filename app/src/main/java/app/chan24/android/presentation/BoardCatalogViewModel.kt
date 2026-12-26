package app.chan24.android.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardRepository
import app.chan24.android.domain.BoardService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class BoardCatalogUiState(
    val boards: List<Board> = emptyList(),
    val service: BoardService = BoardService.TWO_CHAN,
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val isUsingFallback: Boolean = false
)

class BoardCatalogViewModel(private val repository: BoardRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(BoardCatalogUiState())
    val state = mutableState.asStateFlow()
    private var loadJob: Job? = null
    private var requestId = 0L
    private var selectedService = BoardService.TWO_CHAN

    fun refresh(service: BoardService = selectedService) {
        selectedService = service
        val request = ++requestId
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val previous = mutableState.value
            mutableState.value = previous.copy(
                boards = previous.boards,
                service = service,
                isLoading = true,
                errorMessage = null,
                isUsingFallback = false
            )
            try {
                val cached = repository.cachedBoards()
                if (request != requestId) return@launch
                mutableState.value = mutableState.value.copy(
                    boards = cached.boards,
                    service = service,
                    isUsingFallback = service == BoardService.TWO_CHAN && cached.usingFallbackTwoChan
                )
                try {
                    val fresh = repository.refreshBoards(service)
                    if (request == requestId) {
                        val merged = (mutableState.value.boards.filterNot { it.service == service } + fresh)
                            .distinctBy(Board::id)
                        mutableState.value = BoardCatalogUiState(
                            boards = merged,
                            service = service,
                            isLoading = false
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (request == requestId) mutableState.value = mutableState.value.copy(
                        isLoading = false,
                        errorMessage = when {
                            service == BoardService.TWO_CHAN && cached.usingFallbackTwoChan -> "Не удалось загрузить список досок 2ch.su. Показан встроенный список."
                            cached.boards.any { it.service == service } -> "Не удалось обновить список. Показаны сохранённые данные."
                            service == BoardService.FOUR_CHAN -> "Не удалось загрузить список досок 4chan. Проверьте подключение и повторите попытку."
                            else -> "Не удалось загрузить список досок 2ch.su. Показан встроенный список."
                        },
                        isUsingFallback = service == BoardService.TWO_CHAN && cached.usingFallbackTwoChan
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (request == requestId) mutableState.value = mutableState.value.copy(
                    isLoading = false,
                    errorMessage = "Не удалось загрузить сохранённые списки досок"
                )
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
