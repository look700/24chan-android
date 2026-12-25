package app.chan24.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModelProvider
import app.chan24.android.data.BoardsRemoteDataSource
import app.chan24.android.data.CatalogRemoteDataSource
import app.chan24.android.data.DefaultBoardRepository
import app.chan24.android.data.DefaultCatalogRepository
import app.chan24.android.data.HttpClient
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardService
import app.chan24.android.presentation.*

class MainActivity : ComponentActivity() {
    private val httpClient by lazy { HttpClient() }
    private val boardRepository by lazy { DefaultBoardRepository(BoardsRemoteDataSource(httpClient)) }
    private val catalogRepository by lazy { DefaultCatalogRepository(CatalogRemoteDataSource(httpClient)) }
    private val boardViewModel: BoardCatalogViewModel by lazy {
        ViewModelProvider(this, BoardCatalogViewModelFactory(boardRepository))[BoardCatalogViewModel::class.java]
    }

    private fun threadViewModel(boardId: String): ThreadCatalogViewModel =
        ViewModelProvider(this, ThreadCatalogViewModelFactory(boardId, catalogRepository))
            .get("thread:$boardId", ThreadCatalogViewModel::class.java)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var selectedBoard by remember { mutableStateOf<Board?>(null) }
            BackHandler(enabled = selectedBoard != null) { selectedBoard = null }
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                val board = selectedBoard
                if (board == null) {
                    BoardCatalogScreen(boardViewModel) { selectedBoard = it }
                } else {
                    val title = if (board.service == BoardService.FOUR_CHAN)
                        "4chan /" + board.id.removePrefix("4:") + "/" else "/${board.id}/"
                    ThreadCatalogScreen(board.id, title, threadViewModel(board.id)) { selectedBoard = null }
                }
            }
        }
    }
}
