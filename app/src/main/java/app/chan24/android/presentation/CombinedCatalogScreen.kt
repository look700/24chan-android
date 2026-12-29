package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.pulltorefresh.PullToRefreshBox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.chan24.android.data.BoardThreadCatalog
import app.chan24.android.data.CombinedCatalogStore
import app.chan24.android.data.MediaRepository
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.MediaKind
import app.chan24.android.domain.Board
import app.chan24.android.domain.CatalogRepository
import app.chan24.android.domain.CatalogThread
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay

private data class CombinedThreadItem(val board: Board, val thread: CatalogThread)
private enum class CombinedSort(val title: String) {
    NEWEST("Новые"), REPLIES("Ответы"), FILES("Файлы"), VIEWS("Просмотры")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CombinedCatalogScreen(
    store: CombinedCatalogStore,
    boards: List<Board>,
    boardsLoading: Boolean,
    repository: CatalogRepository,
    mediaRepository: MediaRepository,
    onRefreshBoards: () -> Unit,
    onOpenThread: (Board, CatalogThread) -> Unit,
    reselectSignal: Int = 0
) {
    val library by store.state.collectAsStateWithLifecycle()
    val catalogListState = rememberLazyListState()
    val context = LocalContext.current
    var selectedCatalogId by rememberSaveable { mutableStateOf<String?>(null) }
    var showingCreate by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<BoardThreadCatalog?>(null) }
    var deleting by remember { mutableStateOf<BoardThreadCatalog?>(null) }
    var revision by rememberSaveable { mutableIntStateOf(0) }
    val selectedCatalog = library.catalogs.firstOrNull { it.id == selectedCatalogId }
    val boardById = remember(boards) { boards.associateBy(Board::id) }
    BackHandler(enabled = selectedCatalogId != null) { selectedCatalogId = null }
    LaunchedEffect(reselectSignal) {
        if (reselectSignal > 0) selectedCatalogId = null
    }

