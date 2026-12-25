package app.chan24.android.data

import app.chan24.android.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class DefaultBoardRepository(private val remote: BoardsRemoteDataSource) : BoardRepository {
    override suspend fun loadBoards(): List<Board> = coroutineScope {
        val two = async { loadSafely { remote.loadTwoChan() } }
        val four = async { loadSafely { remote.loadFourChan() } }
        val twoResult = two.await()
        val fourResult = four.await()
        val merged = buildList {
            twoResult.getOrNull()?.let(::addAll)
            fourResult.getOrNull()?.let(::addAll)
        }
        if (merged.isEmpty()) throw BoardSourcesUnavailableException(
            twoResult.exceptionOrNull(), fourResult.exceptionOrNull()
        )
        merged.distinctBy { it.id }.sortedWith(compareBy(Board::service, Board::category, Board::id))
    }

    private suspend fun loadSafely(block: suspend () -> List<Board>): Result<List<Board>> =
        try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
}

class BoardSourcesUnavailableException(val twoChanCause: Throwable?, val fourChanCause: Throwable?) :
    Exception("Не удалось загрузить каталоги досок 2ch.su и 4chan")
