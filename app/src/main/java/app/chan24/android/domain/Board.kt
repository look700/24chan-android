package app.chan24.android.domain
enum class BoardService { TWO_CHAN, FOUR_CHAN }
data class Board(
    val id: String, val name: String, val category: String, val info: String,
    val service: BoardService, val isNsfw: Boolean, val supportsLikes: Boolean = false
)
interface BoardRepository { suspend fun loadBoards(): List<Board> }
