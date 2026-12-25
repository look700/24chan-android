package app.chan24.android.data

import app.chan24.android.domain.Board
import kotlinx.coroutines.CancellationException

class BoardsRemoteDataSource(private val http: HttpClient) {
    suspend fun loadTwoChan(): List<Board> {
        var lastError: Exception? = null
        TWO_CHAN_ENDPOINTS.forEach { path ->
            try {
                val result = BoardParser.parseTwoChan(http.get("https://2ch.su$path"))
                if (result.isNotEmpty()) return result
                lastError = IllegalStateException("API досок 2ch.su вернул пустой список")
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                lastError = error
            }
        }
        throw lastError ?: IllegalStateException("Не удалось загрузить доски 2ch.su")
    }

    suspend fun loadFourChan(): List<Board> =
        BoardParser.parseFourChan(http.get("https://a.4cdn.org/boards.json")).ifEmpty {
            throw IllegalStateException("API 4chan вернул пустой список досок")
        }

    companion object {
        private val TWO_CHAN_ENDPOINTS = listOf("/api/mobile/v2/boards", "/makaba/mobile.fcgi?task=get_boards")
    }
}