    Scaffold(topBar = {
        if (selectedCatalog == null) CenterAlignedTopAppBar(
            expandedHeight = 56.dp,
            title = {
                Text("Каталог тредов", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
            },
            navigationIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (selectedCatalog != null) {
                        IconButton(onClick = { selectedCatalogId = null }) { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                        IconButton(onClick = { revision++ }) { Icon(androidx.compose.material.icons.Icons.Filled.Refresh, contentDescription = "Обновить каталог") }
                    } else {
                        IconButton(onClick = onRefreshBoards, enabled = !boardsLoading) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Refresh, contentDescription = "Обновить список досок")
                        }
                    }
                }
            },
            actions = {
                if (selectedCatalog == null) {
                    IconButton(onClick = { showingCreate = true }, enabled = boards.isNotEmpty()) {
                        Icon(androidx.compose.material.icons.Icons.Filled.Add, contentDescription = "Создать каталог")
                    }
                }
            }
        )
    }) { insets ->
        if (selectedCatalog == null) {
            Box(Modifier.fillMaxSize().padding(insets)) {
            when {
                boardsLoading && boards.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                boards.isEmpty() -> EmptyCatalogState("Не удалось загрузить доски", "Проверьте соединение и обновите список досок.")
                library.catalogs.isEmpty() -> EmptyCatalogState("Каталогов пока нет", "Нажмите +, выберите доски и создайте общий поток тредов.")
                else -> LazyColumn(
                    state = catalogListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(library.catalogs, key = { it.id }) { catalog ->
                        var menu by remember(catalog.id) { mutableStateOf(false) }
                        OutlinedCard(
                            Modifier.fillMaxWidth().combinedClickable(
                                onClick = { selectedCatalogId = catalog.id },
                                onLongClick = { menu = true }
                            )
                        ) {
                            Box {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp)) {
                                    Text(catalog.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(catalog.boardIds.joinToString { id ->
                                        boardById[id]?.let { boardDisplayName(it) } ?: boardDisplayId(id)
                                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2)
                                    Text("Досок: ${catalog.boardIds.size}", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                ModernDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    ModernDropdownMenuItem(text = { Text("Переименовать") }, onClick = {
                                        renaming = catalog; menu = false
                                    })
                                    ModernDropdownMenuItem(text = { Text("Удалить", color = MaterialTheme.colorScheme.error) }, onClick = {
                                        deleting = catalog; menu = false
                                    })
                                }
                            }
                        }
                    }
                }
            }
            FastScrollArrows(catalogListState)
            }
        } else {
            CombinedCatalogFeed(
                catalog = selectedCatalog,
                boardById = boardById,
                repository = repository,
                mediaRepository = mediaRepository,
                revision = revision,
                onRefresh = { revision++ },
                onBack = { selectedCatalogId = null },
                modifier = Modifier.fillMaxSize().padding(insets),
                onOpenThread = onOpenThread
            )
        }
    }

    if (showingCreate) {
        CatalogEditorDialog(
            title = "Создать общий каталог",
            boards = boards,
            initialName = "",
            initialBoardIds = emptySet(),
            onDismiss = { showingCreate = false },
            onSave = { name, ids -> store.create(name, ids); showingCreate = false }
        )
    }
    renaming?.let { catalog ->
        var name by remember(catalog.id) { mutableStateOf(catalog.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Переименовать каталог") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Название") }) },
            confirmButton = {
                TextButton(onClick = { store.rename(catalog.id, name); renaming = null }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Отмена") } }
        )
    }
    deleting?.let { catalog ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Удалить каталог «${catalog.name}»?") },
            text = { Text("Удалится только этот каталог и сохранённый в нём список досок.") },
            confirmButton = {
                TextButton(onClick = { store.delete(catalog.id); deleting = null }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Отмена") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CombinedCatalogFeed(
    catalog: BoardThreadCatalog,
    boardById: Map<String, Board>,
    repository: CatalogRepository,
    mediaRepository: MediaRepository,
    revision: Int,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier,
    onOpenThread: (Board, CatalogThread) -> Unit
) {
    var search by rememberSaveable(catalog.id) { mutableStateOf("") }
    var searchExpanded by rememberSaveable(catalog.id) { mutableStateOf(false) }
    var sort by rememberSaveable(catalog.id) { mutableStateOf(CombinedSort.NEWEST) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var loading by remember(catalog.id) { mutableStateOf(false) }
    var items by remember(catalog.id) { mutableStateOf<List<CombinedThreadItem>>(emptyList()) }
    var failures by remember(catalog.id) { mutableStateOf<List<String>>(emptyList()) }
    var error by remember(catalog.id) { mutableStateOf<String?>(null) }
    var usedOfflineCache by remember(catalog.id) { mutableStateOf(false) }
    val feedListState = rememberLazyListState()
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val settings = remember(context) { SecurePrefs.open(context, "app-settings") }
    var refreshSettingsRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(settings) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "autoRefreshCatalog" || key == "slowConnection" || key == "hideTopBar") refreshSettingsRevision++
        }
        settings.registerOnSharedPreferenceChangeListener(listener)
        onDispose { settings.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val autoRefresh = remember(refreshSettingsRevision) { settings.getBoolean("autoRefreshCatalog", false) }
    val slowConnection = remember(refreshSettingsRevision) { settings.getBoolean("slowConnection", false) }
    val hideTopBar = remember(refreshSettingsRevision) { settings.getBoolean("hideTopBar", true) }
    val feedTopBarState = rememberTopAppBarState()
    val feedScrollBehavior = if (hideTopBar) {
        TopAppBarDefaults.enterAlwaysScrollBehavior(feedTopBarState)
    } else null

    suspend fun reloadCatalogs() {
        val selected = catalog.boardIds.mapNotNull(boardById::get)
        val missing = catalog.boardIds.filter { id -> boardById[id] == null }
        loading = true
        error = null
        try {
            val cachedResults = coroutineScope {
                val semaphore = Semaphore(3)
                selected.map { board ->
                    async {
                        board to semaphore.withPermit {
                            repository.cachedCatalog(board.id, false)
                        }
                    }
                }.awaitAll()
            }
            val cachedByBoard = cachedResults.mapNotNull { (board, threads) ->
                threads?.takeIf { it.isNotEmpty() }?.let { board.id to it }
            }.toMap()
            if (cachedByBoard.isNotEmpty()) {
                items = withContext(Dispatchers.Default) {
                    selected.flatMap { board ->
                        cachedByBoard[board.id].orEmpty().map { CombinedThreadItem(board, it) }
                    }.sortedWith(compareByDescending<CombinedThreadItem> { it.thread.timestamp }
                        .thenByDescending { it.thread.id })
                }
                usedOfflineCache = true
            }

            val requestTimeoutMs = if (slowConnection) 30_000L else 12_000L
            val results = withTimeoutOrNull(if (slowConnection) 60_000L else 30_000L) {
                coroutineScope {
                    val semaphore = Semaphore(3)
                    selected.map { board ->
                        async {
                            board to semaphore.withPermit {
                                runCatching {
                                    withTimeoutOrNull(requestTimeoutMs) { repository.loadCatalog(board.id, false) }
                                        ?: throw java.net.SocketTimeoutException("Истекло время ожидания каталога /${board.id}/")
                                }
                            }
                        }
                    }.awaitAll()
                }
            }
            val failed = missing.toMutableList()
            val freshByBoard = mutableMapOf<String, List<CatalogThread>>()
            var usedCacheForFailure = false
            if (results == null) {
                // A slow/unreachable source must not keep the Favorites → combined catalog screen
                // loading indefinitely. Cached board catalogs remain visible as a fallback.
                usedCacheForFailure = cachedByBoard.isNotEmpty()
                failed += selected.filterNot { it.id in cachedByBoard }.map { it.id }
                if (error == null) error = "Превышено время ожидания обновления выбранных каталогов."
            } else {
                results.forEach { (board, result) ->
                    result.fold(
                        onSuccess = { threads -> freshByBoard[board.id] = threads },
                        onFailure = { throwable ->
                            val cached = cachedByBoard[board.id]
                            if (cached != null) {
                                usedCacheForFailure = true
                            } else {
                                failed += board.id
                                if (error == null) error = throwable.message ?: "Не удалось загрузить часть каталогов"
                            }
                        }
                    )
                }
            }
            items = withContext(Dispatchers.Default) {
                selected.flatMap { board ->
                    (freshByBoard[board.id] ?: cachedByBoard[board.id].orEmpty())
                        .map { CombinedThreadItem(board, it) }
                }.sortedWith(compareByDescending<CombinedThreadItem> { it.thread.timestamp }
                    .thenByDescending { it.thread.id })
            }
            failures = failed.distinct()
            usedOfflineCache = usedCacheForFailure
            if (items.isEmpty() && failures.isNotEmpty() && error == null) {
                error = "Не удалось загрузить выбранные каталоги."
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (throwable: Exception) {
            error = throwable.message ?: "Не удалось загрузить общий каталог"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(catalog.id, catalog.boardIds, boardById, revision, autoRefresh, slowConnection) {
        reloadCatalogs()
        if (autoRefresh && !slowConnection) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                while (true) {
                    delay(30_000)
                    reloadCatalogs()
                }
            }
        }
    }

    var visible by remember(catalog.id) { mutableStateOf<List<CombinedThreadItem>>(emptyList()) }
    LaunchedEffect(items, search, sort) {
        val source = items
        val query = search.trim()
        val ordering = sort
        // Avoid sorting/filtering a large catalog for every keystroke.
        if (query.isNotBlank()) delay(120)
        visible = withContext(Dispatchers.Default) {
            val filtered = source.filter { item ->
                query.isBlank() || item.thread.title.contains(query, true) ||
                    item.thread.comment.contains(query, true) || item.board.id.contains(query, true) ||
                    item.board.name.contains(query, true) || item.thread.id.toString().contains(query)
            }
            when (ordering) {
                CombinedSort.NEWEST -> filtered.sortedWith(compareByDescending<CombinedThreadItem> { it.thread.timestamp }.thenByDescending { it.thread.id })
                CombinedSort.REPLIES -> filtered.sortedWith(compareByDescending<CombinedThreadItem> { it.thread.postsCount }.thenByDescending { it.thread.timestamp })
                CombinedSort.FILES -> filtered.sortedWith(compareByDescending<CombinedThreadItem> { it.thread.filesCount }.thenByDescending { it.thread.timestamp })
                CombinedSort.VIEWS -> filtered.sortedWith(compareByDescending<CombinedThreadItem> { it.thread.views }.thenByDescending { it.thread.timestamp })
            }
        }
    }

    val feedStatusMessage = error?.takeIf { it.isNotBlank() }
        ?: if (usedOfflineCache) "Нет связи с частью досок. Показаны сохранённые каталоги." else null
    val feedStatusIsError = !error.isNullOrBlank()

    Scaffold(
        modifier = if (feedScrollBehavior != null) {
            modifier.nestedScroll(feedScrollBehavior.nestedScrollConnection)
        } else modifier,
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            CenterAlignedTopAppBar(
                expandedHeight = 56.dp,
                title = {
                    if (searchExpanded) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            modifier = Modifier.widthIn(min = 112.dp, max = 180.dp).height(48.dp),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall,
                            placeholder = { Text("Поиск", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                        )
                    } else {
                        Text(
                            catalog.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) {
                            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                        }
                        IconButton(onClick = onRefresh, enabled = !loading) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Refresh, contentDescription = "Обновить каталог", modifier = Modifier.size(20.dp))
                        }
                    }
                },
                actions = {
                    IconButton(onClick = {
                        searchExpanded = !searchExpanded
                        if (!searchExpanded) search = ""
                    }) {
                        Icon(
                            if (searchExpanded) androidx.compose.material.icons.Icons.Filled.Close
                            else androidx.compose.material.icons.Icons.Filled.Search,
                            contentDescription = if (searchExpanded) "Закрыть поиск" else "Поиск",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Box {
                        IconButton(onClick = { sortMenuExpanded = true }) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Sort, contentDescription = "Сортировка", modifier = Modifier.size(20.dp))
                        }
                        ModernDropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false }
                        ) {
                            CombinedSort.entries.forEach { option ->
                                ModernDropdownMenuItem(
                                    text = { Text(if (sort == option) "✓ ${option.title}" else option.title) },
                                    onClick = { sort = option; sortMenuExpanded = false }
                                )
                            }
                        }
                    }
                },
                scrollBehavior = feedScrollBehavior
            )
        }
    ) { insets ->
        PullToRefreshBox(
            isRefreshing = loading,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(insets)
        ) {
            Box(Modifier.fillMaxSize()) {
                when {
                    loading && items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    visible.isEmpty() -> EmptyCatalogState(
                        if (failures.isNotEmpty()) "Не все доски доступны" else "Тредов не найдено",
                        if (failures.isNotEmpty()) "Недоступны доски: ${failures.joinToString()}"
                        else if (search.isBlank()) error ?: "В выбранных досках пока нет доступных тредов."
                        else "Измените поисковый запрос."
                    )
                    else -> LazyColumn(
                        state = feedListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = if (feedStatusMessage != null) 40.dp else 0.dp,
                            bottom = 24.dp
                        )
                    ) {
                        if (failures.isNotEmpty()) {
                            item(key = "combined-catalog-unavailable") {
                                Text(
                                    "Недоступны доски: ${failures.joinToString()}",
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                        items(visible, key = { "${it.board.id}/${it.thread.id}" }) { item ->
                            val previews = remember(item.thread.attachments) {
                                item.thread.attachments.map { attachment ->
                                    MediaAttachment(
                                        path = attachment.url,
                                        thumbnail = attachment.thumbnailUrl,
                                        name = attachment.name,
                                        sizeKb = attachment.sizeKb,
                                        width = attachment.width,
                                        height = attachment.height
                                    )
                                }.filter { it.kind == MediaKind.IMAGE || it.kind == MediaKind.GIF }.take(3)
                            }
                            val readerStyle = LocalReaderStyle.current
                            val classicStyle = readerStyle == ReaderStyle.DVACH || readerStyle == ReaderStyle.FOUR_CHAN
                            val postPalette = LocalReaderPostPalette.current
                            val cardShape = when {
                                classicStyle -> androidx.compose.ui.graphics.RectangleShape
                                readerStyle == ReaderStyle.MODERN -> androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                                else -> MaterialTheme.shapes.medium
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(
                                    horizontal = if (classicStyle) 0.dp else 6.dp,
                                    vertical = if (classicStyle) 0.dp else 5.dp
                                ).then(
                                    if (classicStyle) Modifier.drawBehind {
                                        drawLine(
                                            postPalette.separator,
                                            androidx.compose.ui.geometry.Offset(0f, size.height),
                                            androidx.compose.ui.geometry.Offset(size.width, size.height),
                                            1.dp.toPx()
                                        )
                                    } else Modifier
                                ),
                                shape = cardShape,
                                color = if (readerStyle == ReaderStyle.MODERN) MaterialTheme.colorScheme.surface else postPalette.opSurface,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp
                            ) {
                                Column(Modifier.fillMaxWidth().clickable { onOpenThread(item.board, item.thread) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Text(boardDisplayId(item.board.id), color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        Text(item.board.name, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                    }
                                    Text(item.thread.title, style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                                    if (previews.isNotEmpty()) {
                                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            previews.forEach { file ->
                                                CatalogGridThumb(item.board.id, file, mediaRepository, Modifier.size(76.dp))
                                            }
                                        }
                                    }
                                    if (item.thread.comment.isNotBlank()) Text(item.thread.comment, maxLines = 4,
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 3.dp))
                                    Text("№ ${item.thread.id} · ${item.thread.postsCount} ответов · ${item.thread.filesCount} файлов" +
                                        if (item.thread.views > 0) " · ${item.thread.views} просмотров" else "",
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.padding(top = 5.dp))
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        }
                    }
                }
                FastScrollArrows(feedListState)
                feedStatusMessage?.let { message ->
                    Surface(
                        modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 2.dp
                    ) {
                        Text(
                            message,
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            color = if (feedStatusIsError) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 2
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogEditorDialog(
    title: String,
    boards: List<Board>,
    initialName: String,
    initialBoardIds: Set<String>,
    onDismiss: () -> Unit,
    onSave: (String, List<String>) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var search by rememberSaveable { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>().apply { addAll(initialBoardIds) } }
    val candidates = remember(boards, search) {
        val query = search.trim()
        boards.filter { query.isBlank() || it.id.contains(query, true) ||
            it.name.contains(query, true) || it.category.contains(query, true) }
    }
    val groupedCandidates = remember(candidates) { candidates.groupBy(Board::category).toSortedMap() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 520.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text("Название каталога") })
                OutlinedTextField(search, { search = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Поиск досок") })
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Выбрано досок: ${selected.size}", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { selected.clear() }, enabled = selected.isNotEmpty()) { Text("Снять все") }
                }
                LazyColumn {
                    groupedCandidates.forEach { (category, categoryBoards) ->
                        item(key = "category:$category") {
                            Text(category, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        items(categoryBoards, key = Board::id) { board ->
                            val checked = board.id in selected
                            Row(Modifier.fillMaxWidth().clickable {
                                if (checked) selected.remove(board.id) else selected.add(board.id)
                            }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(boardDisplayId(board.id), style = MaterialTheme.typography.bodyMedium)
                                    Text(board.name, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Checkbox(checked, onCheckedChange = {
                                    if (it) { if (board.id !in selected) selected.add(board.id) }
                                    else selected.remove(board.id)
                                })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, selected.toList()) },
                enabled = name.isNotBlank() && selected.isNotEmpty()) { Text("Создать") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun EmptyCatalogState(title: String, message: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun boardDisplayId(id: String): String =
    if (id.startsWith("4:")) "4chan /${id.removePrefix("4:")}/" else "/$id/"

private fun boardDisplayName(board: Board): String = "${boardDisplayId(board.id)} ${board.name}"
