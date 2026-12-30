package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.compose.material.icons.filled.ArrowDropDown

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.chan24.android.domain.CatalogSort
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.data.BoardLibraryStore
import app.chan24.android.data.OfflineDownloadManager
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.ContentFilterStore
import app.chan24.android.data.SavedCatalogSearchStore
import app.chan24.android.data.ContentFilterEvaluator
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ThreadCatalogScreen(boardId: String, boardName: String, viewModel: ThreadCatalogViewModel, libraryStore: ThreadLibraryStore, boardLibraryStore: BoardLibraryStore, offlineDownloadManager: OfflineDownloadManager, mediaRepository: MediaRepository, onBack: () -> Unit, onOpenThread: (app.chan24.android.domain.CatalogThread) -> Unit, onPostCreated: (Int) -> Unit = {}, selectedThreadId: Int = 0) {
    val hapticView = androidx.compose.ui.platform.LocalView.current
    // iOS keeps the catalog sort in @AppStorage("catalogSort"): it survives restarts and applies to every board.
    val sortContext = LocalContext.current
    val sortPrefs = androidx.compose.runtime.remember(boardId) {
        SecurePrefs.open(sortContext, "app-settings")
    }
    androidx.compose.runtime.LaunchedEffect(boardId) {
        app.chan24.android.domain.CatalogSort.entries.getOrNull(sortPrefs.getInt("catalogSort", 0))?.let(viewModel::setSort)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val catalogListState = rememberLazyListState()
    val catalogGridState = rememberLazyGridState()
    val library by libraryStore.state.collectAsStateWithLifecycle()
    val boardLibrary by boardLibraryStore.state.collectAsStateWithLifecycle()
    val archiveJobs by offlineDownloadManager.jobs.collectAsStateWithLifecycle()
    val preparingArchives by offlineDownloadManager.preparing.collectAsStateWithLifecycle()
    val archiveConfirmation by offlineDownloadManager.confirmation.collectAsStateWithLifecycle()
    val archiveError by offlineDownloadManager.preparationError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val settings = remember { SecurePrefs.open(context, "app-settings") }
    var privacyRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(settings) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in setOf("paranoia", "hideTopBar", "autoRefreshCatalog", "slowConnection", "catalogColumns", "thumbSize")) privacyRevision++
        }
        settings.registerOnSharedPreferenceChangeListener(listener)
        onDispose { settings.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val paranoia = remember(privacyRevision) { settings.getBoolean("paranoia", false) }

    val hideTopBar = remember(privacyRevision) { settings.getBoolean("hideTopBar", true) }
    val catalogTopBarState = rememberTopAppBarState()
    val catalogScrollBehavior = if (hideTopBar) {
        TopAppBarDefaults.enterAlwaysScrollBehavior(catalogTopBarState)
    } else null
    val contentFilterStore = remember { ContentFilterStore.getInstance(context) }
    val contentFilters by contentFilterStore.state.collectAsStateWithLifecycle()
    val savedSearchStore = remember { SavedCatalogSearchStore.getInstance(context) }
    val savedSearches by savedSearchStore.state.collectAsStateWithLifecycle()
    val autoRefreshCatalog = remember(privacyRevision) { settings.getBoolean("autoRefreshCatalog", false) }
    val slowConnection = remember(privacyRevision) { settings.getBoolean("slowConnection", false) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(autoRefreshCatalog, slowConnection, boardId) {
        if (autoRefreshCatalog && !slowConnection) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                while (true) {
                    delay(30_000)
                    if (!viewModel.state.value.isLoading) viewModel.refresh()
                }
            }
        }
    }
    var search by rememberSaveable(boardId) { mutableStateOf("") }
    var catalogGrid by remember(boardId) { mutableStateOf(settings.getBoolean("catalogGrid", false)) }
    var sortAscending by rememberSaveable(boardId) { mutableStateOf(settings.getBoolean("catalogSortAscending", false)) }
    var quickFilter by rememberSaveable(boardId) { mutableIntStateOf(settings.getInt("catalogQuickFilter", 0).coerceIn(0, 1)) }
    var optionsExpanded by remember { mutableStateOf(false) }
    var searchVisible by rememberSaveable(boardId) { mutableStateOf(false) }
    val catalogColumns = settings.getInt("catalogColumns", 2).coerceIn(2, 4)
    // iOS uses 75% of the configured thumbnail size in catalog list rows.
    val catalogThumbSize = settings.getFloat("thumbSize", 110f).coerceIn(80f, 180f) * 0.75f
    var composeVisible by rememberSaveable(boardId) { mutableStateOf(false) }
    var threads by remember(boardId) {
        mutableStateOf<List<app.chan24.android.domain.CatalogThread>>(emptyList())
    }
    var filtering by remember(boardId) { mutableStateOf(true) }
    val catalogStatusMessage = state.errorMessage?.takeIf { it.isNotBlank() }
        ?: if (state.isOffline) "Нет связи. Показана сохранённая копия каталога." else null
    val catalogStatusIsError = !state.errorMessage.isNullOrBlank()

    LaunchedEffect(
        state.threads, state.sort, search, contentFilters, boardId, quickFilter,
        sortAscending, library.readProgress, paranoia
    ) {
        filtering = true
        if (search.isNotBlank()) delay(150)
        val querySnapshot = search
        val filterSnapshot = contentFilters
        val visitedSnapshot = library.readProgress
        val quickFilterSnapshot = quickFilter
        val ascendingSnapshot = sortAscending
        val paranoiaSnapshot = paranoia
        threads = withContext(Dispatchers.Default) {
            val evaluator = ContentFilterEvaluator(boardId, filterSnapshot)
            viewModel.visibleThreads(querySnapshot, ascendingSnapshot)
                .filter { thread ->
                    val visited = !paranoiaSnapshot && "$boardId/${thread.id}" in visitedSnapshot
                    when (quickFilterSnapshot) {
                        1 -> !visited
                        else -> true
                    }
                }
                .filterNot(evaluator::isHidden)
        }
        filtering = false
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        modifier = if (catalogScrollBehavior != null) {
            Modifier.nestedScroll(catalogScrollBehavior.nestedScrollConnection)
        } else Modifier,
        topBar = {
        CenterAlignedTopAppBar(
            expandedHeight = 56.dp,
            title = {
                if (searchVisible) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.widthIn(min = 104.dp, max = 160.dp).height(48.dp),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall,
                        placeholder = { Text("Поиск", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                    )
                } else Box {
                    TextButton(onClick = { optionsExpanded = true }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(boardName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Icon(androidx.compose.material.icons.Icons.Filled.ArrowDropDown, contentDescription = null)
                        }
                    }
                    ModernDropdownMenu(expanded = optionsExpanded, onDismissRequest = { optionsExpanded = false }) {
                        ModernDropdownMenuItem(text = { Text("Сортировка", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }, onClick = {}, enabled = false)
                        CatalogSort.entries.forEach { sort ->
                            ModernDropdownMenuItem(
                                text = { Text(sort.title) },
                                trailingIcon = { if (state.sort == sort) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = { viewModel.setSort(sort); sortPrefs.edit().putInt("catalogSort", sort.ordinal).apply(); optionsExpanded = false }
                            )
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        ModernDropdownMenuItem(text = { Text("Обратный порядок") }, trailingIcon = { if (sortAscending) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) }, onClick = {
                            sortAscending = !sortAscending
                            settings.edit().putBoolean("catalogSortAscending", sortAscending).apply()
                            optionsExpanded = false
                        })
                        ModernDropdownMenuItem(text = { Text("Показать", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }, onClick = {}, enabled = false)
                        listOf("Все треды", "Непрочитанные").forEachIndexed { index, title ->
                            ModernDropdownMenuItem(text = { Text(title) }, trailingIcon = { if (quickFilter == index) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) }, onClick = {
                                quickFilter = index
                                settings.edit().putInt("catalogQuickFilter", index).apply()
                                optionsExpanded = false
                            })
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        ModernDropdownMenuItem(text = { Text(if (catalogGrid) "Режим списка" else "Режим сетки") }, onClick = {
                            catalogGrid = !catalogGrid
                            settings.edit().putBoolean("catalogGrid", catalogGrid).apply()
                            optionsExpanded = false
                        })
                        ModernDropdownMenuItem(text = { Text(if (boardId in boardLibrary.favorites) "Убрать доску из избранного" else "Доска в избранное") }, leadingIcon = { Icon(if (boardId in boardLibrary.favorites) Icons.Filled.Star else Icons.Filled.StarBorder, null) }, onClick = { boardLibraryStore.toggleFavorite(boardId); optionsExpanded = false })
                        if (search.isNotBlank()) ModernDropdownMenuItem(text = { Text("Сохранить поиск") }, onClick = { savedSearchStore.save(search, boardId); optionsExpanded = false })
                        if (savedSearches.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            ModernDropdownMenuItem(text = { Text("Сохранённые поиски", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }, onClick = {}, enabled = false)
                            savedSearches.forEach { saved -> ModernDropdownMenuItem(text = { Text(saved.title, maxLines = 1) }, onClick = { search = saved.query; searchVisible = true; optionsExpanded = false }) }
                            ModernDropdownMenuItem(text = { Text("Удалить сохранённый поиск", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }, onClick = {}, enabled = false)
                            savedSearches.forEach { saved -> ModernDropdownMenuItem(text = { Text(saved.title, color = MaterialTheme.colorScheme.error, maxLines = 1) }, onClick = { savedSearchStore.delete(saved.id); optionsExpanded = false }) }
                        }
                    }
                }
            },
            navigationIcon = {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                    IconButton(onClick = viewModel::refresh, enabled = !state.isLoading) { Icon(Icons.Filled.Refresh, contentDescription = "Обновить", modifier = Modifier.size(20.dp)) }
                }
            },
            actions = {
                IconButton(onClick = { searchVisible = !searchVisible; if (!searchVisible) search = "" }) { Icon(if (searchVisible) Icons.Filled.Close else Icons.Filled.Search, contentDescription = if (searchVisible) "Закрыть поиск" else "Поиск", modifier = Modifier.size(20.dp)) }
                IconButton(onClick = { composeVisible = true }) { Icon(Icons.Filled.Add, contentDescription = "Создать новый тред", modifier = Modifier.size(20.dp)) }
            },
            scrollBehavior = catalogScrollBehavior
        )
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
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
                filtering && threads.isEmpty() -> Box(
                    Modifier.fillMaxWidth().padding(32.dp),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) { CircularProgressIndicator() }
                threads.isEmpty() -> Text(
                    if (search.isBlank()) "В каталоге пока нет тредов" else "Ничего не найдено",
                    Modifier.fillMaxWidth().padding(32.dp)
                )
                else -> {
                    var catalogPulling by remember { mutableStateOf(false) }
                    LaunchedEffect(catalogPulling) {
                        if (catalogPulling) {
                            delay(500)
                            viewModel.state.first { !it.isLoading }
                            catalogPulling = false
                        }
                    }
                    PullToRefreshBox(
                        isRefreshing = catalogPulling,
                        onRefresh = { Haptics.confirm(hapticView); catalogPulling = true; viewModel.refresh() },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                    Box(Modifier.fillMaxSize()) {
                    if (catalogGrid) {
                        LazyVerticalGrid(
                            state = catalogGridState,
                            columns = GridCells.Fixed(catalogColumns),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 8.dp, top = if (catalogStatusMessage != null) 42.dp else 8.dp,
                                end = 8.dp, bottom = 8.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            gridItems(threads, key = { it.id }) { thread ->
                                val isCollapsed = (boardId + "/" + thread.id) in contentFilters.collapsedThreads
                                val bookmarked = library.bookmarks.any { it.boardId == boardId && it.number == thread.id }
                                val visited = "$boardId/${thread.id}" in library.readProgress
                                ThreadCatalogGridCard(
                                    selected = selectedThreadId == thread.id,
                                    boardId = boardId,
                                    thread = thread,
                                    mediaRepository = mediaRepository,
                                    bookmarked = bookmarked,
                                    visited = visited,
                                    collapsed = isCollapsed,
                                    onOpen = { onOpenThread(thread) },
                                    onBookmark = { Haptics.tick(hapticView); libraryStore.toggleBookmark(boardId, thread.id, thread.title) },
                                    onHide = { contentFilterStore.hideThread(boardId, thread.id) },
                                    onToggleCollapsed = { contentFilterStore.toggleCollapsedThread(boardId, thread.id) },
                                    downloaded = offlineDownloadManager.isArchived(boardId, thread.id),
                                    downloadPending = archiveJobs.any { it.boardId == boardId && it.threadNumber == thread.id } || "$boardId/${thread.id}" in preparingArchives,
                                    onDownload = { offlineDownloadManager.request(boardId, thread.id, thread.title) }
                                )
                            }
                        }
                    } else LazyColumn(
                        state = catalogListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = if (catalogStatusMessage != null) 42.dp else 0.dp,
                            bottom = 8.dp
                        )
                    ) {
                        items(threads, key = { it.id }) { thread ->
                            val threadKey = "$boardId/${thread.id}"
                            val isCollapsed = threadKey in contentFilters.collapsedThreads
                            val bookmarked = library.bookmarks.any { it.boardId == boardId && it.number == thread.id }
                            val visited = !paranoia && threadKey in library.readProgress
                            val downloaded = offlineDownloadManager.isArchived(boardId, thread.id)
                            val downloading = archiveJobs.any { it.boardId == boardId && it.threadNumber == thread.id }
                            val preparing = threadKey in preparingArchives
                            var menuExpanded by remember(thread.id) { mutableStateOf(false) }
                            // Match the iOS catalog: show up to four available file previews,
                            // including video attachments whenever a poster thumbnail exists.
                            // not only attachments whose original filename looks like an image.
                            val previews = remember(thread.attachments) {
                                thread.attachments.take(4).map { attachment ->
                                    MediaAttachment(
                                        path = attachment.url,
                                        thumbnail = attachment.thumbnailUrl,
                                        name = attachment.name,
                                        sizeKb = attachment.sizeKb,
                                        width = attachment.width,
                                        height = attachment.height
                                    )
                                }
                            }
                            val readerStyle = LocalReaderStyle.current
                            val modernStyle = readerStyle == ReaderStyle.MODERN
                            val classicStyle = readerStyle == ReaderStyle.DVACH || readerStyle == ReaderStyle.FOUR_CHAN
                            val postPalette = LocalReaderPostPalette.current
                            val readerMetrics = LocalReaderMetrics.current
                            val threadCardShape = when {
                                classicStyle -> androidx.compose.ui.graphics.RectangleShape
                                modernStyle -> androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                                else -> MaterialTheme.shapes.medium
                            }
                            val threadCardColor = if (modernStyle) MaterialTheme.colorScheme.surface else postPalette.opSurface
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(
                                    horizontal = if (classicStyle) 0.dp else 6.dp,
                                    vertical = if (classicStyle) 0.dp else 5.dp
                                ).then(
                                    Modifier.drawWithContent {
                                        drawContent()
                                        drawLine(
                                            postPalette.separator,
                                            androidx.compose.ui.geometry.Offset(0f, size.height),
                                            androidx.compose.ui.geometry.Offset(size.width, size.height),
                                            1.dp.toPx()
                                        )
                                    }
                                ),
                                shape = threadCardShape,
                                color = threadCardColor,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp
                            ) {
                                Box {
                                Column(
                                    Modifier.fillMaxWidth().combinedClickable(
                                        onClick = { onOpenThread(thread) },
                                        onLongClick = { menuExpanded = true }
                                    ).padding(if (modernStyle) 10.dp else readerMetrics.cardPadding.dp)
                                        .alpha(if (visited) if (modernStyle) 0.60f else 0.68f else 1f),
                                    verticalArrangement = Arrangement.spacedBy(if (modernStyle) 8.dp else readerMetrics.postElementSpacing.dp)
                                ) {
                                    if (isCollapsed) {
                                        val collapsedText = (thread.comment.ifBlank { thread.subject })
                                            .trim().split(Regex("\\s+")).take(3).joinToString(" ")
                                        Row(
                                            Modifier.fillMaxWidth().heightIn(min = 34.dp),
                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                        ) {
                                            Text(
                                                collapsedText.ifBlank { "Тред свёрнут" },
                                                Modifier.weight(1f),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                            Text("№ ${thread.id}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    } else {
                                        if (!modernStyle) {
                                            Row(
                                                Modifier.fillMaxWidth().height(24.dp),
                                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                            ) {
                                                Text("№ ${thread.id}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        if (thread.subject.isNotBlank()) {
                                            Text(
                                                thread.subject,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2
                                            )
                                        }
                                        if (previews.isNotEmpty()) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                previews.forEach { file -> CatalogGridThumb(boardId, file, mediaRepository, Modifier.size(catalogThumbSize.dp)) }
                                            }
                                        }
                                        if (thread.comment.isNotBlank()) {
                                            Text(
                                                thread.comment,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 6
                                            )
                                        }
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Icon(Icons.Filled.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(13.dp))
                                                Text(thread.postsCount.toString(), style = MaterialTheme.typography.labelSmall)
                                            }
                                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(13.dp))
                                                Text(thread.filesCount.toString(), style = MaterialTheme.typography.labelSmall)
                                            }
                                            if (thread.views > 0) {
                                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                    Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(13.dp))
                                                    Text(thread.views.toString(), style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                            if (visited) Icon(Icons.Filled.CheckCircle, contentDescription = "Тред просмотрен", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                            Spacer(Modifier.weight(1f))
                                            if (modernStyle) Text("№ ${thread.id}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                ModernDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                    ModernDropdownMenuItem(
                                        text = { Text(if (bookmarked) "Убрать из закладок" else "Добавить в закладки") },
                                        onClick = { Haptics.tick(hapticView); libraryStore.toggleBookmark(boardId, thread.id, thread.title); menuExpanded = false }
                                    )
                                    ModernDropdownMenuItem(
                                        text = { Text(if (downloaded) "Обновить офлайн-копию" else "Скачать тред") },
                                        enabled = !preparing && !downloading,
                                        onClick = { offlineDownloadManager.request(boardId, thread.id, thread.title); menuExpanded = false }
                                    )
                                    ModernDropdownMenuItem(
                                        text = { Text(if (isCollapsed) "Развернуть тред" else "Свернуть тред") },
                                        onClick = { contentFilterStore.toggleCollapsedThread(boardId, thread.id); menuExpanded = false }
                                    )
                                    HorizontalDivider()
                                    ModernDropdownMenuItem(
                                        text = { Text("Скрыть тред", color = MaterialTheme.colorScheme.error) },
                                        onClick = { contentFilterStore.hideThread(boardId, thread.id); menuExpanded = false }
                                    )
                                }
                                    }
                                }
                            }
                        }
                    }
                    catalogStatusMessage?.let { message ->
                        Surface(
                            modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            tonalElevation = 2.dp
                        ) {
                            Text(
                                message,
                                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                color = if (catalogStatusIsError) MaterialTheme.colorScheme.error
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
        }
    archiveConfirmation?.takeIf { it.boardId == boardId }?.let { pending ->
        AlertDialog(onDismissRequest = { offlineDownloadManager.dismissConfirmation() },
            title = { Text(if (pending.isUpdate) "Обновить офлайн-копию?" else "Скачать тред?") },
            text = { Text("${pending.estimate.postCount} постов · ${pending.estimate.mediaCount} вложений\nПримерный размер: ${String.format("%.1f МБ", pending.estimate.estimatedBytes / 1048576.0)}") },
            confirmButton = { TextButton(onClick = { offlineDownloadManager.confirm() }) { Text("Скачать") } },
            dismissButton = { TextButton(onClick = { offlineDownloadManager.dismissConfirmation() }) { Text("Отмена") } })
    }
    archiveError?.let { error ->
        AlertDialog(onDismissRequest = { offlineDownloadManager.dismissError() }, title = { Text("Не удалось подготовить загрузку") },
            text = { Text(error) }, confirmButton = { TextButton(onClick = { offlineDownloadManager.dismissError() }) { Text("Закрыть") } })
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
