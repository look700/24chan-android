package app.chan24.android.data

import app.chan24.android.domain.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class DefaultBoardRepository(private val remote: BoardsRemoteDataSource) : BoardRepository {
    override suspend fun loadBoards(): List<Board> = coroutineScope {
        val two = async { runCatching { remote.loadTwoChan() } }
        val four = async { runCatching { remote.loadFourChan() } }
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
}

class BoardSourcesUnavailableException(val twoChanCause: Throwable?, val fourChanCause: Throwable?) :
    Exception("Не удалось загрузить каталоги досок 2ch.su и 4chan")
