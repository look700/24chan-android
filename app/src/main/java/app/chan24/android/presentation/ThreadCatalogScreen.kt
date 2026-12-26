package app.chan24.android.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.domain.CatalogSort
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.ContentFilterStore
import app.chan24.android.data.SavedCatalogSearchStore
import app.chan24.android.data.ContentFilterEvaluator
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadCatalogScreen(boardId: String, boardName: String, viewModel: ThreadCatalogViewModel, libraryStore: ThreadLibraryStore, mediaRepository: MediaRepository, onBack: () -> Unit, onOpenThread: (app.chan24.android.domain.CatalogThread) -> Unit, onPostCreated: (Int) -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val library by libraryStore.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val settings = remember { context.getSharedPreferences("app-settings", android.content.Context.MODE_PRIVATE) }
    val contentFilterStore = remember { ContentFilterStore.getInstance(context) }
    val contentFilters by contentFilterStore.state.collectAsStateWithLifecycle()
    val savedSearchStore = remember { SavedCatalogSearchStore.getInstance(context) }
    val savedSearches by savedSearchStore.state.collectAsStateWithLifecycle()
    val autoRefreshCatalog = settings.getBoolean("autoRefreshCatalog", false)
    val slowConnection = settings.getBoolean("slowConnection", false)
    LaunchedEffect(autoRefreshCatalog, slowConnection, boardId) {
        if (autoRefreshCatalog && !slowConnection) {
            while (true) {
                delay(30_000)
                if (!viewModel.state.value.isLoading) viewModel.refresh()
            }
        }
    }
    var search by rememberSaveable(boardId) { mutableStateOf("") }
    var catalogGrid by remember(boardId) { mutableStateOf(settings.getBoolean("catalogGrid", false)) }
    var sortAscending by rememberSaveable(boardId) { mutableStateOf(settings.getBoolean("catalogSortAscending", false)) }
    var quickFilter by rememberSaveable(boardId) { mutableIntStateOf(settings.getInt("catalogQuickFilter", 0).coerceIn(0, 2)) }
    var optionsExpanded by remember { mutableStateOf(false) }
    var searchVisible by rememberSaveable(boardId) { mutableStateOf(false) }
    val catalogColumns = settings.getInt("catalogColumns", 2).coerceIn(2, 4)
    var composeVisible by rememberSaveable(boardId) { mutableStateOf(false) }
    val threads = remember(state.threads, state.sort, search, contentFilters, boardId, quickFilter, sortAscending, library.readProgress) {
        val evaluator = ContentFilterEvaluator(boardId, contentFilters)
        viewModel.visibleThreads(search, sortAscending)
            .filter { thread ->
                val visited = "$boardId/${thread.id}" in library.readProgress
                when (quickFilter) {
                    1 -> !visited
                    2 -> thread.attachments.isNotEmpty()
                    else -> true
                }
            }
            .filterNot(evaluator::isHidden)
    }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text(boardName, fontWeight = FontWeight.SemiBold)
                    Text("Каталог тредов · ${threads.size}", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") } },
            actions = {
                IconButton(onClick = { searchVisible = !searchVisible; if (!searchVisible) search = "" }) { Icon(Icons.Filled.Search, contentDescription = "Поиск") }
                IconButton(onClick = { composeVisible = true }) { Icon(Icons.Filled.Add, contentDescription = "Новый тред") }
                TextButton(onClick = {
                    catalogGrid = !catalogGrid
                    settings.edit().putBoolean("catalogGrid", catalogGrid).apply()
                }) { Text(if (catalogGrid) "Список" else "Сетка") }
                Box {
                    IconButton(onClick = { optionsExpanded = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Параметры каталога") }
                    DropdownMenu(expanded = optionsExpanded, onDismissRequest = { optionsExpanded = false }) {
                        listOf("Все треды", "Не открытые", "С медиа").forEachIndexed { index, title ->
                            DropdownMenuItem(
                                text = { Text((if (quickFilter == index) "✓ " else "") + title) },
                                onClick = {
                                    quickFilter = index
                                    settings.edit().putInt("catalogQuickFilter", index).apply()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(if (sortAscending) "Сначала новые / обратный порядок" else "Обратный порядок") },
                            onClick = {
                                sortAscending = !sortAscending
                                settings.edit().putBoolean("catalogSortAscending", sortAscending).apply()
                            }
                        )
                        if (search.isNotBlank()) {
                            DropdownMenuItem(
                                text = { Text("Сохранить поиск") },
                                onClick = {
                                    savedSearchStore.save(search, boardId)
                                    optionsExpanded = false
                                }
                            )
                        }
                        if (savedSearches.isNotEmpty()) {
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Сохранённые поиски", fontWeight = FontWeight.SemiBold) },
                                onClick = {}, enabled = false)
                            savedSearches.forEach { saved ->
                                DropdownMenuItem(
                                    text = { Text(saved.title, maxLines = 1) },
                                    onClick = { search = saved.query; optionsExpanded = false }
                                )
                            }
                            savedSearches.forEach { saved ->
                                DropdownMenuItem(
                                    text = { Text("Удалить: " + saved.title, color = MaterialTheme.colorScheme.error, maxLines = 1) },
                                    onClick = { savedSearchStore.delete(saved.id) }
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = viewModel::refresh, enabled = !state.isLoading) { Icon(Icons.Filled.Refresh, contentDescription = "Обновить") }
            }
        )
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (searchVisible) {
                OutlinedTextField(
                    value = search, onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    singleLine = true, placeholder = { Text("Тема, текст или номер") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = { if (search.isNotBlank()) IconButton(onClick = { search = "" }) { Icon(Icons.Filled.Close, contentDescription = "Очистить") } }
                )
            }
            ScrollableTabRow(selectedTabIndex = state.sort.ordinal, edgePadding = 12.dp) {
                CatalogSort.entries.forEach { sort ->
                    Tab(state.sort == sort, onClick = { viewModel.setSort(sort) }, text = { Text(sort.title) })
                }
            }
            when {
                state.isLoading && state.threads.isEmpty() -> Box(
                    Modifier.fillMaxWidth().padding(40.dp), contentAlignment = androidx.compose.ui.Alignment.Center
                ) { CircularProgressIndicator() }
                state.errorMessage != null && state.threads.isEmpty() -> Column(
                    Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(state.errorMessage ?: "Ошибка загрузки", color = MaterialTheme.colorScheme.error)
                    Button(onClick = viewModel::refresh) { Text("Повторить") }
                }
                threads.isEmpty() -> Text(
                    if (search.isBlank()) "В каталоге пока нет тредов" else "Ничего не найдено",
                    Modifier.fillMaxWidth().padding(32.dp)
                )
                else -> {
                    state.errorMessage?.let {
                        Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error)
                    }
                    if (catalogGrid) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(catalogColumns),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            gridItems(threads, key = { it.id }) { thread ->
                                val isCollapsed = (boardId + "/" + thread.id) in contentFilters.collapsedThreads
                                val bookmarked = library.bookmarks.any { it.boardId == boardId && it.number == thread.id }
                                val visited = "$boardId/${thread.id}" in library.readProgress
                                ThreadCatalogGridCard(
                                    boardId = boardId,
                                    thread = thread,
                                    mediaRepository = mediaRepository,
                                    bookmarked = bookmarked,
                                    visited = visited,
                                    collapsed = isCollapsed,
                                    onOpen = { onOpenThread(thread) },
                                    onBookmark = { libraryStore.toggleBookmark(boardId, thread.id, thread.title) },
                                    onHide = { contentFilterStore.hideThread(boardId, thread.id) },
                                    onToggleCollapsed = { contentFilterStore.toggleCollapsedThread(boardId, thread.id) }
                                )
                            }
                        }
                    } else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(threads, key = { it.id }) { thread ->
                            val isCollapsed = (boardId + "/" + thread.id) in contentFilters.collapsedThreads
                            val visited = "$boardId/${thread.id}" in library.readProgress
                            var menuExpanded by remember(thread.id) { mutableStateOf(false) }
                            ElevatedCard(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp)) {
                                Column(Modifier.fillMaxWidth().clickable { onOpenThread(thread) }.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Text("№ ${thread.id}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        Text("${thread.postsCount} ответов · ${thread.filesCount} файлов", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.weight(1f))
                                        if (visited) Text("Просмотрен", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                    }
                                    Text(thread.title.ifBlank { "Тред №${thread.id}" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 3)
                                    if (!isCollapsed && thread.comment.isNotBlank()) Text(thread.comment, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4)
                                    if (!isCollapsed && thread.attachments.isNotEmpty()) Text("Вложения: " + thread.attachments.take(3).joinToString { it.name } + if (thread.attachments.size > 3) " и ещё ${thread.attachments.size - 3}" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, maxLines = 1)
                                    if (thread.views > 0 || isCollapsed) Text(buildString { if (thread.views > 0) append("${thread.views} просмотров"); if (isCollapsed) { if (isNotEmpty()) append(" · "); append("свёрнут") } }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    val bookmarked = library.bookmarks.any { it.boardId == boardId && it.number == thread.id }
                                    TextButton(onClick = { libraryStore.toggleBookmark(boardId, thread.id, thread.title) }) { Text(if (bookmarked) "В закладках" else "В закладки") }
                                    Spacer(Modifier.weight(1f))
                                    Box {
                                        IconButton(onClick = { menuExpanded = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Действия с тредом") }
                                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                            DropdownMenuItem(text = { Text("Скрыть тред") }, onClick = { contentFilterStore.hideThread(boardId, thread.id); menuExpanded = false })
                                            DropdownMenuItem(text = { Text(if (isCollapsed) "Развернуть" else "Свернуть") }, onClick = { contentFilterStore.toggleCollapsedThread(boardId, thread.id); menuExpanded = false })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (composeVisible) {
        PostingComposeDialog(
            boardId = boardId,
            threadNumber = 0,
            onDismiss = { composeVisible = false },
            onPosted = { number -> onPostCreated(number); composeVisible = false; viewModel.refresh() }
        )
    }
}
