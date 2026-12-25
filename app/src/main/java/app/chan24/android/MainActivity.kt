package app.chan24.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import app.chan24.android.data.*
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardService
import app.chan24.android.domain.AppTab
import app.chan24.android.presentation.*

@androidx.media3.common.util.UnstableApi
class MainActivity : ComponentActivity() {
    private val httpClient by lazy { HttpClient() }
    private val boardRepository by lazy { DefaultBoardRepository(BoardsRemoteDataSource(httpClient)) }
    private val catalogRepository by lazy { DefaultCatalogRepository(CatalogRemoteDataSource(httpClient)) }
    private val threadRepository by lazy { DefaultThreadRepository(applicationContext, ThreadRemoteDataSource(httpClient)) }
    private val mediaRepository by lazy { MediaRepository(applicationContext) }
    private val boardLibraryStore by lazy { BoardLibraryStore(applicationContext) }
    private val combinedCatalogStore by lazy { CombinedCatalogStore(applicationContext) }
    private val threadLibraryStore by lazy { ThreadLibraryStore(applicationContext) }
    private val savedMediaStore by lazy { SavedMediaStore.getInstance(applicationContext) }
    private val offlineArchiveStore by lazy { OfflineArchiveStore.getInstance(applicationContext) }
    private val offlineDownloadManager by lazy {
        OfflineDownloadManager.getInstance(applicationContext, threadRepository, mediaRepository, offlineArchiveStore)
    }
    private val navigationStore by lazy { AppNavigationStore(applicationContext) }
    private val myPostsStore by lazy { MyPostsStore.getInstance(applicationContext) }
    private val boardViewModel: BoardCatalogViewModel by lazy {
        ViewModelProvider(this, BoardCatalogViewModelFactory(boardRepository))[BoardCatalogViewModel::class.java]
    }

    private fun threadCatalogViewModel(boardId: String): ThreadCatalogViewModel =
        ViewModelProvider(this, ThreadCatalogViewModelFactory(boardId, catalogRepository))
            .get("catalog:$boardId", ThreadCatalogViewModel::class.java)

    private fun threadReaderViewModel(boardId: String, number: Int): ThreadReaderViewModel =
        ViewModelProvider(this, ThreadReaderViewModelFactory(boardId, number, threadRepository, offlineArchiveStore, myPostsStore))
            .get("reader:$boardId:$number", ThreadReaderViewModel::class.java)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val navigationState by navigationStore.state.collectAsStateWithLifecycle()
            val visibleTabs = navigationState.visibleTabs
            var selectedTab by rememberSaveable { mutableStateOf(AppTab.BOARDS) }
            var selectedBoard by remember { mutableStateOf<Board?>(null) }
            var selectedThread by rememberSaveable { mutableIntStateOf(0) }
            var settingsCategory by rememberSaveable { mutableStateOf<String?>(null) }
            var returnToFavoritesFeed by rememberSaveable { mutableStateOf(false) }
            var pendingTargetPost by rememberSaveable { mutableIntStateOf(0) }

            LaunchedEffect(selectedTab, visibleTabs) {
                if (selectedTab !in visibleTabs) selectedTab = visibleTabs.firstOrNull() ?: AppTab.BOARDS
            }

            val openLibraryThread: (String, Int, String) -> Unit = { boardId, number, title ->
                val found = boardViewModel.state.value.boards.firstOrNull { it.id == boardId }
                selectedBoard = found ?: Board(
                    id = boardId,
                    name = boardId.removePrefix("4:"),
                    category = if (boardId.startsWith("4:")) "4chan" else "2ch",
                    info = "",
                    service = if (boardId.startsWith("4:")) BoardService.FOUR_CHAN else BoardService.TWO_CHAN,
                    isNsfw = false
                )
                boardLibraryStore.visit(boardId)
                threadLibraryStore.visitThread(boardId, number, title, allowHistory = navigationState.historyEnabled)
                selectedThread = number
                selectedTab = AppTab.BOARDS
                returnToFavoritesFeed = false
                settingsCategory = null
            }

            val openMyPost: (String, Int, Int, String) -> Unit = { boardId, number, targetPost, title ->
                openLibraryThread(boardId, number, title)
                pendingTargetPost = targetPost
            }

