package app.chan24.android.presentation

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.data.BoardLibraryStore
import app.chan24.android.data.CombinedCatalogStore
import app.chan24.android.domain.CatalogRepository
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardService

private enum class FavoriteSection(val title: String) {
    BOARDS("Доски"), CATALOG("Каталог тредов"), GROUPS("Группы досок")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    viewModel: BoardCatalogViewModel,
    store: BoardLibraryStore,
    combinedCatalogStore: CombinedCatalogStore,
    catalogRepository: CatalogRepository,
    mediaRepository: MediaRepository,
    onOpenBoard: (Board) -> Unit,
    onOpenThread: (Board, app.chan24.android.domain.CatalogThread) -> Unit,
    openCatalogRequest: Int = 0,
    onCatalogRequestConsumed: () -> Unit = {}
) {
    val boardState by viewModel.state.collectAsStateWithLifecycle()
    val library by store.state.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf(FavoriteSection.BOARDS) }
    var selectedGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var showBoardPicker by remember { mutableStateOf(false) }
    var showGroupDialog by remember { mutableStateOf(false) }
    var renameGroup by remember { mutableStateOf<String?>(null) }
    var groupName by rememberSaveable { mutableStateOf("") }
    var pickerSearch by rememberSaveable { mutableStateOf("") }
    val visibleSections = buildList {
        if (library.showFavoritesBoards) add(FavoriteSection.BOARDS)
        if (library.showFavoritesCatalog) add(FavoriteSection.CATALOG)
        if (library.showFavoriteGroups) add(FavoriteSection.GROUPS)
    }

    LaunchedEffect(Unit) { viewModel.refreshAll() }
    LaunchedEffect(visibleSections) {
        if (section !in visibleSections) section = visibleSections.firstOrNull() ?: FavoriteSection.BOARDS
    }

    LaunchedEffect(openCatalogRequest) {
        if (openCatalogRequest > 0) {
            section = FavoriteSection.CATALOG
            onCatalogRequestConsumed()
        }
    }

    val boardsById = remember(boardState.boards) { boardState.boards.associateBy(Board::id) }
    val favoriteBoards = remember(library.favorites, boardsById, library.hideNsfw) {
        library.favorites.mapNotNull { id ->
            boardsById[id] ?: Board(
                id = id,
                name = id.removePrefix("4:"),
                category = if (id.startsWith("4:")) "4chan" else "2ch",
                info = "",
                service = if (id.startsWith("4:")) BoardService.FOUR_CHAN else BoardService.TWO_CHAN,
                isNsfw = false
            )
        }.filter { !library.hideNsfw || !it.isNsfw }
    }
    val visibleBoards = remember(favoriteBoards, search, selectedGroup, library.favoriteBoardGroups) {
        favoriteBoards.filter { board ->
            (selectedGroup == null || library.favoriteBoardGroups[board.id] == selectedGroup) &&
                (search.isBlank() || board.id.contains(search, true) ||
                    board.name.contains(search, true) || board.category.contains(search, true))
        }
    }

    Scaffold(topBar = {
        if (section != FavoriteSection.CATALOG) TopAppBar(
            title = {
                Column {
                    Text(selectedGroup ?: "Избранное", fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            selectedGroup != null -> "Доски в группе"
                            section == FavoriteSection.BOARDS -> "Избранные доски · ${favoriteBoards.size}"
                            section == FavoriteSection.GROUPS -> "Группы досок · ${library.favoriteGroupNames.size}"
                            else -> "Общие каталоги"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            navigationIcon = {
                if (selectedGroup != null) {
                    IconButton(onClick = { selectedGroup = null; search = "" }) { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                }
            },
            actions = {
                when {
                    selectedGroup != null -> TextButton(onClick = { showBoardPicker = true; pickerSearch = "" }) { Text("Добавить") }
                    section == FavoriteSection.BOARDS -> TextButton(onClick = { showBoardPicker = true; pickerSearch = "" }) { Text("＋") }
                    section == FavoriteSection.GROUPS -> TextButton(onClick = { groupName = ""; renameGroup = null; showGroupDialog = true }) { Text("＋") }
                }
            }
        )
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (selectedGroup == null && visibleSections.size > 1) {
                PrimaryTabRow(selectedTabIndex = visibleSections.indexOf(section).coerceAtLeast(0)) {
                    visibleSections.forEach { item ->
                        Tab(selected = section == item, onClick = { section = item; search = "" },
                            text = { Text(item.title, maxLines = 1) })
                    }
                }
            }
            when {
                selectedGroup != null -> {
                    val groupBoards = visibleBoards
                    if (groupBoards.isEmpty()) FavoriteEmptyState("Группа пуста", "Добавьте в неё доски из избранного.")
                    else LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(groupBoards, key = Board::id) { board ->
                            FavoriteBoardRow(board, library.favoriteBoardGroups[board.id], library.favoriteGroupNames,
                                onOpen = { onOpenBoard(board) },
                                onRemove = { store.assignFavoriteBoard(board.id, null) },
                                onAssign = { store.assignFavoriteBoard(board.id, it) })
                        }
                    }
                }
                section == FavoriteSection.BOARDS -> {
                    OutlinedTextField(search, { search = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        singleLine = true, label = { Text("Поиск по избранным доскам") })
                    if (visibleBoards.isEmpty()) FavoriteEmptyState(
                        if (favoriteBoards.isEmpty()) "Избранных досок пока нет" else "Ничего не найдено",
                        if (favoriteBoards.isEmpty()) "Нажмите +, найдите доски из обоих каталогов и добавьте их сюда." else "Измените поисковый запрос."
                    ) else LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(visibleBoards, key = Board::id) { board ->
                            FavoriteBoardRow(board, library.favoriteBoardGroups[board.id], library.favoriteGroupNames,
                                onOpen = { onOpenBoard(board) },
                                onRemove = { store.toggleFavorite(board.id) },
                                onAssign = { store.assignFavoriteBoard(board.id, it) })
                        }
                    }
                }
                section == FavoriteSection.GROUPS -> {
                    if (library.favoriteGroupNames.isEmpty()) FavoriteEmptyState(
                        "Групп пока нет", "Создайте группу и распределите по ней избранные доски."
                    ) else LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(library.favoriteGroupNames, key = { it }) { name ->
                            var menu by remember(name) { mutableStateOf(false) }
                            ElevatedCard(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).clickable { selectedGroup = name; search = "" }) {
                                        Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        Text("${library.favoriteBoardGroups.values.count { it == name }} досок",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Box {
                                        IconButton(onClick = { menu = true }) { Icon(androidx.compose.material.icons.Icons.Filled.MoreVert, contentDescription = "Действия") }
                                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                            DropdownMenuItem(text = { Text("Переименовать") }, onClick = {
                                                renameGroup = name; groupName = name; showGroupDialog = true; menu = false
                                            })
                                            DropdownMenuItem(text = { Text("Удалить") }, onClick = {
                                                store.deleteFavoriteGroup(name); menu = false
                                            })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> CombinedCatalogScreen(
                    store = combinedCatalogStore,
                    boards = boardState.boards,
                    boardsLoading = boardState.isLoading,
                    repository = catalogRepository,
                    mediaRepository = mediaRepository,
                    onOpenThread = onOpenThread
                )
            }
        }
    }

    if (showBoardPicker) {
        val candidates = remember(boardState.boards, pickerSearch, library.hideNsfw, selectedGroup, library.favorites) {
            boardState.boards.filter { board ->
                (selectedGroup == null || board.id in library.favorites) &&
                    (!library.hideNsfw || !board.isNsfw) &&
                    (pickerSearch.isBlank() || board.id.contains(pickerSearch, true) ||
                        board.name.contains(pickerSearch, true) || board.category.contains(pickerSearch, true))
            }
        }
        AlertDialog(
            onDismissRequest = { showBoardPicker = false },
            title = { Text(if (selectedGroup == null) "Добавить доски в избранное" else "Добавить доски в группу") },
            text = {
                Column(Modifier.heightIn(max = 480.dp)) {
                    OutlinedTextField(pickerSearch, { pickerSearch = it }, singleLine = true,
                        label = { Text("Поиск досок") }, modifier = Modifier.fillMaxWidth())
                    LazyColumn {
                        items(candidates, key = Board::id) { board ->
                            val isFavorite = board.id in library.favorites
                            val assigned = library.favoriteBoardGroups[board.id] == selectedGroup
                            Row(Modifier.fillMaxWidth().clickable {
                                if (selectedGroup == null) store.toggleFavorite(board.id)
                                else if (isFavorite) store.assignFavoriteBoard(board.id, if (assigned) null else selectedGroup)
                            }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(boardLabel(board), style = MaterialTheme.typography.bodyMedium)
                                    Text(board.name, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Checkbox(
                                    checked = if (selectedGroup == null) isFavorite else assigned,
                                    onCheckedChange = {
                                        if (selectedGroup == null) store.toggleFavorite(board.id)
                                        else if (isFavorite) store.assignFavoriteBoard(board.id, if (it) selectedGroup else null)
                                    }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBoardPicker = false }) { Text("Готово") } }
        )
    }

    if (showGroupDialog) {
        AlertDialog(
            onDismissRequest = { showGroupDialog = false },
            title = { Text(if (renameGroup == null) "Новая группа" else "Переименовать группу") },
            text = {
                OutlinedTextField(groupName, { groupName = it }, singleLine = true,
                    label = { Text("Название группы") })
            },
            confirmButton = {
                TextButton(onClick = {
                    if (renameGroup == null) store.createFavoriteGroup(groupName)
                    else store.renameFavoriteGroup(renameGroup!!, groupName)
                    showGroupDialog = false
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { showGroupDialog = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun FavoriteBoardRow(
    board: Board,
    assignedGroup: String?,
    groups: List<String>,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onAssign: (String?) -> Unit
) {
    var menu by remember(board.id) { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
                Text(boardLabel(board), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(board.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (assignedGroup != null) Text(assignedGroup, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Box {
                TextButton(onClick = { menu = true }) { Text("Папка") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Без группы") }, onClick = { onAssign(null); menu = false })
                    groups.forEach { group ->
                        DropdownMenuItem(text = { Text(group) }, onClick = { onAssign(group); menu = false })
                    }
                }
            }
            TextButton(onClick = onRemove) { Text("★") }
        }
    }
}

@Composable
private fun FavoriteEmptyState(title: String, message: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun boardLabel(board: Board): String =
    if (board.service == BoardService.FOUR_CHAN) "4chan /" + board.id.removePrefix("4:") + "/"
    else "/${board.id}/"
