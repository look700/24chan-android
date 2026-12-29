package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.compose.material.icons.automirrored.filled.ArrowBack

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Folder
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.data.ThreadBookmark
import app.chan24.android.data.ThreadCollectionsStore
import app.chan24.android.data.MyPostsStore
import app.chan24.android.data.MyPostEntry
import app.chan24.android.data.MyPostReplyEntry
import app.chan24.android.data.ThreadLibraryReducer
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.data.HttpStatusException
import app.chan24.android.domain.ThreadRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.collect
import java.text.DateFormat
import java.util.Date

private enum class ThreadLibrarySection { BOOKMARKS, DOWNLOADED, HISTORY }
private enum class HistorySubsection { HISTORY, MY_POSTS, REPLIES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadLibraryScreen(
    store: ThreadLibraryStore,
    threadRepository: ThreadRepository,
    onBack: (() -> Unit)? = null,
    onOpenThread: (String, Int, String) -> Unit,
    initialSection: String = "BOOKMARKS",
    showSectionTabs: Boolean = true,
    archiveStore: app.chan24.android.data.OfflineArchiveStore? = null,
    downloadManager: app.chan24.android.data.OfflineDownloadManager? = null,
    myPostsStore: MyPostsStore,
    onOpenMyPost: (String, Int, Int, String) -> Unit,
    collectionsStore: ThreadCollectionsStore,
    onOpenCollections: () -> Unit = {}
) {
    val state by store.state.collectAsStateWithLifecycle()
    val bookmarksListState = rememberLazyListState()
    val historyListState = rememberLazyListState()
    val myPostsListState = rememberLazyListState()
    val repliesListState = rememberLazyListState()
    val myPostsState by myPostsStore.state.collectAsStateWithLifecycle()
    val threadCollections by collectionsStore.collections.collectAsStateWithLifecycle()
    val archiveCount by produceState(archiveStore?.entries?.value?.size ?: 0, archiveStore) {
        archiveStore?.entries?.collect { value = it.size }
    }
    var section by rememberSaveable { mutableStateOf(if (initialSection == "HISTORY") ThreadLibrarySection.HISTORY else ThreadLibrarySection.BOOKMARKS) }
    var search by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var historySubsection by rememberSaveable { mutableStateOf(HistorySubsection.HISTORY) }
    var pendingHistoryClear by remember { mutableStateOf<HistorySubsection?>(null) }
    var selectedFolder by rememberSaveable { mutableStateOf("all") }
    var showCreateFolder by remember { mutableStateOf(false) }
    var newFolderName by rememberSaveable { mutableStateOf("") }
    var folderError by remember { mutableStateOf<String?>(null) }
    var selectingBookmarks by rememberSaveable { mutableStateOf(false) }
    var selectedBookmarkIds by remember { mutableStateOf(emptySet<String>()) }
    var confirmClearBookmarks by remember { mutableStateOf(false) }
    var confirmDeleteSelected by remember { mutableStateOf(false) }
    var folderMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var pendingFolderDelete by remember { mutableStateOf<String?>(null) }
    var folderToRename by remember { mutableStateOf<app.chan24.android.data.BookmarkFolder?>(null) }
    var renamedFolderName by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val appSettings = remember { SecurePrefs.open(context, "app-settings") }
    var sortMode by remember { mutableIntStateOf(appSettings.getInt("openThreadSort", 0).coerceIn(0, 2)) }
    var sectionSettingsRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(appSettings) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "threadsShowBookmarks" || key == "threadsShowDownloaded" || key == "historyShowHistory" || key == "historyShowMyPosts" || key == "historyShowReplies") sectionSettingsRevision++
        }
        appSettings.registerOnSharedPreferenceChangeListener(listener)
        onDispose { appSettings.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val showBookmarksSection = remember(sectionSettingsRevision) { appSettings.getBoolean("threadsShowBookmarks", true) }
    val showDownloadedSection = remember(sectionSettingsRevision) { appSettings.getBoolean("threadsShowDownloaded", true) }
    val showHistory = remember(sectionSettingsRevision) { appSettings.getBoolean("historyShowHistory", true) }
    val showMyPosts = remember(sectionSettingsRevision) { appSettings.getBoolean("historyShowMyPosts", true) }
    val showReplies = remember(sectionSettingsRevision) { appSettings.getBoolean("historyShowReplies", true) }
    val visibleHistorySections = remember(showHistory, showMyPosts, showReplies) {
        buildList {
            if (showHistory) add(HistorySubsection.HISTORY)
            if (showMyPosts) add(HistorySubsection.MY_POSTS)
            if (showReplies) add(HistorySubsection.REPLIES)
        }.ifEmpty { listOf(HistorySubsection.HISTORY) }
    }
    var privacyRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(appSettings) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "paranoia") privacyRevision++
        }
        appSettings.registerOnSharedPreferenceChangeListener(listener)
        onDispose { appSettings.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val paranoia = remember(privacyRevision) { appSettings.getBoolean("paranoia", false) }
    var refreshing by remember { mutableStateOf(false) }
    var lastActivityRefresh by remember { mutableStateOf(0L) }
    val refreshScope = rememberCoroutineScope()

    suspend fun checkBookmarks(force: Boolean) {
        if (section != ThreadLibrarySection.BOOKMARKS || refreshing || paranoia) return
        val now = System.currentTimeMillis()
        if (!force && now - lastActivityRefresh < 900_000L) return
        refreshing = true
        try {
            val targets = store.state.value.bookmarks.filter { bookmark ->
                force || bookmark.lastCheckedEpochMillis == null ||
                    now - bookmark.lastCheckedEpochMillis >= 900_000L
            }
            val gate = Semaphore(2)
            coroutineScope {
                targets.forEach { bookmark ->
                    launch {
                        gate.withPermit {
                            try {
                                val snapshot = threadRepository.loadThread(bookmark.boardId, bookmark.number)
                                store.updateBookmarkActivity(bookmark.boardId, bookmark.number, snapshot.posts)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                val safeError = when (error) {
                                    is app.chan24.android.data.HttpStatusException -> "HTTP ${error.statusCode}"
                                    is java.io.IOException -> "ошибка сети"
                                    else -> error.javaClass.simpleName
                                }
                                app.chan24.android.data.AppLog.add(
                                    "Закладки", "${bookmark.boardId}/${bookmark.number} · $safeError"
                                )
                            }
                        }
                    }
                }
            }
        } finally {
            refreshing = false
            lastActivityRefresh = System.currentTimeMillis()
        }
    }
    LaunchedEffect(section, paranoia) { checkBookmarks(force = false) }
    LaunchedEffect(sortMode) {
        appSettings.edit().putInt("openThreadSort", sortMode).apply()
    }
    LaunchedEffect(visibleHistorySections, historySubsection) {
        if (historySubsection !in visibleHistorySections) historySubsection = visibleHistorySections.first()
        if (!showHistory && !showMyPosts && !showReplies) {
            appSettings.edit().putBoolean("historyShowHistory", true).apply()
            historySubsection = HistorySubsection.HISTORY
        }
    }
    LaunchedEffect(showSectionTabs, showBookmarksSection, showDownloadedSection) {
        if (!showSectionTabs) return@LaunchedEffect
        if (!showBookmarksSection && !showDownloadedSection) {
            appSettings.edit().putBoolean("threadsShowBookmarks", true).apply()
            section = ThreadLibrarySection.BOOKMARKS
        } else if (section == ThreadLibrarySection.BOOKMARKS && !showBookmarksSection) {
            section = ThreadLibrarySection.DOWNLOADED
        } else if (section == ThreadLibrarySection.DOWNLOADED && !showDownloadedSection) {
            section = ThreadLibrarySection.BOOKMARKS
        }
    }
    LaunchedEffect(state.bookmarks) {
        selectedBookmarkIds = selectedBookmarkIds.intersect(state.bookmarks.mapTo(mutableSetOf()) { it.id })
    }
    LaunchedEffect(search, selectedFolder, section) {
        selectingBookmarks = false
        selectedBookmarkIds = emptySet()
    }

    val query = search.trim()
    val filteredBookmarks = remember(state.bookmarks, state.folderAssignments, selectedFolder, query) {
        state.bookmarks.filter { bookmark ->
            val assigned = state.folderAssignments[bookmark.id]
            val folderMatches = when (selectedFolder) {
                "all" -> true
                "unfiled" -> assigned == null
                else -> assigned == selectedFolder
            }
            folderMatches && (query.isEmpty() || bookmark.title.contains(query, true) ||
                bookmark.boardId.contains(query, true) || threadBoardLabel(bookmark.boardId).contains(query, true) ||
                bookmark.number.toString().contains(query))
        }
    }
    val visibleBookmarks = remember(filteredBookmarks, sortMode) {
        ThreadLibraryReducer.sortedBookmarks(filteredBookmarks, sortMode)
    }
    val visibleMyPosts = remember(myPostsState.entries, query) {
        myPostsState.entries.filter { entry ->
            query.isEmpty() || entry.boardId.contains(query, true) || threadBoardLabel(entry.boardId).contains(query, true) ||
                entry.number.toString().contains(query) || entry.threadNumber.toString().contains(query)
        }
    }
    val visibleReplies = remember(myPostsState.replies, query) {
        myPostsState.replies.filter { entry ->
            query.isEmpty() || entry.boardId.contains(query, true) || threadBoardLabel(entry.boardId).contains(query, true) ||
                entry.replyNumber.toString().contains(query) || entry.targetPostNumber.toString().contains(query) ||
                entry.threadNumber.toString().contains(query)
        }
    }
    val visibleHistory = remember(state.history, query) {
        state.history.filter { entry ->
            query.isEmpty() || entry.title.contains(query, true) ||
                entry.boardId.contains(query, true) || entry.number.toString().contains(query)
        }
    }

    Scaffold(topBar = {
        CenterAlignedTopAppBar(
            title = {
                Text(if (showSectionTabs) "Треды" else "История", fontWeight = FontWeight.SemiBold)
            },
            navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") } },
            actions = {
                if (section == ThreadLibrarySection.BOOKMARKS) {
                    if (selectingBookmarks) {
                        Box {
                            IconButton(onClick = { folderMenuExpanded = true }) {
                                Icon(androidx.compose.material.icons.Icons.Filled.MoreVert, contentDescription = "Действия с выбранными")
                            }
                            ModernDropdownMenu(expanded = folderMenuExpanded, onDismissRequest = { folderMenuExpanded = false }) {
                                ModernDropdownMenuItem(text = { Text("Выбрать все на экране") }, onClick = {
                                    selectedBookmarkIds = visibleBookmarks.mapTo(mutableSetOf()) { it.id }
                                    folderMenuExpanded = false
                                })
                                ModernDropdownMenuItem(text = { Text("Снять выделение") }, enabled = selectedBookmarkIds.isNotEmpty(), onClick = {
                                    selectedBookmarkIds = emptySet(); folderMenuExpanded = false
                                })
                                HorizontalDivider()
                                ModernDropdownMenuItem(text = { Text("Без папки") }, onClick = {
                                    store.assignBookmarks(selectedBookmarkIds, null)
                                    selectingBookmarks = false; selectedBookmarkIds = emptySet(); folderMenuExpanded = false
                                })
                                state.folders.forEach { folder ->
                                    ModernDropdownMenuItem(text = { Text("В папку: ${folder.name}") }, onClick = {
                                        store.assignBookmarks(selectedBookmarkIds, folder.id)
                                        selectedFolder = folder.id
                                        selectingBookmarks = false; selectedBookmarkIds = emptySet(); folderMenuExpanded = false
                                    })
                                }
                                if (threadCollections.isNotEmpty()) {
                                    HorizontalDivider()
                                    threadCollections.forEach { collection ->
                                        ModernDropdownMenuItem(
                                            text = { Text("В подборку: ${collection.name}") },
                                            enabled = selectedBookmarkIds.isNotEmpty(),
                                            onClick = {
                                                collectionsStore.addBookmarks(
                                                    collection.id,
                                                    state.bookmarks.filter { it.id in selectedBookmarkIds }
                                                )
                                                selectingBookmarks = false
                                                selectedBookmarkIds = emptySet()
                                                folderMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                                HorizontalDivider()
                                ModernDropdownMenuItem(text = { Text("Удалить выбранные") }, enabled = selectedBookmarkIds.isNotEmpty(), onClick = {
                                    confirmDeleteSelected = true; folderMenuExpanded = false
                                })
                            }
                        }
                        TextButton(onClick = { selectingBookmarks = false; selectedBookmarkIds = emptySet() }) { Text("Готово") }
                    } else {
                        Box {
                            IconButton(onClick = { folderMenuExpanded = true }) {
                                Icon(androidx.compose.material.icons.Icons.Filled.Folder, contentDescription = "Папки и подборки")
                            }
                            ModernDropdownMenu(expanded = folderMenuExpanded, onDismissRequest = { folderMenuExpanded = false }) {
                                ModernDropdownMenuItem(text = { Text("Подборки") }, onClick = {
                                    onOpenCollections()
                                    folderMenuExpanded = false
                                })
                                HorizontalDivider()
                                ModernDropdownMenuItem(text = { Text("Все закладки") }, onClick = {
                                    selectedFolder = "all"; folderMenuExpanded = false
                                })
                                ModernDropdownMenuItem(text = { Text("Без папки") }, onClick = {
                                    selectedFolder = "unfiled"; folderMenuExpanded = false
                                })
                                state.folders.forEach { folder ->
                                    ModernDropdownMenuItem(text = { Text(folder.name) }, onClick = {
                                        selectedFolder = folder.id; folderMenuExpanded = false
                                    })
                                }
                                HorizontalDivider()
                                ModernDropdownMenuItem(text = { Text("Создать папку") }, onClick = {
                                    newFolderName = ""
                                    showCreateFolder = true
                                    folderError = null
                                    folderMenuExpanded = false
                                })
                                state.folders.forEach { folder ->
                                    ModernDropdownMenuItem(text = { Text("Переименовать: ${folder.name}") }, onClick = {
                                        folderToRename = folder
                                        renamedFolderName = folder.name
                                        folderError = null
                                        folderMenuExpanded = false
                                    })
                                    ModernDropdownMenuItem(text = { Text("Удалить папку: ${folder.name}") }, onClick = {
                                        pendingFolderDelete = folder.id; folderMenuExpanded = false
                                    })
                                }
                            }
                        }
                        Box {
                            IconButton(onClick = { sortMenuExpanded = true }) {
                                Icon(androidx.compose.material.icons.Icons.Filled.Sort, contentDescription = "Сортировка")
                            }
                            ModernDropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                                listOf("Недавно добавленные", "Сначала с новыми ответами", "По последней активности")
                                    .forEachIndexed { index, label ->
                                        ModernDropdownMenuItem(text = { Text(if (sortMode == index) "✓ $label" else label) }, onClick = {
                                            sortMode = index; sortMenuExpanded = false
                                        })
                                    }
                            }
                        }
                        TextButton(
                            onClick = { selectingBookmarks = true; selectedBookmarkIds = emptySet() },
                            enabled = state.bookmarks.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) { Text("Выбрать") }
                        IconButton(
                            onClick = { confirmClearBookmarks = true },
                            enabled = state.bookmarks.isNotEmpty()
                        ) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Delete, contentDescription = "Очистить закладки")
                        }
                    }
                } else if (section == ThreadLibrarySection.HISTORY) {
                    val canClear = when (historySubsection) {
                        HistorySubsection.HISTORY -> state.history.isNotEmpty()
                        HistorySubsection.MY_POSTS -> myPostsState.entries.isNotEmpty()
                        HistorySubsection.REPLIES -> myPostsState.replies.isNotEmpty()
                    }
                    IconButton(onClick = {
                        if (historySubsection == HistorySubsection.HISTORY) store.clearHistory()
                        else pendingHistoryClear = historySubsection
                    }, enabled = canClear) {
                        Icon(androidx.compose.material.icons.Icons.Filled.Delete, contentDescription = "Очистить")
                    }
                }
                if (showSectionTabs || section == ThreadLibrarySection.HISTORY) {
                    IconButton(onClick = {
                        searchExpanded = !searchExpanded
                        if (!searchExpanded) search = ""
                    }) {
                        Icon(
                            if (searchExpanded) androidx.compose.material.icons.Icons.Filled.Close
                            else androidx.compose.material.icons.Icons.Filled.Search,
                            contentDescription = "Поиск"
                        )
                    }
                }
            }
        )
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (!showSectionTabs && section == ThreadLibrarySection.HISTORY && visibleHistorySections.size > 1) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    visibleHistorySections.forEachIndexed { index, item ->
                        SegmentedButton(
                            selected = historySubsection == item,
                            onClick = { historySubsection = item },
                            shape = SegmentedButtonDefaults.itemShape(index, visibleHistorySections.size)
                        ) { Text(when (item) {
                            HistorySubsection.HISTORY -> "История"
                            HistorySubsection.MY_POSTS -> "Мои посты"
                            HistorySubsection.REPLIES -> "Ответы"
                        }) }
                    }
                }
            }
            if (showSectionTabs && showBookmarksSection && showDownloadedSection) {
                SingleChoiceSegmentedButtonRow(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    SegmentedButton(
                        selected = section == ThreadLibrarySection.BOOKMARKS,
                        onClick = { section = ThreadLibrarySection.BOOKMARKS; search = ""; searchExpanded = false },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        label = { Text("Закладки") }
                    )
                    SegmentedButton(
                        selected = section == ThreadLibrarySection.DOWNLOADED,
                        onClick = { section = ThreadLibrarySection.DOWNLOADED; search = ""; searchExpanded = false },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        label = { Text("Скачанные") }
                    )
                }
            }
            if (searchExpanded && (showSectionTabs || section == ThreadLibrarySection.HISTORY)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).height(52.dp),
                    singleLine = true,
                    placeholder = { Text(when (section) {
                        ThreadLibrarySection.BOOKMARKS -> "Поиск по закладкам"
                        ThreadLibrarySection.DOWNLOADED -> "Поиск по скачанным тредам"
                        ThreadLibrarySection.HISTORY -> when (historySubsection) {
                            HistorySubsection.HISTORY -> "Поиск по истории"
                            HistorySubsection.MY_POSTS -> "Поиск по своим постам"
                            HistorySubsection.REPLIES -> "Поиск по ответам"
                        }
                    }) },
                    trailingIcon = {
                        IconButton(onClick = { search = ""; searchExpanded = false }) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Закрыть поиск")
                        }
                    }
                )
            }
            if (section == ThreadLibrarySection.BOOKMARKS) {
                PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = { refreshScope.launch { checkBookmarks(force = true) } },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    if (visibleBookmarks.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyLibraryState(if (state.bookmarks.isEmpty()) "Закладок пока нет" else "Ничего не найдено")
                        }
                    } else {
                        Box(Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = bookmarksListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(visibleBookmarks, key = ThreadBookmark::id) { bookmark ->
                                BookmarkRow(
                                    bookmark, state.folderAssignments[bookmark.id], state.folders,
                                    onOpen = { onOpenThread(bookmark.boardId, bookmark.number, bookmark.title) },
                                    onRemove = { store.removeBookmarks(setOf(bookmark.id)) },
                                    onAssign = { store.assignBookmarks(setOf(bookmark.id), it) },
                                    selectionMode = selectingBookmarks,
                                    selected = bookmark.id in selectedBookmarkIds,
                                    onToggleSelection = {
                                        selectedBookmarkIds = if (bookmark.id in selectedBookmarkIds)
                                            selectedBookmarkIds - bookmark.id else selectedBookmarkIds + bookmark.id
                                    }
                                )
                            }
                        }
                        FastScrollArrows(bookmarksListState)
                        }
                    }
                }
            } else if (section == ThreadLibrarySection.HISTORY) {
                Box(Modifier.fillMaxSize()) {
                when (historySubsection) {
                    HistorySubsection.HISTORY -> {
                        if (visibleHistory.isEmpty()) {
                            EmptyLibraryState(if (state.history.isEmpty()) "История пока пуста" else "Ничего не найдено")
                        } else {
                            LazyColumn(state = historyListState, modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(visibleHistory, key = { it.id }) { entry ->
                                    ElevatedCard(Modifier.fillMaxWidth()) {
                                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f).clickable {
                                                onOpenThread(entry.boardId, entry.number, entry.title)
                                            }) {
                                                Text(threadBoardLabel(entry.boardId) + " · № ${entry.number}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary)
                                                Text(entry.title, style = MaterialTheme.typography.bodyLarge)
                                                Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.visitedAtEpochMillis)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            TextButton(onClick = { store.removeHistory(setOf(entry.id)) }) { Text("Убрать") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    HistorySubsection.MY_POSTS -> {
                        if (visibleMyPosts.isEmpty()) {
                            EmptyLibraryState(if (myPostsState.entries.isEmpty()) "Своих постов пока нет" else "Ничего не найдено")
                        } else {
                            LazyColumn(state = myPostsListState, modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(visibleMyPosts, key = { it.id }) { entry ->
                                    ElevatedCard(Modifier.fillMaxWidth()) {
                                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f).clickable {
                                                onOpenMyPost(entry.boardId, entry.threadNumber, entry.number, "Мой пост №${entry.number}")
                                            }) {
                                                Text(threadBoardLabel(entry.boardId) + " · № ${entry.number}",
                                                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                                Text("Открыть тред на своём посте", style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            TextButton(onClick = { myPostsStore.remove(entry) }) { Text("Убрать") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    HistorySubsection.REPLIES -> {
                        if (visibleReplies.isEmpty()) {
                            EmptyLibraryState(if (myPostsState.replies.isEmpty()) "Ответов пока нет" else "Ничего не найдено")
                        } else {
                            LazyColumn(state = repliesListState, modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(visibleReplies, key = { it.id }) { entry ->
                                    ElevatedCard(Modifier.fillMaxWidth()) {
                                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f).clickable {
                                                onOpenMyPost(entry.boardId, entry.threadNumber, entry.replyNumber,
                                                    "Ответ на мой пост №${entry.targetPostNumber}")
                                            }) {
                                                Text(threadBoardLabel(entry.boardId) + " · Ответ №${entry.replyNumber}",
                                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                                Text("Ответ на мой пост №${entry.targetPostNumber}",
                                                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                                Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.timestamp)),
                                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                TextButton(onClick = {
                                                    onOpenMyPost(entry.boardId, entry.threadNumber, entry.targetPostNumber,
                                                        "Мой пост №${entry.targetPostNumber}")
                                                }) { Text("Мой пост") }
                                                TextButton(onClick = { myPostsStore.removeReply(entry) }) { Text("Убрать") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                when (historySubsection) {
                    HistorySubsection.HISTORY -> FastScrollArrows(historyListState)
                    HistorySubsection.MY_POSTS -> FastScrollArrows(myPostsListState)
                    HistorySubsection.REPLIES -> FastScrollArrows(repliesListState)
                }
                }
            } else {
                if (archiveStore != null && downloadManager != null) {
                    OfflineArchiveManagementScreen(
                        archiveStore = archiveStore,
                        downloadManager = downloadManager,
                        onBack = {},
                        onOpenThread = onOpenThread,
                        showTopBar = false,
                        searchQuery = search
                    )
                } else {
                    EmptyLibraryState("Раздел скачанных тредов недоступен")
                }
            }
        }
    }


    pendingHistoryClear?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingHistoryClear = null },
            title = { Text(if (target == HistorySubsection.MY_POSTS) "Очистить список своих постов?" else "Очистить найденные ответы?") },
            text = { Text("Это действие нельзя отменить.") },
            confirmButton = {
                TextButton(onClick = {
                    if (target == HistorySubsection.MY_POSTS) myPostsStore.clear() else myPostsStore.clearReplies()
                    pendingHistoryClear = null
                }) { Text("Очистить") }
            },
            dismissButton = { TextButton(onClick = { pendingHistoryClear = null }) { Text("Отмена") } }
        )
    }
    if (confirmClearBookmarks) AlertDialog(
        onDismissRequest = { confirmClearBookmarks = false },
        title = { Text("Удалить все закладки?") },
        text = { Text("Будут удалены только закладки. Скачанные копии тредов останутся.") },
        confirmButton = {
            TextButton(onClick = {
                store.removeBookmarks(state.bookmarks.mapTo(mutableSetOf()) { it.id })
                confirmClearBookmarks = false
            }) { Text("Удалить все") }
        },
        dismissButton = { TextButton(onClick = { confirmClearBookmarks = false }) { Text("Отмена") } }
    )
    if (confirmDeleteSelected) AlertDialog(
        onDismissRequest = { confirmDeleteSelected = false },
        title = { Text("Удалить выбранные закладки?") },
        text = { Text("Будут удалены только закладки. Скачанные копии тредов останутся.") },
        confirmButton = {
            TextButton(onClick = {
                store.removeBookmarks(selectedBookmarkIds)
                selectedBookmarkIds = emptySet()
                selectingBookmarks = false
                confirmDeleteSelected = false
            }) { Text("Удалить (${selectedBookmarkIds.size})") }
        },
        dismissButton = { TextButton(onClick = { confirmDeleteSelected = false }) { Text("Отмена") } }
    )
    pendingFolderDelete?.let { folderId ->
        AlertDialog(
            onDismissRequest = { pendingFolderDelete = null },
            title = { Text("Удалить папку?") },
            text = { Text("Закладки останутся в общем списке, просто перестанут быть распределены по папкам.") },
            confirmButton = {
                TextButton(onClick = {
                    store.deleteFolder(folderId)
                    if (selectedFolder == folderId) selectedFolder = "all"
                    pendingFolderDelete = null
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { pendingFolderDelete = null }) { Text("Отмена") } }
        )
    }
    folderToRename?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderToRename = null },
            title = { Text("Переименовать папку") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = renamedFolderName, onValueChange = { renamedFolderName = it },
                        singleLine = true, label = { Text("Название папки") })
                    folderError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (store.renameFolder(folder.id, renamedFolderName)) {
                        folderError = null
                        folderToRename = null
                    } else {
                        folderError = "Название должно быть непустым и уникальным"
                    }
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { folderToRename = null }) { Text("Отмена") } }
        )
    }
    if (showCreateFolder) {
        AlertDialog(
            onDismissRequest = { showCreateFolder = false },
            title = { Text("Новая папка закладок") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = newFolderName, onValueChange = { newFolderName = it },
                        singleLine = true, label = { Text("Название") })
                    folderError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (store.createFolder(newFolderName) == null) {
                        folderError = "Название пустое или такая папка уже существует"
                    } else {
                        newFolderName = ""
                        showCreateFolder = false
                    }
                }) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { showCreateFolder = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun BookmarkRow(
    bookmark: ThreadBookmark,
    assignedFolderId: String?,
    folders: List<app.chan24.android.data.BookmarkFolder>,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onAssign: (String?) -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelection: () -> Unit = {}
) {
    var menuExpanded by remember(bookmark.id) { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selectionMode) Checkbox(checked = selected, onCheckedChange = { onToggleSelection() })
            Column(Modifier.weight(1f).clickable(onClick = if (selectionMode) onToggleSelection else onOpen)) {
                Text(threadBoardLabel(bookmark.boardId) + " · № ${bookmark.number}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                Text(bookmark.title, style = MaterialTheme.typography.bodyLarge)
                bookmark.lastActivityEpochMillis?.let { activity ->
                    Text("Активность: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(activity)),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (bookmark.unreadCount > 0) {
                    Text("Новых ответов: ${bookmark.unreadCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary)
                }
                if (assignedFolderId != null) {
                    Text(folders.firstOrNull { it.id == assignedFolderId }?.name.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!selectionMode) {
                Box {
                    TextButton(onClick = { menuExpanded = true }) { Text("Папка") }
                    ModernDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        ModernDropdownMenuItem(text = { Text("Без папки") }, onClick = {
                            onAssign(null); menuExpanded = false
                        })
                        folders.forEach { folder ->
                            ModernDropdownMenuItem(text = { Text(folder.name) }, onClick = {
                                onAssign(folder.id); menuExpanded = false
                            })
                        }
                    }
                }
                TextButton(onClick = onRemove) { Text("Удалить") }
            }
        }
    }
}

@Composable
private fun EmptyLibraryState(message: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


private fun threadBoardLabel(boardId: String): String =
    if (boardId.startsWith("4:")) "4chan /${boardId.removePrefix("4:")}/" else "/${boardId}/"