            val inReader = selectedThread > 0
            BackHandler(enabled = settingsCategory != null || inReader || selectedBoard != null) {
                when {
                    settingsCategory != null -> settingsCategory = null
                    inReader -> {
                        selectedThread = 0
                        if (returnToFavoritesFeed) { selectedBoard = null; returnToFavoritesFeed = false }
                    }
                    selectedBoard != null -> selectedBoard = null
                }
            }

            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Scaffold(
                    bottomBar = {
                        if (!inReader || !navigationState.autoHideBottomBar) {
                            NavigationBar {
                                visibleTabs.forEach { tab ->
                                    NavigationBarItem(
                                        selected = selectedTab == tab,
                                        onClick = {
                                            if (selectedTab == tab) {
                                                if (navigationState.reselectTabReturnsToRoot) {
                                                    selectedBoard = null
                                                    selectedThread = 0
                                                    returnToFavoritesFeed = false
                                                    settingsCategory = null
                                                }
                                            } else {
                                                selectedTab = tab
                                                selectedBoard = null
                                                selectedThread = 0
                                                returnToFavoritesFeed = false
                                                settingsCategory = null
                                            }
                                        },
                                        icon = { Text(tab.symbol, style = MaterialTheme.typography.titleMedium) },
                                        label = { Text(tab.title, maxLines = 1) },
                                        alwaysShowLabel = true
                                    )
                                }
                            }
                        }
                    }
                ) { contentInsets ->
                    Box(Modifier.fillMaxSize().padding(contentInsets)) {
                        val board = selectedBoard
                        when {
                            settingsCategory != null -> SettingsCategoryScreen(
                                category = settingsCategory!!,
                                onBack = { settingsCategory = null },
                                navigationStore = navigationStore,
                                boardLibraryStore = boardLibraryStore,
                                threadLibraryStore = threadLibraryStore,
                                archiveStore = offlineArchiveStore,
                                downloadManager = offlineDownloadManager,
                                onOpenThread = openLibraryThread,
                                onOpenMediaLibrary = { selectedTab = AppTab.MEDIA; settingsCategory = null }
                            )
                            board != null && selectedThread > 0 -> {
                                val title = if (board.service == BoardService.FOUR_CHAN)
                                    "4chan /" + board.id.removePrefix("4:") + "/" else "/${board.id}/"
                                ThreadReaderScreen(
                                    boardTitle = title,
                                    viewModel = threadReaderViewModel(board.id, selectedThread),
                                    mediaRepository = mediaRepository,
                                    libraryStore = threadLibraryStore,
                                    savedMediaStore = savedMediaStore,
                                    offlineDownloadManager = offlineDownloadManager,
                                    onBack = {
                                        selectedThread = 0
                                        if (returnToFavoritesFeed) { selectedBoard = null; returnToFavoritesFeed = false }
                                    },
                                    initialTargetPost = pendingTargetPost,
                                    onTargetHandled = { pendingTargetPost = 0 }
                                )
                            }
                            board != null -> {
                                val title = if (board.service == BoardService.FOUR_CHAN)
                                    "4chan /" + board.id.removePrefix("4:") + "/" else "/${board.id}/"
                                ThreadCatalogScreen(board.id, title, threadCatalogViewModel(board.id), threadLibraryStore,
                                    onBack = { selectedBoard = null }, onOpenThread = { thread ->
                                        threadLibraryStore.visitThread(board.id, thread.id, thread.title, allowHistory = navigationState.historyEnabled)
                                        selectedThread = thread.id
                                    }, onPostCreated = { number -> myPostsStore.add(board.id, number, number) })
                            }
                            else -> when (selectedTab) {
                                AppTab.BOARDS -> BoardCatalogScreen(
                                    boardViewModel, boardLibraryStore,
                                    onOpenLibrary = { selectedTab = AppTab.BOOKMARKS },
                                    onBoardClick = { selected ->
                                        boardLibraryStore.visit(selected.id)
                                        selectedBoard = selected
                                    }
                                )
                                AppTab.FAVORITES -> FavoritesScreen(
                                    viewModel = boardViewModel,
                                    store = boardLibraryStore,
                                    combinedCatalogStore = combinedCatalogStore,
                                    catalogRepository = catalogRepository,
                                    onOpenBoard = { selected ->
                                        boardLibraryStore.visit(selected.id, allowHistory = navigationState.historyEnabled)
                                        selectedBoard = selected
                                    },
                                    onOpenThread = { selected, thread ->
                                        boardLibraryStore.visit(selected.id, allowHistory = navigationState.historyEnabled)
                                        threadLibraryStore.visitThread(selected.id, thread.id, thread.title,
                                            allowHistory = navigationState.historyEnabled)
                                        selectedBoard = selected
                                        selectedThread = thread.id
                                        returnToFavoritesFeed = true
                                    }
                                )
                                AppTab.MY_POSTS -> MyPostsScreen(myPostsStore, openMyPost)
                                AppTab.REPLIES -> MyPostRepliesScreen(myPostsStore, openMyPost)
                                AppTab.MEDIA -> MediaLibraryScreen(
                                    savedMediaStore, threadLibraryStore, threadRepository, mediaRepository,
                                    offlineArchiveStore, offlineDownloadManager, openLibraryThread
                                )
                                AppTab.BOOKMARKS -> ThreadLibraryScreen(
                                    threadLibraryStore,
                                    onBack = null,
                                    onOpenThread = openLibraryThread,
                                    initialSection = "BOOKMARKS",
                                    showSectionTabs = false
                                )
                                AppTab.HISTORY -> ThreadLibraryScreen(
                                    threadLibraryStore,
                                    onBack = null,
                                    onOpenThread = openLibraryThread,
                                    initialSection = "HISTORY",
                                    showSectionTabs = false
                                )
                                AppTab.SETTINGS -> SettingsHomeScreen(
                                    onOpenCategory = { settingsCategory = it }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
