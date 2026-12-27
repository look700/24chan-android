package app.chan24.android.presentation

import androidx.compose.material.icons.automirrored.filled.ArrowBack

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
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
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.domain.ThreadRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.text.DateFormat
import java.util.Date

private enum class ThreadLibrarySection { BOOKMARKS, DOWNLOADED, HISTORY }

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
    downloadManager: app.chan24.android.data.OfflineDownloadManager? = null
) {
    val state by store.state.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf(if (initialSection == "HISTORY") ThreadLibrarySection.HISTORY else ThreadLibrarySection.BOOKMARKS) }
    var search by rememberSaveable { mutableStateOf("") }
    var selectedFolder by rememberSaveable { mutableStateOf("all") }
    var showCreateFolder by remember { mutableStateOf(false) }
    var newFolderName by rememberSaveable { mutableStateOf("") }
    var folderError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val appSettings = remember { context.getSharedPreferences("app-settings", android.content.Context.MODE_PRIVATE) }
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

    val query = search.trim()
    val visibleBookmarks = remember(state.bookmarks, state.folderAssignments, selectedFolder, query) {
        state.bookmarks.filter { bookmark ->
            val assigned = state.folderAssignments[bookmark.id]
            val folderMatches = when (selectedFolder) {
                "all" -> true
                "unfiled" -> assigned == null
                else -> assigned == selectedFolder
            }
            folderMatches && (query.isEmpty() || bookmark.title.contains(query, true) ||
                bookmark.boardId.contains(query, true) || bookmark.number.toString().contains(query))
        }
    }
    val visibleHistory = remember(state.history, query) {
        state.history.filter { entry ->
            query.isEmpty() || entry.title.contains(query, true) ||
                entry.boardId.contains(query, true) || entry.number.toString().contains(query)
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text(if (showSectionTabs) "Треды" else "История", fontWeight = FontWeight.SemiBold)
                    Text(
                        when (section) {
                            ThreadLibrarySection.BOOKMARKS -> "Закладки · ${state.bookmarks.size}"
                            ThreadLibrarySection.DOWNLOADED -> "Скачанные треды · ${archiveStore?.entries?.value?.size ?: 0}"
                            ThreadLibrarySection.HISTORY -> "История · ${state.history.size}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") } },
            actions = {
                if (section == ThreadLibrarySection.BOOKMARKS) {
                    TextButton(onClick = { showCreateFolder = true; folderError = null }) { Text("Новая папка") }
                } else if (section == ThreadLibrarySection.HISTORY) {
                    TextButton(onClick = store::clearHistory, enabled = state.history.isNotEmpty()) { Text("Очистить") }
                }
            }
        )
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (showSectionTabs) TabRow(
                selectedTabIndex = if (section == ThreadLibrarySection.BOOKMARKS) 0 else 1,
            ) {
                Tab(
                    selected = section == ThreadLibrarySection.BOOKMARKS,
                    onClick = { section = ThreadLibrarySection.BOOKMARKS },
                    text = { Text("Закладки") }
                )
                Tab(
                    selected = section == ThreadLibrarySection.DOWNLOADED,
                    onClick = { section = ThreadLibrarySection.DOWNLOADED },
                    text = { Text("Скачанные треды") }
                )
            }
            if (showSectionTabs || section == ThreadLibrarySection.HISTORY) OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                singleLine = true,
                label = { Text("Поиск по доске, теме или номеру") }
            )
            if (section == ThreadLibrarySection.BOOKMARKS) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selectedFolder == "all", { selectedFolder = "all" }, label = { Text("Все") })
                    FilterChip(selectedFolder == "unfiled", { selectedFolder = "unfiled" }, label = { Text("Без папки") })
                }
                if (state.folders.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        state.folders.forEach { folder ->
                            FilterChip(
                                selected = selectedFolder == folder.id,
                                onClick = { selectedFolder = folder.id },
                                label = { Text(folder.name) }
                            )
                        }
                    }
                }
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
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(visibleBookmarks, key = ThreadBookmark::id) { bookmark ->
                                BookmarkRow(bookmark, state.folderAssignments[bookmark.id], state.folders,
                                    onOpen = { onOpenThread(bookmark.boardId, bookmark.number, bookmark.title) },
                                    onRemove = { store.removeBookmarks(setOf(bookmark.id)) },
                                    onAssign = { store.assignBookmarks(setOf(bookmark.id), it) })
                            }
                        }
                    }
                }
            } else if (section == ThreadLibrarySection.HISTORY) {
                if (visibleHistory.isEmpty()) {
                    EmptyLibraryState(if (state.history.isEmpty()) "История пока пуста" else "Ничего не найдено")
                } else {
                    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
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
    onAssign: (String?) -> Unit
) {
    var menuExpanded by remember(bookmark.id) { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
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
            Box {
                TextButton(onClick = { menuExpanded = true }) { Text("Папка") }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("Без папки") }, onClick = {
                        onAssign(null); menuExpanded = false
                    })
                    folders.forEach { folder ->
                        DropdownMenuItem(text = { Text(folder.name) }, onClick = {
                            onAssign(folder.id); menuExpanded = false
                        })
                    }
                }
            }
            TextButton(onClick = onRemove) { Text("Удалить") }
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
