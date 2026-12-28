package app.chan24.android

import android.content.SharedPreferences
import android.os.Bundle
import android.view.WindowManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import app.chan24.android.data.*
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardService
import app.chan24.android.domain.AppTab
import app.chan24.android.presentation.*

private const val MAX_RETAINED_SCREEN_STATES = 12

@androidx.media3.common.util.UnstableApi
class MainActivity : FragmentActivity() {
    private val appPrefs by lazy { getSharedPreferences("app-settings", MODE_PRIVATE) }
    private var locked by mutableStateOf(false)
    private var unlocking = false
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "privacyBlur" || key == "hideOnCapture") applyPrivacyShield()
        if (key == "paranoia" && appPrefs.getBoolean("paranoia", false)) clearLocalTraces()
        if (key == "appLock" && !appPrefs.getBoolean("appLock", false)) locked = false
    }

    private val httpClient by lazy { HttpClient() }
    private val boardRepository by lazy { DefaultBoardRepository(BoardsRemoteDataSource(httpClient), BoardCache(applicationContext)) }
    private val catalogRepository by lazy { DefaultCatalogRepository(CatalogRemoteDataSource(httpClient), CatalogCache(applicationContext)) }
    private val threadRepository by lazy { DefaultThreadRepository(applicationContext, ThreadRemoteDataSource(httpClient)) }
    private val mediaRepositoryLazy = lazy { MediaRepository(applicationContext) }
    private val mediaRepository by mediaRepositoryLazy
    private val boardLibraryStore by lazy { BoardLibraryStore(applicationContext) }
    private val combinedCatalogStore by lazy { CombinedCatalogStore.getInstance(applicationContext) }
    private val threadLibraryStore by lazy { ThreadLibraryStore.getInstance(applicationContext) }
    private val threadCollectionsStore by lazy { ThreadCollectionsStore.getInstance(applicationContext) }
    private val savedMediaStore by lazy { SavedMediaStore.getInstance(applicationContext) }
    private val offlineArchiveStore by lazy { OfflineArchiveStore.getInstance(applicationContext) }
    private val offlineDownloadManager by lazy {
        OfflineDownloadManager.getInstance(applicationContext, threadRepository, mediaRepository, offlineArchiveStore)
    }
    private val navigationStore by lazy { AppNavigationStore(applicationContext) }
    private val screenViewModelStores by lazy {
        ViewModelProvider(this)[BoundedViewModelStores::class.java]
    }
    private val myPostsStore by lazy { MyPostsStore.getInstance(applicationContext) }
    private val boardViewModel: BoardCatalogViewModel by lazy {
        ViewModelProvider(this, BoardCatalogViewModelFactory(boardRepository))[BoardCatalogViewModel::class.java]
    }

    private fun threadCatalogViewModel(boardId: String): ThreadCatalogViewModel =
        ViewModelProvider(
            screenViewModelStores.storeFor("catalog:$boardId", maxEntries = 4),
            ThreadCatalogViewModelFactory(boardId, catalogRepository)
        ).get("catalog", ThreadCatalogViewModel::class.java)

    private fun threadReaderViewModel(boardId: String, number: Int): ThreadReaderViewModel =
        ViewModelProvider(
            screenViewModelStores.storeFor("reader:$boardId/$number", maxEntries = 1),
            ThreadReaderViewModelFactory(boardId, number, threadRepository, offlineArchiveStore, myPostsStore)
        ).get("reader", ThreadReaderViewModel::class.java)

    /** Hide the recents snapshot independently on Android 13+; FLAG_SECURE also blocks screenshots. */
    private fun applyPrivacyShield() {
        val hideRecents = appPrefs.getBoolean("privacyBlur", true)
        val hideOnCapture = appPrefs.getBoolean("hideOnCapture", false)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(!hideRecents)
        }
        val secureWindow = hideOnCapture ||
            (hideRecents && android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU)
        if (secureWindow) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    /** Paranoia mode on: drop regenerable disk caches and the event log. History, archives, bookmarks and saved media stay. */
    private fun clearLocalTraces() {
        // Keep disk caches unavailable until deletion and metadata cleanup have completed.
        appPrefs.edit().putBoolean("paranoia_cleanup_pending", true).commit()
        val logCleared = AppLog.clear()
        Thread {
            val deleted = runCatching {
                fun clearDirectory(directory: java.io.File): Boolean {
                    if (!directory.exists()) return true
                    val children = directory.listFiles() ?: return false
                    val removed = children.all { it.deleteRecursively() }
                    return removed && directory.listFiles()?.isEmpty() == true
                }
                val threadCacheDeleted = clearDirectory(java.io.File(filesDir, "thread-http-cache"))
                val boardCacheDeleted = clearDirectory(java.io.File(filesDir, "board-http-cache"))
                val catalogCacheDeleted = clearDirectory(java.io.File(filesDir, "catalog-data-cache"))
                val mediaCacheDeleted = clearDirectory(java.io.File(cacheDir, "media-thumbnails"))
                val metadataCleared = getSharedPreferences("thread-http-cache-metadata", MODE_PRIVATE).edit().clear().commit()
                val playbackMemoryCleared = getSharedPreferences("playback-memory", MODE_PRIVATE).edit().clear().commit()
                threadCacheDeleted && boardCacheDeleted && catalogCacheDeleted && mediaCacheDeleted &&
                    metadataCleared && playbackMemoryCleared
            }.getOrDefault(false)
            if (deleted && logCleared) appPrefs.edit().putBoolean("paranoia_cleanup_pending", false).commit()
        }.start()
    }

    private fun promptUnlock() {
        if (!locked || unlocking) return
        if (!appLockAvailable(this)) { locked = false; return }
        unlocking = true
        val prompt = BiometricPrompt(
            this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    unlocking = false
                    locked = false
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { unlocking = false }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Разблокировать 24chan")
                .setAllowedAuthenticators(APP_LOCK_AUTHENTICATORS)
                .build()
        )
    }

    override fun onStart() {
        super.onStart()
        applyPrivacyShield()
        if (appPrefs.getBoolean("appLock", false) && locked) promptUnlock()
    }

    override fun onStop() {
        super.onStop()
        if (appPrefs.getBoolean("appLock", false)) locked = true
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> MediaPreviewBitmapCache.clear()
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ->
                MediaPreviewBitmapCache.trimToSize(4 * 1024 * 1024)
        }
        if (mediaRepositoryLazy.isInitialized()) mediaRepository.trimMemory(level)
    }

    override fun onDestroy() {
        appPrefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.init(applicationContext)
        if (appPrefs.getBoolean("paranoia", false) || appPrefs.getBoolean("paranoia_cleanup_pending", false)) clearLocalTraces()
        appPrefs.registerOnSharedPreferenceChangeListener(prefsListener)
        locked = appPrefs.getBoolean("appLock", false)
        httpClient.setSlowConnection(
            getSharedPreferences("app-settings", MODE_PRIVATE).getBoolean("slowConnection", false)
        )
        setContent {
            val navigationState by navigationStore.state.collectAsStateWithLifecycle()
            val visibleTabs = navigationState.visibleTabs
            var selectedTab by rememberSaveable { mutableStateOf(AppTab.BOARDS) }
            val saveableStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            // Saveable so that a thread number is never restored without its board after rotation/process death.
            var selectedBoard by rememberSaveable(stateSaver = boardStateSaver) { mutableStateOf<Board?>(null) }
            var selectedThread by rememberSaveable { mutableIntStateOf(0) }
            var settingsCategory by rememberSaveable { mutableStateOf<String?>(null) }
            var showThreadCollections by rememberSaveable { mutableStateOf(false) }
            var returnToCollectionsAfterReader by rememberSaveable { mutableStateOf(false) }
            var returnToFavoritesFeed by rememberSaveable { mutableStateOf(false) }
            // Library-origin readers must return to the exact section that opened them
            // (media, bookmarks, history, or a settings category), not the boards root.
            var readerOpenedFromLibrary by rememberSaveable { mutableStateOf(false) }
            var readerReturnTab by rememberSaveable { mutableStateOf(AppTab.BOOKMARKS) }
            var readerReturnSettingsCategory by rememberSaveable { mutableStateOf<String?>(null) }
            var boardReselectionSignal by rememberSaveable { mutableIntStateOf(0) }
            var favoritesReselectionSignal by rememberSaveable { mutableIntStateOf(0) }
            var openCatalogRequest by rememberSaveable { mutableIntStateOf(0) }
            var pendingTargetPost by rememberSaveable { mutableIntStateOf(0) }

            LaunchedEffect(selectedTab, visibleTabs) {
                if (selectedTab !in visibleTabs) selectedTab = visibleTabs.firstOrNull() ?: AppTab.BOARDS
            }

            val openLibraryThread: (String, Int, String) -> Unit = { boardId, number, title ->
                readerOpenedFromLibrary = true
                readerReturnTab = selectedTab
                readerReturnSettingsCategory = settingsCategory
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
                returnToFavoritesFeed = false
                settingsCategory = null
                showThreadCollections = false
                returnToCollectionsAfterReader = false
            }

            val openMyPost: (String, Int, Int, String) -> Unit = { boardId, number, targetPost, title ->
                openLibraryThread(boardId, number, title)
                pendingTargetPost = targetPost
            }

            val inReader = selectedThread > 0
            val closeReader: () -> Unit = {
                selectedThread = 0
                when {
                    returnToCollectionsAfterReader -> {
                        selectedBoard = null
                        selectedTab = AppTab.BOOKMARKS
                        showThreadCollections = true
                        returnToCollectionsAfterReader = false
                    }
                    returnToFavoritesFeed -> {
                        selectedBoard = null
                        returnToFavoritesFeed = false
                    }
                    readerOpenedFromLibrary -> {
                        selectedBoard = null
                        selectedTab = readerReturnTab
                        settingsCategory = readerReturnSettingsCategory
                        readerOpenedFromLibrary = false
                    }
                }
            }
            BackHandler(enabled = showThreadCollections || settingsCategory != null || inReader || selectedBoard != null) {
                when {
                    showThreadCollections -> showThreadCollections = false
                    settingsCategory != null -> settingsCategory = null
                    inReader -> closeReader()
                    selectedBoard != null -> selectedBoard = null
                }
            }

            Box(Modifier.fillMaxSize()) {
            ReaderTheme {
                Scaffold(
                    contentWindowInsets = WindowInsets(0.dp),
                    bottomBar = {
                        if (!inReader || !navigationState.autoHideBottomBar) {
                            NavigationBar {
                                visibleTabs.forEach { tab ->
                                    NavigationBarItem(
                                        selected = selectedTab == tab,
                                        onClick = {
                                            if (selectedTab == tab) {
                                                if (tab == AppTab.BOARDS) boardReselectionSignal++
                                                if (navigationState.reselectTabReturnsToRoot) {
                                                    if (tab == AppTab.FAVORITES) favoritesReselectionSignal++
                                                    selectedBoard = null
                                                    selectedThread = 0
                                                    readerOpenedFromLibrary = false
                                                    returnToFavoritesFeed = false
                                                    settingsCategory = null
                                                    showThreadCollections = false
                                                    returnToCollectionsAfterReader = false
                                                }
                                            } else {
                                                selectedTab = tab
                                                selectedBoard = null
                                                selectedThread = 0
                                                readerOpenedFromLibrary = false
                                                returnToFavoritesFeed = false
                                                settingsCategory = null
                                                showThreadCollections = false
                                                returnToCollectionsAfterReader = false
                                            }
                                        },
                                        icon = { androidx.compose.material3.Icon(tabIcon(tab), contentDescription = tab.title, modifier = Modifier.size(18.dp)) },
                                        label = { Text(tab.title, maxLines = 1, fontSize = 8.sp, letterSpacing = (-0.3).sp, fontWeight = if (selectedTab == tab) FontWeight.SemiBold else FontWeight.Normal, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                                        alwaysShowLabel = false
                                    )
                                }
                            }
                        }
                    }
                ) { contentInsets ->
                    Box(Modifier.fillMaxSize().padding(contentInsets)) {
                        val board = selectedBoard
                        // Keep rememberSaveable and list scroll state of every screen while it is not on top (iOS keeps a NavigationStack per tab).
                        val screenKey = when {
                            showThreadCollections -> "threadCollections"
                            settingsCategory != null -> "settings:$settingsCategory"
                            board != null && selectedThread > 0 -> "reader:${board.id}:$selectedThread"
                            board != null -> "catalog:${board.id}"
                            else -> "tab:${selectedTab.name}"
                        }
                        var retainedScreenKeys by rememberSaveable {
                            mutableStateOf(arrayListOf<String>())
                        }
                        LaunchedEffect(screenKey) {
                            val updatedKeys = retainedScreenKeys.filterNot { it == screenKey }.toMutableList()
                            updatedKeys.add(screenKey)
                            while (updatedKeys.size > MAX_RETAINED_SCREEN_STATES) {
                                saveableStateHolder.removeState(updatedKeys.removeAt(0))
                            }
                            retainedScreenKeys = ArrayList(updatedKeys)
                        }
                        saveableStateHolder.SaveableStateProvider(screenKey) {
                        when {
                            showThreadCollections -> ThreadCollectionsScreen(
                                collectionsStore = threadCollectionsStore,
                                threadLibraryStore = threadLibraryStore,
                                onBack = { showThreadCollections = false },
                                onOpenThread = { boardId, number, title ->
                                    showThreadCollections = false
                                    openLibraryThread(boardId, number, title)
                                    returnToCollectionsAfterReader = true
                                }
                            )
                            settingsCategory != null -> SettingsCategoryScreen(
                                category = settingsCategory!!,
                                onBack = { settingsCategory = null },
                                httpClient = httpClient,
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
                                    threadCollectionsStore = threadCollectionsStore,
                                    onBack = closeReader,
                                    initialTargetPost = pendingTargetPost,
                                    onTargetHandled = { pendingTargetPost = 0 }
                                )
                            }
                            board != null -> {
                                val title = if (board.service == BoardService.FOUR_CHAN)
                                    "4chan /" + board.id.removePrefix("4:") + "/" else "/${board.id}/"
                                ThreadCatalogScreen(board.id, title, threadCatalogViewModel(board.id), threadLibraryStore, boardLibraryStore, offlineDownloadManager, mediaRepository,
                                    onBack = { selectedBoard = null }, onOpenThread = { thread ->
                                        threadLibraryStore.visitThread(board.id, thread.id, thread.title, allowHistory = navigationState.historyEnabled)
                                        selectedThread = thread.id
                                    }, onPostCreated = { number ->
                                        myPostsStore.add(board.id, number, number)
                                        // iOS opens the freshly created thread right after posting.
                                        if (number > 0) selectedThread = number
                                    })
                            }
                            else -> when (selectedTab) {
                                AppTab.BOARDS -> BoardCatalogScreen(
                                    boardViewModel, boardLibraryStore,
                                    onBoardClick = { selected ->
                                        boardLibraryStore.visit(selected.id, allowHistory = navigationState.historyEnabled)
                                        selectedBoard = selected
                                    },
                                    onOpenCombinedCatalog = { selectedTab = AppTab.FAVORITES; openCatalogRequest++ },
                                    reselectSignal = boardReselectionSignal
                                )
                                AppTab.FAVORITES -> FavoritesScreen(
                                    viewModel = boardViewModel,
                                    store = boardLibraryStore,
                                    combinedCatalogStore = combinedCatalogStore,
                                    catalogRepository = catalogRepository,
                                    mediaRepository = mediaRepository,
                                    onOpenBoard = { selected ->
                                        boardLibraryStore.visit(selected.id, allowHistory = navigationState.historyEnabled)
                                        selectedBoard = selected
                                    },
                                    openCatalogRequest = openCatalogRequest,
                                    onCatalogRequestConsumed = { openCatalogRequest = 0 },
                                    reselectSignal = favoritesReselectionSignal,
                                    onReselectionConsumed = { favoritesReselectionSignal = 0 },
                                    onOpenThread = { selected, thread ->
                                        boardLibraryStore.visit(selected.id, allowHistory = navigationState.historyEnabled)
                                        threadLibraryStore.visitThread(selected.id, thread.id, thread.title,
                                            allowHistory = navigationState.historyEnabled)
                                        selectedBoard = selected
                                        selectedThread = thread.id
                                        returnToFavoritesFeed = true
                                    }
                                )
                                AppTab.MEDIA -> MediaLibraryScreen(
                                    savedMediaStore, threadLibraryStore, threadRepository, mediaRepository,
                                    offlineArchiveStore, openMyPost
                                )
                                AppTab.BOOKMARKS -> ThreadLibraryScreen(
                                    threadLibraryStore,
                                    threadRepository,
                                    onBack = null,
                                    onOpenThread = openLibraryThread,
                                    initialSection = "BOOKMARKS",
                                    showSectionTabs = true,
                                    archiveStore = offlineArchiveStore,
                                    downloadManager = offlineDownloadManager,
                                    myPostsStore = myPostsStore,
                                    onOpenMyPost = openMyPost,
                                    collectionsStore = threadCollectionsStore,
                                    onOpenCollections = { showThreadCollections = true }
                                )
                                AppTab.HISTORY -> ThreadLibraryScreen(
                                    threadLibraryStore,
                                    threadRepository,
                                    onBack = null,
                                    onOpenThread = openLibraryThread,
                                    initialSection = "HISTORY",
                                    showSectionTabs = false,
                                    myPostsStore = myPostsStore,
                                    onOpenMyPost = openMyPost,
                                    collectionsStore = threadCollectionsStore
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
            if (locked) {
                ReaderTheme {
                    androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                        androidx.compose.foundation.layout.Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                        ) {
                            Text("24chan заблокирован", style = MaterialTheme.typography.titleLarge)
                            androidx.compose.material3.Button(
                                onClick = { promptUnlock() },
                                modifier = Modifier.padding(top = 16.dp)
                            ) { Text("Разблокировать") }
                        }
                    }
                }
            }
            }
        }
    }
}

private fun tabIcon(tab: AppTab) = when (tab) {
    AppTab.BOARDS -> androidx.compose.material.icons.Icons.Filled.GridView
    AppTab.FAVORITES -> androidx.compose.material.icons.Icons.Filled.Star
    AppTab.MEDIA -> androidx.compose.material.icons.Icons.Filled.PhotoLibrary
    AppTab.BOOKMARKS -> androidx.compose.material.icons.Icons.Filled.MenuBook
    AppTab.HISTORY -> androidx.compose.material.icons.Icons.Filled.History
    AppTab.SETTINGS -> androidx.compose.material.icons.Icons.Filled.Tune
}

private val boardStateSaver = androidx.compose.runtime.saveable.Saver<Board?, List<String>>(
    save = { board ->
        board?.let { listOf(it.id, it.name, it.category, it.info, it.service.name, it.isNsfw.toString(), it.supportsLikes.toString()) } ?: emptyList()
    },
    restore = { saved ->
        if (saved.size < 7) null else Board(
            id = saved[0], name = saved[1], category = saved[2], info = saved[3],
            service = BoardService.valueOf(saved[4]), isNsfw = saved[5].toBoolean(), supportsLikes = saved[6].toBoolean()
        )
    }
)
