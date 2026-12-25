package app.chan24.android.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.data.BoardLibraryStore
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardService

private enum class BoardFilter { ALL, TWO_CHAN, FOUR_CHAN }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardCatalogScreen(
    viewModel: BoardCatalogViewModel,
    libraryStore: BoardLibraryStore,
    onOpenLibrary: () -> Unit,
    onBoardClick: (Board) -> Unit,
    favoritesOnly: Boolean = false
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val library by libraryStore.state.collectAsStateWithLifecycle()
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(BoardFilter.ALL) }
    var showSectionsMenu by remember { mutableStateOf(false) }
    val visible = remember(state.boards, filter, search, library.hideNsfw, library.favorites, favoritesOnly) {
        state.boards.filter { board ->
            val sourceMatches = when (filter) {
                BoardFilter.ALL -> true
                BoardFilter.TWO_CHAN -> board.service == BoardService.TWO_CHAN
                BoardFilter.FOUR_CHAN -> board.service == BoardService.FOUR_CHAN
            }
            val query = search.trim()
            sourceMatches && (!library.hideNsfw || !board.isNsfw) && (!favoritesOnly || board.id in library.favorites) &&
                (query.isEmpty() || board.id.contains(query.trim('/'), true) ||
                    board.name.contains(query, true) || board.category.contains(query, true))
        }
    }
    val boardById = remember(visible) { visible.associateBy(Board::id) }
    val pinnedBoards = remember(library.pinned, boardById) { library.pinned.mapNotNull(boardById::get) }
    val recentBoards = remember(library.recent, boardById) { library.recent.mapNotNull(boardById::get) }
    val favoriteBoards = remember(library.favorites, boardById) { library.favorites.mapNotNull(boardById::get) }
    val categoryBoards = remember(visible, library.hideFavorites, library.favorites, favoritesOnly) {
        if (favoritesOnly) visible else if (library.hideFavorites) visible.filterNot { it.id in library.favorites } else visible
    }

    Scaffold(topBar = {
        TopAppBar(title = {
            Column {
                Text("24chan", fontWeight = FontWeight.SemiBold)
                Text(if (favoritesOnly) "Избранное" else "Каталог досок", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }, actions = {
            if (state.boards.isNotEmpty()) Text(state.boards.size.toString(), Modifier.padding(horizontal = 8.dp))
            if (!favoritesOnly) TextButton(onClick = onOpenLibrary) { Text("Треды") }
            TextButton(onClick = viewModel::refresh, enabled = !state.isLoading) { Text("Обновить") }
            Box {
                IconButton(onClick = { showSectionsMenu = true }) { Text("⋮") }
                DropdownMenu(expanded = showSectionsMenu, onDismissRequest = { showSectionsMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (library.showRecent) "Скрыть недавние" else "Показывать недавние") },
                        onClick = { libraryStore.setShowRecent(!library.showRecent); showSectionsMenu = false }
                    )
                    DropdownMenuItem(
                        text = { Text(if (library.showPinned) "Скрыть закреплённые" else "Показывать закреплённые") },
                        onClick = { libraryStore.setShowPinned(!library.showPinned); showSectionsMenu = false }
                    )
                }
            }
        })
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            OutlinedTextField(value = search, onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true, label = { Text("Поиск досок") },
                placeholder = { Text("Название, раздел или ID") })
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(filter == BoardFilter.ALL, { filter = BoardFilter.ALL }, label = { Text("Все") })
                FilterChip(filter == BoardFilter.TWO_CHAN, { filter = BoardFilter.TWO_CHAN }, label = { Text("Двач") })
                FilterChip(filter == BoardFilter.FOUR_CHAN, { filter = BoardFilter.FOUR_CHAN }, label = { Text("4chan") })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = library.hideNsfw,
                    onClick = { libraryStore.setHideNsfw(!library.hideNsfw) },
                    label = { Text("Без 18+") }
                )
                FilterChip(
                    selected = library.hideFavorites,
                    onClick = { libraryStore.setHideFavorites(!library.hideFavorites) },
                    label = { Text("Без избранного в списке") }
                )
            }
            when {
                state.isLoading && state.boards.isEmpty() -> LoadingState()
                state.errorMessage != null && state.boards.isEmpty() -> ErrorState(state.errorMessage, viewModel::refresh)
                visible.isEmpty() -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(if (search.isNotBlank()) "Ничего не найдено" else if (favoritesOnly) "В избранном пока нет досок" else "Список досок пуст")
                }
                else -> {
                    state.errorMessage?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        if (!favoritesOnly && search.isBlank() && library.showRecent && recentBoards.isNotEmpty()) {
                            item(key = "section:recent") {
                                SectionHeader("Недавние", action = "Очистить", onAction = libraryStore::clearRecent)
                            }
                            items(recentBoards, key = { "recent:${it.id}" }) { board ->
                                BoardRow(board, library, libraryStore) { onBoardClick(board) }
                            }
                        }
                        if (!favoritesOnly && search.isBlank() && library.showPinned && pinnedBoards.isNotEmpty()) {
                            item(key = "section:pinned") { SectionHeader("Закреплённые") }
                            items(pinnedBoards, key = { "pinned:${it.id}" }) { board ->
                                BoardRow(board, library, libraryStore) { onBoardClick(board) }
                            }
                        }
                        if (search.isBlank() && !favoritesOnly && !library.hideFavorites && favoriteBoards.isNotEmpty()) {
                            item(key = "section:favorites") { SectionHeader("Избранное") }
                            items(favoriteBoards, key = { "favorite:${it.id}" }) { board ->
                                BoardRow(board, library, libraryStore) { onBoardClick(board) }
                            }
                        }
                        categoryBoards.groupBy(Board::category).forEach { (category, boards) ->
                            item(key = "category:$category") { SectionHeader(category) }
                            items(boards, key = { "all:${it.id}" }) { board ->
                                BoardRow(board, library, libraryStore) { onBoardClick(board) }
                            }
                        }
                    }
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
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun BoardRow(
    board: Board,
    library: app.chan24.android.data.BoardLibraryState,
    libraryStore: BoardLibraryStore,
    onClick: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 8.dp)) {
                val title = if (board.service == BoardService.FOUR_CHAN) "4chan /" + board.id.removePrefix("4:") + "/"
                    else "/${board.id}/"
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(board.name, style = MaterialTheme.typography.bodyMedium)
                if (board.info.isNotBlank()) Text(board.info, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = { libraryStore.togglePinned(board.id) }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                    Text(
                        if (board.id in library.pinned) "⌖" else "＋",
                        modifier = Modifier.semantics {
                            contentDescription = if (board.id in library.pinned) "Открепить доску" else "Закрепить доску"
                        },
                        color = if (board.id in library.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { libraryStore.toggleFavorite(board.id) }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                    Text(
                        if (board.id in library.favorites) "★" else "☆",
                        modifier = Modifier.semantics {
                            contentDescription = if (board.id in library.favorites) "Убрать доску из избранного" else "Добавить доску в избранное"
                        },
                        color = if (board.id in library.favorites) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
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
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(message ?: "Ошибка загрузки", color = MaterialTheme.colorScheme.error)
        Button(onClick = onRetry) { Text("Повторить") }
    }
}
