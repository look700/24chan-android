package app.chan24.android.data

import app.chan24.android.domain.CatalogThread

class CatalogRemoteDataSource(private val http: HttpClient) {
    suspend fun load(boardId: String, byNumber: Boolean = false): List<CatalogThread> {
        val result = if (boardId.startsWith("4:")) {
            val board = boardId.removePrefix("4:")
            require(board.matches(Regex("[a-z0-9]+"))) { "Некорректный идентификатор доски" }
            CatalogParser.parseFourChan(http.get("https://a.4cdn.org/$board/catalog.json"), boardId, byNumber)
        } else {
            require(boardId.matches(Regex("[a-z0-9]+"))) { "Некорректный идентификатор доски" }
            val file = if (byNumber) "catalog_num.json" else "catalog.json"
            CatalogParser.parseTwoChan(http.get("https://2ch.su/$boardId/$file"))
        }
        if (result.isEmpty()) throw IllegalStateException("Каталог доски пуст или имеет неизвестный формат")
        return result
    }
}
