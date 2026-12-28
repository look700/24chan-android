package app.chan24.android.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import app.chan24.android.data.MediaRepository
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
    onCatalogRequestConsumed: () -> Unit = {},
    reselectSignal: Int = 0,
    onReselectionConsumed: () -> Unit = {}
) {
    val boardState by viewModel.state.collectAsStateWithLifecycle()
    val library by store.state.collectAsStateWithLifecycle()
    val groupBoardsListState = rememberLazyListState()
    val favoriteBoardsListState = rememberLazyListState()
    val groupsListState = rememberLazyListState()
    var section by rememberSaveable { mutableStateOf(FavoriteSection.BOARDS) }
    var selectedGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var showBoardPicker by remember { mutableStateOf(false) }
    var showGroupDialog by remember { mutableStateOf(false) }
    var groupName by rememberSaveable { mutableStateOf("") }
    var pickerSearch by rememberSaveable { mutableStateOf("") }
    val visibleSections = buildList {
        if (library.showFavoritesBoards) add(FavoriteSection.BOARDS)
        if (library.showFavoritesCatalog) add(FavoriteSection.CATALOG)
        if (library.showFavoriteGroups) add(FavoriteSection.GROUPS)
    }

    fun openBoardPicker() {
        pickerSearch = ""
        showBoardPicker = true
        viewModel.refreshAll()
    }
    LaunchedEffect(visibleSections) {
        if (section !in visibleSections) section = visibleSections.firstOrNull() ?: FavoriteSection.BOARDS
    }

    LaunchedEffect(openCatalogRequest, visibleSections) {
        if (openCatalogRequest > 0) {
            section = if (FavoriteSection.CATALOG in visibleSections) FavoriteSection.CATALOG
                else visibleSections.firstOrNull() ?: FavoriteSection.BOARDS
            onCatalogRequestConsumed()
        }
    }
    BackHandler(enabled = selectedGroup != null) {
        selectedGroup = null
        search = ""
    }
    LaunchedEffect(reselectSignal) {
        if (reselectSignal > 0) {
            selectedGroup = null
            showBoardPicker = false
            showGroupDialog = false
            onReselectionConsumed()
        }
    }

    val boardsById = remember(boardState.boards) { boardState.boards.associateBy(Board::id) }
    val allFavoriteBoards = remember(library.favorites, boardsById) {
        library.favorites.map { id ->
            boardsById[id] ?: Board(
                id = id,
                name = id.removePrefix("4:"),
                category = if (id.startsWith("4:")) "4chan" else "2ch",
                info = "",
                service = if (id.startsWith("4:")) BoardService.FOUR_CHAN else BoardService.TWO_CHAN,
                isNsfw = false
            )
        }
    }
    val favoriteBoards = remember(allFavoriteBoards, library.hideNsfw) {
        allFavoriteBoards.filter { !library.hideNsfw || !it.isNsfw }
    }
    val visibleBoards = remember(favoriteBoards, allFavoriteBoards, search, selectedGroup, library.favoriteBoardGroups) {
        val source = if (selectedGroup == null) favoriteBoards else allFavoriteBoards
        source.filter { board ->
            (selectedGroup == null || library.favoriteBoardGroups[board.id] == selectedGroup) &&
                (search.isBlank() || board.id.contains(search, true) ||
                    board.name.contains(search, true) || board.category.contains(search, true))
        }
    }

    Scaffold(topBar = {
        if (section != FavoriteSection.CATALOG) CenterAlignedTopAppBar(
            title = { Text(selectedGroup ?: section.title, fontWeight = FontWeight.SemiBold, maxLines = 1) },
            navigationIcon = {
                if (selectedGroup != null) {
                    IconButton(onClick = { selectedGroup = null; search = ""; searchExpanded = false }) {
                        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                }
            },
            actions = {
                if (section == FavoriteSection.BOARDS || selectedGroup != null) {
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
                when {
                    selectedGroup != null -> TextButton(onClick = { openBoardPicker() }) { Text("Добавить") }
                    section == FavoriteSection.BOARDS -> IconButton(onClick = { openBoardPicker() }) {
                        Icon(androidx.compose.material.icons.Icons.Filled.Add, contentDescription = "Добавить доски")
                    }
                    section == FavoriteSection.GROUPS -> IconButton(onClick = { groupName = ""; showGroupDialog = true }) {
                        Icon(androidx.compose.material.icons.Icons.Filled.Add, contentDescription = "Создать группу")
                    }
                }
            }
        )
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (selectedGroup == null && visibleSections.size > 1) {
                SingleChoiceSegmentedButtonRow(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    visibleSections.forEachIndexed { index, item ->
                        SegmentedButton(
                            selected = section == item,
                            onClick = { section = item; search = ""; searchExpanded = false },
                            shape = SegmentedButtonDefaults.itemShape(index, visibleSections.size),
                            label = { Text(item.title, maxLines = 1) }
                        )
                    }
                }
            }
            if ((section == FavoriteSection.BOARDS || selectedGroup != null) && searchExpanded) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).height(52.dp),
                    singleLine = true,
                    placeholder = { Text(if (selectedGroup == null) "Поиск по избранным доскам" else "Поиск по доскам группы") },
                    trailingIcon = {
                        IconButton(onClick = { search = ""; searchExpanded = false }) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Закрыть поиск")
                        }
                    }
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                selectedGroup != null -> {
                    val groupBoards = visibleBoards
                    if (groupBoards.isEmpty()) FavoriteEmptyState("Группа пуста", "Добавьте в неё доски из избранного.")
                    else LazyColumn(state = groupBoardsListState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(groupBoards, key = Board::id) { board ->
                            FavoriteBoardRow(board,
                                onOpen = { onOpenBoard(board) },
                                actionLabel = "Убрать из группы",
                                onAction = { store.assignFavoriteBoard(board.id, null) })
                        }
                    }
                }
                section == FavoriteSection.BOARDS -> {
                    if (visibleBoards.isEmpty()) FavoriteEmptyState(
                        if (favoriteBoards.isEmpty()) "Избранных досок пока нет" else "Ничего не найдено",
                        if (favoriteBoards.isEmpty()) "Нажмите +, найдите доски из обоих каталогов и добавьте их сюда." else "Измените поисковый запрос."
                    ) else LazyColumn(state = favoriteBoardsListState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(visibleBoards, key = Board::id) { board ->
                            FavoriteBoardRow(board,
                                onOpen = { onOpenBoard(board) },
                                actionLabel = "★",
                                onAction = { store.toggleFavorite(board.id) })
                        }
                    }
                }
                section == FavoriteSection.GROUPS -> {
                    if (library.favoriteGroupNames.isEmpty()) FavoriteEmptyState(
                        "Групп пока нет", "Создайте группу и распределите по ней избранные доски."
                    ) else LazyColumn(state = groupsListState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                        ModernDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                            ModernDropdownMenuItem(text = { Text("Удалить группу", color = MaterialTheme.colorScheme.error) }, onClick = {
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
                    reselectSignal = reselectSignal,
                    store = combinedCatalogStore,
                    boards = boardState.boards,
                    boardsLoading = boardState.isLoading,
                    repository = catalogRepository,
                    mediaRepository = mediaRepository,
                    onRefreshBoards = viewModel::refreshAll,
                    onOpenThread = onOpenThread
                )
            }
            when {
                selectedGroup != null -> FastScrollArrows(groupBoardsListState)
                section == FavoriteSection.BOARDS -> FastScrollArrows(favoriteBoardsListState)
                section == FavoriteSection.GROUPS -> FastScrollArrows(groupsListState)
            }
            }
        }
    }

    if (showBoardPicker) {
        val pickerBoards = if (selectedGroup == null) boardState.boards else allFavoriteBoards
        val candidates = remember(pickerBoards, pickerSearch, selectedGroup) {
            val query = pickerSearch.trim()
            pickerBoards.filter { board ->
                query.isBlank() || board.id.contains(query, true) ||
                    board.name.contains(query, true) || board.category.contains(query, true)
            }
        }
        val groupedCandidates = remember(candidates) {
            candidates.groupBy { (if (it.service == BoardService.FOUR_CHAN) "4chan" else "2ch") + " · " + it.category }
                .toSortedMap()
        }
        AlertDialog(
            onDismissRequest = { showBoardPicker = false },
            title = { Text(if (selectedGroup == null) "Добавить доски в избранное" else "Добавить доски в группу") },
            text = {
                Column(Modifier.heightIn(max = 480.dp)) {
                    OutlinedTextField(pickerSearch, { pickerSearch = it }, singleLine = true,
                        label = { Text("Поиск досок") }, modifier = Modifier.fillMaxWidth())
                    Text(
                        if (selectedGroup == null) "Добавляйте доски из обоих каталогов. Повторное нажатие убирает доску из избранного."
                        else "Выберите избранную доску, чтобы добавить её в эту группу.",
                        Modifier.padding(vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    when {
                        boardState.isLoading && boardState.boards.isEmpty() -> Box(
                            Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center
                        ) { CircularProgressIndicator() }
                        groupedCandidates.isEmpty() -> Text(
                            "Доски не найдены. Измените поисковый запрос.",
                            Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        else -> LazyColumn {
                            groupedCandidates.forEach { (category, categoryBoards) ->
                                item(key = "category:$category") {
                                    Text(category, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                }
                                items(categoryBoards, key = Board::id) { board ->
                                    val isFavorite = board.id in library.favorites
                                    val assigned = library.favoriteBoardGroups[board.id] == selectedGroup
                                    Row(Modifier.fillMaxWidth().clickable {
                                        if (selectedGroup == null) store.toggleFavorite(board.id)
                                        else if (isFavorite) {
                                            store.assignFavoriteBoard(board.id, selectedGroup)
                                            showBoardPicker = false
                                        }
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
                                                else if (isFavorite && it) {
                                                    store.assignFavoriteBoard(board.id, selectedGroup)
                                                    showBoardPicker = false
                                                }
                                            }
                                        )
                                    }
                                }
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
            title = { Text("Новая группа") },
            text = {
                OutlinedTextField(groupName, { groupName = it }, singleLine = true,
                    label = { Text("Название группы") })
            },
            confirmButton = {
                TextButton(onClick = {
                    store.createFavoriteGroup(groupName)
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
    onOpen: () -> Unit,
    actionLabel: String,
    onAction: () -> Unit
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
                Text(boardLabel(board), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(board.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onAction) { Text(actionLabel) }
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
