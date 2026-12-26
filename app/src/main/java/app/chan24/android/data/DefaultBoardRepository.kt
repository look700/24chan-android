package app.chan24.android.data

import app.chan24.android.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class DefaultBoardRepository(
    private val remote: BoardsRemoteDataSource,
    private val cache: BoardCache
) : BoardRepository {
    override suspend fun cachedBoards(): CachedBoardCatalog = coroutineScope {
        val twoTask = async { cache.read(BoardService.TWO_CHAN) }
        val fourTask = async { cache.read(BoardService.FOUR_CHAN) }
        val two = twoTask.await()
        val four = fourTask.await()
        val fallback = two.isNullOrEmpty()
        CachedBoardCatalog(
            boards = buildList {
                if (fallback) addAll(Board.fallback) else addAll(two.orEmpty())
                addAll(four.orEmpty())
            }.distinctBy(Board::id),
            usingFallbackTwoChan = fallback
        )
    }

    override suspend fun refreshBoards(service: BoardService): List<Board> {
        val boards = try {
            when (service) {
                BoardService.TWO_CHAN -> remote.loadTwoChan()
                BoardService.FOUR_CHAN -> remote.loadFourChan()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
        if (boards.isEmpty() || boards.any { it.service != service }) {
            throw IllegalStateException("Сервер вернул некорректный список досок")
        }
        cache.write(service, boards)
        return boards
    }
}
