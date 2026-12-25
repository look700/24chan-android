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
import app.chan24.android.data.*
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardService
import app.chan24.android.presentation.*

class MainActivity : ComponentActivity() {
    private val httpClient by lazy { HttpClient() }
    private val boardRepository by lazy { DefaultBoardRepository(BoardsRemoteDataSource(httpClient)) }
    private val catalogRepository by lazy { DefaultCatalogRepository(CatalogRemoteDataSource(httpClient)) }
    private val threadRepository by lazy { DefaultThreadRepository(applicationContext, ThreadRemoteDataSource(httpClient)) }
    private val mediaRepository by lazy { MediaRepository(applicationContext) }
    private val boardLibraryStore by lazy { BoardLibraryStore(applicationContext) }
    private val boardViewModel: BoardCatalogViewModel by lazy {
        ViewModelProvider(this, BoardCatalogViewModelFactory(boardRepository))[BoardCatalogViewModel::class.java]
    }

    private fun threadCatalogViewModel(boardId: String): ThreadCatalogViewModel =
        ViewModelProvider(this, ThreadCatalogViewModelFactory(boardId, catalogRepository))
            .get("catalog:$boardId", ThreadCatalogViewModel::class.java)

    private fun threadReaderViewModel(boardId: String, number: Int): ThreadReaderViewModel =
        ViewModelProvider(this, ThreadReaderViewModelFactory(boardId, number, threadRepository))
            .get("reader:$boardId:$number", ThreadReaderViewModel::class.java)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var selectedBoard by remember { mutableStateOf<Board?>(null) }
            var selectedThread by remember { mutableIntStateOf(0) }
            BackHandler(enabled = selectedThread > 0 || selectedBoard != null) {
                if (selectedThread > 0) selectedThread = 0 else selectedBoard = null
            }
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                val board = selectedBoard
                when {
                    board == null -> BoardCatalogScreen(boardViewModel, boardLibraryStore) {
                        boardLibraryStore.visit(it.id)
                        selectedBoard = it
                    }
                    selectedThread > 0 -> {
                        val title = if (board.service == BoardService.FOUR_CHAN)
                            "4chan /" + board.id.removePrefix("4:") + "/" else "/${board.id}/"
                        ThreadReaderScreen(title, threadReaderViewModel(board.id, selectedThread), mediaRepository) {
                            selectedThread = 0
                        }
                    }
                    else -> {
                        val title = if (board.service == BoardService.FOUR_CHAN)
                            "4chan /" + board.id.removePrefix("4:") + "/" else "/${board.id}/"
                        ThreadCatalogScreen(board.id, title, threadCatalogViewModel(board.id),
                            onBack = { selectedBoard = null }, onOpenThread = { selectedThread = it })
                    }
                }
            }
        }
    }
}
