package app.chan24.android.data

import app.chan24.android.domain.CatalogThread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CatalogRemoteDataSource(private val http: HttpClient) {
    suspend fun load(boardId: String, byNumber: Boolean = false): List<CatalogThread> {
        val result = if (boardId.startsWith("4:")) {
            val board = boardId.removePrefix("4:")
            require(board.matches(Regex("[a-z0-9]+"))) { "Некорректный идентификатор доски" }
            val payload = http.get("https://a.4cdn.org/$board/catalog.json")
            withContext(Dispatchers.Default) { CatalogParser.parseFourChan(payload, boardId, byNumber) }
        } else {
            require(boardId.matches(Regex("[a-z0-9]+"))) { "Некорректный идентификатор доски" }
            val file = if (byNumber) "catalog_num.json" else "catalog.json"
            val payload = http.get("https://2ch.su/$boardId/$file")
            withContext(Dispatchers.Default) { CatalogParser.parseTwoChan(payload) }
        }
        if (result.isEmpty()) throw IllegalStateException("Каталог доски пуст или имеет неизвестный формат")
        return result
    }
}
