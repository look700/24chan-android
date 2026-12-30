package app.chan24.android

import app.chan24.android.data.SecurePrefs
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
    private var incomingTarget by mutableStateOf<app.chan24.android.domain.IncomingTarget?>(null)

    private fun handleIncomingIntent(intent: android.content.Intent?) {
        intent ?: return
        val target = when (intent.action) {
            android.content.Intent.ACTION_VIEW -> intent.data?.let {
                app.chan24.android.domain.IncomingLink.parse(it.scheme, it.host, it.path, it.fragment)
            }
            android.content.Intent.ACTION_SEND ->
                app.chan24.android.domain.IncomingLink.parseSharedText(intent.getStringExtra(android.content.Intent.EXTRA_TEXT))
            else -> null
        }
        if (target != null) incomingTarget = target
        // Consumed: a rotation or process restore must not reopen it.
        intent.action = null
        intent.data = null
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }
    private var unlocking = false
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "paranoia" || key == app.chan24.android.data.BookmarkNotifier.KEY_ENABLED) app.chan24.android.data.BookmarkNotifier.sync(applicationContext)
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
                val metadataCleared = SecurePrefs.open(this, "thread-http-cache-metadata").edit().clear().commit()
                val playbackMemoryCleared = SecurePrefs.open(this, "playback-memory").edit().clear().commit()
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

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android-native: keep a playing full-screen video visible when the user presses Home.
        if (app.chan24.android.presentation.VideoPlaybackSignal.fullScreenPlaying && !locked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                enterPictureInPictureMode(
                    android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()
                )
            }
        }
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
        if (savedInstanceState == null) handleIncomingIntent(intent)
        app.chan24.android.data.BookmarkNotifier.sync(applicationContext)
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
            // Each bottom tab owns an independent route, just like the iOS NavigationStacks.
            var tabRoutes by rememberSaveable(stateSaver = tabRouteSnapshotsSaver) {
                mutableStateOf(emptyMap<String, TabRouteSnapshot>())
            }

            fun captureCurrentRoute() = TabRouteSnapshot(
                selectedBoard = selectedBoard,
                selectedThread = selectedThread,
                settingsCategory = settingsCategory,
                showThreadCollections = showThreadCollections,
                returnToCollectionsAfterReader = returnToCollectionsAfterReader,
                returnToFavoritesFeed = returnToFavoritesFeed,
                readerOpenedFromLibrary = readerOpenedFromLibrary,
                readerReturnTab = readerReturnTab,
                readerReturnSettingsCategory = readerReturnSettingsCategory,
                pendingTargetPost = pendingTargetPost
            )

            fun applyRoute(route: TabRouteSnapshot?) {
                val restored = route ?: TabRouteSnapshot()
                selectedBoard = restored.selectedBoard
                selectedThread = restored.selectedThread
                settingsCategory = restored.settingsCategory
                showThreadCollections = restored.showThreadCollections
                returnToCollectionsAfterReader = restored.returnToCollectionsAfterReader
                returnToFavoritesFeed = restored.returnToFavoritesFeed
                readerOpenedFromLibrary = restored.readerOpenedFromLibrary
                readerReturnTab = restored.readerReturnTab
                readerReturnSettingsCategory = restored.readerReturnSettingsCategory
                pendingTargetPost = restored.pendingTargetPost
            }

            fun switchTab(tab: AppTab) {
                if (tab == selectedTab) return
                tabRoutes = tabRoutes + (selectedTab.name to captureCurrentRoute())
                applyRoute(tabRoutes[tab.name])
                selectedTab = tab
            }

            fun resetCurrentTabRoute() {
                applyRoute(null)
                tabRoutes = tabRoutes + (selectedTab.name to TabRouteSnapshot())
            }

            LaunchedEffect(selectedTab, selectedBoard, selectedThread, settingsCategory,
                showThreadCollections, returnToCollectionsAfterReader, returnToFavoritesFeed,
                readerOpenedFromLibrary, readerReturnTab, readerReturnSettingsCategory, pendingTargetPost) {
                tabRoutes = tabRoutes + (selectedTab.name to captureCurrentRoute())
            }

            LaunchedEffect(selectedTab, visibleTabs) {
                if (selectedTab !in visibleTabs) {
                    val fallback = visibleTabs.firstOrNull() ?: AppTab.BOARDS
                    applyRoute(tabRoutes[fallback.name])
                    selectedTab = fallback
                }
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

            val pendingIncoming = incomingTarget
            LaunchedEffect(pendingIncoming) {
                when (pendingIncoming) {
                    is app.chan24.android.domain.IncomingTarget.Thread -> {
                        incomingTarget = null
                        openLibraryThread(pendingIncoming.boardId, pendingIncoming.number, "Тред ${pendingIncoming.number}")
                        pendingTargetPost = pendingIncoming.post
                    }
                    is app.chan24.android.domain.IncomingTarget.Tab -> {
                        incomingTarget = null
                        settingsCategory = null
                        showThreadCollections = false
                        selectedBoard = null
                        selectedThread = 0
                        if (pendingIncoming.tab in visibleTabs) selectedTab = pendingIncoming.tab
                    }
                    null -> Unit
                }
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
                            NavigationBar(modifier = Modifier.height(64.dp)) {
                                visibleTabs.forEach { tab ->
                                    NavigationBarItem(
                                        selected = selectedTab == tab,
                                        onClick = {
                                            if (selectedTab == tab) {
                                                if (tab == AppTab.BOARDS) boardReselectionSignal++
                                                if (navigationState.reselectTabReturnsToRoot) {
                                                    if (tab == AppTab.FAVORITES) favoritesReselectionSignal++
                                                    resetCurrentTabRoute()
                                                }
                                            } else {
                                                switchTab(tab)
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
                        val twoPaneWidth = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840
                        // Keep rememberSaveable and list scroll state of every screen while it is not on top (iOS keeps a NavigationStack per tab).
                        val screenKey = when {
                            showThreadCollections -> "threadCollections"
                            settingsCategory != null -> "settings:$settingsCategory"
                            board != null && selectedThread > 0 && !twoPaneWidth -> "reader:${board.id}:$selectedThread"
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
                        val readerPane: @Composable (Board) -> Unit = { board ->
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
                        val catalogPane: @Composable (Board) -> Unit = { board ->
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
                            }, selectedThreadId = if (twoPaneWidth) selectedThread else 0)
                        }
                        val twoPane = twoPaneWidth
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
                                onOpenMediaLibrary = { switchTab(AppTab.MEDIA) }
                            )
                            board != null && twoPane -> Row(Modifier.fillMaxSize()) {
                                // Android-native adaptation: tablets and landscape show the catalog and the thread side by side.
                                Box(Modifier.weight(0.38f).fillMaxHeight()) {
                                    saveableStateHolder.SaveableStateProvider("pane-catalog:${board.id}") { catalogPane(board) }
                                }
                                androidx.compose.material3.VerticalDivider()
                                Box(Modifier.weight(0.62f).fillMaxHeight()) {
                                    if (selectedThread > 0) {
                                        saveableStateHolder.SaveableStateProvider("pane-reader:${board.id}:$selectedThread") { readerPane(board) }
                                    } else {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Text("Выберите тред", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                            board != null && selectedThread > 0 -> readerPane(board)
                            board != null -> catalogPane(board)
                            else -> when (selectedTab) {
                                AppTab.BOARDS -> BoardCatalogScreen(
                                    boardViewModel, boardLibraryStore,
                                    onBoardClick = { selected ->
                                        boardLibraryStore.visit(selected.id, allowHistory = navigationState.historyEnabled)
                                        selectedBoard = selected
                                    },
                                    onOpenCombinedCatalog = { switchTab(AppTab.FAVORITES); openCatalogRequest++ },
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

private data class TabRouteSnapshot(
    val selectedBoard: Board? = null,
    val selectedThread: Int = 0,
    val settingsCategory: String? = null,
    val showThreadCollections: Boolean = false,
    val returnToCollectionsAfterReader: Boolean = false,
    val returnToFavoritesFeed: Boolean = false,
    val readerOpenedFromLibrary: Boolean = false,
    val readerReturnTab: AppTab = AppTab.BOOKMARKS,
    val readerReturnSettingsCategory: String? = null,
    val pendingTargetPost: Int = 0
)

private val tabRouteSnapshotsSaver = androidx.compose.runtime.saveable.Saver<
    Map<String, TabRouteSnapshot>, Map<String, List<String>>
>(
    save = { routes ->
        routes.mapValues { (_, route) ->
            val board = route.selectedBoard
            listOf(
                board?.id.orEmpty(), board?.name.orEmpty(), board?.category.orEmpty(),
                board?.info.orEmpty(), board?.service?.name.orEmpty(),
                board?.isNsfw?.toString().orEmpty(), board?.supportsLikes?.toString().orEmpty(),
                route.selectedThread.toString(), route.settingsCategory.orEmpty(),
                route.showThreadCollections.toString(), route.returnToCollectionsAfterReader.toString(),
                route.returnToFavoritesFeed.toString(), route.readerOpenedFromLibrary.toString(),
                route.readerReturnTab.name, route.readerReturnSettingsCategory.orEmpty(),
                route.pendingTargetPost.toString()
            )
        }
    },
    restore = { saved ->
        saved.mapValues { (_, values) ->
            val board = if (values.size >= 7 && values[0].isNotEmpty()) {
                runCatching {
                    Board(
                        id = values[0], name = values[1], category = values[2], info = values[3],
                        service = BoardService.valueOf(values[4]), isNsfw = values[5].toBoolean(),
                        supportsLikes = values[6].toBoolean()
                    )
                }.getOrNull()
            } else null
            TabRouteSnapshot(
                selectedBoard = board,
                selectedThread = values.getOrNull(7)?.toIntOrNull() ?: 0,
                settingsCategory = values.getOrNull(8)?.takeIf(String::isNotEmpty),
                showThreadCollections = values.getOrNull(9)?.toBoolean() ?: false,
                returnToCollectionsAfterReader = values.getOrNull(10)?.toBoolean() ?: false,
                returnToFavoritesFeed = values.getOrNull(11)?.toBoolean() ?: false,
                readerOpenedFromLibrary = values.getOrNull(12)?.toBoolean() ?: false,
                readerReturnTab = values.getOrNull(13)?.let { name ->
                    runCatching { AppTab.valueOf(name) }.getOrNull()
                } ?: AppTab.BOOKMARKS,
                readerReturnSettingsCategory = values.getOrNull(14)?.takeIf(String::isNotEmpty),
                pendingTargetPost = values.getOrNull(15)?.toIntOrNull() ?: 0
            )
        }
    }
)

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
