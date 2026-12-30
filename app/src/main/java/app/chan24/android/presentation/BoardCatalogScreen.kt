package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.data.BoardLibraryStore
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardService

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BoardCatalogScreen(
    viewModel: BoardCatalogViewModel,
    libraryStore: BoardLibraryStore,
    onBoardClick: (Board) -> Unit,
    onOpenCombinedCatalog: () -> Unit = {},
    reselectSignal: Int = 0
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val boardListState = rememberLazyListState()
    val library by libraryStore.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val preferences = remember {
        SecurePrefs.open(context, "app-settings")
    }
    var source by rememberSaveable { mutableIntStateOf(preferences.getInt("source", 0).coerceIn(0, 1)) }
    var search by rememberSaveable { mutableStateOf("") }
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    val selectedService = if (source == 1) BoardService.FOUR_CHAN else BoardService.TWO_CHAN

    LaunchedEffect(source) { viewModel.refresh(selectedService) }
    LaunchedEffect(reselectSignal) {
        if (reselectSignal > 0) {
            search = ""
            searchVisible = false
        }
    }

    val visible = remember(state.boards, source, search, library.hideNsfw) {
        state.boards.filter { board ->
            val fromSelectedSource = if (source == 1) board.service == BoardService.FOUR_CHAN
                else board.service == BoardService.TWO_CHAN
            val query = search.trim()
            fromSelectedSource && (!library.hideNsfw || !board.isNsfw) &&
                (query.isEmpty() || board.id.removePrefix("4:").contains(query.trim('/'), true) ||
                    board.name.contains(query, true))
        }
    }
    val boardById = remember(visible) { visible.associateBy(Board::id) }
    val pinnedBoards = remember(library.pinned, boardById) { library.pinned.mapNotNull(boardById::get) }
    val recentBoards = remember(library.recent, boardById) { library.recent.mapNotNull(boardById::get) }
    val favoriteBoards = remember(library.favorites, boardById) { library.favorites.mapNotNull(boardById::get) }
    val groupedBoards = remember(visible) { visible.groupBy(Board::category).toList().sortedBy { (category, boards) ->
        // Adult sections go to the very bottom of the list (stable sort keeps the site's own order otherwise).
        val adult = boards.any { it.isNsfw } || category.contains("взросл", true) || category.contains("adult", true) || category.contains("nsfw", true)
        if (adult) 1 else 0
    } }
    val pinnedIds = remember(pinnedBoards) { pinnedBoards.map(Board::id) }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = {
                    Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                        IconButton(onClick = { viewModel.refresh(selectedService) }, enabled = !state.isLoading) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Обновить список досок")
                        }
                    }
                },
                title = {
                    SingleChoiceSegmentedButtonRow(Modifier.width(190.dp)) {
                        SegmentedButton(
                            selected = source == 0,
                            onClick = {
                                if (source != 0) {
                                    source = 0
                                    preferences.edit().putInt("source", 0).apply()
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) { Text("2ch") }
                        SegmentedButton(
                            selected = source == 1,
                            onClick = {
                                if (source != 1) {
                                    source = 1
                                    preferences.edit().putInt("source", 1).apply()
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) { Text("4chan") }
                    }
                },
                actions = {
                    Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                    IconButton(onClick = {
                        if (searchVisible) {
                            search = ""
                            searchVisible = false
                        } else searchVisible = true
                    }) {
                        Icon(
                            if (searchVisible) Icons.Filled.Close else Icons.Filled.Search,
                            contentDescription = if (searchVisible) "Закрыть поиск" else "Поиск досок"
                        )
                    }
                    }
                }
            )
        }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (searchVisible) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    singleLine = true,
                    placeholder = { Text("Поиск доски") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (search.isNotEmpty()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Очистить поиск")
                            }
                        }
                    }
                )
            }

            PullToRefreshBox(
                isRefreshing = state.isLoading,
                onRefresh = { viewModel.refresh(selectedService) },
                modifier = Modifier.fillMaxSize()
            ) {
                Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = boardListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item(key = "combined-catalog-entry") {
                        ListItem(
                            headlineContent = { Text("Общий каталог тредов", fontWeight = FontWeight.SemiBold) },
                            supportingContent = {
                                Text(
                                    "Одна лента из нескольких досок 2ch и 4chan",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            leadingContent = {
                                Icon(Icons.Filled.GridView, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary)
                            },
                            modifier = Modifier.fillMaxWidth().combinedClickable(
                                onClick = onOpenCombinedCatalog,
                                onLongClick = onOpenCombinedCatalog
                            )
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    }
                    item(key = "board-count") {
                        Text(
                            if (search.isBlank()) "Всего досок: ${visible.size}" else "Найдено досок: ${visible.size}",
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.errorMessage != null && visible.isNotEmpty()) {
                        item(key = "board-error") {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (state.service == BoardService.FOUR_CHAN && state.boards.none { it.service == BoardService.FOUR_CHAN }) "Не удалось загрузить список досок 4chan. Повторите попытку."
                                    else if (state.service == BoardService.FOUR_CHAN) "Нет связи. Показан последний сохранённый список досок 4chan."
                                    else if (state.isUsingFallback) "Нет связи. Показан встроенный список досок."
                                    else "Нет связи. Показан последний сохранённый список досок.",
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(onClick = { viewModel.refresh(selectedService) }) { Text("Повторить") }
                            }
                        }
                    }
                    if (search.isBlank() && library.showRecent && recentBoards.isNotEmpty()) {
                        item(key = "section:recent") {
                            SectionHeader("Недавние", action = "Очистить", onAction = libraryStore::clearRecent)
                        }
                        items(recentBoards, key = { "recent:${it.id}" }) { board ->
                            BoardRow(
                                board = board,
                                favorite = board.id in library.favorites,
                                pinned = board.id in library.pinned,
                                libraryStore = libraryStore,
                                onClick = { search = ""; searchVisible = false; onBoardClick(board) }
                            )
                        }
                    }
                    if (search.isBlank() && library.showPinned && pinnedBoards.isNotEmpty()) {
                        item(key = "section:pinned") { SectionHeader("Закреплённые") }
                        items(pinnedBoards, key = { "pinned:${it.id}" }) { board ->
                            BoardRow(
                                board = board,
                                favorite = board.id in library.favorites,
                                pinned = true,
                                libraryStore = libraryStore,
                                reorderable = true,
                                pinnedBoardIds = pinnedIds,
                                onMovePinned = libraryStore::movePinned,
                                onClick = { search = ""; searchVisible = false; onBoardClick(board) }
                            )
                        }
                    }
                    if (search.isBlank() && !library.hideFavorites && favoriteBoards.isNotEmpty()) {
                        item(key = "section:favorites") { SectionHeader("Избранное") }
                        items(favoriteBoards, key = { "favorite:${it.id}" }) { board ->
                            BoardRow(
                                board = board,
                                favorite = true,
                                pinned = board.id in library.pinned,
                                libraryStore = libraryStore,
                                onClick = { search = ""; searchVisible = false; onBoardClick(board) }
                            )
                        }
                    }
                    groupedBoards.forEach { (category, boards) ->
                        item(key = "section:category:$category") { SectionHeader(category) }
                        items(boards, key = { "all:${it.id}" }) { board ->
                            BoardRow(
                                board = board,
                                favorite = board.id in library.favorites,
                                pinned = board.id in library.pinned,
                                libraryStore = libraryStore,
                                onClick = { search = ""; searchVisible = false; onBoardClick(board) }
                            )
                        }
                    }
                    if (state.isLoading && visible.isEmpty()) {
                        item(key = "board-loading") { LoadingState() }
                    } else if (state.errorMessage != null && visible.isEmpty()) {
                        item(key = "board-error-empty") { ErrorState(state.errorMessage, { viewModel.refresh(selectedService) }) }
                    } else if (visible.isEmpty()) {
                        item(key = "board-empty") {
                            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    if (search.isNotBlank()) "Ничего не найдено" else "Список досок пуст",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                FastScrollArrows(boardListState)
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 18.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun BoardRow(
    board: Board,
    favorite: Boolean,
    pinned: Boolean,
    libraryStore: BoardLibraryStore,
    onClick: () -> Unit,
    reorderable: Boolean = false,
    pinnedBoardIds: List<String> = emptyList(),
    onMovePinned: (String, String) -> Unit = { _, _ -> }
) {
    var menuExpanded by remember(board.id) { mutableStateOf(false) }
    var revealedAction by remember(board.id) { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val dragThreshold = with(density) { 42.dp.toPx() }

    Box(
        Modifier.fillMaxWidth().pointerInput(board.id) {
            var horizontalDrag = 0f
            detectHorizontalDragGestures(
                onDragStart = { horizontalDrag = 0f },
                onDragEnd = {
                    if (horizontalDrag > 56f) revealedAction = 1
                    else if (horizontalDrag < -56f) revealedAction = -1
                },
                onDragCancel = { horizontalDrag = 0f },
                onHorizontalDrag = { _, amount -> horizontalDrag += amount }
            )
        }
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (revealedAction == 1) {
                IconButton(onClick = {
                    libraryStore.toggleFavorite(board.id)
                    revealedAction = 0
                }) {
                    Icon(
                        if (favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (favorite) "Убрать из избранного" else "В избранное",
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
            ListItem(
                headlineContent = { Text(board.name, style = MaterialTheme.typography.bodyLarge) },
                supportingContent = {
                    if (board.info.isNotBlank()) Text(
                        board.info, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                leadingContent = {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                    ) {
                        Text(
                            "/${board.id.removePrefix("4:")}/",
                            modifier = Modifier.width(76.dp).padding(horizontal = 9.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                trailingContent = {
                    if (reorderable) {
                        Box(
                            modifier = Modifier.size(48.dp).pointerInput(board.id) {
                                var drag = 0f
                                var order = emptyList<String>()
                                var currentIndex = -1
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        drag = 0f
                                        order = pinnedBoardIds.toList()
                                        currentIndex = order.indexOf(board.id)
                                    },
                                    onDragEnd = { },
                                    onDragCancel = { },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        if (currentIndex < 0) return@detectDragGesturesAfterLongPress
                                        drag += amount.y
                                        while (drag >= dragThreshold && currentIndex < order.lastIndex) {
                                            val target = order[currentIndex + 1]
                                            onMovePinned(board.id, target)
                                            val mutable = order.toMutableList()
                                            mutable.removeAt(currentIndex)
                                            mutable.add(currentIndex + 1, board.id)
                                            order = mutable
                                            currentIndex++
                                            drag -= dragThreshold
                                        }
                                        while (drag <= -dragThreshold && currentIndex > 0) {
                                            val target = order[currentIndex - 1]
                                            onMovePinned(board.id, target)
                                            val mutable = order.toMutableList()
                                            mutable.removeAt(currentIndex)
                                            mutable.add(currentIndex - 1, board.id)
                                            order = mutable
                                            currentIndex--
                                            drag += dragThreshold
                                        }
                                    }
                                )
                            },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.DragHandle,
                                contentDescription = "Перетащить для изменения порядка",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (favorite) {
                        Icon(Icons.Filled.Star, contentDescription = "В избранном",
                            tint = MaterialTheme.colorScheme.tertiary)
                    }
                },
                modifier = Modifier.weight(1f).combinedClickable(
                    onClick = {
                        if (revealedAction != 0) revealedAction = 0 else onClick()
                    },
                    onLongClick = { menuExpanded = true }
                )
            )
            if (revealedAction == -1) {
                IconButton(onClick = {
                    libraryStore.togglePinned(board.id)
                    revealedAction = 0
                }) {
                    Icon(
                        if (pinned) Icons.Filled.PushPin else Icons.Filled.PushPin,
                        contentDescription = if (pinned) "Открепить доску" else "Закрепить доску",
                        tint = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
        ModernDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            ModernDropdownMenuItem(
                text = { Text(if (favorite) "Убрать из избранного" else "В избранное") },
                leadingIcon = { Icon(Icons.Filled.Star, contentDescription = null) },
                onClick = { libraryStore.toggleFavorite(board.id); menuExpanded = false }
            )
            ModernDropdownMenuItem(
                text = { Text(if (pinned) "Открепить доску" else "Закрепить доску") },
                leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                onClick = { libraryStore.togglePinned(board.id); menuExpanded = false }
            )
        }
        HorizontalDivider(
            Modifier.align(Alignment.BottomCenter).padding(start = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    }
}

@Composable
private fun LoadingState() {
    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text("Загружаем доски…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ErrorState(message: String?, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(message ?: "Ошибка загрузки", color = MaterialTheme.colorScheme.error)
        Button(onClick = onRetry) { Text("Повторить") }
    }
}
